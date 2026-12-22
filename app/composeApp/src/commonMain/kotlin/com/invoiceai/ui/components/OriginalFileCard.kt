package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.Space

/**
 * The uploaded original (frontend-design 3.4): images via Coil from `GET /invoices/{id}/file`, PDFs as a
 * tile with "Open original". Compact: 170 dp card with an expand button; expanded: fills [modifier].
 * Tapping the image opens [ImageViewerDialog] (pinch / wheel zoom, drag to pan).
 */
@Composable
fun OriginalFileCard(
    url: String,
    mimeType: String,
    fileName: String,
    expandedLayout: Boolean,
    modifier: Modifier = Modifier,
) {
    var viewer by remember { mutableStateOf(false) }
    val isImage = mimeType.startsWith("image/")
    val shape = if (expandedLayout) RoundedCornerShape(4.dp) else RoundedCornerShape(16.dp)
    Box(
        modifier
            .then(if (expandedLayout) Modifier else Modifier.fillMaxWidth().height(170.dp))
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (expandedLayout) Modifier else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)),
    ) {
        if (isImage) {
            OriginalImage(
                url, fileName,
                Modifier
                    .fillMaxSize()
                    .clickable { viewer = true }
                    .padding(if (expandedLayout) 0.dp else Space.md),
            )
            if (!expandedLayout) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f))
                        .clickable { viewer = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.Expand, contentDescription = "View full screen", tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        } else {
            PdfTile(url, Modifier.fillMaxSize())
        }
    }
    if (viewer && isImage) ImageViewerDialog(url, fileName, onDismiss = { viewer = false })
}

@Composable
private fun OriginalImage(url: String, fileName: String, modifier: Modifier) {
    var failed by remember(url) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        AsyncImage(
            model = url,
            contentDescription = "Original invoice $fileName",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            onState = { failed = it is AsyncImagePainter.State.Error },
        )
        if (failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(AppIcons.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(Space.xs))
                Text("Couldn't load the original", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** PDF: "PDF · first page was extracted" + "Open original" (opens the file URL in the browser / viewer). */
@Composable
private fun PdfTile(url: String, modifier: Modifier) {
    val uriHandler = LocalUriHandler.current
    Column(
        modifier.padding(Space.lg),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(AppIcons.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(Space.sm))
        Text(
            "PDF · first page was extracted",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Space.sm))
        OutlinedButton(onClick = { try { uriHandler.openUri(url) } catch (_: Throwable) { } }, shape = MaterialTheme.shapes.medium) {
            Text("Open original")
        }
    }
}

/** Full-screen viewer with pinch / wheel zoom (`Modifier.transformable`) and pan. */
@Composable
fun ImageViewerDialog(url: String, fileName: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        val state = rememberTransformableState { zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(1f, 6f)
            offset = if (scale == 1f) Offset.Zero else offset + pan
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.92f)),
        ) {
            AsyncImage(
                model = url,
                contentDescription = "Original invoice $fileName",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(Space.lg)
                    .transformable(state)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(Space.sm)) {
                Icon(AppIcons.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}
