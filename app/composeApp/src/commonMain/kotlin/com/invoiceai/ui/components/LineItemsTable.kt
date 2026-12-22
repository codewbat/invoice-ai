package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.Issue
import com.invoiceai.data.model.LineItem
import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.domain.format.formatPercent
import com.invoiceai.domain.format.formatQuantity
import com.invoiceai.domain.format.parseLineField
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale
import com.invoiceai.ui.theme.Dimens
import com.invoiceai.ui.theme.Space
import com.invoiceai.ui.theme.confidenceColor

/**
 * Line items (frontend-design 3.4). [compact] = phone list (description + "3 × 400.00" | amount);
 * otherwise the web table (Description / Qty / Rate / Amount). Issues on `line_items[i].key` outline
 * that cell in red and show the message under the row; issues on `line_items` highlight the header.
 * [confidence] = `field_confidence["line_items"]`, shown next to the overline.
 */
@Composable
fun LineItemsTable(
    items: List<LineItem>,
    currency: String?,
    issues: List<Issue>,
    confidence: Double?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val fields = InvoiceFields(currency = currency, lineItems = items)
    val text: (Issue) -> String = { issueInlineText(it, fields) }
    val headerIssues = issues.filter { it.field == "line_items" }
    val byLine: Map<Int, List<Pair<String, Issue>>> = issues.mapNotNull { i -> parseLineField(i.field)?.let { it.index to (it.key to i) } }
        .groupBy({ it.first }, { it.second })

    Column(modifier.fillMaxWidth()) {
        Overline("Line items", Modifier.padding(bottom = 6.dp)) {
            if (confidence != null) {
                Text(
                    "confidence ${formatPercent(confidence)}",
                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold),
                    color = AppTheme.extended.confidenceColor(confidence),
                )
            }
        }
        if (headerIssues.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().issueHighlight(true).padding(horizontal = Space.md, vertical = Space.sm)) {
                headerIssues.forEach { IssueMessage(text(it)) }
            }
            Spacer(Modifier.height(Space.xs))
        }
        if (items.isEmpty()) {
            Text(
                "No line items found",
                modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (compact) {
            items.forEachIndexed { i, item -> CompactLine(item, currency, byLine[i].orEmpty(), text) }
        } else {
            TableHeader()
            items.forEachIndexed { i, item -> TableLine(item, currency, byLine[i].orEmpty(), text) }
        }
    }
}

private val cellText: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)

@Composable
private fun Modifier.bottomRule(dashed: Boolean = false): Modifier {
    val color = MaterialTheme.colorScheme.outlineVariant
    return drawBehind {
        val y = size.height - 0.5.dp.toPx()
        drawLine(
            color,
            Offset(0f, y),
            Offset(size.width, y),
            strokeWidth = 1.dp.toPx(),
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null,
        )
    }
}

private const val W_DESC = 1f
private const val W_QTY = 0.45f
private const val W_RATE = 0.7f
private const val W_AMT = 0.8f

@Composable
private fun TableHeader() {
    val style = AppTypeScale.overline.copy(fontSize = 10.5.sp, letterSpacing = 0.6.sp)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().bottomRule().padding(vertical = 6.dp)) {
        Text("DESCRIPTION", Modifier.weight(W_DESC).padding(horizontal = Space.sm), style = style, color = color)
        Text("QTY", Modifier.weight(W_QTY).padding(horizontal = Space.sm), style = style, color = color, textAlign = TextAlign.End)
        Text("RATE", Modifier.weight(W_RATE).padding(horizontal = Space.sm), style = style, color = color, textAlign = TextAlign.End)
        Text("AMOUNT", Modifier.weight(W_AMT).padding(horizontal = Space.sm), style = style, color = color, textAlign = TextAlign.End)
    }
}

@Composable
private fun TableLine(item: LineItem, currency: String?, lineIssues: List<Pair<String, Issue>>, text: (Issue) -> String) {
    val bad = lineIssues.isNotEmpty()
    val badKeys = lineIssues.map { it.first }.toSet()
    val rowBg = if (bad) AppTheme.extended.issueFill else Color.Transparent
    Column(Modifier.fillMaxWidth().background(rowBg).bottomRule()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Cell(item.description, "description" in badKeys, Modifier.weight(W_DESC), TextAlign.Start)
            Cell(item.quantity?.let { formatQuantity(it) }, "quantity" in badKeys, Modifier.weight(W_QTY), TextAlign.End)
            Cell(item.unitPrice?.let { formatAmountPlain(it, currency) }, "unit_price" in badKeys, Modifier.weight(W_RATE), TextAlign.End)
            Cell(item.amount?.let { formatAmountPlain(it, currency) }, "amount" in badKeys, Modifier.weight(W_AMT), TextAlign.End)
        }
        lineIssues.forEach { (_, issue) ->
            IssueMessage(text(issue), Modifier.padding(start = Space.sm, end = Space.sm, bottom = Space.sm))
        }
    }
}

@Composable
private fun Cell(text: String?, bad: Boolean, modifier: Modifier, align: TextAlign) {
    val shape = RoundedCornerShape(6.dp)
    Box(modifier.padding(3.dp)) {
        val inner = if (bad) Modifier.fillMaxWidth().border(Dimens.issueBorder, AppTheme.extended.issueBorder, shape) else Modifier.fillMaxWidth()
        Text(
            text ?: "—",
            modifier = inner.padding(horizontal = 5.dp, vertical = 5.dp),
            textAlign = align,
            style = cellText,
            fontWeight = if (bad) FontWeight.SemiBold else FontWeight.Normal,
            fontStyle = if (text == null) FontStyle.Italic else FontStyle.Normal,
            color = when {
                bad -> MaterialTheme.colorScheme.error
                text == null -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
private fun CompactLine(item: LineItem, currency: String?, lineIssues: List<Pair<String, Issue>>, text: (Issue) -> String) {
    val bad = lineIssues.isNotEmpty()
    val badKeys = lineIssues.map { it.first }.toSet()
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (bad) AppTheme.extended.issueFill else Color.Transparent)
            .bottomRule(dashed = true)
            .padding(horizontal = Space.md, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.description ?: "—",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    fontStyle = if (item.description == null) FontStyle.Italic else FontStyle.Normal,
                    color = if ("description" in badKeys) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    "${formatQuantity(item.quantity)} × ${item.unitPrice?.let { formatAmountPlain(it, currency) } ?: "—"}",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = if ("quantity" in badKeys || "unit_price" in badKeys) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(Space.sm))
            val amountBad = "amount" in badKeys
            Text(
                item.amount?.let { formatAmountPlain(it, currency) } ?: "—",
                modifier = if (amountBad) {
                    Modifier.border(Dimens.issueBorder, AppTheme.extended.issueBorder, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 2.dp)
                } else Modifier,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                fontWeight = if (amountBad) FontWeight.SemiBold else FontWeight.Medium,
                color = if (amountBad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
        lineIssues.forEach { (_, issue) ->
            Spacer(Modifier.height(Space.xs))
            IssueMessage(text(issue))
        }
    }
}
