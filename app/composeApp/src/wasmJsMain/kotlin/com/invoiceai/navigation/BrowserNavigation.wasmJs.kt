package com.invoiceai.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.ExperimentalBrowserHistoryApi
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.bindToBrowserNavigation
import androidx.navigation.toRoute

/**
 * Browser back/forward + URL fragment (frontend-design 4.3). The fragment is the route's serial name
 * (e.g. `#com.invoiceai.navigation.ReviewRoute`), a valid route string so a reload can navigate to it; back/forward
 * use the history state, not the fragment. Null optional arguments are left out (`InvoicesRoute`, not
 * `InvoicesRoute?status=null`).
 */
@OptIn(ExperimentalBrowserHistoryApi::class)
@Composable
actual fun BindBrowserNavigation(navController: NavHostController) {
    LaunchedEffect(navController) { navController.bindToBrowserNavigation() }
}

/** URL for history.pushState: "#" + route (the library's default form, minus null optional arguments). */
internal fun routeFragment(entry: NavBackStackEntry): String = "#" + routeString(entry)

private fun routeString(entry: NavBackStackEntry): String {
    val dest = entry.destination
    val pattern = dest.route ?: return ""
    val base = pattern.substringBefore('?').substringBefore('/')
    return when {
        dest.hasRoute(InvoicesRoute::class) -> {
            val status = entry.toRoute<InvoicesRoute>().status
            if (status == null) base else "$base?status=${encodeURIComponent(status)}"
        }
        dest.hasRoute(InvoiceRoute::class) -> "$base/${encodeURIComponent(entry.toRoute<InvoiceRoute>().id)}"
        else -> pattern
    }
}

@Suppress("UNUSED_PARAMETER")
private fun encodeURIComponent(s: String): String = js("encodeURIComponent(s)")
