package com.invoiceai.platform

/** Android emulator loopback to the host machine. Real phones: set a LAN IP in Settings (debug allows cleartext). */
actual fun defaultBaseUrl(): String = "http://10.0.2.2:8000"

actual fun startupBaseUrlOverride(): String? = null

actual val isWeb: Boolean = false
