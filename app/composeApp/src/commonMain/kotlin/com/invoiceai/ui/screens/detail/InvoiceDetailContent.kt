package com.invoiceai.ui.screens.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.data.model.Issue
import com.invoiceai.domain.format.formatInvoiceDate
import com.invoiceai.domain.format.formatLatency
import com.invoiceai.domain.format.formatTimestamp
import com.invoiceai.domain.format.parseLineField
import com.invoiceai.ui.components.FieldRow
import com.invoiceai.ui.components.IssueSummaryCard
import com.invoiceai.ui.components.issueInlineText
import com.invoiceai.ui.components.LineItemsTable
import com.invoiceai.ui.components.OriginalFileCard
import com.invoiceai.ui.components.Overline
import com.invoiceai.ui.components.TotalsBlock
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale
import com.invoiceai.ui.theme.Space
import kotlinx.coroutines.launch

/** Everything the detail screen can ask the ViewModel to do (keeps [InvoiceDetailContent] stateless / previewable). */
class DetailCallbacks(
    val onBack: (() -> Unit)?,
    val onRetry: () -> Unit,
    val onEdit: () -> Unit,
    val onApprove: () -> Unit,
    val onConfirmApprove: () -> Unit,
    val onDismissApprove: () -> Unit,
    val onCloseEdit: () -> Unit,
    val onConfirmDiscard: () -> Unit,
    val onDismissDiscard: () -> Unit,
    val onSave: () -> Unit,
    val onSaveAndApprove: () -> Unit,
    val onDraftChange: ((InvoiceDraft) -> InvoiceDraft) -> Unit,
    val onLineChange: (Long, (DraftLine) -> DraftLine) -> Unit,
    val onAddLine: () -> Unit,
    val onRemoveLine: (Long) -> Unit,
) {
    companion object {
        /** For previews. */
        val Noop = DetailCallbacks(
            onBack = {}, onRetry = {}, onEdit = {}, onApprove = {}, onConfirmApprove = {}, onDismissApprove = {},
            onCloseEdit = {}, onConfirmDiscard = {}, onDismissDiscard = {}, onSave = {}, onSaveAndApprove = {},
            onDraftChange = {}, onLineChange = { _, _ -> }, onAddLine = {}, onRemoveLine = {},
        )
    }
}

/**
 * Stateless detail screen (frontend-design 3.4 / 3.5): loading skeleton, error, view mode, edit mode,
 * plus the approve / discard dialogs. [expanded] = two-column web layout (original beside the fields).
 */
@Composable
fun InvoiceDetailContent(
    state: InvoiceDetailUiState,
    fileUrl: String,
    expanded: Boolean,
    callbacks: DetailCallbacks,
    modifier: Modifier = Modifier,
) {
    val invoice = state.invoice
    // Surface sets LocalContentColor (onBackground) so plain Text is readable in dark mode too.
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when {
            invoice == null && state.loadError != null -> DetailErrorState(state.loadError, callbacks.onRetry, callbacks.onBack)
            invoice == null -> DetailSkeleton(expanded)
            state.edit != null -> EditInvoiceContent(invoice, state.edit, fileUrl, expanded, callbacks)
            else -> InvoiceViewContent(invoice, state.approving, fileUrl, expanded, callbacks)
        }
    }
    state.approveConfirm?.let { ApproveConfirmDialog(it.issueCount, callbacks.onConfirmApprove, callbacks.onDismissApprove) }
    if (state.edit?.confirmDiscard == true) DiscardDialog(callbacks.onConfirmDiscard, callbacks.onDismissDiscard)
}

/** Issue key → the scroll target that shows it: top-level key, "line_items" for line paths, "totals" for money totals. */
internal fun issueAnchor(field: String?): String? = when {
    field == null -> null
    field == "line_items" || parseLineField(field) != null -> "line_items"
    field == "subtotal" || field == "tax_total" || field == "total" -> "totals"
    else -> field
}

internal fun Invoice.issuesFor(key: String): List<Issue> = issues.filter { it.field == key }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InvoiceViewContent(
    invoice: Invoice,
    approving: Boolean,
    fileUrl: String,
    expanded: Boolean,
    callbacks: DetailCallbacks,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val anchors = remember { mutableMapOf<String, BringIntoViewRequester>() }
    fun anchor(key: String): BringIntoViewRequester = anchors.getOrPut(key) { BringIntoViewRequester() }
    val onIssueClick: (Issue) -> Unit = { issue ->
        issueAnchor(issue.field)?.let { k -> scope.launch { anchors[k]?.bringIntoView() } }
    }
    Column(Modifier.fillMaxSize()) {
        if (expanded) {
            ExpandedHeader(invoice, callbacks.onBack)
            if (approving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.weight(1f).fillMaxWidth()) {
                OriginalColumn(invoice, fileUrl, Modifier.weight(0.44f))
                Column(
                    Modifier
                        .weight(0.56f)
                        .fillMaxHeight()
                        .verticalScroll(scroll)
                        .padding(horizontal = 26.dp, vertical = 18.dp),
                ) {
                    IssueSummaryCard(invoice.issues, onIssueClick, fields = invoice.fields)
                    Group("Vendor & invoice") {
                        FieldGrid(invoice, ::anchor)
                    }
                    Group(null, Modifier.bringIntoViewRequester(anchor("line_items"))) {
                        LineItemsTable(
                            invoice.fields.lineItems, invoice.fields.currency, invoice.issues,
                            invoice.fieldConfidence["line_items"], compact = false,
                        )
                    }
                    Box(Modifier.fillMaxWidth().padding(top = Space.md), contentAlignment = Alignment.CenterEnd) {
                        TotalsBlock(
                            invoice.fields, invoice.issues,
                            Modifier.widthIn(max = 420.dp).bringIntoViewRequester(anchor("totals")),
                        )
                    }
                }
            }
            ExpandedActions(invoice, approving, fileUrl, callbacks)
        } else {
            // In the two-pane detail (no back arrow) keep the web header even when the pane is narrow.
            if (callbacks.onBack == null) ExpandedHeader(invoice, null) else CompactHeader(invoice, callbacks.onBack)
            if (approving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(start = Space.lg, end = Space.lg, bottom = Space.sm),
            ) {
                OriginalFileCard(fileUrl, invoice.mimeType, invoice.fileName, expandedLayout = false)
                if (invoice.issues.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    IssueSummaryCard(invoice.issues, onIssueClick, fields = invoice.fields)
                }
                Group("Vendor") {
                    Field(invoice, "vendor_name", "Name", invoice.fields.vendorName, false, ::anchor)
                    Field(invoice, "vendor_gstin", "GSTIN", invoice.fields.vendorGstin, true, ::anchor)
                }
                Group("Invoice") {
                    Field(invoice, "invoice_number", "No.", invoice.fields.invoiceNumber, true, ::anchor)
                    Field(invoice, "invoice_date", "Date", invoice.fields.invoiceDate?.let { formatInvoiceDate(it) }, false, ::anchor)
                    Field(invoice, "currency", "Currency", invoice.fields.currency, false, ::anchor)
                }
                Group(null, Modifier.bringIntoViewRequester(anchor("line_items"))) {
                    LineItemsTable(
                        invoice.fields.lineItems, invoice.fields.currency, invoice.issues,
                        invoice.fieldConfidence["line_items"], compact = true,
                    )
                }
                Group("Totals", Modifier.bringIntoViewRequester(anchor("totals"))) {
                    TotalsBlock(invoice.fields, invoice.issues)
                }
                MetaFooter(invoice, Modifier.padding(top = Space.lg, bottom = Space.sm))
            }
            CompactActions(invoice, approving, callbacks)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Field(
    invoice: Invoice,
    key: String,
    label: String,
    value: String?,
    mono: Boolean,
    anchor: (String) -> BringIntoViewRequester,
    labelWidth: Dp = 88.dp,
    barWidth: Dp = 110.dp,
    modifier: Modifier = Modifier,
) {
    FieldRow(
        label = label,
        value = value,
        confidence = invoice.fieldConfidence[key],
        issues = invoice.issuesFor(key),
        mono = mono,
        labelWidth = labelWidth,
        barWidth = barWidth,
        messageFor = { issueInlineText(it, invoice.fields) },
        modifier = modifier.padding(bottom = 2.dp).bringIntoViewRequester(anchor(key)),
    )
}

/** Web 2-column grid of the header fields (mockup `.fgrid`). */
@Composable
private fun FieldGrid(invoice: Invoice, anchor: (String) -> BringIntoViewRequester) {
    val f = invoice.fields
    val cells: List<@Composable (Modifier) -> Unit> = listOf(
        { m -> Field(invoice, "vendor_name", "Vendor", f.vendorName, false, anchor, 72.dp, 90.dp, m) },
        { m -> Field(invoice, "vendor_gstin", "GSTIN", f.vendorGstin, true, anchor, 72.dp, 90.dp, m) },
        { m -> Field(invoice, "invoice_number", "Invoice no.", f.invoiceNumber, true, anchor, 72.dp, 90.dp, m) },
        { m -> Field(invoice, "invoice_date", "Date", f.invoiceDate?.let { formatInvoiceDate(it) }, false, anchor, 72.dp, 90.dp, m) },
        { m -> Field(invoice, "currency", "Currency", f.currency, false, anchor, 72.dp, 90.dp, m) },
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        cells.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { cell -> cell(Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun Group(title: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = Space.md)) {
        if (title != null) Overline(title, Modifier.padding(bottom = 6.dp))
        content()
    }
}

/** Phone top bar: back, vendor + invoice no. (mono), status chip (mockup frame 3). */
@Composable
private fun CompactHeader(invoice: Invoice, onBack: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = Space.sm, end = Space.lg, top = Space.sm, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface) }
        } else {
            Spacer(Modifier.width(Space.sm))
        }
        Spacer(Modifier.width(Space.xxs))
        Column(Modifier.weight(1f)) {
            Text(
                invoice.fields.vendorName ?: "Unknown vendor",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                invoice.fields.invoiceNumber ?: "—",
                style = AppTypeScale.mono.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(Space.sm))
        DetailStatusChip(invoice.status)
    }
}

/** Web header (mockup `.dhead`): vendor 22 sp, "BOS-0087 · 01 Dec 2026 · uploaded 22 Dec 2026, 09:41 UTC", big chip. */
@Composable
private fun ExpandedHeader(invoice: Invoice, onBack: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .bottomBorder()
            .padding(start = if (onBack != null) Space.md else 28.dp, end = 28.dp, top = 20.dp, bottom = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface) }
            Spacer(Modifier.width(Space.xs))
        }
        Column(Modifier.weight(1f)) {
            Text(
                invoice.fields.vendorName ?: "Unknown vendor",
                style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.3).sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val sub = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
                Text(invoice.fields.invoiceNumber ?: "—", style = AppTypeScale.mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    " · ${formatInvoiceDate(invoice.fields.invoiceDate)} · uploaded ${formatTimestamp(invoice.createdAt)}",
                    style = sub,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(Space.lg))
        DetailStatusChip(invoice.status, large = true)
    }
}

/** Web left column (mockup `.imgcol`): "ORIGINAL", the file, "name · mime" and "model · latency". */
@Composable
internal fun OriginalColumn(invoice: Invoice, fileUrl: String, modifier: Modifier) {
    Column(
        modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .endBorder()
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Overline("Original")
        OriginalFileCard(fileUrl, invoice.mimeType, invoice.fileName, expandedLayout = true, modifier = Modifier.weight(1f).fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val meta = MaterialTheme.typography.bodySmall
            Text(
                "${invoice.fileName} · ${invoice.mimeType}",
                Modifier.weight(1f),
                style = meta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(Space.sm))
            Text(invoice.model, style = AppTypeScale.mono.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(" · ${formatLatency(invoice.latencyMs.toDouble())}", style = meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Phone footer: file name, model (mono), latency, created_at. */
@Composable
private fun MetaFooter(invoice: Invoice, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth().padding(horizontal = Space.xxs)) {
        Text(invoice.fileName, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(invoice.model, style = AppTypeScale.mono.copy(fontSize = 12.sp), color = color)
            Text(" · ${formatLatency(invoice.latencyMs.toDouble())} · ${formatTimestamp(invoice.createdAt)}", style = style, color = color)
        }
    }
}

/** Sticky phone action bar (mockup `.actions`): Edit (outlined) + Approve (filled), or the approved note. */
@Composable
private fun CompactActions(invoice: Invoice, approving: Boolean, callbacks: DetailCallbacks) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .topBorder()
            .padding(start = Space.lg, end = Space.lg, top = Space.md, bottom = 18.dp),
    ) {
        if (invoice.status == InvoiceStatus.Approved) {
            ApprovedNote(invoice, Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedActionButton("Edit", AppIcons.Edit, callbacks.onEdit, enabled = !approving, modifier = Modifier.weight(1f))
                FilledActionButton("Approve", AppIcons.CheckCircle, callbacks.onApprove, enabled = !approving, modifier = Modifier.weight(1.3f))
            }
        }
    }
}

/** Web action row (mockup `.webactions`): Open original (left, muted), Edit fields, Approve. */
@Composable
private fun ExpandedActions(invoice: Invoice, approving: Boolean, fileUrl: String, callbacks: DetailCallbacks) {
    val uriHandler = LocalUriHandler.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .topBorder()
            .padding(horizontal = 28.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = { try { uriHandler.openUri(fileUrl) } catch (_: Throwable) { } },
            shape = MaterialTheme.shapes.medium,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            modifier = Modifier.height(46.dp),
        ) { Text("Open original") }
        Spacer(Modifier.weight(1f))
        if (invoice.status == InvoiceStatus.Approved) {
            ApprovedNote(invoice)
        } else {
            OutlinedActionButton("Edit fields", AppIcons.Edit, callbacks.onEdit, enabled = !approving, horizontalPadding = 20.dp)
            FilledActionButton("Approve", AppIcons.CheckCircle, callbacks.onApprove, enabled = !approving, horizontalPadding = 20.dp)
        }
    }
}

/** "Approved by you · 22 Dec 2026, 10:02 UTC" (from approved_at). */
@Composable
private fun ApprovedNote(invoice: Invoice, modifier: Modifier = Modifier) {
    val c = AppTheme.extended.approved
    Row(
        modifier.height(46.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(AppIcons.CheckCircle, contentDescription = null, tint = c.fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Space.sm))
        Text(
            "Approved by you" + (invoice.approvedAt?.let { " · ${formatTimestamp(it)}" } ?: ""),
            style = MaterialTheme.typography.labelLarge,
            color = c.fg,
        )
    }
}

@Composable
internal fun OutlinedActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    horizontalPadding: Dp = Space.lg,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.primary),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = horizontalPadding),
        modifier = modifier.height(46.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(Space.sm))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun FilledActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    horizontalPadding: Dp = Space.lg,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = horizontalPadding),
        modifier = modifier.height(46.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(Space.sm))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun Modifier.topBorder(): Modifier {
    val c = MaterialTheme.colorScheme.outlineVariant
    return drawBehind { drawLine(c, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
}

@Composable
internal fun Modifier.bottomBorder(): Modifier {
    val c = MaterialTheme.colorScheme.outlineVariant
    return drawBehind { drawLine(c, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
}

@Composable
internal fun Modifier.endBorder(): Modifier {
    val c = MaterialTheme.colorScheme.outlineVariant
    return drawBehind { drawLine(c, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) }
}
