package com.invoiceai.ui.screens.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.domain.UiError
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.Space
import com.invoiceai.ui.theme.colors
import com.invoiceai.ui.theme.icon
import com.invoiceai.ui.theme.label

/**
 * Status chip as in the mockup (`.chip`: icon + label, 8 dp radius). Kept private to FE-3 so the detail
 * screen does not depend on FE-2's StatusChip build order; colours come from the shared theme API.
 */
@Composable
internal fun DetailStatusChip(status: InvoiceStatus, large: Boolean = false, modifier: Modifier = Modifier) {
    val c = status.colors(AppTheme.extended)
    val bg by animateColorAsState(c.bg, tween(120))
    val fg by animateColorAsState(c.fg, tween(120))
    Row(
        modifier
            .background(bg, RoundedCornerShape(8.dp))
            .padding(start = if (large) 8.dp else 6.dp, end = if (large) 10.dp else 8.dp, top = if (large) 6.dp else 4.dp, bottom = if (large) 6.dp else 4.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Status: ${status.label()}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(status.icon(), contentDescription = null, tint = fg, modifier = Modifier.size(if (large) 16.dp else 14.dp))
        Spacer(Modifier.width(Space.xs))
        Text(
            status.label(),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = if (large) 12.5.sp else 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            color = fg,
            maxLines = 1,
        )
    }
}

/** "Approve with 2 open issues? You are overriding the checks." */
@Composable
internal fun ApproveConfirmDialog(issueCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(AppIcons.Warning, contentDescription = null, tint = AppTheme.extended.needsReview.fg) },
        title = { Text(if (issueCount == 1) "Approve with 1 open issue?" else "Approve with $issueCount open issues?") },
        text = { Text("You are overriding the checks.") },
        confirmButton = { Button(onClick = onConfirm, shape = MaterialTheme.shapes.medium) { Text("Approve") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun DiscardDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Discard changes?") },
        text = { Text("Your edits to this invoice will be lost.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep editing") } },
    )
}

/** Full-screen error with Retry and (when given) Back. 404 → "Invoice not found". */
@Composable
internal fun DetailErrorState(error: UiError, onRetry: () -> Unit, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(Space.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(96.dp).background(MaterialTheme.colorScheme.errorContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(Space.lg))
        Text(error.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (error.message.isNotBlank()) {
            Spacer(Modifier.height(Space.xs))
            Text(
                error.message,
                modifier = Modifier.widthIn(max = 420.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(Space.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            if (onBack != null) OutlinedButton(onClick = onBack, shape = MaterialTheme.shapes.medium) { Text("Back") }
            if (error.code != "not_found") Button(onClick = onRetry, shape = MaterialTheme.shapes.medium) { Text("Retry") }
        }
    }
}

/** Pulsing placeholder block (loading skeleton). */
@Composable
internal fun SkeletonBlock(modifier: Modifier, radius: Int = 12) {
    val t = rememberInfiniteTransition()
    val a by t.animateFloat(0.45f, 0.9f, infiniteRepeatable(tween(800), RepeatMode.Reverse))
    Box(modifier.alpha(a).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(radius.dp)))
}

/** Two-column (expanded) or stacked (compact) skeleton of the detail screen. */
@Composable
internal fun DetailSkeleton(expanded: Boolean, modifier: Modifier = Modifier) {
    if (expanded) {
        Row(modifier.fillMaxSize().padding(Space.xl), horizontalArrangement = Arrangement.spacedBy(Space.xl)) {
            SkeletonBlock(Modifier.weight(0.44f).fillMaxSize(), 16)
            Column(Modifier.weight(0.56f), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                SkeletonBlock(Modifier.fillMaxWidth().height(28.dp))
                SkeletonBlock(Modifier.fillMaxWidth().height(72.dp), 14)
                repeat(4) { SkeletonBlock(Modifier.fillMaxWidth().height(44.dp)) }
                SkeletonBlock(Modifier.fillMaxWidth().height(140.dp))
            }
        }
    } else {
        Column(modifier.fillMaxSize().padding(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            SkeletonBlock(Modifier.fillMaxWidth().height(170.dp), 16)
            SkeletonBlock(Modifier.fillMaxWidth().height(64.dp), 14)
            repeat(5) { SkeletonBlock(Modifier.fillMaxWidth().height(44.dp)) }
        }
    }
}
