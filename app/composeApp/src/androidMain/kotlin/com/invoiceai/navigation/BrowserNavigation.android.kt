package com.invoiceai.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController

/** Android has no browser history: system back is handled by the NavHost. */
@Composable
actual fun BindBrowserNavigation(navController: NavHostController) = Unit
