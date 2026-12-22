package com.invoiceai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.Dimens

const val EXPORT_LABEL = "Export to Excel"

/**
 * Outlined "Export to Excel" button (frontend-design 3.8, component catalogue 7). While [exporting] it shows an
 * 18 dp spinner and is disabled. [compact] = mockup `.btn.sm` (32 dp tall, 12 sp, radius 12); otherwise 48 dp.
 */
@Composable
fun ExportExcelButton(
    exporting: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val height = if (compact) 32.dp else Dimens.buttonHeight
    OutlinedButton(
        onClick = onClick,
        enabled = enabled && !exporting,
        modifier = modifier.height(height).defaultMinSize(minHeight = height),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
        contentPadding = if (compact) PaddingValues(start = 8.dp, end = 10.dp) else PaddingValues(start = 16.dp, end = 20.dp),
    ) {
        if (exporting) {
            CircularProgressIndicator(Modifier.size(if (compact) 14.dp else 18.dp), strokeWidth = 2.dp)
        } else {
            Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(if (compact) 16.dp else 18.dp))
        }
        Spacer(Modifier.width(if (compact) 5.dp else 8.dp))
        Text(
            EXPORT_LABEL,
            style = MaterialTheme.typography.labelLarge.let { if (compact) it.copy(fontSize = 12.sp, lineHeight = 16.sp) else it },
            maxLines = 1,
        )
    }
}

/** Phone top-bar variant: primary-tinted download icon with contentDescription "Export to Excel" (3.2). */
@Composable
fun ExportExcelIconButton(exporting: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(
        onClick = onClick,
        enabled = enabled && !exporting,
        modifier = modifier.semantics { contentDescription = EXPORT_LABEL },
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary),
    ) {
        if (exporting) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(AppIcons.Download, contentDescription = null)
        }
    }
}
