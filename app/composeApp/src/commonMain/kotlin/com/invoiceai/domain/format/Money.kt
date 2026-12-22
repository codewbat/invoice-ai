package com.invoiceai.domain.format

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

// Pure common Kotlin (no String.format on wasm). frontend-design 6.6.

/** null → "—"; INR/null → "₹1,84,250.50"; USD "$1,200.00"; EUR "€"; GBP "£"; else "AED 1,200.00"; UNKNOWN → "1,200.00". */
fun formatMoney(value: Double?, currency: String?): String {
    if (value == null) return "—"
    val cur = currency?.trim()?.uppercase()
    val indian = cur == null || cur.isEmpty() || cur == "INR"
    val body = groupedAmount(abs(value), indian)
    val sign = if (isNegativeCents(value)) "-" else ""
    val prefix = when {
        indian -> "₹"
        cur == "USD" -> "$"
        cur == "EUR" -> "€"
        cur == "GBP" -> "£"
        cur == "UNKNOWN" -> ""
        else -> "$cur "
    }
    return sign + prefix + body
}

/** "1,200.00" — Indian grouping when [currency] is INR or null, Western otherwise. null → "—". */
fun formatAmountPlain(value: Double?, currency: String? = null): String {
    if (value == null) return "—"
    val cur = currency?.trim()?.uppercase()
    val indian = cur == null || cur.isEmpty() || cur == "INR"
    val sign = if (isNegativeCents(value)) "-" else ""
    return sign + groupedAmount(abs(value), indian)
}

/** Plain 2-dp number without grouping ("2360.00"); used in issue/hint messages like the backend's fmt2. */
fun formatDecimal2(value: Double): String {
    val paise = centsHalfUp(value)
    val sign = if (value < 0 && paise != 0L) "-" else ""
    return sign + (paise / 100).toString() + "." + (paise % 100).toString().padStart(2, '0')
}

/** 3 → "3", 2.5 → "2.5", up to 3 dp, trailing zeros trimmed. null → "—". */
fun formatQuantity(q: Double?): String {
    if (q == null) return "—"
    val milli = round(abs(q) * 1000).toLong()
    val sign = if (q < 0 && milli != 0L) "-" else ""
    val whole = milli / 1000
    val frac = (milli % 1000).toString().padStart(3, '0').trimEnd('0')
    return sign + whole.toString() + if (frac.isEmpty()) "" else ".$frac"
}

/** 0.934 → "93%". */
fun formatPercent(v: Double): String = "${round(v * 100).toLong()}%"

/** 57 → "57 ms", 2840.5 → "2.8 s", null → "—". */
fun formatLatency(ms: Double?): String {
    if (ms == null) return "—"
    if (ms < 1000) return "${round(ms).toLong()} ms"
    val tenths = round(ms / 100).toLong()
    return "${tenths / 10}.${tenths % 10} s"
}

private fun isNegativeCents(value: Double): Boolean = value < 0 && centsHalfUp(value) != 0L

private fun groupedAmount(absValue: Double, indian: Boolean): String {
    val paise = centsHalfUp(absValue)
    val units = paise / 100
    val cents = (paise % 100).toString().padStart(2, '0')
    return groupDigits(units.toString(), indian) + "." + cents
}

/** Indian: last 3 digits, then groups of 2 ("12345678" → "1,23,45,678"). Western: groups of 3. */
internal fun groupDigits(digits: String, indian: Boolean): String {
    if (digits.length <= 3) return digits
    val last3 = digits.takeLast(3)
    val rest = digits.dropLast(3)
    val size = if (indian) 2 else 3
    val groups = mutableListOf<String>()
    var end = rest.length
    while (end > 0) {
        val start = maxOf(0, end - size)
        groups.add(0, rest.substring(start, end))
        end = start
    }
    return groups.joinToString(",") + "," + last3
}

/** |value| in cents, rounded half-up like the backend (Decimal ROUND_HALF_UP); epsilon absorbs binary noise (1.005 → 1.01). */
internal fun centsHalfUp(value: Double): Long = floor(abs(value) * 100 + 0.5 + 1e-7).toLong()
