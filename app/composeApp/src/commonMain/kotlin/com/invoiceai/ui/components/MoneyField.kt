package com.invoiceai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invoiceai.domain.format.formatAmountPlain
import com.invoiceai.ui.theme.AppIcons
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale
import com.invoiceai.ui.theme.Dimens
import com.invoiceai.ui.theme.Space

/**
 * Edit-form text field (mockup `.tf`): label inside the box (11 sp), value 14.5 sp, 12 dp radius.
 * Focused: 2 dp primary border + primary label. [error]: 1.5 dp issue border, issue fill, error label.
 */
@Composable
fun FormTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    mono: Boolean = false,
    numeric: Boolean = false,
    placeholder: String? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val ext = AppTheme.extended
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val borderWidth = when {
        focused -> 2.dp
        error -> Dimens.issueBorder
        else -> 1.dp
    }
    val borderColor = when {
        focused -> cs.primary
        error -> ext.issueBorder
        else -> cs.outline
    }
    val labelColor = when {
        error -> cs.error
        focused -> cs.primary
        else -> cs.onSurfaceVariant
    }
    val base: TextStyle = if (mono) AppTypeScale.mono.copy(fontSize = 14.sp) else MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 20.sp)
    Row(
        modifier
            .background(if (error) ext.issueFill else cs.surface, shape)
            .border(borderWidth, borderColor, shape)
            .padding(start = 12.dp, end = if (trailing != null) 4.dp else 12.dp, top = 7.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = labelColor)
            Box {
                if (value.isEmpty() && placeholder != null) {
                    Text(placeholder, style = base, color = cs.onSurfaceVariant.copy(alpha = 0.6f))
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = base.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    interactionSource = interaction,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
                        capitalization = capitalization,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 20.dp),
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * Helper line under a field (mockup `.helper`): check icon + green text when [ok], error icon + red
 * text otherwise; optional "Use X" quick-fix chip on the right.
 */
@Composable
fun FieldHelper(
    text: String,
    ok: Boolean,
    modifier: Modifier = Modifier,
    suggestionLabel: String? = null,
    onUseSuggestion: (() -> Unit)? = null,
) {
    val color = if (ok) AppTheme.extended.autoApproved.fg else MaterialTheme.colorScheme.error
    Row(modifier.fillMaxWidth().padding(start = Space.xs, end = Space.xs, top = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) AppIcons.CheckCircle else AppIcons.Error, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
            color = color,
        )
        if (suggestionLabel != null && onUseSuggestion != null) {
            Spacer(Modifier.width(Space.sm))
            Text(
                suggestionLabel,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onUseSuggestion)
                    .padding(horizontal = Space.sm, vertical = 3.dp),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * Numeric money input (frontend-design 3.5): decimal keyboard; [error] shows a red helper and border,
 * [suggestion] adds a "Use 2,360.00" chip that calls [onUseSuggestion]. [okText] shows a green helper.
 */
@Composable
fun MoneyField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    suggestion: Double?,
    onUseSuggestion: () -> Unit,
    modifier: Modifier = Modifier,
    currency: String? = null,
    okText: String? = null,
    showHelper: Boolean = true,
) {
    Column(modifier) {
        FormTextField(label, value, onChange, Modifier.fillMaxWidth(), error = error != null, numeric = true)
        if (showHelper) {
            when {
                error != null -> FieldHelper(
                    error, ok = false,
                    suggestionLabel = suggestion?.let { "Use ${formatAmountPlain(it, currency)}" },
                    onUseSuggestion = onUseSuggestion,
                )
                okText != null -> FieldHelper(okText, ok = true)
            }
        }
    }
}
