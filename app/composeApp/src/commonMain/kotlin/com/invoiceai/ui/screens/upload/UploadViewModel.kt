package com.invoiceai.ui.screens.upload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.invoiceai.domain.ClientChecks
import com.invoiceai.domain.InvoiceRepository
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Upload + Processing (frontend-design 3.3).
 * - Size is the only client-side check (≤ 10 MB); the type is checked by the server (415).
 * - [progressSupported] = real Ktor onUpload progress (Android). On web it is false: the bar is
 *   indeterminate for the first step, then the stepper takes over.
 * - Steps after the upload advance every [stepMillis] for display, but never complete before the 201.
 */
class UploadViewModel(
    private val repository: InvoiceRepository,
    private val progressSupported: Boolean,
    private val stepMillis: Long = 1_200,
    private val successHoldMillis: Long = 600,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UploadUiState())
    val uiState: StateFlow<UploadUiState> = _uiState.asStateFlow()

    private val _events = Channel<UploadEvent>(Channel.BUFFERED)
    val events: Flow<UploadEvent> = _events.receiveAsFlow()

    private var job: Job? = null

    fun onDragActive(active: Boolean) {
        if (_uiState.value.dragActive != active) _uiState.update { it.copy(dragActive = active) }
    }

    /** Picked, dropped or captured: start the upload at once. Ignored while an upload runs. */
    fun onFileSelected(file: PickedFile) {
        if (_uiState.value.busy) return
        start(file)
    }

    /** The device could not read the file (picker / camera). */
    fun onPickError(error: UiError) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(phase = UploadPhase.Failed(error, retryable = false), dragActive = false) }
    }

    /** Re-sends the last file (shown for network / server errors, incl. 502 extraction_failed). */
    fun retry() {
        val file = _uiState.value.file ?: return
        if (_uiState.value.busy) return
        start(file)
    }

    /** Cancels the request (Ktor call is cancelled with the coroutine) and returns to Idle. */
    fun cancel() {
        job?.cancel()
        job = null
        _uiState.value = UploadUiState()
    }

    /** "Try another file": back to Idle; the screen then opens the picker. */
    fun reset() {
        if (_uiState.value.busy) return
        _uiState.value = UploadUiState()
    }

    private fun start(file: PickedFile) {
        job?.cancel()
        ClientChecks.checkUpload(file.size)?.let { err ->
            _uiState.value = UploadUiState(phase = UploadPhase.Failed(err, retryable = false), file = file)
            return
        }
        _uiState.value = UploadUiState(phase = UploadPhase.Uploading(if (progressSupported) 0f else null), file = file)
        job = viewModelScope.launch {
            val ticker = launch { tickSteps() }
            val result = repository.upload(file) { p -> onProgress(p) }
            ticker.cancel()
            when (result) {
                is Outcome.Ok -> {
                    _uiState.update { it.copy(phase = UploadPhase.Success(result.value)) }
                    _events.send(UploadEvent.Changed)
                    delay(successHoldMillis)
                    _events.send(UploadEvent.Uploaded(result.value.id))
                }
                is Outcome.Err -> _uiState.update {
                    it.copy(phase = UploadPhase.Failed(result.error, retryable = result.error.isRetryable()))
                }
            }
        }
    }

    private fun onProgress(p: Float) {
        if (!progressSupported) return
        _uiState.update { s ->
            if (s.phase !is UploadPhase.Uploading) s
            else if (p >= 1f) s.copy(phase = UploadPhase.Processing(1))
            else s.copy(phase = UploadPhase.Uploading(p.coerceIn(0f, 1f)))
        }
    }

    private suspend fun tickSteps() {
        while (true) {
            delay(stepMillis)
            _uiState.update { s ->
                when (val ph = s.phase) {
                    // Web: no progress events; after the first tick show the request as sent.
                    is UploadPhase.Uploading -> if (progressSupported) s else s.copy(phase = UploadPhase.Processing(1))
                    is UploadPhase.Processing -> if (ph.activeStep < LAST_STEP) s.copy(phase = UploadPhase.Processing(ph.activeStep + 1)) else s
                    else -> s
                }
            }
        }
    }

    companion object {
        const val LAST_STEP = 3
    }
}

/** Network failures and 5xx (incl. 502 extraction_failed) can succeed on a retry; 4xx cannot. */
fun UiError.isRetryable(): Boolean = kind == UiError.Kind.Network || kind == UiError.Kind.Server
