package com.invoiceai

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.ComposeViewport
import com.invoiceai.data.settings.SettingsStore
import com.invoiceai.di.AppContainer
import com.invoiceai.resources.Res
import com.invoiceai.resources.inter_regular
import com.invoiceai.resources.inter_semibold
import com.invoiceai.resources.jetbrains_mono_medium
import kotlinx.browser.document
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.preloadFont

@OptIn(ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)
fun main() {
    val container = AppContainer(SettingsStore())
    ComposeViewport(document.body!!) {
        // Load Inter + JetBrains Mono before the first frame of the app: the canvas has no system font fallback
        // that matches, so composing earlier flashes the default font (skeleton, Settings URL field).
        // Until they are loaded nothing is drawn (the page background from styles.css shows).
        val regular = preloadFont(Res.font.inter_regular, FontWeight.Normal)
        val semibold = preloadFont(Res.font.inter_semibold, FontWeight.SemiBold)
        val mono = preloadFont(Res.font.jetbrains_mono_medium, FontWeight.Medium)
        if (regular.value != null && semibold.value != null && mono.value != null) {
            App(container)
        }
    }
}
