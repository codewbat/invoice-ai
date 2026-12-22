package com.invoiceai.ui.screens.invoices

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.di.AppContainer
import com.invoiceai.navigation.AppTopBar
import com.invoiceai.platform.PlatformBackHandler
import com.invoiceai.navigation.LocalWindowClass
import com.invoiceai.navigation.UploadFab
import com.invoiceai.navigation.WindowClass
import com.invoiceai.navigation.screenPadding
import com.invoiceai.ui.components.AppSnackbarHost
import com.invoiceai.ui.components.CenteredBox
import com.invoiceai.ui.components.CollectUiEvents
import com.invoiceai.ui.components.EmptyState
import com.invoiceai.ui.components.ErrorState
import com.invoiceai.ui.components.ExportExcelButton
import com.invoiceai.ui.components.ExportExcelIconButton
import com.invoiceai.ui.components.InvoiceListItem
import com.invoiceai.ui.components.ListDetailLayout
import com.invoiceai.ui.components.ListItemStyle
import com.invoiceai.ui.components.ListSkeleton
import com.invoiceai.ui.screens.detail.InvoiceDetailPane
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme

/** Invoices list route (frontend-design 3.2). [initialStatus] = `InvoicesRoute.status`. */
@Composable
fun InvoicesScreen(
    container: AppContainer,
    initialStatus: String?,
    onOpenInvoice: (String) -> Unit,
    onUpload: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm = viewModel {
        InvoicesViewModel(container.repository, { status -> container.exportInvoices(status) }, filterFromRoute(initialStatus))
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val health by container.appStatus.health.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val expanded = LocalWindowClass.current == WindowClass.Expanded
    LaunchedEffect(vm) { vm.onShown() }
    CollectUiEvents(vm.events, snackbar)
    // Two-pane: system back clears the selection first (frontend-design 2.2). PlatformBackHandler is FE-3's.
    PlatformBackHandler(enabled = expanded && state.selectedId != null) { vm.select(null) }

    InvoicesContent(
        state = state,
        demoMode = health?.demoMode == true,
        snackbar = snackbar,
        onFilter = vm::setFilter,
        onRefresh = {
            vm.refresh()
            container.appStatus.refresh()
        },
        onRetry = vm::retry,
        onLoadMore = vm::loadMore,
        onExport = vm::export,
        onRowClick = { id -> if (expanded) vm.select(id) else onOpenInvoice(id) },
        onUpload = onUpload,
        onOpenSettings = onOpenSettings,
        detail = { id ->
            InvoiceDetailPane(id, container, onChanged = {
                vm.refresh()
                container.appStatus.refresh()
            })
        },
    )
}

/** Stateless list (previewable). [detail] renders the selected invoice in the Expanded two-pane layout. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicesContent(
    state: InvoicesUiState,
    demoMode: Boolean,
    snackbar: SnackbarHostState,
    onFilter: (InvoiceStatus?) -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onExport: () -> Unit,
    onRowClick: (String) -> Unit,
    onUpload: () -> Unit,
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
                    title = "Invoices",
                    demoMode = demoMode,
                    actions = {
                        ExportExcelIconButton(state.exporting, state.exportEnabled, onExport)
                        IconButton(onClick = onRefresh) {
                            Icon(AppIcons.Refresh, contentDescription = "Refresh", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
        },
        floatingActionButton = { UploadFab(onUpload) },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (expanded) {
                ListDetailLayout(
                    list = {
                        Column(Modifier.fillMaxSize()) {
                            PaneHeader(state, onExport, onRefresh)
                            FilterChips(state.filter, onFilter, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
                            ListBody(state, ListItemStyle.Pane, onRetry, onLoadMore, onRowClick, onUpload, onOpenSettings, horizontalPadding = 0.dp)
                        }
                    },
                    detail = {
                        val id = state.selectedId
                        if (id == null) {
                            CenteredBox {
                                EmptyState(
                                    icon = AppIcons.Description,
                                    title = "Select an invoice",
                                    body = "Pick one from the list to see its fields, issues and the original file.",
                                )
                            }
                        } else {
                            key(id) { detail(id) }
                        }
                    },
                )
            } else {
                val hPad = windowClass.screenPadding
                Column(Modifier.fillMaxSize()) {
                    FilterChips(state.filter, onFilter, Modifier.padding(start = hPad, end = hPad, bottom = 10.dp))
                    if (windowClass == WindowClass.Compact) {
                        PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                            ListBody(state, ListItemStyle.Phone, onRetry, onLoadMore, onRowClick, onUpload, onOpenSettings, hPad)
                        }
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            ListBody(state, ListItemStyle.Phone, onRetry, onLoadMore, onRowClick, onUpload, onOpenSettings, hPad)
                            if (state.isRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                        }
                    }
                }
            }
        }
    }
}

/** Mockup `.listpane .hd`: 22 sp title, compact Export to Excel button, refresh. */
@Composable
private fun PaneHeader(state: InvoicesUiState, onExport: () -> Unit, onRefresh: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Invoices",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.3).sp),
            )
            ExportExcelButton(state.exporting, state.exportEnabled, onExport, compact = true)
            IconButton(onClick = onRefresh) {
                Icon(AppIcons.Refresh, contentDescription = "Refresh", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.isRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
    }
}

/** Single-select filter chips: All · Needs review · Auto · Approved (mockup `.fchip`). */
@Composable
fun FilterChips(selected: InvoiceStatus?, onSelect: (InvoiceStatus?) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FILTERS.forEach { f ->
            val on = f == selected
            FilterChip(
                selected = on,
                onClick = { onSelect(f) },
                label = {
                    Text(
                        filterLabel(f),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            letterSpacing = 0.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                    )
                },
                shape = MaterialTheme.shapes.small,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = on,
                    borderColor = MaterialTheme.colorScheme.outline,
                    selectedBorderColor = Color.Transparent,
                    borderWidth = 1.dp,
                    selectedBorderWidth = 0.dp,
                ),
            )
        }
    }
}

@Composable
private fun ListBody(
    state: InvoicesUiState,
    style: ListItemStyle,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRowClick: (String) -> Unit,
    onUpload: () -> Unit,
    onOpenSettings: () -> Unit,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    when {
        state.isLoading -> ListSkeleton(rows = 6, horizontalPadding = if (style == ListItemStyle.Pane) 20.dp else horizontalPadding)
        state.error != null -> CenteredBox { ErrorState(state.error, onRetry, onOpenSettings = onOpenSettings) }
        state.items.isEmpty() -> CenteredBox { EmptyForFilter(state.filter, onUpload) }
        else -> LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, bottom = 96.dp),
        ) {
            itemsIndexed(state.items, key = { _, inv -> inv.id }) { i, inv ->
                InvoiceListItem(
                    invoice = inv,
                    selected = inv.id == state.selectedId,
                    onClick = { onRowClick(inv.id) },
                    style = style,
                    fullDate = style == ListItemStyle.Phone,
                    showDivider = i < state.items.lastIndex || state.canLoadMore,
                    modifier = Modifier.animateItem(),
                )
            }
            if (state.canLoadMore) {
                item(key = "load-more") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        OutlinedButton(onClick = onLoadMore, enabled = !state.isLoadingMore, shape = MaterialTheme.shapes.medium) {
                            if (state.isLoadingMore) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Load more")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyForFilter(filter: InvoiceStatus?, onUpload: () -> Unit) {
    when (filter) {
        InvoiceStatus.NeedsReview -> EmptyState(
            icon = AppIcons.CheckCircle,
            title = "Nothing to review. Nice.",
            body = "Invoices that fail a check will show up here.",
            iconTint = AppTheme.extended.approved.fg,
            iconBackground = AppTheme.extended.approved.bg,
        )
        InvoiceStatus.AutoApproved -> EmptyState(
            icon = AppIcons.AutoAwesome,
            title = "No auto-approved invoices",
            body = "Invoices that pass every check on upload appear here.",
        )
        InvoiceStatus.Approved -> EmptyState(
            icon = AppIcons.CheckCircle,
            title = "No approved invoices yet",
            body = "Invoices you approve after review appear here.",
        )
        else -> EmptyState(
            icon = AppIcons.Description,
            title = "No invoices yet",
            body = "Upload a PNG, JPG, WEBP or PDF invoice to get started.",
            actionLabel = "Upload",
            actionIcon = AppIcons.Upload,
            onAction = onUpload,
        )
    }
}
