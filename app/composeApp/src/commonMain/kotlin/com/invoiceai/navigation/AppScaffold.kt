package com.invoiceai.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import com.invoiceai.di.AppContainer
import com.invoiceai.ui.components.DemoBadgeWithInfo
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.Dimens
import com.invoiceai.ui.theme.HeroGradientStart
import com.invoiceai.ui.theme.HeroGradientEnd

/** Width classes of frontend-design 2.2: < 600 Compact, 600–839 Medium, ≥ 840 Expanded. */
enum class WindowClass { Compact, Medium, Expanded }

fun windowClassFor(width: Dp): WindowClass = when {
    width < Dimens.compactBreakpoint -> WindowClass.Compact
    width < Dimens.expandedBreakpoint -> WindowClass.Medium
    else -> WindowClass.Expanded
}

/** Current width class, provided by [AppScaffold]. */
val LocalWindowClass = compositionLocalOf { WindowClass.Compact }

/** Horizontal screen padding: 16 dp phone, 24 dp web/wide (frontend-design 1.4). */
val WindowClass.screenPadding: Dp get() = if (this == WindowClass.Compact) Dimens.screenPaddingPhone else Dimens.screenPaddingWeb

/**
 * Adaptive app chrome: bottom NavigationBar on Compact, NavigationRail (logo, Upload rail FAB, destinations,
 * DEMO badge at the bottom) on Medium/Expanded. Screens draw their own top bar ([AppTopBar]), FAB ([UploadFab],
 * Compact only) and snackbars.
 */
@Composable
fun AppScaffold(
    container: AppContainer,
    currentDestination: NavDestination?,
    onNavigate: (TopLevelDestination) -> Unit,
    onUpload: () -> Unit,
    content: @Composable () -> Unit,
) {
    val needsReview by container.appStatus.needsReviewCount.collectAsStateWithLifecycle()
    val health by container.appStatus.health.collectAsStateWithLifecycle()
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val windowClass = windowClassFor(maxWidth)
        CompositionLocalProvider(LocalWindowClass provides windowClass) {
            if (windowClass == WindowClass.Compact) {
                // Bottom bar only on top-level screens; Upload and Detail are full-screen on phones.
                val showBar = TopLevelDestination.entries.any { currentDestination.isTopLevel(it) }
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        if (showBar) AppNavigationBar(currentDestination, needsReview, onNavigate)
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) { content() }
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    AppNavigationRail(
                        currentDestination = currentDestination,
                        needsReview = needsReview,
                        demoMode = health?.demoMode == true,
                        onNavigate = onNavigate,
                        onUpload = onUpload,
                    )
                    VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.weight(1f).fillMaxSize()) { content() }
                }
            }
        }
    }
}

@Composable
private fun ReviewBadge(count: Int) {
    if (count > 0) {
        Badge(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) {
            Text(if (count > 99) "99+" else count.toString(), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun NavLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp))
}

/** Mockup `.navbar`: surfaceContainer, 1 dp top border, 56×30 primaryContainer pill on the selected item. */
@Composable
private fun AppNavigationBar(
    currentDestination: NavDestination?,
    needsReview: Int,
    onNavigate: (TopLevelDestination) -> Unit,
) {
    Column {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
            TopLevelDestination.entries.forEach { dest ->
                NavigationBarItem(
                    selected = currentDestination.isTopLevel(dest),
                    onClick = { onNavigate(dest) },
                    icon = {
                        BadgedBox(badge = { if (dest == TopLevelDestination.Review) ReviewBadge(needsReview) }) {
                            Icon(dest.icon, contentDescription = null)
                        }
                    },
                    label = { NavLabel(dest.label) },
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

/** Mockup `.rail`: 88 dp, surfaceContainerLow, "₹" logo tile, Upload rail FAB, items, DEMO badge at the bottom. */
@Composable
private fun AppNavigationRail(
    currentDestination: NavDestination?,
    needsReview: Int,
    demoMode: Boolean,
    onNavigate: (TopLevelDestination) -> Unit,
    onUpload: () -> Unit,
) {
    val onUploadRoute = currentDestination.isRoute(UploadRoute::class)
    NavigationRail(
        modifier = Modifier.width(88.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        header = {
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(HeroGradientStart, HeroGradientEnd))),
                contentAlignment = Alignment.Center,
            ) {
                Text("₹", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(12.dp))
            FloatingActionButton(
                onClick = onUpload,
                shape = RoundedCornerShape(16.dp),
                containerColor = if (onUploadRoute) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                contentColor = if (onUploadRoute) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Icon(AppIcons.Upload, contentDescription = "Upload invoice", modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(16.dp))
        },
    ) {
        TopLevelDestination.entries.forEach { dest ->
            NavigationRailItem(
                selected = currentDestination.isTopLevel(dest),
                onClick = { onNavigate(dest) },
                icon = {
                    BadgedBox(badge = { if (dest == TopLevelDestination.Review) ReviewBadge(needsReview) }) {
                        Icon(dest.icon, contentDescription = null)
                    }
                },
                label = { NavLabel(dest.label) },
                colors = NavigationRailItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
        Spacer(Modifier.weight(1f))
        DemoBadgeWithInfo(demoMode, Modifier.padding(bottom = 16.dp))
    }
}

/**
 * Screen top bar (mockup `.topbar`): 22 sp SemiBold title, DEMO badge (phone only; wide shows it in the rail),
 * then [actions] (40 dp icon buttons).
 */
@Composable
fun AppTopBar(
    title: String,
    demoMode: Boolean,
    modifier: Modifier = Modifier,
    titleTrailing: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val compact = LocalWindowClass.current == WindowClass.Compact
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)
            .height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall.copy(letterSpacing = (-0.3).sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            titleTrailing()
        }
        if (compact) DemoBadgeWithInfo(demoMode)
        actions()
    }
}

/** Mockup `.fab`: 52 dp tall, radius 16, primary, "Upload". Shown on Home/Invoices on Compact only. */
@Composable
fun UploadFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (LocalWindowClass.current != WindowClass.Compact) return
    ExtendedFloatingActionButton(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(16.dp),
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        icon = { Icon(AppIcons.Upload, contentDescription = null) },
        text = { Text("Upload", style = MaterialTheme.typography.labelLarge) },
    )
}
