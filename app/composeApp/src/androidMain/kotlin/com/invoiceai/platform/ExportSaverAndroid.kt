package com.invoiceai.platform

import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.SaveResult
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.CancellationException

/** SAF "Create document" dialog via FileKit; null → Cancelled; any failure → Unsupported (caller opens the URL). */
actual suspend fun saveExportFile(file: ExportFile): SaveResult = try {
    val target = FileKit.openFileSaver(
        suggestedName = file.fileName.removeSuffix(".xlsx"),
        defaultExtension = "xlsx",
        allowedExtensions = setOf("xlsx"),
    )
    if (target == null) {
        SaveResult.Cancelled
    } else {
        target.write(file.bytes)
        SaveResult.Saved
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    SaveResult.Unsupported
}
