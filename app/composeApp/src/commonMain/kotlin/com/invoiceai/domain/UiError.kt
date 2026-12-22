package com.invoiceai.domain

import com.invoiceai.data.model.ErrorEnvelope
import com.invoiceai.platform.isWeb
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Error shown to the user. [code] is the contract ErrorCode (null for network / unparseable bodies).
 * UI: show [title] + [message]; for [Kind.Network] also offer "Open settings".
 */
data class UiError(
    val kind: Kind,
    val code: String?,
    val title: String,
    val message: String,
    val httpStatus: Int?,
) {
    enum class Kind { Network, Client, Server }

    companion object {
        const val MAX_UPLOAD_BYTES: Long = 10_485_760

        /** Network failure / timeout / CORS-blocked (indistinguishable on web). */
        fun network(baseUrl: String, web: Boolean = isWeb): UiError = UiError(
            kind = Kind.Network,
            code = null,
            title = "Can't reach the server",
            message = "Check that the backend is running at $baseUrl." +
                if (web) " If it is running, check that CORS_ORIGINS on the server includes this page's origin." else "",
            httpStatus = null,
        )

        val fileTooLarge: UiError = UiError(Kind.Client, "file_too_large", "File is over 10 MB", "Compress it or upload one page.", 413)

        /** Maps a non-2xx response (frontend-design 2.3 table). [envelope] null → generic. */
        fun fromHttp(httpStatus: Int, envelope: ErrorEnvelope?): UiError {
            val kind = if (httpStatus in 400..499) Kind.Client else Kind.Server
            if (envelope == null) {
                return UiError(kind, null, "Something went wrong", "HTTP $httpStatus", httpStatus)
            }
            val code = envelope.error.code
            val serverMessage = envelope.error.message
            val (title, message) = when (code) {
                "missing_file", "empty_file" -> "That file is empty" to serverMessage
                "corrupt_file" -> "We couldn't read that file" to "Try a clearer photo or another PDF."
                "file_too_large" -> "File is over 10 MB" to "Compress it or upload one page."
                "unsupported_file_type" -> "Unsupported file" to "Use PNG, JPG, WEBP or PDF."
                "extraction_failed" -> "The AI couldn't read this invoice" to serverMessage
                "not_found", "file_missing" -> "Invoice not found" to ""
                "invalid_state" -> "Already approved" to "Approved invoices can't be edited."
                "validation_error" -> "Some values are invalid" to validationMessage(envelope)
                else -> "Something went wrong" to serverMessage
            }
            return UiError(kind, code, title, message, httpStatus)
        }

        private fun validationMessage(envelope: ErrorEnvelope): String {
            val first = ((envelope.error.details as? JsonObject)?.get("errors") as? JsonArray)
                ?.firstOrNull() as? JsonObject ?: return envelope.error.message
            val msg = (first["msg"] as? JsonPrimitive)?.contentOrNull ?: return envelope.error.message
            val loc = (first["loc"] as? JsonArray)?.joinToString(".") { el ->
                (el as? JsonPrimitive)?.let { runCatching { it.jsonPrimitive.content }.getOrNull() } ?: el.toString()
            }
            return if (loc.isNullOrEmpty()) msg else "$msg ($loc)"
        }
    }
}
