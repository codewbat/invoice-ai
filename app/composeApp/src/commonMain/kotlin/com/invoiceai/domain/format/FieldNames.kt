package com.invoiceai.domain.format

/** Contract InvoiceFields keys in display order. */
val FIELD_KEYS: List<String> = listOf(
    "vendor_name", "vendor_gstin", "invoice_number", "invoice_date", "currency",
    "line_items", "subtotal", "tax_total", "total",
)

/** Human labels for contract field keys. Unknown keys → the key itself. */
fun fieldLabel(key: String): String = when (key) {
    "vendor_name" -> "Vendor name"
    "vendor_gstin" -> "GSTIN"
    "invoice_number" -> "Invoice no."
    "invoice_date" -> "Invoice date"
    "currency" -> "Currency"
    "line_items" -> "Line items"
    "subtotal" -> "Subtotal"
    "tax_total" -> "Tax (GST)"
    "total" -> "Total"
    else -> key
}

/**
 * Tax row label by currency: "Tax (GST)" for INR or unknown currency (Indian invoices are the default),
 * "Tax (VAT)" for GBP / EUR and other VAT currencies, plain "Tax" otherwise (e.g. USD sales tax).
 */
fun taxLabel(currency: String?): String = when (currency?.trim()?.uppercase()?.ifEmpty { null }) {
    null, "INR" -> "Tax (GST)"
    "GBP", "EUR", "AED", "SAR", "CHF", "SEK", "NOK", "DKK", "PLN", "ZAR" -> "Tax (VAT)"
    "AUD", "NZD", "SGD", "CAD", "MYR" -> "Tax (GST)"
    else -> "Tax"
}

/** [fieldLabel] with the tax row labelled for [currency] (see [taxLabel]). */
fun fieldLabel(key: String, currency: String?): String = if (key == "tax_total") taxLabel(currency) else fieldLabel(key)

private val LINE_FIELD_RE = Regex("^line_items\\[(\\d+)]\\.(\\w+)$")

/** Parsed `line_items[i].key` issue path, or null for top-level / invoice-level fields. */
data class LineFieldRef(val index: Int, val key: String)

fun parseLineField(field: String?): LineFieldRef? =
    field?.let { LINE_FIELD_RE.matchEntire(it) }?.let { LineFieldRef(it.groupValues[1].toInt(), it.groupValues[2]) }

/** "line_items[1].amount" → "Line 2 · Amount"; top-level keys → [fieldLabel]. */
fun issueFieldLabel(field: String?): String {
    if (field == null) return "Invoice"
    val ref = parseLineField(field) ?: return fieldLabel(field)
    val k = when (ref.key) {
        "unit_price" -> "Rate"
        "quantity" -> "Qty"
        "amount" -> "Amount"
        "description" -> "Description"
        else -> ref.key
    }
    return "Line ${ref.index + 1} · $k"
}
