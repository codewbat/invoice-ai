package com.invoiceai.data.settings

/** Tiny key-value store. Android: SharedPreferences("invoiceai") (ctor takes Context). Web: localStorage. */
expect class SettingsStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

object SettingsKeys {
    const val BASE_URL = "base_url"
    const val THEME_MODE = "theme_mode"
}
