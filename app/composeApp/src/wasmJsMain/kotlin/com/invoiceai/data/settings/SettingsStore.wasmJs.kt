package com.invoiceai.data.settings

import kotlinx.browser.localStorage

/** localStorage-backed; storage errors (private mode, quota) are ignored. */
actual class SettingsStore {
    actual fun getString(key: String): String? = runCatching { localStorage.getItem(key) }.getOrNull()

    actual fun putString(key: String, value: String) {
        try {
            localStorage.setItem(key, value)
        } catch (_: Throwable) {
            // storage unavailable: the value lives for this session only via AppContainer's flows
        }
    }
}
