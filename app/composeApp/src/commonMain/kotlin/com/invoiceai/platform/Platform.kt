package com.invoiceai.platform

/** Default backend URL: Android emulator "http://10.0.2.2:8000"; web "http://<page host>:8000". */
expect fun defaultBaseUrl(): String

/** Web only: `?api=https://backend` on the page URL (validated, trailing "/" removed). Android: null. */
expect fun startupBaseUrlOverride(): String?

/** True on wasmJs. */
expect val isWeb: Boolean

/** Shared validation for user-typed / query-param base URLs: trimmed, http(s) only, no trailing slash. null = invalid. */
fun normalizeBaseUrl(raw: String?): String? {
    val v = raw?.trim()?.trimEnd('/') ?: return null
    if (!(v.startsWith("http://") || v.startsWith("https://"))) return null
    if (v.substringAfter("://").isBlank() || v.any { it.isWhitespace() }) return null
    return v
}
