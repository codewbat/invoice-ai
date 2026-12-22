package com.invoiceai.data.settings

import android.content.Context

actual class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("invoiceai", Context.MODE_PRIVATE)

    actual fun getString(key: String): String? = prefs.getString(key, null)

    actual fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}
