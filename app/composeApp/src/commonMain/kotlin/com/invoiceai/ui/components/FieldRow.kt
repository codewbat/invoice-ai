package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.data.model.Issue
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale
import com.invoiceai.ui.theme.Dimens
import com.invoiceai.ui.theme.Space

/** Shape of a field row (mockup `.field`, radius 12). */
internal val FieldShape = RoundedCornerShape(12.dp)

/** Issue highlight (frontend-design 3.4): 1.5 dp issue border + issue fill. */
@Composable
internal fun Modifier.issueHighlight(active: Boolean, shape: androidx.compose.ui.graphics.Shape = FieldShape): Modifier =
    if (!active) this
    else this
        .background(AppTheme.extended.issueFill, shape)
        .border(Dimens.issueBorder, AppTheme.extended.issueBorder, shape)

/**
 * One extracted field (mockup `.field`): label left, value right, confidence bar + % below,
 * every issue message under it in the error colour. A field with issues gets the red highlight.
 * [value] null → "—" italic + "Not found".
 */
@Composable
fun FieldRow(
    label: String,
    value: String?,
    confidence: Double?,
    issues: List<Issue>,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    labelWidth: Dp = 88.dp,
    barWidth: Dp = 110.dp,
    messageFor: (Issue) -> String = { issueInlineText(it, null) },
) {
    val bad = issues.isNotEmpty()
    Column(
        modifier
            .fillMaxWidth()
            .issueHighlight(bad)
            .padding(horizontal = Space.md, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                modifier = Modifier.width(labelWidth),
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
            FieldValueText(value, mono, Modifier.weight(1f))
        }
        // A field that was not found has nothing to be confident about: no bar next to "Not found".
        if (confidence != null && !value.isNullOrBlank()) {
            Spacer(Modifier.height(Space.xs))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ConfidenceMeter(confidence, barWidth = barWidth)
            }
        }
        issues.forEach { issue ->
            Spacer(Modifier.height(Space.xs))
            IssueMessage(messageFor(issue))
        }
    }
}

/** Right-aligned value; null → "—" italic in onSurfaceVariant with a "Not found" helper. */
@Composable
internal fun FieldValueText(value: String?, mono: Boolean, modifier: Modifier = Modifier, style: TextStyle? = null) {
    if (value.isNullOrBlank()) {
        Column(modifier, horizontalAlignment = Alignment.End) {
            Text(
                "—",
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Not found",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    Text(
        value,
        modifier = modifier,
        textAlign = TextAlign.End,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = style ?: if (mono) AppTypeScale.mono else MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** Error icon (14 dp) + message (11.5 sp, error colour), mockup `.field .msg`. */
@Composable
fun IssueMessage(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(
            AppIcons.Error,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 1.dp).size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.5.sp),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** UPPERCASE overline (mockup `.overline`: 10.5 sp, bold, letter-spacing .7, onSurfaceVariant). */
@Composable
fun Overline(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = Space.xxs), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(),
            modifier = Modifier.weight(1f),
            style = AppTypeScale.overline.copy(fontSize = 10.5.sp, letterSpacing = 0.7.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        trailing?.invoke()
    }
}
