package com.invoiceai.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.invoiceai.resources.Res
import com.invoiceai.resources.inter_regular
import com.invoiceai.resources.inter_semibold
import com.invoiceai.resources.jetbrains_mono_medium
import org.jetbrains.compose.resources.Font

/** Tabular figures for every style (numbers are the hero; money columns line up). */
internal const val TNUM = "tnum"

/**
 * Inter (SIL OFL 1.1, bundled; contains ₹ U+20B9 — required on web where the canvas has no system fallback).
 * Bundled weights: Regular 400 and SemiBold 600. Medium (500) resolves to Regular, Bold (700) to SemiBold.
 * All font loading lives here so a missing file only needs this function changed (→ FontFamily.Default).
 */
@Composable
fun interFamily(): FontFamily = FontFamily(
    Font(Res.font.inter_regular, FontWeight.Normal),
    Font(Res.font.inter_semibold, FontWeight.SemiBold),
)

/** JetBrains Mono Medium (OFL) for GSTIN, invoice numbers, ids, model ids. */
@Composable
fun monoFamily(): FontFamily = FontFamily(Font(Res.font.jetbrains_mono_medium, FontWeight.Medium))

/** M3 type scale (frontend-design 1.3). */
@Composable
fun appTypography(): Typography {
    val inter = interFamily()
    fun style(size: Int, lh: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
        fontFamily = inter,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = lh.sp,
        letterSpacing = tracking.sp,
        fontFeatureSettings = TNUM,
    )
    return Typography(
        displayLarge = style(57, 64, FontWeight.SemiBold, -0.5),
        displayMedium = style(45, 52, FontWeight.SemiBold, -0.5),
        displaySmall = style(34, 42, FontWeight.SemiBold, -0.5),
        headlineLarge = style(32, 40, FontWeight.SemiBold),
        headlineMedium = style(28, 36, FontWeight.SemiBold),
        headlineSmall = style(22, 30, FontWeight.SemiBold),
        titleLarge = style(20, 28, FontWeight.SemiBold),
        titleMedium = style(16, 24, FontWeight.SemiBold),
        titleSmall = style(14, 20, FontWeight.Medium),
        bodyLarge = style(16, 24, FontWeight.Normal),
        bodyMedium = style(14, 20, FontWeight.Normal),
        bodySmall = style(12, 16, FontWeight.Normal),
        labelLarge = style(14, 20, FontWeight.SemiBold),
        labelMedium = style(12, 16, FontWeight.Medium, 0.2),
        labelSmall = style(11, 16, FontWeight.SemiBold, 0.6), // UPPERCASE in UI (overlines, badges)
    )
}

