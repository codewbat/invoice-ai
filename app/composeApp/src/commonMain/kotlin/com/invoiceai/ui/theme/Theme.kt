package com.invoiceai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeMode { System, Light, Dark }

/** App theme: Ledger palette, Inter type scale, shapes, extended status colours. No dynamic colour. */
@Composable
fun InvoiceTheme(themeMode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    CompositionLocalProvider(LocalExtendedColors provides if (dark) DarkExtendedColors else LightExtendedColors) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = appTypography(),
            shapes = AppShapes,
            content = content,
        )
    }
}

object AppTheme {
    /** `AppTheme.extended.needsReview.fg` */
    val extended: ExtendedColors
        @Composable @ReadOnlyComposable get() = LocalExtendedColors.current
}

object AppTypeScale {
    /** JetBrains Mono Medium 13/18 for GSTIN, invoice no., ids, model ids. */
    val mono: TextStyle
        @Composable get() = TextStyle(
            fontFamily = monoFamily(),
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            lineHeight = 18.sp,
        )

    /** titleMedium + tabular figures: amounts in lists and tables. */
    val money: TextStyle
        @Composable get() = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TNUM)

    /** displaySmall + tnum: KPI hero total. */
    val moneyHero: TextStyle
        @Composable get() = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = TNUM)

    /** headlineMedium + tnum: invoice total on detail. */
    val moneyLarge: TextStyle
        @Composable get() = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = TNUM)

    /** labelSmall, for UPPERCASE overlines ("SUBTOTAL", "VENDOR"). Apply `.uppercase()` to the text. */
    val overline: TextStyle
        @Composable get() = MaterialTheme.typography.labelSmall
}
