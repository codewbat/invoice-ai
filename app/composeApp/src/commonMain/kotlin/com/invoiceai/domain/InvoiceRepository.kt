package com.invoiceai.domain

import com.invoiceai.data.model.Health
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Stats
import kotlinx.serialization.json.JsonObject

/** Frozen interface (frontend-design 6.2). Every call returns an [Outcome]; never throws (except cancellation). */
interface InvoiceRepository {
    suspend fun health(): Outcome<Health>
    suspend fun upload(file: PickedFile, onProgress: (Float) -> Unit = {}): Outcome<Invoice>
    suspend fun list(status: InvoiceStatus? = null, limit: Int = 50, offset: Int = 0): Outcome<List<Invoice>>
    suspend fun get(id: String): Outcome<Invoice>

    /** [patch] = `{"fields":{...}}` from [PatchBuilder.build]. */
    suspend fun patch(id: String, patch: JsonObject): Outcome<Invoice>
    suspend fun approve(id: String): Outcome<Invoice>
    suspend fun stats(): Outcome<Stats>

    /** "${baseUrl}/invoices/$id/file" (for Coil / "Open original"). */
    fun fileUrl(id: String): String

    /** GET /invoices/export.xlsx (Export to Excel, frontend-design 3.8). */
    suspend fun exportXlsx(status: InvoiceStatus? = null): Outcome<ExportFile>

    /** "${baseUrl}/invoices/export.xlsx" + ("?status=${status.wire}" if non-null). */
    fun exportXlsxUrl(status: InvoiceStatus? = null): String
}
