package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.InvoiceFields
import com.invoiceai.data.model.Issue
import com.invoiceai.domain.format.issueFieldLabel
import com.invoiceai.domain.format.parseLineField
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.Space

/**
 * Lists every issue (mockup `.issuecard`, errorContainer, radius 14). Invoice-level issues
 * (`field == null`) appear only here. Tapping an issue calls [onIssueClick] (scrolls to the field).
 */
@Composable
fun IssueSummaryCard(
    issues: List<Issue>,
    onIssueClick: (Issue) -> Unit,
    modifier: Modifier = Modifier,
    fields: InvoiceFields? = null,
) {
    if (issues.isEmpty()) return
    val n = issues.size
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                if (n == 1) "1 issue needs attention" else "$n issues need attention",
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(5.dp))
        issues.forEach { issue ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onIssueClick(issue) }
                    .padding(vertical = Space.xxs),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier
                        .padding(start = 2.dp, top = 7.dp, end = 7.dp)
                        .size(5.dp)
                        .background(MaterialTheme.colorScheme.error, CircleShape),
                )
                Text(
                    issueSummaryText(issue, fields),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}
