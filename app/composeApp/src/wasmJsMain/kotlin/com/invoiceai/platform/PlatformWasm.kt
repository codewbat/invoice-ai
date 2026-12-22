package com.invoiceai.platform

import kotlinx.browser.window
import org.w3c.dom.url.URLSearchParams

/** Same host as the page, port 8000 → http://localhost:8000 in dev. */
actual fun defaultBaseUrl(): String = "http://${window.location.hostname.ifEmpty { "localhost" }}:8000"

/** `?api=https://backend.example` on the page URL; validated, trailing "/" removed. */
@OptIn(ExperimentalWasmJsInterop::class)
actual fun startupBaseUrlOverride(): String? =
    runCatching { URLSearchParams(window.location.search.toJsString()).get("api") }.getOrNull()?.let { normalizeBaseUrl(it) }

actual val isWeb: Boolean = true
