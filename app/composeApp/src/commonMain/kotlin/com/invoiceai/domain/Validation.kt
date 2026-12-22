package com.invoiceai.domain

import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.Issue
import com.invoiceai.domain.format.formatDecimal2
import com.invoiceai.domain.format.formatQuantity
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Client-side hints that mirror the backend rules (backend-design §6): same codes, same field keys,
 * same message templates, tolerance 1.00. Hints only; the server's `issues` after PATCH are the truth.
 * low_confidence / extraction_failed are server-only (they need model output).
 */
object ClientChecks {
    const val TOLERANCE = 1.00
    val GSTIN_REGEX = Regex("^\\d{2}[A-Z]{5}\\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]$")
    private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val CURRENCY_REGEX = Regex("^[A-Z]{3}$")

    /** [todayIso] = server-style UTC date "yyyy-mm-dd" (injectable for tests). */
    fun hints(fields: InvoiceFields, todayIso: String = todayUtcIso()): List<Issue> {
        val out = mutableListOf<Issue>()
        val f = fields
        // 2. required
        listOf(
            "vendor_name" to f.vendorName, "invoice_number" to f.invoiceNumber,
            "invoice_date" to f.invoiceDate, "currency" to f.currency,
        ).forEach { (k, v) -> if (v.isNullOrBlank()) out += Issue(k, "missing_field", "$k is required but missing") }
        if (f.total == null) out += Issue("total", "missing_field", "total is required but missing")
        if (f.lineItems.isEmpty()) out += Issue("line_items", "missing_field", "At least one line item is required")
        f.lineItems.forEachIndexed { i, li ->
            if (li.amount == null) out += Issue("line_items[$i].amount", "missing_field", "Line ${i + 1}: amount is required but missing")
        }
        // 3. line amounts
        f.lineItems.forEachIndexed { i, li ->
            val q = li.quantity; val p = li.unitPrice; val a = li.amount
            if (q != null && p != null && a != null && exceeds(q * p, a)) {
                out += Issue(
                    "line_items[$i].amount", "line_amount_mismatch",
                    "Line ${i + 1}: quantity (${formatQuantity(q)}) x unit_price (${formatDecimal2(p)}) = ${formatDecimal2(q * p)}, but amount is ${formatDecimal2(a)}",
                )
            }
        }
        val amounts = f.lineItems.map { it.amount }
        val allAmounts = amounts.isNotEmpty() && amounts.all { it != null }
        val sum = if (allAmounts) amounts.sumOf { it!! } else null
        // 4. subtotal
        if (f.subtotal != null && sum != null && exceeds(sum, f.subtotal)) {
            out += Issue("subtotal", "subtotal_mismatch", "Sum of line amounts is ${formatDecimal2(sum)}, but subtotal is ${formatDecimal2(f.subtotal)}")
        }
        // 5. total
        if (f.total != null) {
            val tax = f.taxTotal ?: 0.0
            if (f.subtotal != null) {
                val exp = f.subtotal + tax
                if (exceeds(exp, f.total)) out += Issue(
                    "total", "total_mismatch",
                    "subtotal (${formatDecimal2(f.subtotal)}) + tax_total (${formatDecimal2(tax)}) = ${formatDecimal2(exp)}, but total is ${formatDecimal2(f.total)}",
                )
            } else if (sum != null) {
                val exp = sum + tax
                if (exceeds(exp, f.total)) out += Issue(
                    "total", "total_mismatch",
                    "sum of line amounts (${formatDecimal2(sum)}) + tax_total (${formatDecimal2(tax)}) = ${formatDecimal2(exp)}, but total is ${formatDecimal2(f.total)}",
                )
            }
        }
        // 6. gstin
        val g = f.vendorGstin
        if (!g.isNullOrBlank() && !GSTIN_REGEX.matches(g)) {
            out += Issue("vendor_gstin", "invalid_gstin", "GSTIN '$g' does not match the 15-character GSTIN format")
        }
        // 7. date
        val d = f.invoiceDate
        if (d != null && d.isNotBlank()) {
            if (!isValidIsoDate(d)) {
                out += Issue("invoice_date", "invalid_date", "invoice_date '$d' is not a valid yyyy-mm-dd date")
            } else if (d > todayIso) {
                out += Issue("invoice_date", "future_date", "invoice_date $d is after today ($todayIso)")
            }
        }
        // 8. currency
        val c = f.currency
        if (c != null && c.isNotBlank() && !CURRENCY_REGEX.matches(c)) {
            out += Issue("currency", "invalid_currency", "currency '$c' is not a 3-letter ISO 4217 code")
        }
        return out
    }

    /** Size only (≤ 10 MB); the type is checked by the server (415). */
    fun checkUpload(size: Long): UiError? = if (size > UiError.MAX_UPLOAD_BYTES) UiError.fileTooLarge else null

    fun isValidGstin(value: String): Boolean = GSTIN_REGEX.matches(value)

    /** "yyyy-mm-dd" with a real calendar date (leap years included). */
    fun isValidIsoDate(value: String): Boolean {
        if (!DATE_REGEX.matches(value)) return false
        val y = value.substring(0, 4).toInt()
        val m = value.substring(5, 7).toInt()
        val day = value.substring(8, 10).toInt()
        if (y < 1 || m !in 1..12 || day < 1) return false
        return day <= daysInMonth(y, m)
    }

    // Rounds to cents first so float noise never flips the strict "> 1.00" boundary.
    private fun exceeds(a: Double, b: Double): Boolean = abs(kotlin.math.round((a - b) * 100)) > TOLERANCE * 100
}

internal fun daysInMonth(y: Int, m: Int): Int = when (m) {
    2 -> if ((y % 4 == 0 && y % 100 != 0) || y % 400 == 0) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}

/** Today's UTC date as "yyyy-mm-dd" (no kotlinx-datetime: civil-from-days algorithm). */
@OptIn(ExperimentalTime::class)
fun todayUtcIso(nowEpochMillis: Long = Clock.System.now().toEpochMilliseconds()): String {
    val days = nowEpochMillis.floorDiv(86_400_000L)
    return civilFromDays(days)
}

internal fun civilFromDays(daysSinceEpoch: Long): String {
    val z = daysSinceEpoch + 719_468
    val era = (if (z >= 0) z else z - 146_096) / 146_097
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
    val y = yoe + era * 400
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val year = if (m <= 2) y + 1 else y
    return "${year.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}
