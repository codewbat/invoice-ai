package com.invoiceai.ui.fe3

import androidx.lifecycle.viewModelScope
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Issue
import com.invoiceai.domain.Outcome
import com.invoiceai.ui.preview.SampleData
import com.invoiceai.ui.screens.detail.DetailEvent
import com.invoiceai.ui.screens.detail.DetailMode
import com.invoiceai.ui.screens.detail.InvoiceDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class InvoiceDetailViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = Fe3FakeRepository()
    private val inv = SampleData.blueOcean
    private val id = inv.id

    @BeforeTest fun setUp() {
        Dispatchers.setMain(dispatcher)
        repo.getResult = { Outcome.Ok(inv) }
    }

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.loaded(): Pair<InvoiceDetailViewModel, MutableList<DetailEvent>> {
        val vm = InvoiceDetailViewModel(id, repo, today = { "2026-12-22" })
        val events = mutableListOf<DetailEvent>()
        backgroundScope.launch { vm.events.collect { events += it } }
        runCurrent()
        return vm to events
    }

    @Test
    fun load_ok_and_notFound() = runTest(dispatcher) {
        val (vm, _) = loaded()
        assertFalse(vm.uiState.value.loading)
        assertEquals(inv, vm.uiState.value.invoice)
        vm.viewModelScope.cancel()

        repo.getResult = { Outcome.Err(httpError(404, "not_found", "Invoice not found")) }
        val (vm2, _) = loaded()
        assertNull(vm2.uiState.value.invoice)
        assertEquals("not_found", vm2.uiState.value.loadError?.code)
        vm2.viewModelScope.cancel()
    }

    @Test
    fun untouchedDraft_hasNoPatch_saveDisabled_closeWithoutDialog() = runTest(dispatcher) {
        val (vm, _) = loaded()
        vm.startEdit()
        val e = assertNotNull(vm.uiState.value.edit)
        assertEquals(DetailMode.Edit, vm.uiState.value.mode)
        assertEquals("2,630.00", e.draft.total) // shown like the mockup, parses back exactly
        assertNull(e.patch)
        assertFalse(e.canSave)
        assertTrue(e.canSaveAndApprove)
        vm.requestCloseEdit()
        assertNull(vm.uiState.value.edit)
        vm.viewModelScope.cancel()
    }

    @Test
    fun editTotal_liveHint_useSuggestion_patchHasOnlyTotal() = runTest(dispatcher) {
        val (vm, _) = loaded()
        vm.startEdit()
        val hint = vm.uiState.value.edit!!.hints["total"]!!
        assertFalse(hint.ok)
        assertEquals("subtotal + tax = 2,360.00", hint.text)
        assertEquals(2360.0, hint.suggestion)

        vm.updateDraft { it.copy(total = "2,360.00") }
        val e = vm.uiState.value.edit!!
        assertTrue(e.hints["total"]!!.ok)
        assertTrue(e.canSave)
        assertEquals("""{"fields":{"total":2360.0}}""", e.patch.toString())
        vm.viewModelScope.cancel()
    }

    @Test
    fun save_sendsPatch_showsRevalidatedIssues_andSnackbar() = runTest(dispatcher) {
        val (vm, events) = loaded()
        val afterPatch = inv.copy(
            issues = listOf(inv.issues[1]),
            fields = inv.fields.copy(total = 2360.0),
            fieldConfidence = inv.fieldConfidence + ("total" to 1.0),
        )
        repo.patchResult = { _, _ -> Outcome.Ok(afterPatch) }
        vm.startEdit()
        vm.updateDraft { it.copy(total = "2360") }
        vm.save()
        assertTrue(vm.uiState.value.edit!!.saving)
        runCurrent()
        assertEquals(1, repo.patches.size)
        assertEquals(id, repo.patches[0].first)
        assertEquals(mapOf("total" to "2360.0"), repo.patches[0].second["fields"]!!.jsonObject.mapValues { it.value.toString() })
        assertNull(vm.uiState.value.edit)
        assertEquals(afterPatch, vm.uiState.value.invoice)
        assertEquals(listOf(DetailEvent.Changed, DetailEvent.Snackbar("Saved · 1 issue left")), events)
        vm.viewModelScope.cancel()
    }

    @Test
    fun saveError_keepsDraft_andShowsBanner() = runTest(dispatcher) {
        val (vm, _) = loaded()
        repo.patchResult = { _, _ -> Outcome.Err(httpError(422, "validation_error", "Some values are invalid", "Input should be a valid number (fields.total)")) }
        vm.startEdit()
        vm.updateDraft { it.copy(total = "2360") }
        vm.save()
        runCurrent()
        val e = assertNotNull(vm.uiState.value.edit)
        assertFalse(e.saving)
        assertEquals("validation_error", e.saveError?.code)
        assertEquals("2360", e.draft.total)
        vm.viewModelScope.cancel()
    }

    @Test
    fun invalidNumber_blocksSave_andDirtyCloseAsksToDiscard() = runTest(dispatcher) {
        val (vm, _) = loaded()
        vm.startEdit()
        vm.updateDraft { it.copy(subtotal = "20o0") }
        val e = vm.uiState.value.edit!!
        assertFalse(e.valid)
        assertFalse(e.canSave)
        assertFalse(e.canSaveAndApprove)
        assertEquals("Not a number", e.hints["subtotal"]?.text)
        vm.requestCloseEdit()
        assertTrue(vm.uiState.value.edit!!.confirmDiscard)
        vm.dismissDiscard()
        assertFalse(vm.uiState.value.edit!!.confirmDiscard)
        vm.requestCloseEdit()
        vm.confirmDiscard()
        assertNull(vm.uiState.value.edit)
        vm.viewModelScope.cancel()
    }

    @Test
    fun lineItems_addRemove_sendsWholeList_withExplicitNulls() = runTest(dispatcher) {
        val (vm, _) = loaded()
        vm.startEdit()
        val first = vm.uiState.value.edit!!.draft.lines.first().key
        vm.removeLine(first)
        vm.addLine()
        val added = vm.uiState.value.edit!!.draft.lines.last().key
        vm.updateLine(added) { it.copy(quantity = "2", unitPrice = "50", amount = "100") }
        val patch = vm.uiState.value.edit!!.patch!!
        val fields = patch["fields"] as JsonObject
        assertEquals(setOf("line_items"), fields.keys)
        assertEquals(
            """[{"description":"Desk lamp","quantity":1.0,"unit_price":800.0,"amount":800.0},{"description":null,"quantity":2.0,"unit_price":50.0,"amount":100.0}]""",
            fields["line_items"].toString(),
        )
        vm.viewModelScope.cancel()
    }

    @Test
    fun approve_withIssues_asksFirst_thenApproves() = runTest(dispatcher) {
        val (vm, events) = loaded()
        val approved = inv.copy(status = InvoiceStatus.Approved, approvedAt = "2026-12-22T10:02:00Z")
        repo.approveResult = { Outcome.Ok(approved) }
        vm.approve()
        assertEquals(2, vm.uiState.value.approveConfirm?.issueCount)
        assertTrue(repo.approves.isEmpty())
        vm.dismissApprove()
        assertNull(vm.uiState.value.approveConfirm)
        vm.approve()
        vm.confirmApprove()
        runCurrent()
        assertEquals(listOf(id), repo.approves)
        assertEquals(InvoiceStatus.Approved, vm.uiState.value.invoice?.status)
        assertEquals(listOf(DetailEvent.Changed, DetailEvent.Snackbar("Approved")), events)
        // Approved invoices cannot be edited or approved again.
        vm.startEdit()
        assertNull(vm.uiState.value.edit)
        vm.approve()
        runCurrent()
        assertEquals(1, repo.approves.size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun approve_withoutIssues_goesStraightThrough() = runTest(dispatcher) {
        repo.getResult = { Outcome.Ok(SampleData.sharmaTraders) }
        val (vm, _) = loaded()
        repo.approveResult = { Outcome.Ok(SampleData.sharmaTraders.copy(status = InvoiceStatus.Approved)) }
        vm.approve()
        assertNull(vm.uiState.value.approveConfirm)
        runCurrent()
        assertEquals(1, repo.approves.size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun approve409_reloads_andExplains() = runTest(dispatcher) {
        val (vm, events) = loaded()
        val approved = inv.copy(status = InvoiceStatus.Approved, approvedAt = "2026-12-22T10:02:00Z")
        repo.approveResult = { Outcome.Err(httpError(409, "invalid_state", "Already approved", "Approved invoices can't be edited.")) }
        repo.getResult = { Outcome.Ok(approved) }
        vm.approve()
        vm.confirmApprove()
        runCurrent()
        assertEquals(InvoiceStatus.Approved, vm.uiState.value.invoice?.status)
        assertFalse(vm.uiState.value.approving)
        assertEquals(DetailEvent.Snackbar("Already approved: Approved invoices can't be edited."), events.last())
        vm.viewModelScope.cancel()
    }

    @Test
    fun saveAndApprove_withRemainingIssues_confirmsBeforeApprove() = runTest(dispatcher) {
        val (vm, events) = loaded()
        val afterPatch = inv.copy(issues = listOf(Issue("vendor_gstin", "low_confidence", "Model confidence for vendor_gstin is 0.55 (threshold 0.70)")))
        repo.patchResult = { _, _ -> Outcome.Ok(afterPatch) }
        repo.approveResult = { Outcome.Ok(afterPatch.copy(status = InvoiceStatus.Approved)) }
        vm.startEdit()
        vm.updateDraft { it.copy(total = "2360.00") }
        vm.saveAndApprove()
        runCurrent()
        assertEquals(1, repo.patches.size)
        assertTrue(repo.approves.isEmpty())
        assertEquals(1, vm.uiState.value.approveConfirm?.issueCount)
        vm.confirmApprove()
        runCurrent()
        assertEquals(1, repo.approves.size)
        assertEquals(InvoiceStatus.Approved, vm.uiState.value.invoice?.status)
        assertTrue(DetailEvent.Snackbar("Saved · 1 issue left") in events)
        assertEquals(DetailEvent.Snackbar("Approved"), events.last())
        vm.viewModelScope.cancel()
    }

    @Test
    fun saveAndApprove_cleanPatch_approvesWithoutDialog() = runTest(dispatcher) {
        val (vm, _) = loaded()
        val clean = inv.copy(issues = emptyList(), status = InvoiceStatus.NeedsReview)
        repo.patchResult = { _, _ -> Outcome.Ok(clean) }
        repo.approveResult = { Outcome.Ok(clean.copy(status = InvoiceStatus.Approved)) }
        vm.startEdit()
        vm.updateDraft { it.copy(total = "2360.00", vendorGstin = "29AABCB1234C1Z5") }
        vm.saveAndApprove()
        runCurrent()
        assertNull(vm.uiState.value.approveConfirm)
        assertEquals(1, repo.approves.size)
        vm.viewModelScope.cancel()
    }

    @Test
    fun patch409_exitsEdit_reloads() = runTest(dispatcher) {
        val (vm, events) = loaded()
        repo.patchResult = { _, _ -> Outcome.Err(httpError(409, "invalid_state", "Already approved", "Approved invoices can't be edited.")) }
        repo.getResult = { Outcome.Ok(inv.copy(status = InvoiceStatus.Approved)) }
        vm.startEdit()
        vm.updateDraft { it.copy(total = "2360") }
        vm.save()
        runCurrent()
        assertNull(vm.uiState.value.edit)
        assertEquals(InvoiceStatus.Approved, vm.uiState.value.invoice?.status)
        assertEquals(DetailEvent.Snackbar("Already approved: Approved invoices can't be edited."), events.last())
        vm.viewModelScope.cancel()
    }
}
