package com.invoiceai.ui.screens.detail

import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.LineItem
import com.invoiceai.domain.ClientChecks
import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.domain.format.formatQuantity
import kotlin.math.abs
import kotlin.math.round

/** One editable line item. [key] is a stable id for list keys (not sent to the server). */
data class DraftLine(
    val key: Long,
    val description: String = "",
    val quantity: String = "",
    val unitPrice: String = "",
    val amount: String = "",
)

/**
 * Text state of the edit form (frontend-design 3.5). Numbers stay text while typing; [toFields] parses
 * them (`,` removed, empty → null). Initial texts are formatted losslessly, so an untouched form
 * produces exactly the original fields and [com.invoiceai.domain.PatchBuilder] sees no change.
 */
data class InvoiceDraft(
    val vendorName: String = "",
    val vendorGstin: String = "",
    val invoiceNumber: String = "",
    val invoiceDate: String = "",
    val currency: String = "",
    val lines: List<DraftLine> = emptyList(),
    val subtotal: String = "",
    val taxTotal: String = "",
    val total: String = "",
) {
    /** Field keys (contract paths) whose text is not a number, e.g. "subtotal", "line_items[0].quantity". */
    val invalidNumberKeys: Set<String>
        get() = buildSet {
            if (parseNumber(subtotal) is ParsedNumber.Invalid) add("subtotal")
            if (parseNumber(taxTotal) is ParsedNumber.Invalid) add("tax_total")
            if (parseNumber(total) is ParsedNumber.Invalid) add("total")
            lines.forEachIndexed { i, l ->
                if (parseNumber(l.quantity) is ParsedNumber.Invalid) add("line_items[$i].quantity")
                if (parseNumber(l.unitPrice) is ParsedNumber.Invalid) add("line_items[$i].unit_price")
                if (parseNumber(l.amount) is ParsedNumber.Invalid) add("line_items[$i].amount")
            }
        }

    /** Parsed fields, or null while any number is invalid. Strings are trimmed, empty → null. */
    fun toFields(): InvoiceFields? {
        if (invalidNumberKeys.isNotEmpty()) return null
        return InvoiceFields(
            vendorName = vendorName.cleanText(),
            vendorGstin = vendorGstin.cleanText(),
            invoiceNumber = invoiceNumber.cleanText(),
            invoiceDate = invoiceDate.cleanText(),
            currency = currency.cleanText(),
            lineItems = lines.map {
                LineItem(
                    description = it.description.cleanText(),
                    quantity = parseNumber(it.quantity).valueOrNull(),
                    unitPrice = parseNumber(it.unitPrice).valueOrNull(),
                    amount = parseNumber(it.amount).valueOrNull(),
                )
            },
            subtotal = parseNumber(subtotal).valueOrNull(),
            taxTotal = parseNumber(taxTotal).valueOrNull(),
            total = parseNumber(total).valueOrNull(),
        )
    }

    companion object {
        fun from(fields: InvoiceFields, firstKey: Long = 0): InvoiceDraft = InvoiceDraft(
            vendorName = fields.vendorName.orEmpty(),
            vendorGstin = fields.vendorGstin.orEmpty(),
            invoiceNumber = fields.invoiceNumber.orEmpty(),
            invoiceDate = fields.invoiceDate.orEmpty(),
            currency = fields.currency.orEmpty(),
            lines = fields.lineItems.mapIndexed { i, li ->
                DraftLine(
                    key = firstKey + i,
                    description = li.description.orEmpty(),
                    quantity = quantityText(li.quantity),
                    unitPrice = moneyText(li.unitPrice, fields.currency),
                    amount = moneyText(li.amount, fields.currency),
                )
            },
            subtotal = moneyText(fields.subtotal, fields.currency),
            taxTotal = moneyText(fields.taxTotal, fields.currency),
            total = moneyText(fields.total, fields.currency),
        )
    }
}

sealed interface ParsedNumber {
    data object Empty : ParsedNumber
    data class Value(val value: Double) : ParsedNumber
    data object Invalid : ParsedNumber
}

fun ParsedNumber.valueOrNull(): Double? = (this as? ParsedNumber.Value)?.value

/** "1,200.50" → 1200.5; "" → Empty; "12a" → Invalid. Grouping commas and spaces are ignored. */
fun parseNumber(text: String): ParsedNumber {
    val t = text.replace(",", "").replace(" ", "").trim()
    if (t.isEmpty()) return ParsedNumber.Empty
    val d = t.toDoubleOrNull() ?: return ParsedNumber.Invalid
    if (d.isNaN() || d.isInfinite()) return ParsedNumber.Invalid
    return ParsedNumber.Value(d)
}

/** "2,000.00" (grouping like the detail screen) when that round-trips exactly; otherwise the raw number. */
fun moneyText(v: Double?, currency: String?): String {
    if (v == null) return ""
    val s = formatAmountPlain(v, currency)
    return if (parseNumber(s).valueOrNull() == v) s else v.toString()
}

fun quantityText(v: Double?): String {
    if (v == null) return ""
    val s = formatQuantity(v)
    return if (parseNumber(s).valueOrNull() == v) s else v.toString()
}

private fun String.cleanText(): String? = trim().ifEmpty { null }

/** A live hint under an edit field (frontend-design 3.5). Hints only: the server's issues are the truth. */
data class FieldHint(val ok: Boolean, val text: String, val suggestion: Double? = null)

/** Backend tolerance: a difference counts only when it is > 1.00 (compared in cents, like ClientChecks). */
internal fun mismatch(expected: Double, actual: Double): Boolean =
    abs(round((expected - actual) * 100)) > ClientChecks.TOLERANCE * 100

/**
 * Live hints for the edit form, keyed by contract field path ("vendor_gstin", "total",
 * "line_items[1].amount", "line_items"). Mirrors backend rules 2–8 (same regex, ±1.00 tolerance).
 */
fun computeEditHints(draft: InvoiceDraft, todayIso: String): Map<String, FieldHint> {
    val out = LinkedHashMap<String, FieldHint>()
    val cur = draft.currency.trim().ifEmpty { null }
    fun amt(v: Double) = formatAmountPlain(v, cur)

    if (draft.vendorName.isBlank()) out["vendor_name"] = FieldHint(false, "Required")
    if (draft.invoiceNumber.isBlank()) out["invoice_number"] = FieldHint(false, "Required")

    val g = draft.vendorGstin.trim()
    if (g.isNotEmpty()) {
        out["vendor_gstin"] = if (ClientChecks.isValidGstin(g)) FieldHint(true, "Valid GSTIN format")
        else FieldHint(false, "Doesn't match the 15-character GSTIN format")
    }

    val d = draft.invoiceDate.trim()
    when {
        d.isEmpty() -> out["invoice_date"] = FieldHint(false, "Required · yyyy-mm-dd, e.g. 2026-11-30")
        !ClientChecks.isValidIsoDate(d) -> out["invoice_date"] = FieldHint(false, "Use yyyy-mm-dd, e.g. 2026-11-30")
        d > todayIso -> out["invoice_date"] = FieldHint(false, "Date is after today ($todayIso)")
    }

    val c = draft.currency.trim()
    when {
        c.isEmpty() -> out["currency"] = FieldHint(false, "Required")
        !Regex("^[A-Z]{3}$").matches(c) -> out["currency"] = FieldHint(false, "Use a 3-letter code like INR")
    }

    if (draft.lines.isEmpty()) out["line_items"] = FieldHint(false, "At least one line item is required")

    val amounts = mutableListOf<Double?>()
    draft.lines.forEachIndexed { i, l ->
        val q = parseNumber(l.quantity)
        val p = parseNumber(l.unitPrice)
        val a = parseNumber(l.amount)
        val key = "line_items[$i].amount"
        if (q is ParsedNumber.Invalid) out["line_items[$i].quantity"] = FieldHint(false, "Not a number")
        if (p is ParsedNumber.Invalid) out["line_items[$i].unit_price"] = FieldHint(false, "Not a number")
        val qv = q.valueOrNull()
        val pv = p.valueOrNull()
        val product = if (qv != null && pv != null) qv * pv else null
        when (a) {
            ParsedNumber.Invalid -> out[key] = FieldHint(false, "Not a number")
            ParsedNumber.Empty -> out[key] = FieldHint(false, "Required", product)
            is ParsedNumber.Value -> if (product != null && mismatch(product, a.value)) {
                out[key] = FieldHint(false, "qty × rate = ${amt(product)}", product)
            }
        }
        amounts += a.valueOrNull()
    }
    val sum = if (amounts.isNotEmpty() && amounts.all { it != null }) amounts.sumOf { it!! } else null

    val sub = parseNumber(draft.subtotal)
    when (sub) {
        ParsedNumber.Invalid -> out["subtotal"] = FieldHint(false, "Not a number")
        is ParsedNumber.Value -> if (sum != null) {
            out["subtotal"] = if (mismatch(sum, sub.value)) FieldHint(false, "Σ line items = ${amt(sum)}", sum)
            else FieldHint(true, "Σ line items = ${amt(sum)}")
        }
        ParsedNumber.Empty -> Unit // optional
    }

    val tax = parseNumber(draft.taxTotal)
    if (tax is ParsedNumber.Invalid) out["tax_total"] = FieldHint(false, "Not a number")

    val taxV = tax.valueOrNull() ?: 0.0
    val base = sub.valueOrNull()
    val expected = when {
        base != null -> base + taxV
        sub is ParsedNumber.Empty && sum != null -> sum + taxV
        else -> null
    }
    val label = if (base != null) "subtotal + tax" else "Σ line items + tax"
    when (val t = parseNumber(draft.total)) {
        ParsedNumber.Invalid -> out["total"] = FieldHint(false, "Not a number")
        ParsedNumber.Empty -> out["total"] = FieldHint(false, "Required", expected)
        is ParsedNumber.Value -> if (expected != null && tax !is ParsedNumber.Invalid) {
            out["total"] = if (mismatch(expected, t.value)) FieldHint(false, "$label = ${amt(expected)}", expected)
            else FieldHint(true, "$label = ${amt(expected)}")
        }
    }
    return out
}
