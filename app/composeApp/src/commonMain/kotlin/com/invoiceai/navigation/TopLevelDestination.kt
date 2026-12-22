package com.invoiceai.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import com.invoiceai.ui.theme.AppIcons
import kotlin.reflect.KClass

/** Bottom bar (phone) / navigation rail (wide) destinations, frontend-design 2.1. */
enum class TopLevelDestination(
    val label: String,
    val icon: ImageVector,
    val routeClass: KClass<*>,
) {
    Home("Home", AppIcons.Home, HomeRoute::class),
    Invoices("Invoices", AppIcons.List, InvoicesRoute::class),
    Review("Review", AppIcons.Inbox, ReviewRoute::class),
    Settings("Settings", AppIcons.Settings, SettingsRoute::class),
    ;

    val route: Any
        get() = when (this) {
            Home -> HomeRoute
            Invoices -> InvoicesRoute()
            Review -> ReviewRoute
            Settings -> SettingsRoute
        }
}

fun NavDestination?.isTopLevel(dest: TopLevelDestination): Boolean =
    this?.hierarchy?.any { it.hasRoute(dest.routeClass) } == true

fun NavDestination?.isRoute(cls: KClass<*>): Boolean = this?.hierarchy?.any { it.hasRoute(cls) } == true

/**
 * Top-level navigation: single top, save/restore each tab's state (frontend-design 4.3).
 *
 * Overlay screens (Upload, invoice detail) are popped before the current tab is saved, so they never end up in a
 * tab's saved stack: re-selecting that tab later shows its root (e.g. Settings -> Upload -> Home -> Settings lands
 * on Settings, not Upload). The tab's own state (filters, scroll) is still saved and restored.
 */
fun NavHostController.navigateTopLevel(route: Any, restore: Boolean = true) {
    while (previousBackStackEntry != null && !currentBackStackEntry?.destination.isOnTopLevel()) {
        if (!popBackStack()) break
    }
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = restore
    }
}

private fun NavDestination?.isOnTopLevel(): Boolean = TopLevelDestination.entries.any { isTopLevel(it) }
