package com.invoiceai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.ui.screens.upload.UploadPhase
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.Space

enum class StepState { Done, Now, Todo }

/** State of pipeline step [index] (0 upload, 1 extract, 2 validate, 3 route) in [phase]. */
fun stepState(phase: UploadPhase, index: Int): StepState = when (phase) {
    is UploadPhase.Uploading -> if (index == 0) StepState.Now else StepState.Todo
    is UploadPhase.Processing -> when {
        index < phase.activeStep -> StepState.Done
        index == phase.activeStep -> StepState.Now
        else -> StepState.Todo
    }
    is UploadPhase.Success -> StepState.Done
    UploadPhase.Idle, is UploadPhase.Failed -> StepState.Todo
}

/**
 * Upload → Extracting → Validating → Routing (mockup `.steps`). Steps after the upload advance on the
 * ViewModel's timer but only [UploadPhase.Success] marks them all done.
 * [sizeLabel] = "412 KB" for the upload step text.
 */
@Composable
fun PipelineStepper(phase: UploadPhase, modifier: Modifier = Modifier, sizeLabel: String = "") {
    val uploadDetail = when (phase) {
        is UploadPhase.Uploading -> phase.progress?.let { "${(it * 100).toInt()}% of $sizeLabel" } ?: "Sending $sizeLabel…"
        else -> "$sizeLabel sent"
    }
    val steps = listOf(
        (if (stepState(phase, 0) == StepState.Done) "Uploaded" else "Uploading") to uploadDetail,
        "Extracting fields" to "Vision model reads vendor, GSTIN, line items…",
        "Validating" to "GST math · totals · GSTIN format · dates",
        "Routing" to "Auto-approve or send to review",
    )
    Column(modifier.fillMaxWidth().padding(top = 6.dp)) {
        steps.forEachIndexed { i, (title, detail) ->
            Step(i + 1, title, detail, stepState(phase, i), last = i == steps.lastIndex)
        }
    }
}

@Composable
private fun Step(number: Int, title: String, detail: String, state: StepState, last: Boolean) {
    val cs = MaterialTheme.colorScheme
    val ext = AppTheme.extended
    val dotBg by animateColorAsState(
        when (state) {
            StepState.Done -> ext.autoApproved.bg
            StepState.Now -> cs.primary
            StepState.Todo -> cs.surfaceContainerHigh
        },
        tween(200),
    )
    val dotFg = when (state) {
        StepState.Done -> ext.autoApproved.fg
        StepState.Now -> cs.onPrimary
        StepState.Todo -> cs.onSurfaceVariant
    }
    val stateText = when (state) {
        StepState.Done -> "done"
        StepState.Now -> "in progress"
        StepState.Todo -> "waiting"
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics(mergeDescendants = true) { contentDescription = "$title, $stateText" }) {
        Column(Modifier.width(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier
                    .size(34.dp)
                    .then(if (state == StepState.Now) Modifier.border(5.dp, cs.primaryContainer, CircleShape) else Modifier)
                    .padding(5.dp)
                    .background(dotBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (state == StepState.Done) {
                    Icon(AppIcons.CheckCircle, contentDescription = null, tint = dotFg, modifier = Modifier.size(14.dp))
                } else {
                    Text("$number", style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = dotFg)
                }
            }
            if (!last) {
                Spacer(Modifier.height(2.dp))
                Box(Modifier.width(2.dp).weight(1f).background(cs.outlineVariant))
            }
        }
        Spacer(Modifier.width(7.dp))
        Column(Modifier.weight(1f).padding(top = 10.dp, bottom = 10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (state == StepState.Todo) cs.onSurfaceVariant else cs.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.width(Space.xs))
    }
}
