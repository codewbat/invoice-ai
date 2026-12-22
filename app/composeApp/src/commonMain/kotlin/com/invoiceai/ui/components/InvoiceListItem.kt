package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.Invoice
import com.invoiceai.domain.format.formatInvoiceDate
import com.invoiceai.domain.format.formatShortDate
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale
import com.invoiceai.ui.theme.StatusColors

/** Phone row (mockup `.li`) or wide list-pane row (mockup `.wli`, selectable). */
enum class ListItemStyle { Phone, Pane }

/**
 * One invoice row (frontend-design 3.2). Title `vendor_name ?: file_name`; subtitle
 * `invoice_number ?: "No number"` · `invoice_date ?: created_at` date; trailing amount + status chip.
 */
@Composable
fun InvoiceListItem(
    invoice: Invoice,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ListItemStyle = ListItemStyle.Phone,
    fullDate: Boolean = true,
    showIssueCount: Boolean = true,
    showStatus: Boolean = true,
    showDivider: Boolean = true,
) {
    val f = invoice.fields
    val title = f.vendorName?.takeIf { it.isNotBlank() } ?: invoice.fileName
    val dateIso = f.invoiceDate ?: invoice.createdAt.take(10)
    val date = if (fullDate) formatInvoiceDate(dateIso) else formatShortDate(dateIso)
    val issues = invoice.issues.size
    val issueText = if (issues == 1) "1 issue" else "$issues issues"
    val mono = AppTypeScale.mono.copy(fontSize = 12.sp, lineHeight = 16.sp)
    val error = MaterialTheme.colorScheme.error
    val number = f.invoiceNumber?.takeIf { it.isNotBlank() }

    val subtitle = buildAnnotatedString {
        if (number != null) {
            withStyle(SpanStyle(fontFamily = mono.fontFamily, fontWeight = FontWeight.Medium)) { append(number) }
        } else {
            append("No number")
        }
        append(" · ")
        append(date)
        if (style == ListItemStyle.Pane && showIssueCount && issues > 0) {
            append(" · ")
            withStyle(SpanStyle(color = error, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)) { append(issueText) }
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val rowModifier = when (style) {
        ListItemStyle.Phone -> modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(vertical = 11.dp)
        ListItemStyle.Pane -> modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .drawBehind {
                if (selected) drawRect(primary, topLeft = Offset.Zero, size = Size(3.dp.toPx(), size.height))
            }
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 66.dp)
            .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 13.dp)
    }

    Column {
        Row(rowModifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VendorAvatar(title, isPdf = invoice.mimeType == "application/pdf")
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (style == ListItemStyle.Phone && showIssueCount && issues > 0) {
                    Text(
                        issueText,
                        modifier = Modifier.padding(top = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.sp),
                        color = error,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                MoneyText(
                    f.total,
                    f.currency,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                )
                if (showStatus) StatusChip(invoice.status, short = true)
            }
        }
        if (showDivider && style == ListItemStyle.Phone) {
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** 40 dp tile, radius 12: vendor initials on a theme tint picked from the name, or a document icon for PDFs. */
@Composable
fun VendorAvatar(name: String, isPdf: Boolean, modifier: Modifier = Modifier) {
    val colors = avatarColors(name)
    Box(
        modifier.size(40.dp).background(colors.bg, MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center,
    ) {
        if (isPdf) {
            Icon(AppIcons.Description, contentDescription = "PDF", tint = colors.fg, modifier = Modifier.size(20.dp))
        } else {
            Text(
                initials(name),
                color = colors.fg,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun avatarColors(name: String): StatusColors {
    val ext = AppTheme.extended
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(
        StatusColors(scheme.onPrimaryContainer, scheme.primaryContainer),
        ext.needsReview,
        ext.demo,
        ext.autoApproved,
        ext.approved,
        StatusColors(scheme.onSecondaryContainer, scheme.secondaryContainer),
    )
    val hash = name.fold(0) { acc, c -> (acc * 31 + c.code) and 0x7fffffff }
    return palette[hash % palette.size]
}

/** "Kaveri Electricals" → "KE"; "Zenith" → "ZE"; blank → "?". */
fun initials(name: String): String {
    val words = name.split(' ', '-', '_', '.').filter { w -> w.any { it.isLetterOrDigit() } }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].filter { it.isLetterOrDigit() }.take(2).uppercase()
        else -> (words[0].first { it.isLetterOrDigit() }.toString() + words[1].first { it.isLetterOrDigit() }).uppercase()
    }
}
