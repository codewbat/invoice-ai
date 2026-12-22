package com.invoiceai.ui.screens

import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.Outcome
import com.invoiceai.ui.preview.SampleData
import com.invoiceai.ui.screens.review.REVIEW_LIMIT
import com.invoiceai.ui.screens.review.ReviewViewModel
import com.invoiceai.ui.screens.review.weakestField
import com.invoiceai.ui.screens.settings.ConnectionState
import com.invoiceai.ui.screens.settings.SettingsViewModel
import com.invoiceai.ui.screens.settings.URL_INVALID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
class ReviewViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun fetchesNeedsReviewAndSortsOldestFirst() = runTest(dispatcher) {
        val newestFirst = manyInvoices(4).reversed() // API order: newest first
        val repo = FakeRepository(listResult = { Outcome.Ok(newestFirst) })
        val vm = ReviewViewModel(repo)
        vm.onShown()
        assertEquals(ListCall(InvoiceStatus.NeedsReview, REVIEW_LIMIT, 0), repo.listCalls.single())
        assertEquals(listOf("inv-0000", "inv-0001", "inv-0002", "inv-0003"), vm.state.value.items.map { it.id })
        assertFalse(vm.state.value.truncated)
    }

    @Test
    fun exactlyTwoHundredMeansTruncated() = runTest(dispatcher) {
        val vm = ReviewViewModel(FakeRepository(listResult = { Outcome.Ok(manyInvoices(REVIEW_LIMIT)) }))
        vm.onShown()
        assertTrue(vm.state.value.truncated)
    }

    @Test
    fun approvingSelectedItemSelectsTheNextOne() = runTest(dispatcher) {
        var items = manyInvoices(3)
        val vm = ReviewViewModel(FakeRepository(listResult = { Outcome.Ok(items) }))
        vm.onShown()
        vm.select("inv-0001")
        items = items.filter { it.id != "inv-0001" } // approved → left the queue
        vm.onDetailChanged()
        assertEquals("inv-0002", vm.state.value.selectedId)

        items = items.filter { it.id != "inv-0002" }
        vm.onDetailChanged()
        assertEquals("inv-0000", vm.state.value.selectedId) // was last → new last

        items = emptyList()
        vm.onDetailChanged()
        assertNull(vm.state.value.selectedId)
        assertTrue(vm.state.value.isEmpty)
    }

    @Test
    fun patchKeepingItemKeepsSelection() = runTest(dispatcher) {
        val vm = ReviewViewModel(FakeRepository(listResult = { Outcome.Ok(manyInvoices(3)) }))
        vm.onShown()
        vm.select("inv-0002")
        vm.onDetailChanged()
        assertEquals("inv-0002", vm.state.value.selectedId)
    }

    @Test
    fun weakestFieldChip() {
        assertEquals("GSTIN" to 0.55, weakestField(SampleData.blueOcean))
        assertNull(weakestField(SampleData.blueOcean.copy(fieldConfidence = mapOf("total" to 0.9, "vendor_name" to 0.85))))
        assertNull(weakestField(SampleData.blueOcean.copy(fieldConfidence = emptyMap())))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private class Env {
        val baseUrl = MutableStateFlow("http://10.0.2.2:8000")
        val saved = mutableListOf<String>()
        var resets = 0
        var healthCalls = 0
        var refreshes = 0
        var health: Outcome<com.invoiceai.data.model.Health> = Outcome.Ok(SampleData.demoHealth)

        fun vm() = SettingsViewModel(
            baseUrl = baseUrl,
            saveBaseUrl = { saved += it; baseUrl.value = it },
            resetBaseUrl = { resets++; baseUrl.value = "http://10.0.2.2:8000" },
            checkHealth = { healthCalls++; health },
            onBackendChanged = { refreshes++ },
        )
    }

    @Test
    fun invalidUrlIsRejectedWithoutSavingOrCalling() = runTest(dispatcher) {
        val env = Env()
        val vm = env.vm()
        vm.onUrlChange("ftp://example.com")
        vm.testConnection()
        assertEquals(URL_INVALID, vm.state.value.urlError)
        assertTrue(env.saved.isEmpty())
        assertEquals(0, env.healthCalls)
    }

    @Test
    fun editedUrlIsNormalisedSavedAndTested() = runTest(dispatcher) {
        val env = Env()
        val vm = env.vm()
        vm.onUrlChange("  http://192.168.1.5:8000/ ")
        assertTrue(vm.state.value.dirty)
        vm.testConnection()
        assertEquals(listOf("http://192.168.1.5:8000"), env.saved)
        assertEquals("http://192.168.1.5:8000", vm.state.value.urlText)
        assertFalse(vm.state.value.dirty)
        assertEquals(ConnectionState.Ok(SampleData.demoHealth), vm.state.value.connection)
        assertEquals(1, env.refreshes) // AppStatus.refresh() after Settings save
    }

    @Test
    fun unchangedUrlOnlyTestsAndFailureIsShown() = runTest(dispatcher) {
        val env = Env()
        env.health = Outcome.Err(networkError)
        val vm = env.vm()
        vm.testConnection()
        assertTrue(env.saved.isEmpty())
        assertEquals(ConnectionState.Failed(networkError), vm.state.value.connection)
    }

    @Test
    fun resetReturnsToDefaultAndTests() = runTest(dispatcher) {
        val env = Env()
        env.baseUrl.value = "https://api.example.test"
        val vm = env.vm()
        vm.reset()
        assertEquals(1, env.resets)
        assertEquals("http://10.0.2.2:8000", vm.state.value.urlText)
        assertEquals(1, env.healthCalls)
    }
}
