package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.invoiceai.ui.theme.Dimens

/**
 * Expanded (≥ 840 dp) two-pane layout (frontend-design 2.2): fixed-width list pane on a surface
 * background with a 1 dp outlineVariant divider, detail fills the rest. Plain Row, no material3-adaptive.
 */
@Composable
fun ListDetailLayout(
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    listWidth: Dp = Dimens.listPaneWidth,
) {
    Row(modifier.fillMaxSize()) {
        Box(Modifier.width(listWidth).fillMaxHeight().background(MaterialTheme.colorScheme.surface)) { list() }
        VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f).fillMaxHeight()) { detail() }
    }
}
