package com.invoiceai.ui.screens.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.UiError
import com.invoiceai.domain.todayUtcIso
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Invoice detail + Edit + Approve (frontend-design 3.4, 3.5).
 * - Save = `PATCH /invoices/{id}` with only the changed keys (PatchBuilder); the response carries the
 *   re-validated issues and status, which replace the shown invoice.
 * - Save & approve = PATCH, then (after the confirm dialog if issues remain) `POST /approve`.
 * - Approve with open issues asks for confirmation first. 409 invalid_state → reload + snackbar.
 */
class InvoiceDetailViewModel(
    private val id: String,
    private val repository: InvoiceRepository,
    private val today: () -> String = { todayUtcIso() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(InvoiceDetailUiState())
    val uiState: StateFlow<InvoiceDetailUiState> = _uiState.asStateFlow()

    private val _events = Channel<DetailEvent>(Channel.BUFFERED)
    val events: Flow<DetailEvent> = _events.receiveAsFlow()

    private var nextLineKey = 10_000L

    init {
        load()
    }

    fun load() {
        _uiState.update { it.copy(loading = true, loadError = null) }
        viewModelScope.launch {
            when (val r = repository.get(id)) {
                is Outcome.Ok -> _uiState.update { it.copy(loading = false, invoice = r.value, loadError = null) }
                is Outcome.Err -> _uiState.update { it.copy(loading = false, loadError = r.error) }
            }
        }
    }

    // ---- edit mode ----

    fun startEdit() {
        val inv = _uiState.value.invoice ?: return
        if (inv.status == InvoiceStatus.Approved) return
        val draft = InvoiceDraft.from(inv.fields, firstKey = nextLineKey)
        nextLineKey += draft.lines.size
        _uiState.update { it.copy(edit = EditState(inv.fields, draft, computeEditHints(draft, today()))) }
    }

    /** Close / back: asks "Discard changes?" when the draft differs from the invoice. */
    fun requestCloseEdit() {
        val e = _uiState.value.edit ?: return
        if (e.saving) return
        if (e.dirty) _uiState.update { it.copy(edit = e.copy(confirmDiscard = true)) }
        else _uiState.update { it.copy(edit = null) }
    }

    fun confirmDiscard() = _uiState.update { it.copy(edit = null) }

    fun dismissDiscard() = _uiState.update { s -> s.copy(edit = s.edit?.copy(confirmDiscard = false)) }

    fun updateDraft(transform: (InvoiceDraft) -> InvoiceDraft) {
        _uiState.update { s ->
            val e = s.edit ?: return@update s
            if (e.saving) return@update s
            val d = transform(e.draft)
            s.copy(edit = e.copy(draft = d, hints = computeEditHints(d, today())))
        }
    }

    fun addLine() = updateDraft { it.copy(lines = it.lines + DraftLine(key = nextLineKey++)) }

    fun removeLine(key: Long) = updateDraft { d -> d.copy(lines = d.lines.filterNot { it.key == key }) }

    fun updateLine(key: Long, transform: (DraftLine) -> DraftLine) =
        updateDraft { d -> d.copy(lines = d.lines.map { if (it.key == key) transform(it) else it }) }

    fun save() = save(andApprove = false)

    fun saveAndApprove() = save(andApprove = true)

    private fun save(andApprove: Boolean) {
        val s = _uiState.value
        val e = s.edit ?: return
        if (e.saving || !e.valid) return
        val patch = e.patch
        if (patch == null) {
            // Nothing changed: Save is disabled; Save & approve just approves.
            if (andApprove) {
                _uiState.update { it.copy(edit = null) }
                approve()
            }
            return
        }
        _uiState.update { it.copy(edit = e.copy(saving = true, saveError = null)) }
        viewModelScope.launch {
            when (val r = repository.patch(id, patch)) {
                is Outcome.Ok -> {
                    val inv = r.value
                    _uiState.update { it.copy(invoice = inv, edit = null) }
                    _events.send(DetailEvent.Changed)
                    _events.send(DetailEvent.Snackbar(savedMessage(inv.issues.size)))
                    if (andApprove) approve()
                }
                is Outcome.Err -> {
                    if (r.error.code == "invalid_state") {
                        _uiState.update { it.copy(edit = null) }
                        reloadAfterConflict(r.error)
                    } else {
                        _uiState.update { st -> st.copy(edit = st.edit?.copy(saving = false, saveError = r.error)) }
                    }
                }
            }
        }
    }

    // ---- approve ----

    /** Approve; with open issues the confirm dialog is shown first (human override). */
    fun approve() {
        val s = _uiState.value
        val inv = s.invoice ?: return
        if (s.approving || inv.status == InvoiceStatus.Approved) return
        if (inv.issues.isNotEmpty()) {
            _uiState.update { it.copy(approveConfirm = ApproveConfirm(inv.issues.size)) }
        } else {
            doApprove()
        }
    }

    fun confirmApprove() {
        _uiState.update { it.copy(approveConfirm = null) }
        doApprove()
    }

    fun dismissApprove() = _uiState.update { it.copy(approveConfirm = null) }

    private fun doApprove() {
        _uiState.update { it.copy(approving = true) }
        viewModelScope.launch {
            when (val r = repository.approve(id)) {
                is Outcome.Ok -> {
                    _uiState.update { it.copy(invoice = r.value, approving = false, edit = null) }
                    _events.send(DetailEvent.Changed)
                    _events.send(DetailEvent.Snackbar("Approved"))
                }
                is Outcome.Err -> {
                    _uiState.update { it.copy(approving = false) }
                    if (r.error.code == "invalid_state") reloadAfterConflict(r.error)
                    else _events.send(DetailEvent.Snackbar("Couldn't approve: ${r.error.title}"))
                }
            }
        }
    }

    /** 409: the invoice changed elsewhere (already approved). Refresh it and explain. */
    private suspend fun reloadAfterConflict(error: UiError) {
        (repository.get(id) as? Outcome.Ok<Invoice>)?.let { ok -> _uiState.update { it.copy(invoice = ok.value) } }
        _events.send(DetailEvent.Changed)
        _events.send(DetailEvent.Snackbar(listOf(error.title, error.message).filter { it.isNotBlank() }.joinToString(": ")))
    }
}
