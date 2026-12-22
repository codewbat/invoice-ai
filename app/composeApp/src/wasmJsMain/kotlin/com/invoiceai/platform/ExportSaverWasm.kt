package com.invoiceai.platform

import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.SaveResult
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.download
import kotlinx.coroutines.CancellationException

/** Browser download of the workbook; failure → Unsupported (caller opens the export URL in a new tab). */
actual suspend fun saveExportFile(file: ExportFile): SaveResult = try {
    FileKit.download(file.bytes, file.fileName)
    SaveResult.Saved
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    SaveResult.Unsupported
}
