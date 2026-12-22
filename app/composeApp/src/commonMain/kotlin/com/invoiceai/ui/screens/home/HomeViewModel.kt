package com.invoiceai.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Stats
import com.invoiceai.domain.ExportOutcome
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.UiError
import com.invoiceai.ui.components.UiEvent
import com.invoiceai.ui.components.toUiEvents
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Dashboard state (frontend-design 3.1). [error] is only set when there is no data to show. */
data class HomeUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val stats: Stats? = null,
    val recent: List<Invoice> = emptyList(),
    val error: UiError? = null,
    val exporting: Boolean = false,
) {
    /** `stats.invoice_count == 0` → empty dashboard. */
    val isEmpty: Boolean get() = stats != null && stats.invoiceCount == 0

    /** Export is disabled when there is nothing to export (3.1) or an export is running. */
    val exportEnabled: Boolean get() = !exporting && (stats?.invoiceCount ?: 0) > 0
}

const val RECENT_LIMIT = 5

/**
 * GET /stats + GET /invoices?limit=5 in parallel. [export] = `container.exportInvoices::invoke`
 * (Dashboard exports all invoices: status null).
 */
class HomeViewModel(
    private val repository: InvoiceRepository,
    private val export: suspend (InvoiceStatus?) -> ExportOutcome,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    private var loadJob: Job? = null

    /** Called each time the screen is shown: first time loads with skeletons, later refreshes silently. */
    fun onShown() = load()

    /** Pull-to-refresh / refresh button / Retry. */
    fun refresh() = load()

    private fun load() {
        loadJob?.cancel()
        val hasData = _state.value.stats != null
        _state.update { if (hasData) it.copy(isRefreshing = true) else it.copy(isLoading = true, error = null) }
        loadJob = viewModelScope.launch {
            val (statsResult, recentResult) = coroutineScope {
                val s = async { repository.stats() }
                val r = async { repository.list(status = null, limit = RECENT_LIMIT, offset = 0) }
                s.await() to r.await()
            }
            val err = (statsResult as? Outcome.Err)?.error ?: (recentResult as? Outcome.Err)?.error
            if (err == null) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                        stats = (statsResult as Outcome.Ok).value,
                        recent = (recentResult as Outcome.Ok).value,
                    )
                }
            } else if (hasData) {
                _state.update { it.copy(isRefreshing = false) }
                _events.send(UiEvent.Snackbar("Couldn't refresh: ${err.title}", UiEvent.Tone.Error))
            } else {
                _state.update { it.copy(isLoading = false, isRefreshing = false, error = err) }
            }
        }
    }

    /** Export to Excel, all invoices (frontend-design 3.8). */
    fun export() {
        if (!_state.value.exportEnabled) return
        _state.update { it.copy(exporting = true) }
        viewModelScope.launch {
            val outcome = try {
                export(null)
            } finally {
                _state.update { it.copy(exporting = false) }
            }
            outcome.toUiEvents().forEach { _events.send(it) }
        }
    }
}
