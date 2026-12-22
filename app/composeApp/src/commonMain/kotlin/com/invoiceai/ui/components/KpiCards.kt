package com.invoiceai.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.EvalSummary
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Stats
import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.domain.format.formatLatency
import com.invoiceai.domain.format.formatMoney
import com.invoiceai.domain.format.formatPercent
import com.invoiceai.domain.format.formatTimestamp
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale
import com.invoiceai.ui.theme.HeroGradientEnd
import com.invoiceai.ui.theme.HeroGradientStart
import com.invoiceai.ui.theme.colors
import com.invoiceai.ui.theme.confidenceColor
import com.invoiceai.ui.theme.icon
import com.invoiceai.ui.theme.label

/** "1 invoice" / "N invoices". */
fun invoiceCountText(n: Int): String = if (n == 1) "1 invoice" else "$n invoices"

/** Hero texts derived from Stats.totals_by_currency (frontend-design 3.1). */
data class HeroTexts(val label: String, val value: String, val meta: String)

fun heroTexts(stats: Stats): HeroTexts {
    val first = stats.totalsByCurrency.firstOrNull()
        ?: return HeroTexts("TOTAL PROCESSED", formatMoney(0.0, "INR"), invoiceCountText(stats.invoiceCount))
    val curLabel = if (first.currency.equals("UNKNOWN", ignoreCase = true)) "Unknown currency" else first.currency
    val others = stats.totalsByCurrency.drop(1).joinToString(" · ") { t ->
        val code = if (t.currency.equals("UNKNOWN", ignoreCase = true)) "Unknown currency" else t.currency
        "+ $code ${formatAmountPlain(t.total, t.currency)} (${t.invoiceCount})"
    }
    val meta = invoiceCountText(first.invoiceCount) + if (others.isEmpty()) "" else " · $others"
    return HeroTexts("TOTAL PROCESSED ($curLabel)", formatMoney(first.total, first.currency), meta)
}

/** Mockup `.hero`: radius 18, 135° indigo gradient with a soft glow top-right, white text. */
@Composable
fun KpiHeroCard(stats: Stats, modifier: Modifier = Modifier) {
    val t = heroTexts(stats)
    val white = Color.White
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(HeroGradientStart, HeroGradientEnd)))
            .drawBehind {
                val r = 80.dp.toPx()
                drawCircle(
                    Brush.radialGradient(listOf(white.copy(alpha = 0.18f), Color.Transparent), center = Offset(size.width - 40.dp.toPx() + 0f, 40.dp.toPx()), radius = r),
                    radius = r,
                    center = Offset(size.width - 40.dp.toPx() + 0f, 40.dp.toPx()),
                )
            }
            .padding(18.dp),
    ) {
        Text(t.label, style = overlineStyle(), color = white.copy(alpha = 0.75f))
        Text(
            t.value,
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
            style = AppTypeScale.moneyHero.copy(fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp),
            color = white,
            maxLines = 1,
        )
        Text(t.meta, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = white.copy(alpha = 0.8f))
    }
}

/** Mockup `.overline`: 10.5 sp Bold, letter-spacing 0.7, UPPERCASE (pass upper-case text). */
@Composable
fun overlineStyle() = AppTypeScale.overline.copy(fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 0.7.sp)

/** Overline text in onSurfaceVariant. */
@Composable
fun SectionOverline(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text.uppercase(), modifier = modifier, style = overlineStyle(), color = color)
}

/** Mockup `.count`: radius 14, padding 10, 26 dp icon tile, 22 sp count, 11.5 sp label. Tap → filtered list. */
@Composable
fun StatusCountCard(status: InvoiceStatus, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = status.colors(AppTheme.extended)
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(role = Role.Button, onClickLabel = "Show ${status.label()} invoices", onClick = onClick)
            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 9.dp),
    ) {
        Box(Modifier.size(26.dp).background(c.bg, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
            Icon(status.icon(), contentDescription = null, tint = c.fg, modifier = Modifier.size(16.dp))
        }
        Text(
            count.toString(),
            modifier = Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp),
        )
        Text(
            status.label(),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, letterSpacing = 0.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** Mockup `.callout`: needs-review tint, radius 14, "3 invoices need your review ›". Only when [count] > 0. */
@Composable
fun ReviewCallout(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val c = AppTheme.extended.needsReview
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.bg)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AppIcons.Warning, contentDescription = null, tint = c.fg, modifier = Modifier.size(20.dp))
        Text(
            if (count == 1) "1 invoice needs your review" else "$count invoices need your review",
            modifier = Modifier.weight(1f),
            color = c.fg,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
        )
        Icon(AppIcons.ChevronRight, contentDescription = null, tint = c.fg, modifier = Modifier.size(20.dp))
    }
}

/** Mockup "Model quality · latest eval" card. [eval] null → "Evals not run yet" hint (never invented numbers). */
@Composable
fun EvalCard(eval: EvalSummary?, avgLatencyMs: Double?, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.large
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, shape)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionOverline("Model quality · latest eval")
            Text(
                "avg ${formatLatency(avgLatencyMs)}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (eval == null) {
            Text(
                buildAnnotatedString {
                    append("Evals not run yet. Run ")
                    withStyle(SpanStyle(fontFamily = AppTypeScale.mono.fontFamily, fontWeight = FontWeight.Medium)) {
                        append("cd backend && uv run python ../evals/run_evals.py")
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            MetricBar("Field accuracy", eval.fieldAccuracy)
            MetricBar("Line-item F1", eval.lineItemF1)
            MetricBar("Routing", eval.routingAccuracy)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontFamily = AppTypeScale.mono.fontFamily, fontWeight = FontWeight.Medium)) { append(eval.model) }
                    append(" · ${invoiceCountText(eval.invoiceCount)} · ${formatTimestamp(eval.runAt)}")
                },
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Mockup `.metric`: 92 dp label · 6 dp bar (radius 3) · 36 dp bold percentage. Bar animates from 0 (600 ms). */
@Composable
fun MetricBar(label: String, value: Double, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val fraction by animateFloatAsState(
        if (shown) value.coerceIn(0.0, 1.0).toFloat() else 0f,
        animationSpec = tween(600),
        label = "metric",
    )
    val ext = AppTheme.extended
    Row(
        modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, modifier = Modifier.width(92.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp))
        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(ext.track)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(RoundedCornerShape(3.dp)).background(ext.confidenceColor(value)))
        }
        Text(
            formatPercent(value),
            modifier = Modifier.width(36.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
        )
    }
}
