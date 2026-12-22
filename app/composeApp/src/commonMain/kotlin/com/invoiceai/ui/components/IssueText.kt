package com.invoiceai.ui.components

import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.Issue
import com.invoiceai.domain.format.fieldLabel
import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.domain.format.formatMoney
import com.invoiceai.domain.format.formatQuantity
import com.invoiceai.domain.format.issueFieldLabel
import com.invoiceai.domain.format.parseLineField

/*
 * Display wording for validation issues (mockup wording, frontend owns it).
 *
 * The contract's `Issue.message` is a stable, technical string written by the backend (it uses contract keys such as
 * `tax_total` and plain 2-dp numbers, e.g. "subtotal (2981.64) + tax_total (149.08) = 3130.72, but total is 3630.72").
 * The UI builds its own text from `Issue.code` and the invoice's current fields instead ("Total: 2,981.64 + 149.08 =
 * 3,130.72 ≠ 3,630.72"). When the fields cannot rebuild the text (unknown code, missing values) the server message is
 * shown with field keys replaced by labels and numbers grouped, see [cleanIssueMessage].
 */

/** Text shown next to the field the issue is on (no field-name prefix; the field row already names it). */
fun issueInlineText(issue: Issue, fields: InvoiceFields?): String {
    val cur = fields?.currency
    val line = parseLineField(issue.field)
    return when (issue.code) {
        "total_mismatch" -> fields?.let { totalArithmetic(it) } ?: cleanIssueMessage(issue.message, cur)
        "subtotal_mismatch" -> fields?.let { lineSum(it) }?.let { "Σ line items = ${formatMoney(it, cur)}" }
            ?: cleanIssueMessage(issue.message, cur)
        "line_amount_mismatch" -> line?.let { lineArithmetic(it.index, fields) }?.let { "Line ${line.index + 1}: $it" }
            ?: cleanIssueMessage(issue.message, cur)
        "low_confidence" -> confidenceText(issue.message)?.let { "Low confidence $it" } ?: cleanIssueMessage(issue.message, cur)
        "missing_field" -> if (line != null || issue.field == "line_items") cleanIssueMessage(issue.message, cur) else "Required but missing"
        "extraction_failed" -> if (line != null) "Line ${line.index + 1}: unreadable value" else "Model returned an unreadable value"
        else -> cleanIssueMessage(issue.message, cur)
    }
}

/** Text for the issue summary card and review cards: "Total: 2,000.00 + 360.00 = 2,360.00 ≠ 2,630.00". */
fun issueSummaryText(issue: Issue, fields: InvoiceFields? = null): String {
    val cur = fields?.currency
    val field = issue.field
    val line = parseLineField(field)
    val label = if (field == null) null else displayLabel(field, cur)
    return when (issue.code) {
        "total_mismatch" -> fields?.let { totalArithmetic(it) }?.let { "Total: $it" }
        "subtotal_mismatch" -> fields?.let { f ->
            val sum = lineSum(f) ?: return@let null
            val sub = f.subtotal ?: return@let null
            "Subtotal: sum of line items (${formatAmountPlain(sum, cur)}) ≠ subtotal (${formatAmountPlain(sub, cur)})"
        }
        "line_amount_mismatch" -> line?.let { lineArithmetic(it.index, fields) }?.let { "Line ${line.index + 1} amount: $it" }
        "low_confidence" -> if (label != null) confidenceText(issue.message)?.let { "$label confidence $it" } else null
        "missing_field" -> if (label != null && line == null && field != "line_items") "$label is required but missing" else null
        "extraction_failed" -> if (label != null) "$label: model returned an unreadable value" else null
        else -> null
    } ?: prefixed(label, cleanIssueMessage(issue.message, cur), line != null || field == "line_items")
}

/**
 * Server message made readable: contract keys → labels ("tax_total" → "tax", "unit_price" → "rate") and 2-dp numbers
 * grouped for [currency] ("2981.64" → "2,981.64").
 */
fun cleanIssueMessage(message: String, currency: String? = null): String {
    var s = message
    KEY_WORDS.forEach { (key, word) -> s = s.replace(Regex("\\b$key\\b"), word) }
    s = s.replace(" x ", " × ")
    s = NUMBER_RE.replace(s) { m -> m.value.toDoubleOrNull()?.let { formatAmountPlain(it, currency) } ?: m.value }
    return s.replaceFirstChar { it.uppercaseChar() }
}

private val NUMBER_RE = Regex("(?<![\\w.-])\\d+\\.\\d{2}(?![\\d])")

private val KEY_WORDS = listOf(
    "vendor_gstin" to "GSTIN",
    "vendor_name" to "vendor name",
    "invoice_number" to "invoice no.",
    "invoice_date" to "invoice date",
    "line_items" to "line items",
    "tax_total" to "tax",
    "unit_price" to "rate",
    "quantity" to "qty",
)

private fun displayLabel(field: String, currency: String?): String =
    if (parseLineField(field) != null) issueFieldLabel(field) else fieldLabel(field, currency)

private fun prefixed(label: String?, text: String, lineLevel: Boolean): String = when {
    label == null || lineLevel -> text
    text.startsWith(label, ignoreCase = true) -> text
    else -> "$label: $text"
}

/** "is 0.55 (threshold 0.70)" in the server message → "0.55 (threshold 0.70)". */
private fun confidenceText(message: String): String? =
    Regex("is (\\d+(?:\\.\\d+)?) \\(threshold (\\d+(?:\\.\\d+)?)\\)").find(message)
        ?.let { "${it.groupValues[1]} (threshold ${it.groupValues[2]})" }

private fun lineSum(f: InvoiceFields): Double? {
    val amounts = f.lineItems.map { it.amount }
    return if (amounts.isNotEmpty() && amounts.all { it != null }) amounts.sumOf { it!! } else null
}

/** "2,000.00 + 360.00 = 2,360.00 ≠ 2,630.00" (base = subtotal, else Σ line items, like the backend rule). */
private fun totalArithmetic(f: InvoiceFields): String? {
    val cur = f.currency
    val total = f.total ?: return null
    val tax = f.taxTotal ?: 0.0
    val base = f.subtotal ?: lineSum(f) ?: return null
    return "${formatAmountPlain(base, cur)} + ${formatAmountPlain(tax, cur)} = ${formatAmountPlain(base + tax, cur)} ≠ ${formatAmountPlain(total, cur)}"
}

/** "120 × 95.00 = 11,400.00, but amount is 1,140.00". */
private fun lineArithmetic(index: Int, f: InvoiceFields?): String? {
    val item = f?.lineItems?.getOrNull(index) ?: return null
    val q = item.quantity ?: return null
    val p = item.unitPrice ?: return null
    val a = item.amount ?: return null
    val cur = f.currency
    return "${formatQuantity(q)} × ${formatAmountPlain(p, cur)} = ${formatAmountPlain(q * p, cur)}, but amount is ${formatAmountPlain(a, cur)}"
}
