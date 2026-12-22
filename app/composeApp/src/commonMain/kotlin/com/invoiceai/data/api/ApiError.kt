package com.invoiceai.data.api

import com.invoiceai.data.model.ErrorEnvelope

/**
 * Thrown by [InvoiceApi] for every non-2xx response. [envelope] is null when the body was not the
 * contract Error envelope. The repository maps it to a domain UiError; it never reaches the UI.
 */
class ApiException(
    val httpStatus: Int,
    val envelope: ErrorEnvelope?,
    val rawBody: String? = null,
) : Exception("HTTP $httpStatus ${envelope?.error?.code ?: ""}: ${envelope?.error?.message ?: rawBody.orEmpty().take(200)}")

internal fun parseErrorEnvelope(body: String): ErrorEnvelope? =
    runCatching { AppJson.decodeFromString(ErrorEnvelope.serializer(), body) }.getOrNull()
