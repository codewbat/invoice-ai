package com.invoiceai.ui.components

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.invoiceai.domain.format.formatMoney
import com.invoiceai.ui.theme.AppTypeScale

/** Money with tabular figures, right-aligned, `₹` + Indian grouping for INR (formatMoney, FE-1). null → "—". */
@Composable
fun MoneyText(
    value: Double?,
    currency: String?,
    modifier: Modifier = Modifier,
    style: TextStyle = AppTypeScale.money,
    color: Color = LocalContentColor.current,
) {
    Text(
        formatMoney(value, currency),
        modifier = modifier,
        style = style.copy(fontFeatureSettings = "tnum"),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
    )
}
