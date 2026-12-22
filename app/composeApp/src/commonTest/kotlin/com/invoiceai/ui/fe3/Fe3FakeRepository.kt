package com.invoiceai.ui.fe3

import com.invoiceai.data.model.Health
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Stats
import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonObject

/** In-memory repository for FE-3 ViewModel tests (upload / get / patch / approve). */
class Fe3FakeRepository : InvoiceRepository {
    val uploads = mutableListOf<PickedFile>()
    var uploadProgress: ((Float) -> Unit)? = null

    /** Completed by the test to answer the pending upload. */
    var uploadResponse = CompletableDeferred<Outcome<Invoice>>()

    var getResult: (String) -> Outcome<Invoice> = { error("get not configured") }
    var patchResult: (String, JsonObject) -> Outcome<Invoice> = { _, _ -> error("patch not configured") }
    var approveResult: (String) -> Outcome<Invoice> = { error("approve not configured") }

    val gets = mutableListOf<String>()
    val patches = mutableListOf<Pair<String, JsonObject>>()
    val approves = mutableListOf<String>()

    override suspend fun upload(file: PickedFile, onProgress: (Float) -> Unit): Outcome<Invoice> {
        uploads += file
        uploadProgress = onProgress
        return uploadResponse.await()
    }

    override suspend fun get(id: String): Outcome<Invoice> { gets += id; return getResult(id) }
    override suspend fun patch(id: String, patch: JsonObject): Outcome<Invoice> { patches += id to patch; return patchResult(id, patch) }
    override suspend fun approve(id: String): Outcome<Invoice> { approves += id; return approveResult(id) }

    override suspend fun health(): Outcome<Health> = error("not used")
    override suspend fun list(status: InvoiceStatus?, limit: Int, offset: Int): Outcome<List<Invoice>> = error("not used")
    override suspend fun stats(): Outcome<Stats> = error("not used")
    override fun fileUrl(id: String): String = "http://test/invoices/$id/file"
    override suspend fun exportXlsx(status: InvoiceStatus?): Outcome<ExportFile> = error("not used")
    override fun exportXlsxUrl(status: InvoiceStatus?): String = "http://test/invoices/export.xlsx"
}

fun httpError(status: Int, code: String, title: String, message: String = ""): UiError =
    UiError(if (status >= 500) UiError.Kind.Server else UiError.Kind.Client, code, title, message, status)
