package com.invoiceai.domain.format

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val DATE_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})")
private val TS_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2})")

/** "2026-12-01" → "01 Dec 2026"; unparseable → raw string; null → "—". */
fun formatInvoiceDate(iso: String?): String {
    if (iso == null) return "—"
    val m = DATE_RE.find(iso.trim()) ?: return iso
    if (m.value.length != iso.trim().length) return iso
    val (y, mo, d) = m.destructured
    val month = mo.toInt()
    if (month !in 1..12) return iso
    return "$d ${MONTHS[month - 1]} $y"
}

/** "2026-12-22T09:41:03Z" → "22 Dec 2026, 09:41 UTC" (substring parse). Unparseable → raw. */
fun formatTimestamp(iso: String): String {
    val m = TS_RE.find(iso.trim()) ?: return iso
    val (y, mo, d, hh, mm) = m.destructured
    val month = mo.toInt()
    if (month !in 1..12) return iso
    return "$d ${MONTHS[month - 1]} $y, $hh:$mm UTC"
}

/** "2026-12-22T09:41:03Z" → "22 Dec" (list subtitles). Falls back to [formatInvoiceDate]. */
fun formatShortDate(iso: String?): String {
    if (iso == null) return "—"
    val m = DATE_RE.find(iso.trim()) ?: return iso
    val (_, mo, d) = m.destructured
    val month = mo.toInt()
    if (month !in 1..12) return iso
    return "$d ${MONTHS[month - 1]}"
}
