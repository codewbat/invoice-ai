package com.invoiceai

import com.invoiceai.data.InvoiceRepositoryImpl
import com.invoiceai.data.api.InvoiceApi
import com.invoiceai.data.api.createHttpClient
import com.invoiceai.data.api.parseContentDispositionFileName
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.ExportInvoices
import com.invoiceai.domain.ExportOutcome
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.SaveResult
import com.invoiceai.domain.UiError
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val BASE = "http://127.0.0.1:8000"
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

class ExportAndApiTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun repo(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): Pair<InvoiceApi, InvoiceRepositoryImpl> {
        val engine = MockEngine { req -> requests += req; handler(req) }
        val api = InvoiceApi(createHttpClient(engine), MutableStateFlow("$BASE/"))
        return api to InvoiceRepositoryImpl(api) { BASE }
    }

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test fun exportUrls() {
        val (api, r) = repo { respond("") }
        assertEquals("$BASE/invoices/export.xlsx", api.exportXlsxUrl(null))
        assertEquals("$BASE/invoices/export.xlsx?status=needs_review", api.exportXlsxUrl(InvoiceStatus.NeedsReview))
        assertEquals("$BASE/invoices/export.xlsx?status=auto_approved", r.exportXlsxUrl(InvoiceStatus.AutoApproved))
        assertEquals("$BASE/invoices/export.xlsx", r.exportXlsxUrl(InvoiceStatus.Unknown))
        assertEquals("$BASE/invoices/abc/file", r.fileUrl("abc"))
    }

    @Test fun contentDispositionParsing() {
        assertEquals("invoices-20261222.xlsx", parseContentDispositionFileName("attachment; filename=\"invoices-20261222.xlsx\""))
        assertEquals(null, parseContentDispositionFileName("attachment"))
        assertEquals(null, parseContentDispositionFileName(null))
    }

    @Test fun downloadExportParsesHeaders() = runTest {
        val bytes = byteArrayOf(0x50, 0x4B, 3, 4, 9)
        val (_, r) = repo {
            respond(
                bytes, HttpStatusCode.OK,
                headersOf(
                    HttpHeaders.ContentType to listOf(XLSX),
                    HttpHeaders.ContentDisposition to listOf("attachment; filename=\"invoices-20261222.xlsx\""),
                    "X-Invoice-Count" to listOf("3"),
                ),
            )
        }
        val file = (r.exportXlsx(InvoiceStatus.NeedsReview) as Outcome.Ok).value
        assertEquals("invoices-20261222.xlsx", file.fileName)
        assertEquals(3, file.invoiceCount)
        assertContentEquals(bytes, file.bytes)
        assertEquals("$BASE/invoices/export.xlsx?status=needs_review", requests.single().url.toString())
    }

    @Test fun downloadExportFallbacksWhenHeadersMissing() = runTest {
        val (_, r) = repo { respond(byteArrayOf(1), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, XLSX)) }
        val file = (r.exportXlsx(null) as Outcome.Ok).value
        assertEquals("invoices.xlsx", file.fileName)
        assertEquals(-1, file.invoiceCount)
    }

    @Test fun export422MapsToValidationError() = runTest {
        val body = """{"error":{"code":"validation_error","message":"Request validation failed","details":{"errors":[{"loc":["query","status"],"msg":"Input should be 'auto_approved', 'needs_review' or 'approved'","type":"enum"}]}}}"""
        val (_, r) = repo { respond(body, HttpStatusCode.UnprocessableEntity, json) }
        val err = (r.exportXlsx(null) as Outcome.Err).error
        assertEquals("validation_error", err.code)
        assertEquals(422, err.httpStatus)
        assertEquals(UiError.Kind.Client, err.kind)
        assertEquals("Some values are invalid", err.title)
        assertEquals("Input should be 'auto_approved', 'needs_review' or 'approved' (query.status)", err.message)
    }

    @Test fun errorEnvelopeMappingAndNonEnvelope() = runTest {
        val (_, r) = repo { req ->
            if (req.url.encodedPath.endsWith("/approve")) {
                respond("""{"error":{"code":"invalid_state","message":"Invoice is already approved"}}""", HttpStatusCode.Conflict, json)
            } else {
                respond("<html>bad gateway</html>", HttpStatusCode.BadGateway)
            }
        }
        val e1 = (r.approve("x") as Outcome.Err).error
        assertEquals("Already approved", e1.title)
        assertEquals("invalid_state", e1.code)
        val e2 = (r.get("x") as Outcome.Err).error
        assertEquals(UiError.Kind.Server, e2.kind)
        assertEquals("HTTP 502", e2.message)
    }

    @Test fun networkFailureMapsToNetworkKind() = runTest {
        val (_, r) = repo { throw RuntimeException("connection refused") }
        val e = (r.stats() as Outcome.Err).error
        assertEquals(UiError.Kind.Network, e.kind)
        assertEquals("Can't reach the server", e.title)
        assertTrue(e.message.contains(BASE))
    }

    @Test fun listSendsQueryAndDecodes() = runTest {
        val (_, r) = repo { respond(ContractExamples.invoiceList, HttpStatusCode.OK, json) }
        val list = (r.list(InvoiceStatus.NeedsReview, limit = 50, offset = 50) as Outcome.Ok).value
        assertEquals(2, list.size)
        val url = requests.single().url
        assertEquals("needs_review", url.parameters["status"])
        assertEquals("50", url.parameters["limit"])
        assertEquals("50", url.parameters["offset"])
    }

    @Test fun exportUseCaseOutcomes() = runTest {
        val (_, r) = repo {
            respond(byteArrayOf(1, 2), HttpStatusCode.OK, headersOf("X-Invoice-Count", "1"))
        }
        suspend fun run(result: SaveResult) = ExportInvoices(r) { _: ExportFile -> result }(InvoiceStatus.Approved)
        assertEquals(ExportOutcome.Saved(1, "invoices.xlsx"), run(SaveResult.Saved))
        assertEquals("Exported 1 invoice", ExportInvoices.snackbarText(run(SaveResult.Saved)))
        assertEquals(ExportOutcome.Cancelled, run(SaveResult.Cancelled))
        assertEquals(ExportOutcome.OpenUrl("$BASE/invoices/export.xlsx?status=approved"), run(SaveResult.Unsupported))
        assertIs<ExportOutcome.Err>(run(SaveResult.Failed(UiError.network(BASE))))
        assertEquals("Exported 5 invoices", ExportInvoices.snackbarText(ExportOutcome.Saved(5, "a.xlsx")))
    }
}
