package com.invoiceai.navigation

import kotlinx.serialization.Serializable

// Type-safe routes (frontend-design 2.1). Edit is a mode of the detail screen; Processing is a state of Upload.
@Serializable data object HomeRoute
/** [status] = contract status value or [ALL]. Not nullable: a null argument shows as `?status=null` in the web URL. */
@Serializable data class InvoicesRoute(val status: String = ALL) {
    companion object {
        const val ALL = "all"
    }
}
@Serializable data object ReviewRoute
@Serializable data object SettingsRoute
@Serializable data object UploadRoute
@Serializable data class InvoiceRoute(val id: String) // detail (+ edit mode inside)
