package com.invoiceai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.invoiceai.di.AppContainer
import com.invoiceai.navigation.AppNavHost
import com.invoiceai.ui.theme.InvoiceTheme

/** Root composable for Android and web: theme + Coil loader + navigation (FE-2's AppNavHost). */
@OptIn(ExperimentalCoilApi::class)
@Composable
fun App(container: AppContainer) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory(container.httpClient)) }
            .crossfade(true)
            .build()
    }
    LaunchedEffect(Unit) { container.appStatus.refresh() }
    val themeMode by container.themeMode.collectAsStateWithLifecycle()
    InvoiceTheme(themeMode) {
        AppNavHost(container)
    }
}
