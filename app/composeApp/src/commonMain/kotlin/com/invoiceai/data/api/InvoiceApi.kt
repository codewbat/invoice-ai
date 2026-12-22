package com.invoiceai.data.api

import com.invoiceai.data.model.Health
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Stats
import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.PickedFile
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.onUpload
import io.ktor.client.plugins.timeout
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject

/**
 * One suspend fun per contract operation. Reads [baseUrl] on every call (Settings can change it).
 * Throws [ApiException] for non-2xx; network failures propagate as Ktor/IO exceptions.
 */
class InvoiceApi(
    private val client: HttpClient,
    private val baseUrl: StateFlow<String>,
) {
    private val base: String get() = baseUrl.value.trimEnd('/')

    suspend fun health(): Health = client.get("$base/health").decode()

    suspend fun upload(file: PickedFile, onProgress: (Float) -> Unit = {}): Invoice =
        client.submitFormWithBinaryData(
            url = "$base/invoices",
            formData = formData {
                append(
                    "file",
                    file.bytes,
                    Headers.build {
                        append(HttpHeaders.ContentType, file.mimeType)
                        append(HttpHeaders.ContentDisposition, "filename=\"${file.name.replace("\"", "")}\"")
                    },
                )
            },
        ) {
            timeout { requestTimeoutMillis = UPLOAD_TIMEOUT_MS }
            onUpload { sent, total ->
                if (total != null && total > 0) onProgress(sent.toFloat() / total.toFloat())
            }
        }.decode()

    suspend fun list(status: InvoiceStatus? = null, limit: Int = 50, offset: Int = 0): List<Invoice> =
        client.get("$base/invoices") {
            status?.let { parameter("status", it.wire) }
            parameter("limit", limit)
            parameter("offset", offset)
        }.decode()

    suspend fun get(id: String): Invoice = client.get("$base/invoices/${id.encodeURLParameter()}").decode()

    /** [patch] is the full body `{"fields":{...}}` built by PatchBuilder. */
    suspend fun patch(id: String, patch: JsonObject): Invoice =
        client.patch("$base/invoices/${id.encodeURLParameter()}") {
            contentType(ContentType.Application.Json)
            setBody(patch)
        }.decode()

    suspend fun approve(id: String): Invoice =
        client.post("$base/invoices/${id.encodeURLParameter()}/approve").decode()

    suspend fun stats(): Stats = client.get("$base/stats").decode()

    fun fileUrl(id: String): String = "$base/invoices/${id.encodeURLParameter()}/file"

    /** Absolute export URL; `status` query only when non-null. */
    fun exportXlsxUrl(status: InvoiceStatus? = null): String =
        "$base/invoices/export.xlsx" + (status?.let { "?status=${it.wire}" } ?: "")

    /** GET /invoices/export.xlsx; file name from Content-Disposition, count from X-Invoice-Count. */
    suspend fun downloadExport(status: InvoiceStatus? = null): ExportFile {
        val response = client.get(exportXlsxUrl(status))
        if (!response.status.isSuccess()) throw response.toApiException()
        val bytes: ByteArray = response.body()
        return ExportFile(
            fileName = parseContentDispositionFileName(response.headers[HttpHeaders.ContentDisposition]) ?: "invoices.xlsx",
            bytes = bytes,
            invoiceCount = response.headers[INVOICE_COUNT_HEADER]?.trim()?.toIntOrNull() ?: -1,
        )
    }

    private suspend inline fun <reified T> HttpResponse.decode(): T {
        if (!status.isSuccess()) throw toApiException()
        return body()
    }

    companion object {
        const val INVOICE_COUNT_HEADER = "X-Invoice-Count"
    }
}

private val FILENAME_RE = Regex("filename=\"([^\"]+)\"")

/** `attachment; filename="invoices-20261222.xlsx"` → `invoices-20261222.xlsx`; null if absent. */
fun parseContentDispositionFileName(header: String?): String? =
    header?.let { FILENAME_RE.find(it)?.groupValues?.get(1) }?.takeIf { it.isNotBlank() }

internal suspend fun HttpResponse.toApiException(): ApiException {
    val text = runCatching { bodyAsText() }.getOrNull()
    return ApiException(status.value, text?.let { parseErrorEnvelope(it) }, text)
}
