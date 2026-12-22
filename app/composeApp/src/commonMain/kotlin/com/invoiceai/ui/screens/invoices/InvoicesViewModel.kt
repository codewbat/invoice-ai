package com.invoiceai.ui.screens.invoices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.ExportOutcome
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.UiError
import com.invoiceai.ui.components.UiEvent
import com.invoiceai.ui.components.toUiEvents
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val PAGE_SIZE = 50

/** Contract max for `limit` (openapi: maximum 200). */
const val MAX_LIMIT = 200

/** The filter chips (frontend-design 3.2): All + the three known statuses, never Unknown. */
val FILTERS: List<InvoiceStatus?> = listOf(null, InvoiceStatus.NeedsReview, InvoiceStatus.AutoApproved, InvoiceStatus.Approved)

fun filterLabel(status: InvoiceStatus?): String = when (status) {
    null -> "All"
    InvoiceStatus.NeedsReview -> "Needs review"
    InvoiceStatus.AutoApproved -> "Auto"
    InvoiceStatus.Approved -> "Approved"
    InvoiceStatus.Unknown -> "All"
}

/** Route arg (`InvoicesRoute.status`, contract wire value) → filter; unknown values fall back to All. */
fun filterFromRoute(wire: String?): InvoiceStatus? =
    wire?.let { InvoiceStatus.from(it) }?.takeIf { it != InvoiceStatus.Unknown }

data class InvoicesUiState(
    val filter: InvoiceStatus? = null,
    val items: List<Invoice> = emptyList(),
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    /** True when the last page was full (50 rows): show "Load more". */
    val canLoadMore: Boolean = false,
    /** Set only when nothing is loaded for the current filter. */
    val error: UiError? = null,
    /** Two-pane selection (Expanded). */
    val selectedId: String? = null,
    val exporting: Boolean = false,
) {
    val isEmpty: Boolean get() = !isLoading && error == null && items.isEmpty()

    /** Disabled while loading or when the loaded list for the filter is empty (3.2). */
    val exportEnabled: Boolean get() = !exporting && !isLoading && error == null && items.isNotEmpty()
}

/**
 * GET /invoices?status=&limit=50&offset= with "Load more". Export honours the selected filter chip
 * (`All` → no status param). [export] = `container.exportInvoices::invoke`.
 */
class InvoicesViewModel(
    private val repository: InvoiceRepository,
    private val export: suspend (InvoiceStatus?) -> ExportOutcome,
    initialFilter: InvoiceStatus? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(InvoicesUiState(filter = initialFilter?.takeIf { it != InvoiceStatus.Unknown }))
    val state: StateFlow<InvoicesUiState> = _state.asStateFlow()

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    private var loadJob: Job? = null
    private var loadedOnce = false

    /** First show: load; later shows (back from detail/upload): silent refresh keeping the loaded row count. */
    fun onShown() {
        if (!loadedOnce) load(reset = true) else refresh()
    }

    fun setFilter(status: InvoiceStatus?) {
        val f = status?.takeIf { it != InvoiceStatus.Unknown }
        if (f == _state.value.filter && loadedOnce) return
        _state.update { it.copy(filter = f, items = emptyList(), selectedId = null, canLoadMore = false) }
        load(reset = true)
    }

    fun refresh() {
        if (_state.value.items.isEmpty()) load(reset = true) else load(reset = false)
    }

    fun retry() = load(reset = true)

    /** Replaces the list with the first page (reset) or re-fetches as many rows as are shown (refresh). */
    private fun load(reset: Boolean) {
        loadJob?.cancel()
        loadedOnce = true
        val filter = _state.value.filter
        val limit = if (reset) PAGE_SIZE else _state.value.items.size.coerceIn(PAGE_SIZE, MAX_LIMIT)
        _state.update {
            if (reset) it.copy(isLoading = true, isRefreshing = false, isLoadingMore = false, error = null, items = emptyList())
            else it.copy(isRefreshing = true, isLoadingMore = false)
        }
        loadJob = viewModelScope.launch {
            when (val r = repository.list(status = filter, limit = limit, offset = 0)) {
                is Outcome.Ok -> _state.update { s ->
                    s.copy(
                        items = r.value,
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                        canLoadMore = r.value.size == limit,
                        selectedId = s.selectedId?.takeIf { id -> r.value.any { it.id == id } },
                    )
                }
                is Outcome.Err -> if (reset) {
                    _state.update { it.copy(isLoading = false, isRefreshing = false, error = r.error) }
                } else {
                    _state.update { it.copy(isRefreshing = false) }
                    _events.send(UiEvent.Snackbar("Couldn't refresh: ${r.error.title}", UiEvent.Tone.Error))
                }
            }
        }
    }

    fun loadMore() {
        val s = _state.value
        if (!s.canLoadMore || s.isLoadingMore || s.isLoading) return
        _state.update { it.copy(isLoadingMore = true) }
        loadJob = viewModelScope.launch {
            when (val r = repository.list(status = s.filter, limit = PAGE_SIZE, offset = s.items.size)) {
                is Outcome.Ok -> _state.update { cur ->
                    val known = cur.items.mapTo(HashSet()) { it.id }
                    cur.copy(
                        items = cur.items + r.value.filter { it.id !in known },
                        isLoadingMore = false,
                        canLoadMore = r.value.size == PAGE_SIZE,
                    )
                }
                is Outcome.Err -> {
                    _state.update { it.copy(isLoadingMore = false) }
                    _events.send(UiEvent.Snackbar("Couldn't load more: ${r.error.title}", UiEvent.Tone.Error))
                }
            }
        }
    }

    /** Two-pane selection; null clears it (Android back in two-pane). */
    fun select(id: String?) = _state.update { it.copy(selectedId = id) }

    /** Export to Excel with the current filter (frontend-design 3.8). */
    fun export() {
        val s = _state.value
        if (!s.exportEnabled) return
        _state.update { it.copy(exporting = true) }
        viewModelScope.launch {
            val outcome = try {
                export(s.filter)
            } finally {
                _state.update { it.copy(exporting = false) }
            }
            outcome.toUiEvents().forEach { _events.send(it) }
        }
    }
}
