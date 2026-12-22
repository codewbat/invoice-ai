package com.invoiceai.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class StatusColors(val fg: Color, val bg: Color)

/** Status + semantic colours (frontend-design 1.2). Read via `AppTheme.extended`. */
@Immutable
data class ExtendedColors(
    val autoApproved: StatusColors,
    val needsReview: StatusColors,
    val approved: StatusColors,
    val demo: StatusColors,
    val issueBorder: Color,
    val issueFill: Color,
    val confHigh: Color,
    val confMid: Color,
    val confLow: Color,
    val track: Color,
    /** Neutral chip colours for InvoiceStatus.Unknown (surfaceVariant / onSurfaceVariant). */
    val neutral: StatusColors,
)

val LightExtendedColors = ExtendedColors(
    autoApproved = StatusColors(fg = Color(0xFF047857), bg = Color(0xFFD1FAE5)),
    needsReview = StatusColors(fg = Color(0xFFB45309), bg = Color(0xFFFEF3C7)),
    approved = StatusColors(fg = Color(0xFF1D4ED8), bg = Color(0xFFDBEAFE)),
    demo = StatusColors(fg = Color(0xFF7C3AED), bg = Color(0xFFEDE9FE)),
    issueBorder = Color(0xFFDC2626),
    issueFill = Color(0xFFFEF2F2),
    confHigh = Color(0xFF10B981),
    confMid = Color(0xFFF59E0B),
    confLow = Color(0xFFEF4444),
    track = Color(0xFFE2E8F0),
    neutral = StatusColors(fg = Color(0xFF475569), bg = Color(0xFFEEF0F4)),
)

val DarkExtendedColors = ExtendedColors(
    autoApproved = StatusColors(fg = Color(0xFF6EE7B7), bg = Color(0xFF064E3B)),
    needsReview = StatusColors(fg = Color(0xFFFCD34D), bg = Color(0xFF78350F)),
    approved = StatusColors(fg = Color(0xFF93C5FD), bg = Color(0xFF1E3A8A)),
    demo = StatusColors(fg = Color(0xFFC4B5FD), bg = Color(0xFF3B0764)),
    issueBorder = Color(0xFFF87171),
    issueFill = Color(0xFF2A1215),
    confHigh = Color(0xFF34D399),
    confMid = Color(0xFFFBBF24),
    confLow = Color(0xFFF87171),
    track = Color(0xFF273043),
    neutral = StatusColors(fg = Color(0xFF94A3B8), bg = Color(0xFF1F2937)),
)

val LocalExtendedColors: ProvidableCompositionLocal<ExtendedColors> = staticCompositionLocalOf { LightExtendedColors }

/** Confidence thresholds (1.2): ≥ 0.85 high, ≥ 0.70 mid, else low (backend threshold 0.70). */
fun ExtendedColors.confidenceColor(value: Double): Color = when {
    value >= 0.85 -> confHigh
    value >= 0.70 -> confMid
    else -> confLow
}
