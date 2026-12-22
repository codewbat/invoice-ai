package com.invoiceai.ui.screens.detail

import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.domain.PatchBuilder
import com.invoiceai.domain.UiError
import kotlinx.serialization.json.JsonObject

enum class DetailMode { View, Edit }

/**
 * Detail / Edit screen state (frontend-design 3.4, 3.5). Edit is a mode of this screen: [edit] != null.
 */
data class InvoiceDetailUiState(
    val loading: Boolean = true,
    val invoice: Invoice? = null,
    /** Load failed (404 → "Invoice not found"). */
    val loadError: UiError? = null,
    val edit: EditState? = null,
    val approving: Boolean = false,
    /** Non-null → show "Approve with N open issues? You are overriding the checks." */
    val approveConfirm: ApproveConfirm? = null,
) {
    val mode: DetailMode get() = if (edit != null) DetailMode.Edit else DetailMode.View
}

data class ApproveConfirm(val issueCount: Int)

/**
 * Edit mode. [original] = the fields the draft started from (PATCH is computed against it).
 * Save is enabled when the draft differs ([patch] != null) and every number parses.
 */
data class EditState(
    val original: InvoiceFields,
    val draft: InvoiceDraft,
    val hints: Map<String, FieldHint> = emptyMap(),
    val saving: Boolean = false,
    /** Inline banner after a failed PATCH; the draft is kept. */
    val saveError: UiError? = null,
    val confirmDiscard: Boolean = false,
) {
    val fields: InvoiceFields? = draft.toFields()

    /** `{"fields":{...}}` with only the changed keys, or null when nothing changed / a number is invalid. */
    val patch: JsonObject? = fields?.let { PatchBuilder.build(original, it) }

    val valid: Boolean get() = fields != null
    val dirty: Boolean get() = fields == null || patch != null
    val canSave: Boolean get() = !saving && patch != null
    val canSaveAndApprove: Boolean get() = !saving && valid
}

sealed interface DetailEvent {
    data class Snackbar(val message: String) : DetailEvent

    /** Invoice changed on the server (patch / approve): refresh app status and lists. */
    data object Changed : DetailEvent
}

/** "Saved · 0 issues" / "Saved · 1 issue left" / "Saved · 3 issues left". */
fun savedMessage(issueCount: Int): String = when (issueCount) {
    0 -> "Saved · 0 issues"
    1 -> "Saved · 1 issue left"
    else -> "Saved · $issueCount issues left"
}
