@file:OptIn(ExperimentalWasmJsInterop::class)

package com.invoiceai.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.UiError
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.w3c.files.File
import kotlin.js.ExperimentalWasmJsInterop

/** No camera on web: the "Take a photo" button is hidden. */
@Composable
actual fun rememberCameraLauncher(onResult: (PickedFile?) -> Unit, onError: (UiError) -> Unit): (() -> Unit)? = null

/** Browser back is history navigation; the editor has its own Close button. */
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

/**
 * Registers drag listeners on `document` while composed and [enabled]. `dragover` and `drop` call
 * `preventDefault()` so the browser does not open the file itself. The first dropped file is read
 * with FileKit (FileReader → ByteArray) and handed to [onDropped].
 */
@Composable
actual fun Modifier.fileDropTarget(
    enabled: Boolean,
    onDragActive: (Boolean) -> Unit,
    onDropped: (PickedFile) -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val currentOnDragActive by rememberUpdatedState(onDragActive)
    val currentOnDropped by rememberUpdatedState(onDropped)
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val over = jsListener { e ->
            if (hasFiles(e)) {
                preventDefault(e)
                currentOnDragActive(true)
            }
        }
        val leave = jsListener { e ->
            // Leaving the window (no related target) ends the drag; moving between elements does not.
            if (relatedTargetIsNull(e)) currentOnDragActive(false)
        }
        val drop = jsListener { e ->
            preventDefault(e)
            currentOnDragActive(false)
            val file = firstDroppedFile(e) ?: return@jsListener
            scope.launch {
                try {
                    val name = file.name
                    val bytes = PlatformFile(file, name).readBytes()
                    currentOnDropped(PickedFile.of(name, bytes))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    // A file that cannot be read is reported like an empty upload would be.
                    currentOnDropped(PickedFile.of(file.name, ByteArray(0)))
                }
            }
        }
        addDocListener("dragenter", over)
        addDocListener("dragover", over)
        addDocListener("dragleave", leave)
        addDocListener("drop", drop)
        onDispose {
            removeDocListener("dragenter", over)
            removeDocListener("dragover", over)
            removeDocListener("dragleave", leave)
            removeDocListener("drop", drop)
            currentOnDragActive(false)
        }
    }
    return this
}

// One JS function object per listener, so removeEventListener gets the same reference.
private fun jsListener(cb: (JsAny) -> Unit): JsAny = js("(function (e) { cb(e); })")

private fun addDocListener(type: String, fn: JsAny): Unit = js("document.addEventListener(type, fn)")

private fun removeDocListener(type: String, fn: JsAny): Unit = js("document.removeEventListener(type, fn)")

private fun preventDefault(e: JsAny): Unit = js("e.preventDefault()")

private fun relatedTargetIsNull(e: JsAny): Boolean = js("e.relatedTarget == null")

private fun hasFiles(e: JsAny): Boolean =
    js("!!(e.dataTransfer && e.dataTransfer.types && Array.prototype.indexOf.call(e.dataTransfer.types, 'Files') >= 0)")

private fun firstDroppedFile(e: JsAny): File? =
    js("(e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length > 0) ? e.dataTransfer.files[0] : null")
