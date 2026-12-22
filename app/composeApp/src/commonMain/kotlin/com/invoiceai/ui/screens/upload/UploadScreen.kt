package com.invoiceai.ui.screens.upload

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.invoiceai.di.AppContainer
import com.invoiceai.domain.PickedFile
import com.invoiceai.domain.format.formatLatency
import com.invoiceai.platform.fileDropTarget
import com.invoiceai.platform.isWeb
import com.invoiceai.platform.rememberCameraLauncher
import com.invoiceai.platform.rememberFilePickLauncher
import com.invoiceai.ui.components.DemoBadgeWithInfo
import com.invoiceai.ui.components.DropZone
import com.invoiceai.ui.components.PipelineStepper
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.Dimens
import com.invoiceai.ui.theme.Space

/** Upload route. Frozen signature (frontend-design 8). */
@Composable
fun UploadScreen(container: AppContainer, onUploaded: (invoiceId: String) -> Unit, onBack: () -> Unit) {
    val vm = viewModel { UploadViewModel(container.repository, progressSupported = !isWeb) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val health by container.appStatus.health.collectAsStateWithLifecycle()
    val currentOnUploaded by rememberUpdatedState(onUploaded)

    LaunchedEffect(vm) {
        vm.events.collect { e ->
            when (e) {
                UploadEvent.Changed -> container.appStatus.refresh()
                is UploadEvent.Uploaded -> currentOnUploaded(e.invoiceId)
            }
        }
    }

    val pick = rememberFilePickLauncher(onResult = vm::onFileSelected, onError = vm::onPickError)
    val camera = rememberCameraLauncher(onResult = { f -> f?.let(vm::onFileSelected) }, onError = vm::onPickError)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .fileDropTarget(enabled = !state.busy, onDragActive = vm::onDragActive, onDropped = vm::onFileSelected),
    ) {
        UploadContent(
            state = state,
            expanded = maxWidth >= Dimens.expandedBreakpoint,
            demoMode = health?.demoMode == true,
            onBack = onBack,
            onBrowse = pick,
            onCamera = camera,
            onCancel = vm::cancel,
            onRetry = vm::retry,
            onTryAnother = { vm.reset(); pick() },
        )
    }
}

/** Stateless upload screen (mockup frame 2 on phones, "Web — Upload" frame when expanded). */
@Composable
fun UploadContent(
    state: UploadUiState,
    expanded: Boolean,
    demoMode: Boolean,
    onBack: () -> Unit,
    onBrowse: () -> Unit,
    onCamera: (() -> Unit)?,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onTryAnother: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val idle = state.phase is UploadPhase.Idle || state.phase is UploadPhase.Failed
    // Surface sets LocalContentColor (onBackground) so plain Text is readable in dark mode too.
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Column(Modifier.fillMaxSize()) {
        if (expanded) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 40.dp, vertical = 28.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Upload invoice",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.3).sp),
                    )
                    // Expanded: the navigation rail already shows the DEMO badge (mockup "Web — Upload").
                }
                Text(
                    "We extract vendor, GSTIN, line items and totals, then check the GST math.",
                    modifier = Modifier.padding(top = Space.xs, bottom = 18.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DropZone(state.dragActive, onBrowse, large = true, enabled = idle, modifier = Modifier.widthIn(max = Dimens.maxContentWidth))
                ProgressSection(state, onCancel, onRetry, onTryAnother, Modifier.widthIn(max = 560.dp).padding(top = Space.lg))
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(start = Space.sm, end = Space.lg, top = Space.sm, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface) }
                Spacer(Modifier.width(Space.xxs))
                Text(
                    "Upload invoice",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, letterSpacing = (-0.3).sp),
                )
                DemoBadgeWithInfo(visible = demoMode)
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = Space.lg, end = Space.lg, bottom = Space.lg),
            ) {
                DropZone(state.dragActive, onBrowse, enabled = idle)
                if (onCamera != null) {
                    OutlinedButton(
                        onClick = onCamera,
                        enabled = idle,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(46.dp).alpha(if (idle) 1f else 0.55f),
                    ) {
                        Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(Space.sm))
                        Text("Take a photo", style = MaterialTheme.typography.labelLarge)
                    }
                }
                ProgressSection(state, onCancel, onRetry, onTryAnother, Modifier.padding(top = Space.lg))
                Text(
                    "Tip: lay the invoice flat in good light and keep all four corners in frame.",
                    modifier = Modifier.padding(top = Space.md, start = Space.xs, end = Space.xs),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    }
}

/** File card + progress + PipelineStepper / error / success, animated between phases (200 ms). */
@Composable
private fun ProgressSection(
    state: UploadUiState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onTryAnother: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = state.phase::class,
        transitionSpec = { fadeIn(tween(200, easing = FastOutSlowInEasing)) togetherWith fadeOut(tween(200, easing = FastOutSlowInEasing)) },
        modifier = modifier.fillMaxWidth(),
    ) { _ ->
        val phase = state.phase
        when (phase) {
            UploadPhase.Idle -> Spacer(Modifier.height(0.dp))
            is UploadPhase.Failed -> FailedCard(state.file, phase, onRetry, onTryAnother)
            else -> ProcessingCard(state.file, phase, onCancel)
        }
    }
}

@Composable
private fun ProcessingCard(file: PickedFile?, phase: UploadPhase, onCancel: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, shape)
            .border(1.dp, MaterialTheme.colorScheme.primaryContainer, shape)
            .padding(horizontal = Space.lg, vertical = 14.dp),
    ) {
        if (file != null) FileHeader(file, phase)
        PipelineStepper(phase, sizeLabel = file?.let { formatFileSize(it.size) }.orEmpty())
        when (phase) {
            is UploadPhase.Success -> Row(
                Modifier.fillMaxWidth().padding(top = Space.sm).height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(AppIcons.CheckCircle, contentDescription = null, tint = AppTheme.extended.autoApproved.fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.sm))
                Text(
                    "Done · ${formatLatency(phase.invoice.latencyMs.toDouble())} · model ${phase.invoice.model}",
                    style = MaterialTheme.typography.labelLarge,
                    color = AppTheme.extended.autoApproved.fg,
                )
            }
            else -> OutlinedButton(
                onClick = onCancel,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.fillMaxWidth().padding(top = Space.sm).height(40.dp),
            ) { Text("Cancel", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** Thumbnail, name, "412 KB · image/jpeg" and the upload bar (real % on Android, indeterminate on web). */
@Composable
private fun FileHeader(file: PickedFile, phase: UploadPhase) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Thumb(file)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${formatFileSize(file.size)} · ${file.mimeType}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.height(Space.sm))
            val track = AppTheme.extended.track
            val barMod = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
            when (phase) {
                is UploadPhase.Uploading -> {
                    val p = phase.progress
                    if (p == null) {
                        LinearProgressIndicator(barMod, color = MaterialTheme.colorScheme.primary, trackColor = track, strokeCap = StrokeCap.Round)
                    } else {
                        LinearProgressIndicator({ p }, barMod, color = MaterialTheme.colorScheme.primary, trackColor = track, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
                    }
                }
                else -> LinearProgressIndicator({ 1f }, barMod, color = AppTheme.extended.autoApproved.fg, trackColor = track, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
            }
        }
    }
}

/** 48×60 thumbnail: the picked image itself, or a document tile for PDFs / unknown types. */
@Composable
private fun Thumb(file: PickedFile) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(width = 48.dp, height = 60.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (file.mimeType.startsWith("image/")) {
            AsyncImage(model = file.bytes, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(AppIcons.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        }
    }
}

/** Error card: title + message, "Try another file" and (for network / 5xx incl. 502) "Retry". */
@Composable
private fun FailedCard(file: PickedFile?, phase: UploadPhase.Failed, onRetry: () -> Unit, onTryAnother: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, shape)
            .border(1.dp, AppTheme.extended.issueBorder, shape)
            .padding(horizontal = Space.lg, vertical = 14.dp),
    ) {
        if (file != null) {
            Text(
                "${file.name} · ${formatFileSize(file.size)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Space.sm))
        }
        Row(verticalAlignment = Alignment.Top) {
            Icon(AppIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Space.sm))
            Column(Modifier.weight(1f)) {
                Text(phase.error.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.error)
                if (phase.error.message.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(phase.error.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space.md), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = onTryAnother,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.weight(1f).height(46.dp),
                contentPadding = PaddingValues(horizontal = Space.md),
            ) { Text("Try another file", style = MaterialTheme.typography.labelLarge, maxLines = 1) }
            if (phase.retryable && file != null) {
                Button(
                    onClick = onRetry,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f).height(46.dp),
                ) {
                    Icon(AppIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(Space.sm))
                    Text("Retry", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
