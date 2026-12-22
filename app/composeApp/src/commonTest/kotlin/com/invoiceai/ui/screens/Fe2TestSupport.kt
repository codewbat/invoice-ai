package com.invoiceai.ui.screens

import com.invoiceai.data.model.Health
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Stats
import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import com.invoiceai.ui.preview.SampleData
import kotlinx.serialization.json.JsonObject

/** One recorded `list()` call. */
data class ListCall(val status: InvoiceStatus?, val limit: Int, val offset: Int)

/** In-memory repository for FE-2 ViewModel tests. Configure the lambdas per test. */
class FakeRepository(
    var statsResult: () -> Outcome<Stats> = { Outcome.Ok(SampleData.stats) },
    var listResult: (ListCall) -> Outcome<List<Invoice>> = { Outcome.Ok(SampleData.invoices.take(it.limit)) },
    var healthResult: () -> Outcome<Health> = { Outcome.Ok(SampleData.demoHealth) },
) : InvoiceRepository {
    val listCalls = mutableListOf<ListCall>()
    var statsCalls = 0

    override suspend fun health(): Outcome<Health> = healthResult()
    override suspend fun upload(file: PickedFile, onProgress: (Float) -> Unit): Outcome<Invoice> = error("not used")
    override suspend fun list(status: InvoiceStatus?, limit: Int, offset: Int): Outcome<List<Invoice>> {
        val call = ListCall(status, limit, offset)
        listCalls += call
        return listResult(call)
    }
    override suspend fun get(id: String): Outcome<Invoice> = error("not used")
    override suspend fun patch(id: String, patch: JsonObject): Outcome<Invoice> = error("not used")
    override suspend fun approve(id: String): Outcome<Invoice> = error("not used")
    override suspend fun stats(): Outcome<Stats> {
        statsCalls++
        return statsResult()
    }
    override fun fileUrl(id: String): String = "http://test/invoices/$id/file"
    override suspend fun exportXlsx(status: InvoiceStatus?): Outcome<ExportFile> = error("not used: VMs call the export use case")
    override fun exportXlsxUrl(status: InvoiceStatus?): String =
        "http://test/invoices/export.xlsx" + (status?.let { "?status=${it.wire}" } ?: "")
}

val networkError = UiError.network("http://test", web = false)

/** [count] distinct invoices derived from a sample, with ascending created_at. */
fun manyInvoices(count: Int, prefix: String = "inv", base: Invoice = SampleData.blueOcean): List<Invoice> =
    (0 until count).map { i ->
        val n = i.toString().padStart(4, '0')
        base.copy(id = "$prefix-$n", createdAt = "2026-12-${(1 + i % 28).toString().padStart(2, '0')}T10:${(i % 60).toString().padStart(2, '0')}:00Z")
    }
