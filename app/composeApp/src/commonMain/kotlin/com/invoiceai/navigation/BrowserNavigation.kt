package com.invoiceai.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController

/** Web: binds the NavController to browser history (back/forward, URL fragment). Android: no-op. */
@Composable
expect fun BindBrowserNavigation(navController: NavHostController)
