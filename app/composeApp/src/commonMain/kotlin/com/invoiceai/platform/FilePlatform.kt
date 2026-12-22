package com.invoiceai.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Android: FileKit camera launcher (photo → `photo_<millis>.jpg`, `image/jpeg`).
 * Web: returns null, so the "Take a photo" button is hidden. (frontend-design 6.5)
 */
@Composable
expect fun rememberCameraLauncher(onResult: (PickedFile?) -> Unit, onError: (UiError) -> Unit): (() -> Unit)?

/**
 * Web: listens to dragenter/dragover/dragleave/drop on `document` while composed and hands the first
 * dropped file over as a [PickedFile]. Android: returns `this` (no-op). (frontend-design 6.5)
 */
@Composable
expect fun Modifier.fileDropTarget(
    enabled: Boolean,
    onDragActive: (Boolean) -> Unit,
    onDropped: (PickedFile) -> Unit,
): Modifier

/**
 * System back while a screen has local state to close first (the detail editor).
 * Android: activity-compose BackHandler. Web: no-op (browser back is history navigation).
 */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** Extensions offered by the picker. The server still checks the real type by magic bytes (415). */
val PICKABLE_EXTENSIONS: List<String> = listOf("png", "jpg", "jpeg", "webp", "pdf")

/**
 * Common file picker (FileKit, Android + web). Returns a function that opens the system picker.
 * [onResult] gets the picked file with its bytes; cancelling the picker calls nothing.
 */
@Composable
fun rememberFilePickLauncher(onResult: (PickedFile) -> Unit, onError: (UiError) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnError by rememberUpdatedState(onError)
    val launcher = rememberFilePickerLauncher(type = FileKitType.File(PICKABLE_EXTENSIONS)) { file ->
        if (file == null) return@rememberFilePickerLauncher
        scope.launch {
            try {
                currentOnResult(PickedFile.of(file.name, file.readBytes()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentOnError(readFailed(e))
            }
        }
    }
    return remember(launcher) { { launcher.launch() } }
}

/** Shown when the picked / dropped / captured file cannot be read on the device. */
fun readFailed(e: Throwable?): UiError = UiError(
    kind = UiError.Kind.Client,
    code = null,
    title = "We couldn't open that file",
    message = e?.message?.takeIf { it.isNotBlank() } ?: "Try picking it again.",
    httpStatus = null,
)
