package com.invoiceai.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.di.AppContainer
import com.invoiceai.domain.format.formatInvoiceDate
import com.invoiceai.domain.todayUtcIso
import com.invoiceai.navigation.AppTopBar
import com.invoiceai.navigation.LocalWindowClass
import com.invoiceai.navigation.UploadFab
import com.invoiceai.navigation.WindowClass
import com.invoiceai.navigation.screenPadding
import com.invoiceai.ui.components.AppSnackbarHost
import com.invoiceai.ui.components.CollectUiEvents
import com.invoiceai.ui.components.EmptyState
import com.invoiceai.ui.components.ErrorState
import com.invoiceai.ui.components.EvalCard
import com.invoiceai.ui.components.ExportExcelButton
import com.invoiceai.ui.components.InvoiceListItem
import com.invoiceai.ui.components.KpiHeroCard
import com.invoiceai.ui.components.ListSkeleton
import com.invoiceai.ui.components.SectionOverline
import com.invoiceai.ui.components.ReviewCallout
import com.invoiceai.ui.components.SkeletonBox
import com.invoiceai.ui.components.StatusCountCard
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.Dimens

/** Home / Dashboard route (frontend-design 3.1). */
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenInvoice: (String) -> Unit,
    onOpenInvoices: (InvoiceStatus?) -> Unit,
    onOpenReview: () -> Unit,
    onUpload: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val vm = viewModel { HomeViewModel(container.repository) { status -> container.exportInvoices(status) } }
    val state by vm.state.collectAsStateWithLifecycle()
    val health by container.appStatus.health.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.onShown() }
    CollectUiEvents(vm.events, snackbar)
    HomeContent(
        state = state,
        demoMode = health?.demoMode == true,
        today = formatInvoiceDate(todayUtcIso()),
        snackbar = snackbar,
        onRefresh = {
            vm.refresh()
            container.appStatus.refresh()
        },
        onExport = vm::export,
        onOpenInvoice = onOpenInvoice,
        onOpenInvoices = onOpenInvoices,
        onOpenReview = onOpenReview,
        onUpload = onUpload,
        onOpenSettings = onOpenSettings,
    )
}

/** Stateless dashboard (previewable with SampleData.stats / SampleData.invoices). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    state: HomeUiState,
    demoMode: Boolean,
    today: String,
    snackbar: SnackbarHostState,
    onRefresh: () -> Unit,
    onExport: () -> Unit,
    onOpenInvoice: (String) -> Unit,
    onOpenInvoices: (InvoiceStatus?) -> Unit,
    onOpenReview: () -> Unit,
    onUpload: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val windowClass = LocalWindowClass.current
    val compact = windowClass == WindowClass.Compact
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            // Wide: the top bar shares the body's centred max-width column and horizontal padding, so the
            // "InvoiceAI" title lines up with "Overview · date" (AppTopBar itself pads 16 dp start / 8 dp end).
            val hPad = windowClass.screenPadding
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            AppTopBar(
                modifier = if (compact) Modifier else Modifier
                    .widthIn(max = Dimens.maxContentWidth)
                    .padding(start = hPad - 16.dp, end = hPad - 8.dp),
                title = "InvoiceAI",
                demoMode = demoMode,
                actions = {
                    if (!compact) {
                        ExportExcelButton(state.exporting, state.exportEnabled, onExport)
                    }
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
            val body: @Composable () -> Unit = {
                HomeBody(state, today, compact, windowClass, onExport, onOpenInvoice, onOpenInvoices, onOpenReview, onUpload, onRefresh, onOpenSettings)
            }
            if (compact) {
                PullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { body() }
            } else {
                body()
                if (state.isRefreshing) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }
}

@Composable
private fun HomeBody(
    state: HomeUiState,
    today: String,
    compact: Boolean,
    windowClass: WindowClass,
    onExport: () -> Unit,
    onOpenInvoice: (String) -> Unit,
    onOpenInvoices: (InvoiceStatus?) -> Unit,
    onOpenReview: () -> Unit,
    onUpload: () -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val hPad = windowClass.screenPadding
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.widthIn(max = Dimens.maxContentWidth).fillMaxWidth().padding(horizontal = hPad).padding(bottom = 96.dp),
        ) {
            // Subtitle row: "Overview · 22 Dec 2026" + compact Export button (phone; wide has it in the top bar).
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Overview · $today",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (compact) ExportExcelButton(state.exporting, state.exportEnabled, onExport, compact = true)
            }
            val stats = state.stats
            when {
                state.isLoading && stats == null -> HomeSkeleton()
                state.error != null && stats == null -> ErrorState(state.error, onRetry, onOpenSettings = onOpenSettings)
                stats != null -> {
                    if (compact) {
                        Overview(state, onOpenInvoices, onOpenReview, onUpload)
                        Spacer(Modifier.height(10.dp))
                        EvalCard(stats.latestEval, stats.avgLatencyMs)
                        if (!state.isEmpty) Recent(state, onOpenInvoice, onOpenInvoices)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            Column(Modifier.weight(1f)) {
                                Overview(state, onOpenInvoices, onOpenReview, onUpload)
                                Spacer(Modifier.height(10.dp))
                                EvalCard(stats.latestEval, stats.avgLatencyMs)
                            }
                            if (!state.isEmpty) {
                                Column(Modifier.weight(1f)) { Recent(state, onOpenInvoice, onOpenInvoices, topMargin = 0) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Overview(
    state: HomeUiState,
    onOpenInvoices: (InvoiceStatus?) -> Unit,
    onOpenReview: () -> Unit,
    onUpload: () -> Unit,
) {
    val stats = state.stats ?: return
    KpiHeroCard(remember(stats) { stats.forHero() })
    if (state.isEmpty) {
        Spacer(Modifier.height(10.dp))
        val shape = MaterialTheme.shapes.large
        EmptyState(
            icon = AppIcons.Description,
            title = "No invoices yet — upload your first one",
            body = "PNG, JPG, WEBP or PDF · max 10 MB",
            actionLabel = "Upload",
            actionIcon = AppIcons.Upload,
            onAction = onUpload,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surface, shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        )
        return
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusCountCard(InvoiceStatus.AutoApproved, stats.byStatus.autoApproved, { onOpenInvoices(InvoiceStatus.AutoApproved) }, Modifier.weight(1f))
        StatusCountCard(InvoiceStatus.NeedsReview, stats.byStatus.needsReview, { onOpenInvoices(InvoiceStatus.NeedsReview) }, Modifier.weight(1f))
        StatusCountCard(InvoiceStatus.Approved, stats.byStatus.approved, { onOpenInvoices(InvoiceStatus.Approved) }, Modifier.weight(1f))
    }
    if (stats.byStatus.needsReview > 0) {
        Spacer(Modifier.height(10.dp))
        ReviewCallout(stats.byStatus.needsReview, onOpenReview)
    }
}

@Composable
private fun Recent(
    state: HomeUiState,
    onOpenInvoice: (String) -> Unit,
    onOpenInvoices: (InvoiceStatus?) -> Unit,
    topMargin: Int = 16,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = topMargin.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionOverline("Recent")
        Text(
            "See all",
            modifier = Modifier.clickable(role = Role.Button) { onOpenInvoices(null) }.padding(4.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            color = MaterialTheme.colorScheme.primary,
        )
    }
    state.recent.forEachIndexed { i, inv ->
        InvoiceListItem(
            invoice = inv,
            selected = false,
            onClick = { onOpenInvoice(inv.id) },
            fullDate = false,
            showIssueCount = false,
            showDivider = i < state.recent.lastIndex,
        )
    }
}

/** Skeleton of hero + 3 cards + 3 rows (frontend-design 3.1). */
@Composable
private fun HomeSkeleton() {
    SkeletonBox(Modifier.fillMaxWidth().height(116.dp))
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { SkeletonBox(Modifier.weight(1f).height(84.dp)) }
    }
    Spacer(Modifier.height(16.dp))
    ListSkeleton(rows = 3)
    Spacer(Modifier.size(1.dp))
}
