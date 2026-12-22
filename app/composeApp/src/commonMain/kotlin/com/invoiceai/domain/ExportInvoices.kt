package com.invoiceai.domain

import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.platform.saveExportFile

/** Downloaded workbook. [invoiceCount] = X-Invoice-Count, -1 when the header is missing. */
class ExportFile(val fileName: String, val bytes: ByteArray, val invoiceCount: Int) {
    override fun equals(other: Any?): Boolean =
        other is ExportFile && fileName == other.fileName && invoiceCount == other.invoiceCount && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = (fileName.hashCode() * 31 + invoiceCount) * 31 + bytes.contentHashCode()

    override fun toString(): String = "ExportFile(fileName=$fileName, size=${bytes.size}, invoiceCount=$invoiceCount)"
}

/** Result of the platform save step. */
sealed interface SaveResult {
    data object Saved : SaveResult
    data object Cancelled : SaveResult
    data object Unsupported : SaveResult
    data class Failed(val error: UiError) : SaveResult
}

/** What the screen should do after an export. */
sealed interface ExportOutcome {
    /** [count] = -1 when unknown. */
    data class Saved(val count: Int, val fileName: String) : ExportOutcome
    data object Cancelled : ExportOutcome

    /** Saving in-app is not possible: open [url] with LocalUriHandler (browser downloads it). */
    data class OpenUrl(val url: String) : ExportOutcome
    data class Err(val error: UiError) : ExportOutcome
}

/** Export to Excel use case (frontend-design 3.8). `container.exportInvoices(status)`. */
class ExportInvoices(
    private val repository: InvoiceRepository,
    private val save: suspend (ExportFile) -> SaveResult = ::saveExportFile,
) {
    suspend operator fun invoke(status: InvoiceStatus?): ExportOutcome {
        val file = when (val r = repository.exportXlsx(status)) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> return ExportOutcome.Err(r.error)
        }
        return when (val saved = save(file)) {
            SaveResult.Saved -> ExportOutcome.Saved(file.invoiceCount, file.fileName)
            SaveResult.Cancelled -> ExportOutcome.Cancelled
            SaveResult.Unsupported -> ExportOutcome.OpenUrl(repository.exportXlsxUrl(status))
            is SaveResult.Failed -> ExportOutcome.Err(saved.error)
        }
    }

    companion object {
        /** Snackbar text for an outcome (null = show nothing). frontend-design 3.8 step 3. */
        fun snackbarText(outcome: ExportOutcome): String? = when (outcome) {
            is ExportOutcome.Saved -> when {
                outcome.count < 0 -> "Exported ${outcome.fileName}"
                outcome.count == 1 -> "Exported 1 invoice"
                else -> "Exported ${outcome.count} invoices"
            }
            ExportOutcome.Cancelled -> null
            is ExportOutcome.OpenUrl -> "Opening the download in your browser…"
            is ExportOutcome.Err -> "Couldn't export: ${outcome.error.title}"
        }
    }
}
