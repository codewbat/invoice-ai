package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.InvoiceStatus
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.colors
import com.invoiceai.ui.theme.icon
import com.invoiceai.ui.theme.label
import com.invoiceai.ui.theme.shortLabel

/**
 * Status chip: icon + text, never colour only (frontend-design 1.2). Mockup `.chip`: radius 8,
 * padding 4/8 (6 left), 11.5 sp SemiBold, 14 dp icon. [short] = "Auto" / "Review" / "Approved" (list rows).
 * [large] = the detail header variant (12.5 sp, 16 dp icon, padding 6/10).
 */
@Composable
fun StatusChip(
    status: InvoiceStatus,
    modifier: Modifier = Modifier,
    short: Boolean = false,
    large: Boolean = false,
) {
    val colors = status.colors(AppTheme.extended)
    val text = if (short) status.shortLabel() else status.label()
    Row(
        modifier
            .background(colors.bg, MaterialTheme.shapes.small)
            .padding(
                start = if (large) 10.dp else 6.dp,
                end = if (large) 10.dp else 8.dp,
                top = if (large) 6.dp else 4.dp,
                bottom = if (large) 6.dp else 4.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(status.icon(), contentDescription = null, tint = colors.fg, modifier = Modifier.size(if (large) 16.dp else 14.dp))
        Text(
            text,
            color = colors.fg,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = if (large) 12.5.sp else 11.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.sp,
            ),
            maxLines = 1,
        )
    }
}
