package com.invoiceai.di

import com.invoiceai.data.InvoiceRepositoryImpl
import com.invoiceai.data.api.InvoiceApi
import com.invoiceai.data.api.createHttpClient
import com.invoiceai.data.settings.SettingsKeys
import com.invoiceai.data.settings.SettingsStore
import com.invoiceai.domain.ExportInvoices
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.platform.defaultBaseUrl
import com.invoiceai.platform.normalizeBaseUrl
import com.invoiceai.platform.startupBaseUrlOverride
import com.invoiceai.ui.theme.ThemeMode
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Manual DI (frontend-design 4.2). Create once per process (Android: AndroidContainer; web: main()). */
class AppContainer(val settingsStore: SettingsStore) {

    private val _baseUrl = MutableStateFlow(resolveInitialBaseUrl())

    /** Backend base URL, no trailing slash. ApiClient reads it on every call. */
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    /** Persists + updates [baseUrl]. Invalid URLs are ignored (validate with [normalizeBaseUrl] first). */
    fun setBaseUrl(url: String) {
        val v = normalizeBaseUrl(url) ?: return
        settingsStore.putString(SettingsKeys.BASE_URL, v)
        _baseUrl.value = v
    }

    /** Clears the saved URL and returns to [defaultBaseUrl]. */
    fun resetBaseUrl() = setBaseUrl(defaultBaseUrl())

    private val _themeMode = MutableStateFlow(
        settingsStore.getString(SettingsKeys.THEME_MODE)?.let { s -> ThemeMode.entries.firstOrNull { it.name == s } } ?: ThemeMode.System,
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(m: ThemeMode) {
        settingsStore.putString(SettingsKeys.THEME_MODE, m.name)
        _themeMode.value = m
    }

    /** Created once; also used by Coil (KtorNetworkFetcherFactory). */
    val httpClient: HttpClient by lazy { createHttpClient() }

    val api: InvoiceApi by lazy { InvoiceApi(httpClient, baseUrl) }

    val repository: InvoiceRepository by lazy { InvoiceRepositoryImpl(api) { baseUrl.value } }

    val appScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    val appStatus: AppStatus by lazy { AppStatus(repository, appScope) }

    /** Export to Excel use case: `container.exportInvoices(status)`. */
    val exportInvoices: ExportInvoices by lazy { ExportInvoices(repository) }

    private fun resolveInitialBaseUrl(): String =
        startupBaseUrlOverride()?.let { normalizeBaseUrl(it) }?.also { settingsStore.putString(SettingsKeys.BASE_URL, it) }
            ?: settingsStore.getString(SettingsKeys.BASE_URL)?.let { normalizeBaseUrl(it) }
            ?: defaultBaseUrl()
}
