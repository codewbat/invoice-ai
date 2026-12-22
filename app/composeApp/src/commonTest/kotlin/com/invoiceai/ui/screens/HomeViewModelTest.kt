package com.invoiceai.ui.screens

import com.invoiceai.data.model.CurrencyTotal
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.ExportOutcome
import com.invoiceai.domain.Outcome
import com.invoiceai.ui.components.UiEvent
import com.invoiceai.ui.components.heroTexts
import com.invoiceai.ui.preview.SampleData
import com.invoiceai.ui.screens.home.HomeViewModel
import com.invoiceai.ui.screens.home.RECENT_LIMIT
import com.invoiceai.ui.screens.home.forHero
import com.invoiceai.ui.screens.home.heroCurrency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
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
class HomeViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    @Test
    fun loadsStatsAndFiveRecentInvoices() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = HomeViewModel(repo) { error("no export") }
        assertTrue(vm.state.value.isLoading)
        vm.onShown()
        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNull(s.error)
        assertEquals(SampleData.stats, s.stats)
        assertEquals(RECENT_LIMIT, repo.listCalls.single().limit)
        assertEquals(null, repo.listCalls.single().status)
        assertEquals(0, repo.listCalls.single().offset)
        assertEquals(5, s.recent.size)
        assertTrue(s.exportEnabled)
    }

    @Test
    fun errorWithoutDataShowsErrorStateAndRetryRecovers() = runTest(dispatcher) {
        val repo = FakeRepository(statsResult = { Outcome.Err(networkError) })
        val vm = HomeViewModel(repo) { error("no export") }
        vm.onShown()
        assertEquals(networkError, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
        assertFalse(vm.state.value.exportEnabled)

        repo.statsResult = { Outcome.Ok(SampleData.stats) }
        vm.refresh()
        assertNull(vm.state.value.error)
        assertEquals(SampleData.stats, vm.state.value.stats)
    }

    @Test
    fun refreshFailureKeepsDataAndShowsSnackbar() = runTest(dispatcher) {
        val repo = FakeRepository()
        val vm = HomeViewModel(repo) { error("no export") }
        vm.onShown()
        repo.listResult = { Outcome.Err(networkError) }
        vm.refresh()
        assertEquals(SampleData.stats, vm.state.value.stats)
        assertNull(vm.state.value.error)
        assertFalse(vm.state.value.isRefreshing)
        val e = vm.events.first()
        assertEquals(UiEvent.Snackbar("Couldn't refresh: Can't reach the server", UiEvent.Tone.Error), e)
    }

    @Test
    fun exportAllInvoicesShowsCountSnackbar() = runTest(dispatcher) {
        val requested = mutableListOf<InvoiceStatus?>()
        val vm = HomeViewModel(FakeRepository()) { status ->
            requested += status
            ExportOutcome.Saved(12, "invoices-20261222.xlsx")
        }
        vm.onShown()
        vm.export()
        assertEquals(listOf<InvoiceStatus?>(null), requested) // Dashboard exports everything
        assertFalse(vm.state.value.exporting)
        assertEquals(UiEvent.Snackbar("Exported 12 invoices", UiEvent.Tone.Success), vm.events.first())
    }

    @Test
    fun exportFallbackOpensUrlThenExplains() = runTest(dispatcher) {
        val vm = HomeViewModel(FakeRepository()) { ExportOutcome.OpenUrl("http://test/invoices/export.xlsx") }
        vm.onShown()
        vm.export()
        val events = vm.events.take(2).toList()
        assertEquals(UiEvent.OpenUrl("http://test/invoices/export.xlsx"), events[0])
        assertEquals(UiEvent.Snackbar("Opening the download in your browser…", UiEvent.Tone.Info), events[1])
    }

    @Test
    fun exportDisabledForEmptyDashboard() = runTest(dispatcher) {
        var calls = 0
        val repo = FakeRepository(statsResult = { Outcome.Ok(SampleData.emptyStats) }, listResult = { Outcome.Ok(emptyList()) })
        val vm = HomeViewModel(repo) {
            calls++
            ExportOutcome.Cancelled
        }
        vm.onShown()
        assertTrue(vm.state.value.isEmpty)
        assertFalse(vm.state.value.exportEnabled)
        vm.export()
        assertEquals(0, calls)
    }

    @Test
    fun heroTextsMatchMockup() {
        val t = heroTexts(SampleData.stats)
        assertEquals("TOTAL PROCESSED (INR)", t.label)
        assertEquals("₹1,84,250.50", t.value)
        assertEquals("11 invoices · + USD 1,200.00 (1)", t.meta)
        val empty = heroTexts(SampleData.emptyStats)
        assertEquals("TOTAL PROCESSED", empty.label)
        assertEquals("₹0.00", empty.value)
    }

    private fun mixed(vararg t: CurrencyTotal) =
        SampleData.stats.copy(invoiceCount = t.sumOf { it.invoiceCount }, totalsByCurrency = t.toList())

    @Test
    fun heroPrefersInrEvenWhenGbpTotalIsLarger() {
        // Backend order is by raw total, so GBP comes first here.
        val stats = mixed(CurrencyTotal("GBP", 90000.0, 2), CurrencyTotal("INR", 5000.0, 1))
        assertEquals("INR", heroCurrency(stats.totalsByCurrency)?.currency)
        val ordered = stats.forHero().totalsByCurrency.map { it.currency }
        assertEquals(listOf("INR", "GBP"), ordered)
        val t = heroTexts(stats.forHero())
        assertEquals("TOTAL PROCESSED (INR)", t.label)
        assertTrue(t.meta.startsWith("1 invoice · + GBP "), t.meta)
    }

    @Test
    fun heroWithoutInrUsesCurrencyWithMostInvoices() {
        val stats = mixed(CurrencyTotal("GBP", 90000.0, 1), CurrencyTotal("USD", 300.0, 4), CurrencyTotal("EUR", 50.0, 2))
        assertEquals("USD", heroCurrency(stats.totalsByCurrency)?.currency)
        assertEquals(listOf("USD", "GBP", "EUR"), stats.forHero().totalsByCurrency.map { it.currency })
        assertEquals("TOTAL PROCESSED (USD)", heroTexts(stats.forHero()).label)
    }

    @Test
    fun heroCountTieBreaksOnLargerTotal() {
        val stats = mixed(CurrencyTotal("EUR", 100.0, 3), CurrencyTotal("USD", 700.0, 3))
        assertEquals("USD", heroCurrency(stats.totalsByCurrency)?.currency)
        assertEquals(listOf("USD", "EUR"), stats.forHero().totalsByCurrency.map { it.currency })
        assertNull(heroCurrency(emptyList()))
        assertEquals(SampleData.emptyStats, SampleData.emptyStats.forHero())
    }
}
