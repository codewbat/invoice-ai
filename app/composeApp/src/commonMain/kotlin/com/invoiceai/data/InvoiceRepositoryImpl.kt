package com.invoiceai.data

import com.invoiceai.data.api.ApiException
import com.invoiceai.data.api.InvoiceApi
import com.invoiceai.data.model.Health
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Stats
import com.invoiceai.domain.ClientChecks
import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject

class InvoiceRepositoryImpl(
    private val api: InvoiceApi,
    private val baseUrl: () -> String,
) : InvoiceRepository {

    override suspend fun health(): Outcome<Health> = call { api.health() }

    override suspend fun upload(file: PickedFile, onProgress: (Float) -> Unit): Outcome<Invoice> {
        ClientChecks.checkUpload(file.size)?.let { return Outcome.Err(it) }
        return call { api.upload(file, onProgress) }
    }

    override suspend fun list(status: InvoiceStatus?, limit: Int, offset: Int): Outcome<List<Invoice>> =
        call { api.list(status?.takeIf { it != InvoiceStatus.Unknown }, limit, offset) }

    override suspend fun get(id: String): Outcome<Invoice> = call { api.get(id) }

    override suspend fun patch(id: String, patch: JsonObject): Outcome<Invoice> = call { api.patch(id, patch) }

    override suspend fun approve(id: String): Outcome<Invoice> = call { api.approve(id) }

    override suspend fun stats(): Outcome<Stats> = call { api.stats() }

    override fun fileUrl(id: String): String = api.fileUrl(id)

    override suspend fun exportXlsx(status: InvoiceStatus?): Outcome<ExportFile> =
        call { api.downloadExport(status?.takeIf { it != InvoiceStatus.Unknown }) }

    override fun exportXlsxUrl(status: InvoiceStatus?): String =
        api.exportXlsxUrl(status?.takeIf { it != InvoiceStatus.Unknown })

    private suspend inline fun <T> call(block: () -> T): Outcome<T> = try {
        Outcome.Ok(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Outcome.Err(UiError.fromHttp(e.httpStatus, e.envelope))
    } catch (e: SerializationException) {
        Outcome.Err(UiError(UiError.Kind.Server, null, "Something went wrong", "Unexpected response from the server: ${e.message.orEmpty().take(160)}", null))
    } catch (e: Throwable) {
        // Connection refused, DNS, timeouts, CORS-blocked fetch on web: all look like network failures.
        Outcome.Err(UiError.network(baseUrl()))
    }
}
