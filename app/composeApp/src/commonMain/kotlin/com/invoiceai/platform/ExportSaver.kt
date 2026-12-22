package com.invoiceai.platform

import com.invoiceai.domain.ExportFile
import com.invoiceai.domain.SaveResult

/**
 * Saves a downloaded workbook. Android: SAF "Create document" dialog (FileKit openFileSaver).
 * Web: browser download (FileKit.download). Unsupported → caller opens the export URL instead.
 */
expect suspend fun saveExportFile(file: ExportFile): SaveResult
