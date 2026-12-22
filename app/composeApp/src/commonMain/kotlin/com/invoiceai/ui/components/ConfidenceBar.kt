package com.invoiceai.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.domain.format.formatPercent
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.Space
import com.invoiceai.ui.theme.confidenceColor

/**
 * Model confidence bar (frontend-design 1.2 / 3.4): track + coloured fill (≥ 0.85 high, ≥ 0.70 mid, else low).
 * Width animates from 0 on first show (600 ms). [value] null → nothing ("not scored").
 */
@Composable
fun ConfidenceBar(value: Double?, modifier: Modifier = Modifier, height: Dp = 5.dp) {
    if (value == null) return
    val ext = AppTheme.extended
    val target = value.toFloat().coerceIn(0f, 1f)
    val anim = remember { Animatable(0f) }
    LaunchedEffect(target) { anim.animateTo(target, tween(600, easing = FastOutSlowInEasing)) }
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(3.dp))
            .background(ext.track)
            .semantics { contentDescription = "Confidence ${formatPercent(value)}" },
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(anim.value)
                .clip(RoundedCornerShape(3.dp))
                .background(ext.confidenceColor(value)),
        )
    }
}

/** Bar + percentage, right-aligned (mockup `.field .conf`): bar [barWidth], text 11 sp in a 28 dp column. */
@Composable
fun ConfidenceMeter(value: Double?, modifier: Modifier = Modifier, barWidth: Dp = 110.dp) {
    if (value == null) return
    val low = value < 0.70
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ConfidenceBar(value, Modifier.width(barWidth))
        Spacer(Modifier.width(Space.sm))
        Text(
            formatPercent(value),
            modifier = Modifier.width(30.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, letterSpacing = 0.sp),
            fontWeight = if (low) FontWeight.SemiBold else FontWeight.Normal,
            color = if (low) AppTheme.extended.confLow else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
