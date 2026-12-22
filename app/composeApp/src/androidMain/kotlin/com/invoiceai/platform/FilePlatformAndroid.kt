package com.invoiceai.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import io.github.vinceglb.filekit.dialogs.compose.rememberCameraPickerLauncher
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** FileKit camera picker; the photo is read into memory and named `photo_<millis>.jpg`. */
@Composable
actual fun rememberCameraLauncher(onResult: (PickedFile?) -> Unit, onError: (UiError) -> Unit): (() -> Unit)? {
    val scope = rememberCoroutineScope()
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnError by rememberUpdatedState(onError)
    val launcher = rememberCameraPickerLauncher { file ->
        if (file == null) {
            currentOnResult(null)
            return@rememberCameraPickerLauncher
        }
        scope.launch {
            try {
                val bytes = file.readBytes()
                currentOnResult(PickedFile("photo_${System.currentTimeMillis()}.jpg", bytes, "image/jpeg"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentOnError(readFailed(e))
            }
        }
    }
    return remember(launcher) { { launcher.launch() } }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
}

/** No drag and drop on Android. */
@Composable
actual fun Modifier.fileDropTarget(
    enabled: Boolean,
    onDragActive: (Boolean) -> Unit,
    onDropped: (PickedFile) -> Unit,
): Modifier = this
