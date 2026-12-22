package com.invoiceai.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.ExperimentalBrowserHistoryApi
import androidx.navigation.NavHostController
import androidx.navigation.bindToBrowserNavigation

/**
 * Browser back/forward + URL fragment (frontend-design 4.3). Uses the default fragment (the route's serial name,
 * e.g. `#com.invoiceai.navigation.ReviewRoute`): with a custom getBackStackEntryRoute the library no longer
 * navigates to the URL fragment on page load, so deep links / reloads would land on Home.
 * Routes have no null arguments, so no `?status=null` appears (see [InvoicesRoute]).
 */
@OptIn(ExperimentalBrowserHistoryApi::class)
@Composable
actual fun BindBrowserNavigation(navController: NavHostController) {
    LaunchedEffect(navController) { navController.bindToBrowserNavigation() }
}
