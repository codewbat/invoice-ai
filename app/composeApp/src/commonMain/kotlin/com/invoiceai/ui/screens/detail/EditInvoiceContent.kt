package com.invoiceai.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.Invoice
import com.invoiceai.domain.UiError
import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.domain.format.taxLabel
import com.invoiceai.ui.components.FieldHelper
import com.invoiceai.ui.components.FormTextField
import com.invoiceai.ui.components.MoneyField
import com.invoiceai.ui.components.Overline
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.Space

/** Currencies offered in the dropdown; free text is allowed too (3-letter ISO code). */
val CURRENCY_CHOICES = listOf("INR", "USD", "EUR", "GBP", "AED")

/**
 * Edit mode (frontend-design 3.5, mockup frame 4). Phone: close + "Edit BOS-0087" + tonal Save, the form,
 * then Save / Save & approve. Expanded: original on the left, form on the right, actions at the bottom.
 */
@Composable
internal fun EditInvoiceContent(
    invoice: Invoice,
    edit: EditState,
    fileUrl: String,
    expanded: Boolean,
    callbacks: DetailCallbacks,
) {
    val title = "Edit ${invoice.fields.invoiceNumber ?: "invoice"}"
    Column(Modifier.fillMaxSize()) {
        if (expanded) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .bottomBorder()
                    .padding(start = Space.md, end = 28.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = callbacks.onCloseEdit) {
                    Icon(AppIcons.Close, contentDescription = "Close editor", tint = MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.width(Space.xs))
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.3).sp))
                DetailStatusChip(invoice.status, large = true)
            }
            if (edit.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.weight(1f).fillMaxWidth()) {
                OriginalColumn(invoice, fileUrl, Modifier.weight(0.44f))
                Column(
                    Modifier
                        .weight(0.56f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 26.dp, vertical = 18.dp),
                ) {
                    EditForm(edit, callbacks, Modifier.widthIn(max = 640.dp))
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .topBorder()
                    .padding(horizontal = 28.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.TextButton(onClick = callbacks.onCloseEdit, enabled = !edit.saving) { Text("Cancel") }
                Spacer(Modifier.weight(1f))
                OutlinedActionButton("Save", null, callbacks.onSave, enabled = edit.canSave, horizontalPadding = 20.dp)
                FilledActionButton("Save & approve", AppIcons.CheckCircle, callbacks.onSaveAndApprove, enabled = edit.canSaveAndApprove, horizontalPadding = 20.dp)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(start = Space.sm, end = Space.lg, top = Space.sm, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = callbacks.onCloseEdit) {
                    Icon(AppIcons.Close, contentDescription = "Close editor", tint = MaterialTheme.colorScheme.onSurface)
                }
                Spacer(Modifier.width(Space.xxs))
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, letterSpacing = (-0.3).sp), maxLines = 1)
                FilledTonalButton(
                    onClick = callbacks.onSave,
                    enabled = edit.canSave,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(36.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) { Text("Save", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)) }
            }
            if (edit.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = Space.lg, end = Space.lg, bottom = Space.lg),
            ) {
                EditForm(edit, callbacks)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .topBorder()
                    .padding(start = Space.lg, end = Space.lg, top = Space.md, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedActionButton("Save", null, callbacks.onSave, enabled = edit.canSave, modifier = Modifier.weight(1f))
                FilledActionButton("Save & approve", AppIcons.CheckCircle, callbacks.onSaveAndApprove, enabled = edit.canSaveAndApprove, modifier = Modifier.weight(1.3f))
            }
        }
    }
}

@Composable
private fun EditForm(edit: EditState, cb: DetailCallbacks, modifier: Modifier = Modifier) {
    val d = edit.draft
    val h = edit.hints
    val cur = d.currency.trim().ifEmpty { null }
    Column(modifier.fillMaxWidth()) {
        edit.saveError?.let { SaveErrorBanner(it) }

        FormTextField(
            "Vendor name", d.vendorName, { v -> cb.onDraftChange { it.copy(vendorName = v) } },
            Modifier.fillMaxWidth().padding(top = 9.dp), error = h["vendor_name"]?.ok == false,
            capitalization = KeyboardCapitalization.Words,
        )
        Hint(h["vendor_name"])
        FormTextField(
            "GSTIN", d.vendorGstin, { v -> cb.onDraftChange { it.copy(vendorGstin = v.uppercase()) } },
            Modifier.fillMaxWidth().padding(top = 9.dp), error = h["vendor_gstin"]?.ok == false, mono = true,
            capitalization = KeyboardCapitalization.Characters,
        )
        Hint(h["vendor_gstin"])
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            FormTextField(
                "Invoice no.", d.invoiceNumber, { v -> cb.onDraftChange { it.copy(invoiceNumber = v) } },
                Modifier.weight(1f).padding(top = 9.dp), error = h["invoice_number"]?.ok == false, mono = true,
            )
            FormTextField(
                "Date", d.invoiceDate, { v -> cb.onDraftChange { it.copy(invoiceDate = v) } },
                Modifier.weight(1f).padding(top = 9.dp), error = h["invoice_date"]?.ok == false, numeric = false,
                placeholder = "e.g. 2026-11-30",
            )
        }
        Hint(h["invoice_number"], prefix = "Invoice no.")
        Hint(h["invoice_date"], prefix = "Date")
        CurrencyField(d.currency, h["currency"]?.ok == false) { v -> cb.onDraftChange { it.copy(currency = v) } }
        Hint(h["currency"])

        Column(Modifier.fillMaxWidth().padding(top = Space.md)) {
            Overline("Line items", Modifier.padding(bottom = 6.dp))
            Hint(h["line_items"])
            d.lines.forEachIndexed { i, line -> LineCard(i, line, edit, cb, cur) }
            Row(
                Modifier
                    .padding(horizontal = Space.xs, vertical = 10.dp)
                    .clickable(role = Role.Button, enabled = !edit.saving, onClick = cb.onAddLine)
                    .padding(vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Add line item",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            MoneyField(
                "Subtotal", d.subtotal, { v -> cb.onDraftChange { it.copy(subtotal = v) } },
                error = h["subtotal"]?.takeIf { !it.ok }?.text, suggestion = null, onUseSuggestion = {},
                modifier = Modifier.weight(1f).padding(top = 9.dp), showHelper = false,
            )
            MoneyField(
                taxLabel(cur), d.taxTotal, { v -> cb.onDraftChange { it.copy(taxTotal = v) } },
                error = h["tax_total"]?.takeIf { !it.ok }?.text, suggestion = null, onUseSuggestion = {},
                modifier = Modifier.weight(1f).padding(top = 9.dp), showHelper = false,
            )
        }
        Hint(h["subtotal"], currency = cur) { v -> cb.onDraftChange { it.copy(subtotal = formatAmountPlain(v, cur)) } }
        Hint(h["tax_total"], prefix = "Tax")
        val totalHint = h["total"]
        MoneyField(
            "Total", d.total, { v -> cb.onDraftChange { it.copy(total = v) } },
            error = totalHint?.takeIf { !it.ok }?.text,
            suggestion = totalHint?.suggestion,
            onUseSuggestion = { totalHint?.suggestion?.let { v -> cb.onDraftChange { it.copy(total = formatAmountPlain(v, cur)) } } },
            modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
            currency = cur,
            okText = totalHint?.takeIf { it.ok }?.text,
        )
    }
}

/** Helper line for [hint]; a suggestion adds the "Use X" chip that calls [onUse]. */
@Composable
private fun Hint(hint: FieldHint?, prefix: String? = null, currency: String? = null, onUse: ((Double) -> Unit)? = null) {
    if (hint == null) return
    val text = if (prefix != null && !hint.ok) "$prefix: ${hint.text}" else hint.text
    FieldHelper(
        text = text,
        ok = hint.ok,
        suggestionLabel = if (onUse != null) hint.suggestion?.let { "Use ${formatAmountPlain(it, currency)}" } else null,
        onUseSuggestion = if (onUse != null && hint.suggestion != null) ({ onUse(hint.suggestion) }) else null,
    )
}

/** One line item card (mockup `.licard`): description + delete, then Qty / Rate / Amount. */
@Composable
private fun LineCard(index: Int, line: DraftLine, edit: EditState, cb: DetailCallbacks, cur: String?) {
    val h = edit.hints
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.sm)
            .background(MaterialTheme.colorScheme.surfaceContainerLow, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(start = 10.dp, end = 10.dp, top = Space.xs, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BorderlessField("Description", line.description, Modifier.weight(1f)) { v ->
                cb.onLineChange(line.key) { it.copy(description = v) }
            }
            IconButton(onClick = { cb.onRemoveLine(line.key) }, enabled = !edit.saving) {
                Icon(AppIcons.Delete, contentDescription = "Delete line ${index + 1}", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FormTextField(
                "Qty", line.quantity, { v -> cb.onLineChange(line.key) { it.copy(quantity = v) } },
                Modifier.weight(0.7f), error = h["line_items[$index].quantity"]?.ok == false, numeric = true,
            )
            FormTextField(
                "Rate", line.unitPrice, { v -> cb.onLineChange(line.key) { it.copy(unitPrice = v) } },
                Modifier.weight(1f), error = h["line_items[$index].unit_price"]?.ok == false, numeric = true,
            )
            FormTextField(
                "Amount", line.amount, { v -> cb.onLineChange(line.key) { it.copy(amount = v) } },
                Modifier.weight(1.1f), error = h["line_items[$index].amount"]?.ok == false, numeric = true,
            )
        }
        Hint(h["line_items[$index].quantity"], prefix = "Qty")
        Hint(h["line_items[$index].unit_price"], prefix = "Rate")
        Hint(h["line_items[$index].amount"], currency = cur) { v ->
            cb.onLineChange(line.key) { it.copy(amount = formatAmountPlain(v, cur)) }
        }
    }
}

/** Description input inside a line card: label + value, no box (mockup: transparent `.tf`). */
@Composable
private fun BorderlessField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    Column(modifier.padding(start = 2.dp, top = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Currency: free text (uppercased) + dropdown of common codes. */
@Composable
private fun CurrencyField(value: String, error: Boolean, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(top = 9.dp)) {
        FormTextField(
            "Currency", value, { onChange(it.uppercase().take(3)) }, Modifier.fillMaxWidth(),
            error = error, capitalization = KeyboardCapitalization.Characters,
            trailing = {
                IconButton(onClick = { open = true }, modifier = Modifier.size(36.dp)) {
                    Icon(AppIcons.ArrowDropDown, contentDescription = "Choose currency", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CURRENCY_CHOICES.forEach { code ->
                DropdownMenuItem(
                    text = { Text(code, fontWeight = if (code == value) FontWeight.SemiBold else FontWeight.Normal) },
                    onClick = { onChange(code); open = false },
                )
            }
        }
    }
}

/** Inline banner for a failed save (SaveFailed): the draft is kept. */
@Composable
private fun SaveErrorBanner(error: UiError) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.sm)
            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(AppIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(Space.sm))
        Column {
            Text("Couldn't save · ${error.title}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.error)
            if (error.message.isNotBlank()) {
                Text(error.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}
