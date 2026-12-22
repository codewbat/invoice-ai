package com.invoiceai.ui.fe3

import androidx.lifecycle.viewModelScope
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import com.invoiceai.ui.components.StepState
import com.invoiceai.ui.components.stepState
import com.invoiceai.ui.preview.SampleData
import com.invoiceai.ui.screens.upload.UploadEvent
import com.invoiceai.ui.screens.upload.UploadPhase
import com.invoiceai.ui.screens.upload.UploadViewModel
import com.invoiceai.ui.screens.upload.formatFileSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UploadViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repo = Fe3FakeRepository()
    private val file = PickedFile.of("kaveri_1182.jpg", ByteArray(421_888) { 1 })

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.vm(progress: Boolean): Pair<UploadViewModel, MutableList<UploadEvent>> {
        val vm = UploadViewModel(repo, progressSupported = progress)
        val events = mutableListOf<UploadEvent>()
        backgroundScope.launch { vm.events.collect { events += it } }
        return vm to events
    }

    @Test
    fun success_android_realProgress_stepsNeverCompleteBefore201_thenNavigates() = runTest(dispatcher) {
        val (vm, events) = vm(progress = true)
        vm.onFileSelected(file)
        runCurrent()
        assertEquals(UploadPhase.Uploading(0f), vm.uiState.value.phase)
        assertEquals(listOf(file), repo.uploads)

        repo.uploadProgress!!(0.64f)
        assertEquals(UploadPhase.Uploading(0.64f), vm.uiState.value.phase)
        repo.uploadProgress!!(1f)
        assertEquals(UploadPhase.Processing(1), vm.uiState.value.phase)

        // The timer advances the display steps but caps at the last one: never "done" without the 201.
        advanceTimeBy(10_000)
        assertEquals(UploadPhase.Processing(UploadViewModel.LAST_STEP), vm.uiState.value.phase)
        assertEquals(StepState.Now, stepState(vm.uiState.value.phase, 3))
        assertTrue(events.isEmpty())

        repo.uploadResponse.complete(Outcome.Ok(SampleData.blueOcean))
        runCurrent()
        assertIs<UploadPhase.Success>(vm.uiState.value.phase)
        assertEquals(StepState.Done, stepState(vm.uiState.value.phase, 3))
        assertEquals(listOf<UploadEvent>(UploadEvent.Changed), events)

        advanceTimeBy(601)
        assertEquals(listOf(UploadEvent.Changed, UploadEvent.Uploaded(SampleData.blueOcean.id)), events)
        vm.viewModelScope.cancel()
    }

    @Test
    fun web_noProgress_indeterminateThenStepper() = runTest(dispatcher) {
        val (vm, _) = vm(progress = false)
        vm.onFileSelected(file)
        runCurrent()
        assertEquals(UploadPhase.Uploading(null), vm.uiState.value.phase)
        repo.uploadProgress!!(1f) // ignored on web
        assertEquals(UploadPhase.Uploading(null), vm.uiState.value.phase)
        advanceTimeBy(1_201)
        assertEquals(UploadPhase.Processing(1), vm.uiState.value.phase)
        advanceTimeBy(1_200)
        assertEquals(UploadPhase.Processing(2), vm.uiState.value.phase)
        vm.cancel()
        vm.viewModelScope.cancel()
    }

    @Test
    fun tooLarge_failsWithoutRequest_notRetryable() = runTest(dispatcher) {
        val (vm, _) = vm(progress = true)
        val big = PickedFile.of("scan.pdf", ByteArray(10_485_761))
        vm.onFileSelected(big)
        runCurrent()
        val phase = assertIs<UploadPhase.Failed>(vm.uiState.value.phase)
        assertEquals(UiError.fileTooLarge, phase.error)
        assertFalse(phase.retryable)
        assertTrue(repo.uploads.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun exactly10Mb_isSent() = runTest(dispatcher) {
        val (vm, _) = vm(progress = true)
        vm.onFileSelected(PickedFile.of("scan.pdf", ByteArray(10_485_760)))
        runCurrent()
        assertEquals(1, repo.uploads.size)
        vm.cancel()
        vm.viewModelScope.cancel()
    }

    @Test
    fun extractionFailed502_isRetryable_andRetryResendsSameFile() = runTest(dispatcher) {
        val (vm, events) = vm(progress = true)
        vm.onFileSelected(file)
        runCurrent()
        val err = httpError(502, "extraction_failed", "The AI couldn't read this invoice", "Model returned invalid JSON")
        repo.uploadResponse.complete(Outcome.Err(err))
        runCurrent()
        val failed = assertIs<UploadPhase.Failed>(vm.uiState.value.phase)
        assertTrue(failed.retryable)
        assertEquals("extraction_failed", failed.error.code)
        assertTrue(events.isEmpty())

        repo.uploadResponse = CompletableDeferred()
        vm.retry()
        runCurrent()
        assertEquals(listOf(file, file), repo.uploads)
        repo.uploadResponse.complete(Outcome.Ok(SampleData.sharmaTraders))
        runCurrent()
        advanceTimeBy(601)
        assertEquals(UploadEvent.Uploaded(SampleData.sharmaTraders.id), events.last())
        vm.viewModelScope.cancel()
    }

    @Test
    fun unsupported415_isNotRetryable() = runTest(dispatcher) {
        val (vm, _) = vm(progress = true)
        vm.onFileSelected(PickedFile.of("notes.heic", ByteArray(10)))
        runCurrent()
        assertEquals("application/octet-stream", repo.uploads.single().mimeType)
        repo.uploadResponse.complete(Outcome.Err(httpError(415, "unsupported_file_type", "Unsupported file", "Use PNG, JPG, WEBP or PDF.")))
        runCurrent()
        assertFalse(assertIs<UploadPhase.Failed>(vm.uiState.value.phase).retryable)
        vm.viewModelScope.cancel()
    }

    @Test
    fun networkError_isRetryable() = runTest(dispatcher) {
        val (vm, _) = vm(progress = true)
        vm.onFileSelected(file)
        runCurrent()
        repo.uploadResponse.complete(Outcome.Err(UiError.network("http://10.0.2.2:8000", web = false)))
        runCurrent()
        assertTrue(assertIs<UploadPhase.Failed>(vm.uiState.value.phase).retryable)
        vm.viewModelScope.cancel()
    }

    @Test
    fun cancel_returnsToIdle_andIgnoresLateResponse() = runTest(dispatcher) {
        val (vm, events) = vm(progress = true)
        vm.onFileSelected(file)
        runCurrent()
        vm.cancel()
        assertEquals(UploadPhase.Idle, vm.uiState.value.phase)
        assertNull(vm.uiState.value.file)
        repo.uploadResponse.complete(Outcome.Ok(SampleData.blueOcean))
        advanceTimeBy(5_000)
        assertEquals(UploadPhase.Idle, vm.uiState.value.phase)
        assertTrue(events.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun secondPickWhileBusy_isIgnored() = runTest(dispatcher) {
        val (vm, _) = vm(progress = true)
        vm.onFileSelected(file)
        runCurrent()
        vm.onFileSelected(PickedFile.of("other.png", ByteArray(5)))
        runCurrent()
        assertEquals(1, repo.uploads.size)
        vm.cancel()
        vm.viewModelScope.cancel()
    }

    @Test
    fun dragActive_togglesAndDropStartsUpload() = runTest(dispatcher) {
        val (vm, _) = vm(progress = false)
        vm.onDragActive(true)
        assertTrue(vm.uiState.value.dragActive)
        vm.onDragActive(false)
        vm.onFileSelected(file)
        runCurrent()
        assertFalse(vm.uiState.value.dragActive)
        assertEquals(1, repo.uploads.size)
        vm.cancel()
        vm.viewModelScope.cancel()
    }

    @Test
    fun pickError_showsFailedWithoutRequest() = runTest(dispatcher) {
        val (vm, _) = vm(progress = true)
        vm.onPickError(com.invoiceai.platform.readFailed(null))
        val failed = assertIs<UploadPhase.Failed>(vm.uiState.value.phase)
        assertEquals("We couldn't open that file", failed.error.title)
        assertFalse(failed.retryable)
        vm.reset()
        assertEquals(UploadPhase.Idle, vm.uiState.value.phase)
        assertTrue(repo.uploads.isEmpty())
        vm.viewModelScope.cancel()
    }

    @Test
    fun fileSizeLabels() {
        assertEquals("412 KB", formatFileSize(421_888))
        assertEquals("900 B", formatFileSize(900))
        assertEquals("10.0 MB", formatFileSize(10_485_760))
        assertEquals("1.5 MB", formatFileSize(1_572_864))
    }
}
