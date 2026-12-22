package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme

const val DEMO_MODE_EXPLANATION =
    "Demo mode: the backend uses a fake model. Set GEMINI_API_KEY on the server for real extraction."

/**
 * "DEMO" badge (mockup `.badge-demo`: 10.5 sp Bold, letter-spacing 0.6, demo fg/bg, padding 4/8, radius 8).
 * Renders nothing when [visible] is false.
 */
@Composable
fun DemoBadge(visible: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    if (!visible) return
    val c = AppTheme.extended.demo
    val clickable = if (onClick != null) {
        Modifier.clickable(onClickLabel = "What is demo mode?", role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Text(
        "DEMO",
        modifier = modifier
            .background(c.bg, MaterialTheme.shapes.small)
            .then(clickable)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = c.fg,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        ),
    )
}

/** [DemoBadge] that opens an explanation dialog when tapped (frontend-design 3.7). */
@Composable
fun DemoBadgeWithInfo(visible: Boolean, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    DemoBadge(visible, onClick = { open = true }, modifier = modifier)
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            icon = { Icon(AppIcons.Science, contentDescription = null, tint = AppTheme.extended.demo.fg) },
            title = { Text("Demo mode") },
            text = { Text(DEMO_MODE_EXPLANATION) },
            confirmButton = { TextButton(onClick = { open = false }) { Text("OK") } },
        )
    }
}
