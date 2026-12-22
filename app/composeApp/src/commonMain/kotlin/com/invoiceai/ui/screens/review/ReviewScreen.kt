package com.invoiceai.ui.screens.review

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.invoiceai.data.model.Invoice
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.di.AppContainer
import com.invoiceai.domain.format.formatInvoiceDate
import com.invoiceai.domain.format.formatPercent
import com.invoiceai.navigation.AppTopBar
import com.invoiceai.platform.PlatformBackHandler
import com.invoiceai.navigation.LocalWindowClass
import com.invoiceai.navigation.WindowClass
import com.invoiceai.navigation.screenPadding
import com.invoiceai.ui.components.AppSnackbarHost
import com.invoiceai.ui.components.CenteredBox
import com.invoiceai.ui.components.CollectUiEvents
import com.invoiceai.ui.components.EmptyState
import com.invoiceai.ui.components.ErrorState
import com.invoiceai.ui.components.InvoiceListItem
import com.invoiceai.ui.components.ListDetailLayout
import com.invoiceai.ui.components.issueSummaryText
import com.invoiceai.ui.components.ListItemStyle
import com.invoiceai.ui.components.ListSkeleton
import com.invoiceai.ui.components.MoneyText
import com.invoiceai.ui.components.SkeletonBox
import com.invoiceai.ui.components.StatusChip
import com.invoiceai.ui.screens.detail.InvoiceDetailPane
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale

/** Review queue route (frontend-design 3.6). */
@Composable
fun ReviewScreen(
    container: AppContainer,
    onOpenInvoice: (String) -> Unit,
    onOpenNeedsReviewList: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm = viewModel { ReviewViewModel(container.repository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val health by container.appStatus.health.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val expanded = LocalWindowClass.current == WindowClass.Expanded
    LaunchedEffect(vm) { vm.onShown() }
    CollectUiEvents(vm.events, snackbar)
    // Two-pane: system back clears the selection first (frontend-design 2.2). PlatformBackHandler is FE-3's.
    PlatformBackHandler(enabled = expanded && state.selectedId != null) { vm.select(null) }

    ReviewContent(
        state = state,
        demoMode = health?.demoMode == true,
        snackbar = snackbar,
        onRefresh = {
            vm.refresh()
            container.appStatus.refresh()
        },
        onRowClick = { id -> if (expanded) vm.select(id) else onOpenInvoice(id) },
        onOpenNeedsReviewList = onOpenNeedsReviewList,
        onOpenSettings = onOpenSettings,
        detail = { id ->
            InvoiceDetailPane(id, container, onChanged = {
                vm.onDetailChanged()
                container.appStatus.refresh()
            })
        },
    )
}

private fun openText(n: Int) = "$n open"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewContent(
    state: ReviewUiState,
    demoMode: Boolean,
    snackbar: SnackbarHostState,
    onRefresh: () -> Unit,
    onRowClick: (String) -> Unit,
    onOpenNeedsReviewList: () -> Unit,
    onOpenSettings: () -> Unit,
    detail: @Composable (String) -> Unit,
) {
    val windowClass = LocalWindowClass.current
    val expanded = windowClass == WindowClass.Expanded
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (!expanded) {
                AppTopBar(
                    title = "Review queue",
                    demoMode = demoMode,
                    actions = {
                        if (windowClass != WindowClass.Compact) {
                            IconButton(onClick = onRefresh) {
                                Icon(AppIcons.Refresh, contentDescription = "Refresh", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                )
            }
        },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (expanded) {
                ListDetailLayout(
                    list = { ReviewPane(state, onRefresh, onRowClick, onOpenNeedsReviewList, onOpenSettings) },
                    detail = {
                        val id = state.selectedId
                        val queueEmpty = !state.isLoading && state.error == null && state.items.isEmpty()
                        if (id == null) {
                            // An empty queue already says "All caught up" in the list pane: keep the detail pane blank.
                            if (!queueEmpty) {
                                CenteredBox {
                                    EmptyState(
                                        icon = AppIcons.Inbox,
                                        title = "Select an invoice",
                                        body = "Pick one from the queue, fix its fields, then approve.",
                                    )
                                }
                            }
                        } else {
                            key(id) { detail(id) }
                        }
                    },
                )
            } else {
                val hPad = windowClass.screenPadding
                val body: @Composable () -> Unit = {
                    ReviewCards(state, hPad, onRefresh, onRowClick, onOpenNeedsReviewList, onOpenSettings)
                }
                if (windowClass == WindowClass.Compact) {
                    PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { body() }
                } else {
                    Box(Modifier.fillMaxSize()) {
                        body()
                        if (state.isRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                    }
                }
            }
        }
    }
}

/** Phone / Medium: "3 open · oldest first" + ReviewCards (mockup frame 5). */
@Composable
private fun ReviewCards(
    state: ReviewUiState,
    hPad: androidx.compose.ui.unit.Dp,
    onRetry: () -> Unit,
    onRowClick: (String) -> Unit,
    onOpenNeedsReviewList: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    when {
        state.isLoading -> Column(Modifier.padding(horizontal = hPad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { SkeletonBox(Modifier.fillMaxWidth().height(140.dp)) }
        }
        state.error != null -> CenteredBox { ErrorState(state.error, onRetry, onOpenSettings = onOpenSettings) }
        state.items.isEmpty() -> CenteredBox { AllCaughtUp() }
        else -> LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = hPad, end = hPad, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "sub") {
                Text(
                    "${openText(state.items.size)} · oldest first",
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.items, key = { it.id }) { inv ->
                ReviewCard(inv, onClick = { onRowClick(inv.id) }, modifier = Modifier.widthIn(max = 720.dp).animateItem())
            }
            if (state.truncated) item(key = "truncated") { TruncatedFooter(onOpenNeedsReviewList) }
        }
    }
}

/** Expanded list pane (mockup web frame): header with "3 open" chip, rows, selection. */
@Composable
private fun ReviewPane(
    state: ReviewUiState,
    onRefresh: () -> Unit,
    onRowClick: (String) -> Unit,
    onOpenNeedsReviewList: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Review queue", style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.3).sp))
                if (!state.isLoading && state.error == null) OpenCountChip(state.items.size)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onRefresh) {
                    Icon(AppIcons.Refresh, contentDescription = "Refresh", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Oldest first · fix fields, then approve",
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.isRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        when {
            state.isLoading -> ListSkeleton(rows = 6, horizontalPadding = 20.dp)
            state.error != null -> CenteredBox { ErrorState(state.error, onRefresh, onOpenSettings = onOpenSettings) }
            state.items.isEmpty() -> CenteredBox { AllCaughtUp() }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(state.items, key = { it.id }) { inv ->
                    InvoiceListItem(
                        invoice = inv,
                        selected = inv.id == state.selectedId,
                        onClick = { onRowClick(inv.id) },
                        style = ListItemStyle.Pane,
                        fullDate = false,
                        showStatus = false,
                        modifier = Modifier.animateItem(),
                    )
                }
                if (state.truncated) item(key = "truncated") { TruncatedFooter(onOpenNeedsReviewList) }
            }
        }
    }
}

@Composable
private fun OpenCountChip(n: Int) {
    val c = AppTheme.extended.needsReview
    Text(
        openText(n),
        modifier = Modifier.background(c.bg, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 4.dp),
        color = c.fg,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    )
}

@Composable
private fun TruncatedFooter(onClick: () -> Unit) {
    Text(
        "Showing the $REVIEW_LIMIT newest — see Invoices › Needs review for all",
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun AllCaughtUp() {
    EmptyState(
        icon = AppIcons.CheckCircle,
        title = "All caught up",
        body = "New invoices that fail a check will appear here.",
        iconTint = AppTheme.extended.approved.fg,
        iconBackground = AppTheme.extended.approved.bg,
    )
}

/**
 * Mockup `.rcard`: vendor + number · date, total + Review chip, first two issue messages ("+N more"),
 * weakest-confidence chip ("GSTIN 55%") and "Review ›".
 */
@Composable
fun ReviewCard(invoice: Invoice, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val f = invoice.fields
    val shape = MaterialTheme.shapes.large
    val ext = AppTheme.extended
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .background(MaterialTheme.colorScheme.surface, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(role = Role.Button, onClickLabel = "Review", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    f.vendorName?.takeIf { it.isNotBlank() } ?: invoice.fileName,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildAnnotatedString {
                        val no = f.invoiceNumber?.takeIf { it.isNotBlank() }
                        if (no != null) {
                            withStyle(SpanStyle(fontFamily = AppTypeScale.mono.fontFamily, fontWeight = FontWeight.Medium)) { append(no) }
                        } else {
                            append("No number")
                        }
                        append(" · ")
                        append(formatInvoiceDate(f.invoiceDate ?: invoice.createdAt.take(10)))
                    },
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MoneyText(f.total, f.currency, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                StatusChip(invoice.status, short = true)
            }
        }
        if (invoice.issues.isNotEmpty()) {
            Column(Modifier.padding(top = 9.dp)) {
                invoice.issues.take(2).forEach { issue ->
                    Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(AppIcons.Error, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 1.dp).size(14.dp))
                        Text(issueSummaryText(issue, f), style = MaterialTheme.typography.bodySmall)
                    }
                }
                val more = invoice.issues.size - 2
                if (more > 0) {
                    Text(
                        "+$more more",
                        modifier = Modifier.padding(start = 20.dp, top = 2.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val weakest = weakestField(invoice)
            if (weakest != null) {
                Text(
                    "${weakest.first} ${formatPercent(weakest.second)}",
                    modifier = Modifier.background(ext.issueFill, MaterialTheme.shapes.small).padding(horizontal = 7.dp, vertical = 3.dp),
                    color = ext.confLow,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.sp),
                )
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Review", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp))
                Icon(AppIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            }
        }
    }
}
