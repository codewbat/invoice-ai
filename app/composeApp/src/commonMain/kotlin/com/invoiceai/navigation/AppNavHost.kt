package com.invoiceai.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.di.AppContainer
import com.invoiceai.ui.screens.detail.InvoiceDetailScreen
import com.invoiceai.ui.screens.home.HomeScreen
import com.invoiceai.ui.screens.invoices.InvoicesScreen
import com.invoiceai.ui.screens.review.ReviewScreen
import com.invoiceai.ui.screens.settings.SettingsScreen
import com.invoiceai.ui.screens.upload.UploadScreen

/** Frozen signature (frontend-design 8): adaptive chrome + type-safe NavHost. */
@Composable
fun AppNavHost(container: AppContainer) {
    val navController = rememberNavController()
    BindBrowserNavigation(navController)
    val backStack by navController.currentBackStackEntryAsState()

    val openInvoice: (String) -> Unit = { id -> navController.navigate(InvoiceRoute(id)) { launchSingleTop = true } }
    val openUpload: () -> Unit = { navController.navigate(UploadRoute) { launchSingleTop = true } }
    val openSettings: () -> Unit = { navController.navigateTopLevel(SettingsRoute) }
    // A count card / "See all" opens the Invoices tab with that filter (a fresh entry, not the saved one).
    val openInvoices: (InvoiceStatus?) -> Unit = { status ->
        navController.navigate(InvoicesRoute(status?.wire ?: InvoicesRoute.ALL)) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = false }
            launchSingleTop = false
        }
    }

    AppScaffold(
        container = container,
        currentDestination = backStack?.destination,
        onNavigate = { dest -> navController.navigateTopLevel(dest.route) },
        onUpload = openUpload,
    ) {
        NavHost(navController, startDestination = HomeRoute) {
            composable<HomeRoute> {
                HomeScreen(
                    container = container,
                    onOpenInvoice = openInvoice,
                    onOpenInvoices = openInvoices,
                    onOpenReview = { navController.navigateTopLevel(ReviewRoute) },
                    onUpload = openUpload,
                    onOpenSettings = openSettings,
                )
            }
            composable<InvoicesRoute> { entry ->
                InvoicesScreen(
                    container = container,
                    initialStatus = entry.toRoute<InvoicesRoute>().status.takeIf { it != InvoicesRoute.ALL },
                    onOpenInvoice = openInvoice,
                    onUpload = openUpload,
                    onOpenSettings = openSettings,
                )
            }
            composable<ReviewRoute> {
                ReviewScreen(
                    container = container,
                    onOpenInvoice = openInvoice,
                    onOpenNeedsReviewList = { openInvoices(InvoiceStatus.NeedsReview) },
                    onOpenSettings = openSettings,
                )
            }
            composable<SettingsRoute> { SettingsScreen(container) }
            composable<UploadRoute> {
                UploadScreen(
                    container = container,
                    onUploaded = { id ->
                        navController.navigate(InvoiceRoute(id)) { popUpTo<UploadRoute> { inclusive = true } }
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable<InvoiceRoute> { entry ->
                InvoiceDetailScreen(entry.toRoute<InvoiceRoute>().id, container, onBack = { navController.popBackStack() })
            }
        }
    }
}
