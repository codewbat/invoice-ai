package com.invoiceai.ui.components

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.domain.ExportInvoices
import com.invoiceai.domain.ExportOutcome
import com.invoiceai.domain.UiError
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.DarkExtendedColors
import com.invoiceai.ui.theme.Dimens
import com.invoiceai.ui.theme.LightExtendedColors
import com.invoiceai.ui.theme.Space
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------------------------
// One-off UI events (frontend-design 3.8 / 4.1): snackbars and "open this URL".
// ---------------------------------------------------------------------------------------------

sealed interface UiEvent {
    /** [tone] picks the leading icon of the snackbar (mockup: green check for a finished export). */
    data class Snackbar(val text: String, val tone: Tone = Tone.Info) : UiEvent
    data class OpenUrl(val url: String) : UiEvent

    enum class Tone { Info, Success, Error }
}

/** Export outcome → events, text from FE-1's [ExportInvoices.snackbarText] (3.8 step 3). */
fun ExportOutcome.toUiEvents(): List<UiEvent> {
    val text = ExportInvoices.snackbarText(this)
    return when (this) {
        is ExportOutcome.Saved -> listOf(UiEvent.Snackbar(text!!, UiEvent.Tone.Success))
        ExportOutcome.Cancelled -> emptyList()
        is ExportOutcome.OpenUrl -> listOf(UiEvent.OpenUrl(url), UiEvent.Snackbar(text!!, UiEvent.Tone.Info))
        is ExportOutcome.Err -> listOf(UiEvent.Snackbar(text!!, UiEvent.Tone.Error))
    }
}

private class ToneVisuals(
    override val message: String,
    val tone: UiEvent.Tone,
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Short
}

/** Collects [events]: snackbars into [snackbar], URLs through [LocalUriHandler] (web: new tab; Android: browser). */
@Composable
fun CollectUiEvents(events: Flow<UiEvent>, snackbar: SnackbarHostState) {
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(events) {
        events.collect { e ->
            when (e) {
                is UiEvent.OpenUrl -> runCatching { uriHandler.openUri(e.url) }
                is UiEvent.Snackbar -> {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(ToneVisuals(e.text, e.tone))
                }
            }
        }
    }
}

/** Mockup `.snack`: inverse surface, radius 8, 13 sp, optional leading status icon. */
@Composable
fun AppSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data -> AppSnackbar(data) }
}

@Composable
private fun AppSnackbar(data: SnackbarData) {
    val tone = (data.visuals as? ToneVisuals)?.tone ?: UiEvent.Tone.Info
    // The snackbar sits on inverseSurface, so the icon uses the *opposite* theme's status colour.
    val darkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val inverse = if (darkTheme) LightExtendedColors else DarkExtendedColors
    Snackbar(
        modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm),
        shape = MaterialTheme.shapes.small,
        containerColor = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            when (tone) {
                UiEvent.Tone.Success -> Icon(AppIcons.CheckCircle, null, tint = inverse.autoApproved.fg, modifier = Modifier.size(16.dp))
                UiEvent.Tone.Error -> Icon(AppIcons.Error, null, tint = inverse.issueBorder, modifier = Modifier.size(16.dp))
                UiEvent.Tone.Info -> Unit
            }
            Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Empty / error / loading (frontend-design 2.3)
// ---------------------------------------------------------------------------------------------

/** Centred empty state: 64 dp icon in a 96 dp tinted circle, title, body, optional action. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconBackground: Color = MaterialTheme.colorScheme.primaryContainer,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Box(Modifier.size(96.dp).background(iconBackground, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(64.dp))
        }
        Spacer(Modifier.height(Space.sm))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp),
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Space.sm))
            Button(onClick = onAction, shape = MaterialTheme.shapes.medium, modifier = Modifier.height(Dimens.buttonHeight)) {
                if (actionIcon != null) {
                    Icon(actionIcon, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(Space.sm))
                }
                Text(actionLabel)
            }
        }
    }
}

/** Full-area error with Retry; network errors add "Open settings" (frontend-design 2.3). */
@Composable
fun ErrorState(
    error: UiError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Box(
            Modifier.size(96.dp).background(MaterialTheme.colorScheme.errorContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(64.dp))
        }
        Spacer(Modifier.height(Space.sm))
        Text(error.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (error.message.isNotBlank()) {
            Text(
                error.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 420.dp),
            )
        }
        Spacer(Modifier.height(Space.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Button(onClick = onRetry, shape = MaterialTheme.shapes.medium, modifier = Modifier.height(Dimens.buttonHeight)) {
                Icon(AppIcons.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.size(Space.sm))
                Text("Retry")
            }
            if (error.kind == UiError.Kind.Network && onOpenSettings != null) {
                OutlinedButton(onClick = onOpenSettings, shape = MaterialTheme.shapes.medium, modifier = Modifier.height(Dimens.buttonHeight)) {
                    Text("Open settings")
                }
            }
        }
    }
}

/** Pulsing placeholder block (skeleton loading, not a spinner). */
@Composable
fun SkeletonBox(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    Box(modifier.alpha(alpha).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small))
}

/** [rows] skeleton list rows shaped like [InvoiceListItem]. */
@Composable
fun ListSkeleton(rows: Int, modifier: Modifier = Modifier, horizontalPadding: androidx.compose.ui.unit.Dp = 0.dp) {
    Column(modifier.fillMaxWidth()) {
        repeat(rows) {
            Row(
                Modifier.fillMaxWidth().height(Dimens.listRowMinHeight).padding(horizontal = horizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                SkeletonBox(Modifier.size(40.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SkeletonBox(Modifier.fillMaxWidth(0.6f).height(14.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.4f).height(12.dp))
                }
                SkeletonBox(Modifier.size(width = 72.dp, height = 14.dp))
            }
        }
    }
}

/** Fills the available space and centres [content] (for empty/error states inside panes). */
@Composable
fun CenteredBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
