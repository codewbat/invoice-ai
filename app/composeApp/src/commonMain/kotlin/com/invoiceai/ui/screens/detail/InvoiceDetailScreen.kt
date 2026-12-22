package com.invoiceai.ui.screens.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.invoiceai.di.AppContainer
import com.invoiceai.platform.PlatformBackHandler
import com.invoiceai.ui.theme.Dimens

/** Phone route `InvoiceRoute(id)`. Frozen signature (frontend-design 8). */
@Composable
fun InvoiceDetailScreen(id: String, container: AppContainer, onBack: () -> Unit) {
    key(id) {
        val snackbar = remember { SnackbarHostState() }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = 76.dp)) },
            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
        ) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                DetailHost(
                    id = id,
                    container = container,
                    expanded = maxWidth >= Dimens.expandedBreakpoint,
                    onBack = onBack,
                    snackbar = snackbar,
                    onChanged = {},
                )
            }
        }
    }
}

/**
 * Two-pane detail (FE-2's list-detail layout), no back arrow. Frozen signature (frontend-design 8).
 * Keyed by [id] with its own ViewModel key, so switching the selection never reuses another invoice's VM.
 * The two-column layout is used from 600 dp up (the pane beside a 400 dp list is narrower than 840 dp).
 */
@Composable
fun InvoiceDetailPane(id: String, container: AppContainer, onChanged: () -> Unit) {
    key(id) {
        val snackbar = remember { SnackbarHostState() }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            DetailHost(
                id = id,
                container = container,
                expanded = maxWidth >= Dimens.compactBreakpoint,
                onBack = null,
                snackbar = snackbar,
                onChanged = onChanged,
            )
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
        }
    }
}

@Composable
private fun DetailHost(
    id: String,
    container: AppContainer,
    expanded: Boolean,
    onBack: (() -> Unit)?,
    snackbar: SnackbarHostState,
    onChanged: () -> Unit,
) {
    val vm = viewModel(key = "invoice-detail-$id") { InvoiceDetailViewModel(id, container.repository) }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val baseUrl by container.baseUrl.collectAsStateWithLifecycle()
    val currentOnChanged by rememberUpdatedState(onChanged)

    LaunchedEffect(vm) {
        vm.events.collect { e ->
            when (e) {
                DetailEvent.Changed -> {
                    container.appStatus.refresh()
                    currentOnChanged()
                }
                is DetailEvent.Snackbar -> snackbar.showSnackbar(e.message)
            }
        }
    }

    // Back in edit mode closes the editor first (asks before discarding changes).
    PlatformBackHandler(enabled = state.edit != null) { vm.requestCloseEdit() }

    val fileUrl = remember(baseUrl, id) { container.repository.fileUrl(id) }
    val callbacks = remember(vm, onBack) {
        DetailCallbacks(
            onBack = onBack,
            onRetry = vm::load,
            onEdit = vm::startEdit,
            onApprove = vm::approve,
            onConfirmApprove = vm::confirmApprove,
            onDismissApprove = vm::dismissApprove,
            onCloseEdit = vm::requestCloseEdit,
            onConfirmDiscard = vm::confirmDiscard,
            onDismissDiscard = vm::dismissDiscard,
            onSave = vm::save,
            onSaveAndApprove = vm::saveAndApprove,
            onDraftChange = vm::updateDraft,
            onLineChange = vm::updateLine,
            onAddLine = vm::addLine,
            onRemoveLine = vm::removeLine,
        )
    }
    Box(Modifier.fillMaxSize()) {
        InvoiceDetailContent(state, fileUrl, expanded, callbacks)
    }
}
