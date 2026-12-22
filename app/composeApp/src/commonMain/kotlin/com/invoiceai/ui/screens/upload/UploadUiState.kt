package com.invoiceai.ui.screens.upload

import com.invoiceai.data.model.Invoice
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError

/**
 * Upload screen phases (frontend-design 3.3). `Selected` is not used: the upload starts as soon as a file is picked.
 * Pipeline steps: 0 upload, 1 extract, 2 validate, 3 route.
 */
sealed interface UploadPhase {
    data object Idle : UploadPhase

    /** Bytes are being sent. [progress] 0..1, or null when the platform reports no progress (web). */
    data class Uploading(val progress: Float?) : UploadPhase

    /**
     * Bytes sent, waiting for the 201. [activeStep] (1..3) advances on a timer for display only and
     * never reaches "done": only [Success] completes the steps.
     */
    data class Processing(val activeStep: Int) : UploadPhase

    data class Success(val invoice: Invoice) : UploadPhase

    /** [retryable]: network / 5xx (incl. 502 extraction_failed); nothing was stored, so a retry never duplicates. */
    data class Failed(val error: UiError, val retryable: Boolean) : UploadPhase
}

data class UploadUiState(
    val phase: UploadPhase = UploadPhase.Idle,
    /** The file being (or last) uploaded; null in Idle. */
    val file: PickedFile? = null,
    /** Web: a file is being dragged over the page. */
    val dragActive: Boolean = false,
) {
    val busy: Boolean get() = phase is UploadPhase.Uploading || phase is UploadPhase.Processing || phase is UploadPhase.Success
}

sealed interface UploadEvent {
    /** Upload finished (201): refresh app status. */
    data object Changed : UploadEvent

    /** Navigate to the new invoice (sent ~600 ms after Success so the tick is visible). */
    data class Uploaded(val invoiceId: String) : UploadEvent
}

/** 412 KB / 1.2 MB / 900 B (binary units, like file managers). */
fun formatFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "${(bytes + 512) / 1024} KB"
    else -> {
        val tenths = (bytes * 10 + 524_288) / 1_048_576
        "${tenths / 10}.${tenths % 10} MB"
    }
}
