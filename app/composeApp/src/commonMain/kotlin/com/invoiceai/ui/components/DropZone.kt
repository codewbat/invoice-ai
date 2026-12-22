package com.invoiceai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.Space

/**
 * Upload target (mockup `.drop`): dashed 2 dp outline, 24 dp radius. While a file is dragged over the page
 * the dashed border turns primary and the fill primaryContainer. Clicking it (or "Browse files") calls [onBrowse].
 * [large] = web layout ("Drop an invoice here" + Browse button); otherwise the phone "Choose a file" card.
 */
@Composable
fun DropZone(
    dragActive: Boolean,
    onBrowse: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val border by animateColorAsState(if (dragActive) cs.primary else cs.outline, tween(120))
    val fill by animateColorAsState(if (dragActive) cs.primaryContainer else cs.surface, tween(120))
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .background(fill, shape)
            .drawBehind {
                val w = 2.dp.toPx()
                drawRoundRect(
                    color = border,
                    topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                    cornerRadius = CornerRadius(24.dp.toPx() - w / 2),
                    style = Stroke(width = w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Choose a file", onClick = onBrowse)
            .padding(if (large) 46.dp else 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(56.dp)
                    .background(if (dragActive) cs.primary else cs.primaryContainer, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Upload, contentDescription = null, tint = if (dragActive) cs.onPrimary else cs.primary, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(10.dp))
            val title = when {
                dragActive -> "Drop to upload"
                large -> "Drop an invoice here"
                else -> "Choose a file"
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = if (large) 17.sp else 14.sp),
                color = if (dragActive) cs.onPrimaryContainer else cs.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(if (large) 4.dp else 3.dp))
            Text(
                if (large) "PNG, JPG, WEBP or PDF (first page) · max 10 MB" else "PNG, JPG, WEBP or PDF · max 10 MB",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = if (large) 13.sp else 12.sp),
                color = if (dragActive) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (large) {
                Spacer(Modifier.height(Space.lg))
                OutlinedButton(
                    onClick = onBrowse,
                    enabled = enabled,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.height(40.dp),
                    contentPadding = ButtonDefaults.ContentPadding,
                ) { Text("Browse files") }
            }
        }
    }
}
