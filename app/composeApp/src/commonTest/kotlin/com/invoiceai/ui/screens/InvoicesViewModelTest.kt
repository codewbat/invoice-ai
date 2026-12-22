package com.invoiceai.ui.screens

import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.ExportOutcome
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.UiError
import com.invoiceai.ui.components.UiEvent
import com.invoiceai.ui.components.initials
import com.invoiceai.ui.screens.invoices.InvoicesViewModel
import com.invoiceai.ui.screens.invoices.PAGE_SIZE
import com.invoiceai.ui.screens.invoices.filterFromRoute
import com.invoiceai.ui.screens.invoices.filterLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class InvoicesViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun routeStatusBecomesInitialFilter() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = InvoicesViewModel(repo, { error("no export") }, filterFromRoute("needs_review"))
        vm.onShown()
        assertEquals(ListCall(InvoiceStatus.NeedsReview, PAGE_SIZE, 0), repo.listCalls.single())
        assertEquals(InvoiceStatus.NeedsReview, vm.state.value.filter)
        assertEquals(null, filterFromRoute(null))
        assertEquals(null, filterFromRoute("bogus")) // unknown wire value → All, never sent as a filter
        assertEquals(listOf("All", "Needs review", "Auto", "Approved"), listOf(null, InvoiceStatus.NeedsReview, InvoiceStatus.AutoApproved, InvoiceStatus.Approved).map(::filterLabel))
    }

    @Test
    fun fullPageEnablesLoadMoreWhichAppendsNextOffset() = runTest(dispatcher) {
        val all = manyInvoices(70)
        val repo = FakeRepository(listResult = { c -> Outcome.Ok(all.drop(c.offset).take(c.limit)) })
        val vm = InvoicesViewModel(repo, { error("no export") })
        vm.onShown()
        assertEquals(50, vm.state.value.items.size)
        assertTrue(vm.state.value.canLoadMore)
        vm.loadMore()
        assertEquals(ListCall(null, PAGE_SIZE, 50), repo.listCalls.last())
        assertEquals(70, vm.state.value.items.size)
        assertFalse(vm.state.value.canLoadMore)
        assertFalse(vm.state.value.isLoadingMore)
    }

    @Test
    fun exportUsesSelectedFilterChip() = runTest(dispatcher) {
        val requested = mutableListOf<InvoiceStatus?>()
        val vm = InvoicesViewModel(FakeRepository(), { status ->
            requested += status
            ExportOutcome.Saved(3, "invoices-20261222.xlsx")
        })
        vm.onShown()
        vm.setFilter(InvoiceStatus.NeedsReview)
        assertTrue(vm.state.value.exportEnabled)
        vm.export()
        assertEquals(listOf<InvoiceStatus?>(InvoiceStatus.NeedsReview), requested)
        assertEquals(UiEvent.Snackbar("Exported 3 invoices", UiEvent.Tone.Success), vm.events.first())

        vm.setFilter(null)
        vm.export()
        assertEquals(listOf(InvoiceStatus.NeedsReview, null), requested) // All → no status param
    }

    @Test
    fun exportDisabledWhileEmptyAndErrorsBecomeSnackbar() = runTest(dispatcher) {
        var calls = 0
        val repo = FakeRepository(listResult = { Outcome.Ok(emptyList()) })
        val vm = InvoicesViewModel(repo, {
            calls++
            ExportOutcome.Err(UiError(UiError.Kind.Server, "internal_error", "Something went wrong", "boom", 500))
        })
        vm.onShown()
        assertTrue(vm.state.value.isEmpty)
        assertFalse(vm.state.value.exportEnabled)
        vm.export()
        assertEquals(0, calls)

        repo.listResult = { Outcome.Ok(manyInvoices(2)) }
        vm.refresh()
        vm.export()
        assertEquals(1, calls)
        assertEquals(UiEvent.Snackbar("Couldn't export: Something went wrong", UiEvent.Tone.Error), vm.events.first())
        assertFalse(vm.state.value.exporting)
    }

    @Test
    fun changingFilterClearsSelectionAndReloads() = runTest(dispatcher) {
        val repo = FakeRepository(listResult = { Outcome.Ok(manyInvoices(3)) })
        val vm = InvoicesViewModel(repo, { error("no export") })
        vm.onShown()
        vm.select("inv-0001")
        assertEquals("inv-0001", vm.state.value.selectedId)
        vm.setFilter(InvoiceStatus.Approved)
        assertNull(vm.state.value.selectedId)
        assertEquals(ListCall(InvoiceStatus.Approved, PAGE_SIZE, 0), repo.listCalls.last())
    }

    @Test
    fun firstLoadErrorShowsErrorState() = runTest(dispatcher) {
        val repo = FakeRepository(listResult = { Outcome.Err(networkError) })
        val vm = InvoicesViewModel(repo, { error("no export") })
        vm.onShown()
        assertEquals(networkError, vm.state.value.error)
        assertFalse(vm.state.value.isEmpty)
        assertFalse(vm.state.value.exportEnabled)
    }

    @Test
    fun avatarInitials() {
        assertEquals("KE", initials("Kaveri Electricals"))
        assertEquals("ZC", initials("Zenith Cloud Services LLP"))
        assertEquals("BO", initials("blue_ocean"))
        assertEquals("ZE", initials("Zenith"))
        assertEquals("?", initials(""))
    }
}
