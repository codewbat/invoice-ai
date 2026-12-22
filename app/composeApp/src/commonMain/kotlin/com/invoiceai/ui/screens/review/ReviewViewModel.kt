package com.invoiceai.ui.screens.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.UiError
import com.invoiceai.domain.format.fieldLabel
import com.invoiceai.ui.components.UiEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Queue fetch size (frontend-design 3.6): the 200 newest open items. */
const val REVIEW_LIMIT = 200

/** Below this the weakest field is shown as a chip on the review card ("GSTIN 55%"). */
const val LOW_CONFIDENCE_CHIP_BELOW = 0.85

data class ReviewUiState(
    /** needs_review invoices, oldest first (queue semantics). */
    val items: List<Invoice> = emptyList(),
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val error: UiError? = null,
    val selectedId: String? = null,
    /** Exactly [REVIEW_LIMIT] came back: there may be more (footer hint). */
    val truncated: Boolean = false,
) {
    val isEmpty: Boolean get() = !isLoading && error == null && items.isEmpty()
}

/** Weakest scored field of an invoice: (label, confidence), or null if every score is ≥ [LOW_CONFIDENCE_CHIP_BELOW]. */
fun weakestField(invoice: Invoice): Pair<String, Double>? =
    invoice.fieldConfidence.entries
        .minByOrNull { it.value }
        ?.takeIf { it.value < LOW_CONFIDENCE_CHIP_BELOW }
        ?.let { fieldLabel(it.key) to it.value }

/** Oldest first; `created_at` is ISO-8601 UTC so string order is time order. Ties by id for stability. */
fun oldestFirst(items: List<Invoice>): List<Invoice> = items.sortedWith(compareBy<Invoice>({ it.createdAt }, { it.id }))

class ReviewViewModel(private val repository: InvoiceRepository) : ViewModel() {

    private val _state = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events: Flow<UiEvent> = _events.receiveAsFlow()

    private var loadJob: Job? = null

    fun onShown() = load(advanceSelection = false)

    fun refresh() = load(advanceSelection = false)

    /**
     * The two-pane detail patched or approved the selected invoice: reload; if the selected item left the queue
     * (approved), select the item that took its place (or the new last item).
     */
    fun onDetailChanged() = load(advanceSelection = true)

    fun select(id: String?) = _state.update { it.copy(selectedId = id) }

    private fun load(advanceSelection: Boolean) {
        loadJob?.cancel()
        val before = _state.value
        val hasData = before.items.isNotEmpty() || (!before.isLoading && before.error == null)
        _state.update { if (hasData) it.copy(isRefreshing = true) else it.copy(isLoading = true, error = null) }
        loadJob = viewModelScope.launch {
            when (val r = repository.list(status = InvoiceStatus.NeedsReview, limit = REVIEW_LIMIT, offset = 0)) {
                is Outcome.Ok -> {
                    val items = oldestFirst(r.value.filter { it.status == InvoiceStatus.NeedsReview })
                    _state.update { s ->
                        s.copy(
                            items = items,
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                            truncated = r.value.size >= REVIEW_LIMIT,
                            selectedId = nextSelection(s.selectedId, before.items, items, advanceSelection),
                        )
                    }
                }
                is Outcome.Err -> if (hasData) {
                    _state.update { it.copy(isRefreshing = false) }
                    _events.send(UiEvent.Snackbar("Couldn't refresh: ${r.error.title}", UiEvent.Tone.Error))
                } else {
                    _state.update { it.copy(isLoading = false, isRefreshing = false, error = r.error) }
                }
            }
        }
    }

    private fun nextSelection(selected: String?, old: List<Invoice>, new: List<Invoice>, advance: Boolean): String? {
        if (selected == null) return null
        if (new.any { it.id == selected }) return selected
        if (!advance || new.isEmpty()) return null
        val oldIndex = old.indexOfFirst { it.id == selected }.coerceAtLeast(0)
        return new[oldIndex.coerceAtMost(new.lastIndex)].id
    }
}
