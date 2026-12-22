package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.Issue
import com.invoiceai.domain.format.fieldLabel
import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.domain.format.formatMoney
import com.invoiceai.ui.theme.Space

/**
 * Subtotal / Tax (label by currency, [com.invoiceai.domain.format.taxLabel]) / Total (mockup `.tot` rows). A row with issues becomes a red field with its
 * messages; total_mismatch and subtotal_mismatch use the short arithmetic form of the mockup
 * ("2,000.00 + 360.00 = 2,360.00 ≠ 2,630.00", "Σ line items = ₹32,240.00").
 */
@Composable
fun TotalsBlock(fields: InvoiceFields, issues: List<Issue>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        TotalRow("subtotal", fields.subtotal, fields, issues.filter { it.field == "subtotal" }, grand = false)
        TotalRow("tax_total", fields.taxTotal, fields, issues.filter { it.field == "tax_total" }, grand = false)
        TotalRow("total", fields.total, fields, issues.filter { it.field == "total" }, grand = true)
    }
}

@Composable
private fun TotalRow(key: String, value: Double?, fields: InvoiceFields, issues: List<Issue>, grand: Boolean) {
    val bad = issues.isNotEmpty()
    val labelStyle: TextStyle
    val valueStyle: TextStyle
    if (grand) {
        labelStyle = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp)
        valueStyle = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp)
    } else {
        labelStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = if (bad) FontWeight.SemiBold else FontWeight.Normal)
        valueStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = if (bad) FontWeight.SemiBold else FontWeight.Normal)
    }
    val bg = if (grand && !bad) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent
    Column(
        Modifier
            .fillMaxWidth()
            .background(bg, FieldShape)
            .issueHighlight(bad)
            .padding(horizontal = Space.md, vertical = if (grand || bad) 10.dp else 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fieldLabel(key, fields.currency), Modifier.weight(1f), style = labelStyle, color = MaterialTheme.colorScheme.onSurface)
            Text(
                formatMoney(value, fields.currency),
                style = valueStyle,
                fontStyle = if (value == null) FontStyle.Italic else FontStyle.Normal,
                color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
        issues.forEach {
            Spacer(Modifier.height(Space.xs))
            IssueMessage(totalsIssueText(it, fields))
        }
    }
}

/** Totals-row issue text (mockup short arithmetic form), see [issueInlineText]. */
fun totalsIssueText(issue: Issue, fields: InvoiceFields): String = issueInlineText(issue, fields)
