package com.invoiceai.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.invoiceai.data.model.Health
import com.invoiceai.di.AppContainer
import com.invoiceai.navigation.AppTopBar
import com.invoiceai.navigation.LocalWindowClass
import com.invoiceai.navigation.screenPadding
import com.invoiceai.ui.components.DemoBadgeWithInfo
import com.invoiceai.ui.components.SectionOverline
import com.invoiceai.ui.theme.AppTheme
import com.invoiceai.ui.theme.AppTypeScale
import com.invoiceai.ui.theme.ThemeMode

/** Contract version this client was built against (contract/openapi.yaml info.version). */
const val CLIENT_API_VERSION = "1.1.0"
const val APP_VERSION = "1.0"

/** Public repository URL for the About card; null until the repo is published (link hidden). */
val REPO_URL: String? = "https://github.com/codewbat/invoice-ai"

/** Settings route (frontend-design 3.7). */
@Composable
fun SettingsScreen(container: AppContainer) {
    val vm = viewModel {
        SettingsViewModel(
            baseUrl = container.baseUrl,
            saveBaseUrl = container::setBaseUrl,
            resetBaseUrl = container::resetBaseUrl,
            checkHealth = { container.repository.health() },
            onBackendChanged = { container.appStatus.refresh() },
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val globalHealth by container.appStatus.health.collectAsStateWithLifecycle()
    val themeMode by container.themeMode.collectAsStateWithLifecycle()
    SettingsContent(
        state = state,
        globalHealth = globalHealth,
        themeMode = themeMode,
        onUrlChange = vm::onUrlChange,
        onTest = vm::testConnection,
        onReset = vm::reset,
        onThemeMode = container::setThemeMode,
    )
}

@Composable
fun SettingsContent(
    state: SettingsUiState,
    globalHealth: Health?,
    themeMode: ThemeMode,
    onUrlChange: (String) -> Unit,
    onTest: () -> Unit,
    onReset: () -> Unit,
    onThemeMode: (ThemeMode) -> Unit,
) {
    val health = (state.connection as? ConnectionState.Ok)?.health ?: globalHealth.takeIf { state.connection == ConnectionState.Idle }
    val hPad = LocalWindowClass.current.screenPadding
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { AppTopBar(title = "Settings", demoMode = globalHealth?.demoMode == true) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = hPad).padding(bottom = 24.dp)) {
                Section("Backend")
                SettingsCard {
                    OutlinedTextField(
                        value = state.urlText,
                        onValueChange = onUrlChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Server URL") },
                        singleLine = true,
                        textStyle = AppTypeScale.mono.copy(fontSize = 13.5.sp),
                        shape = MaterialTheme.shapes.medium,
                        isError = state.urlError != null,
                        supportingText = { Text(state.urlError ?: URL_HELPER, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onTest() }),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.outline),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onTest,
                            enabled = state.connection != ConnectionState.Testing,
                            modifier = Modifier.height(40.dp),
                            shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                        ) {
                            Text(if (state.dirty) "Save & test" else "Test connection", style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp))
                        }
                        ConnectionStatus(state.connection, health)
                    }
                    val failed = state.connection as? ConnectionState.Failed
                    if (failed != null && failed.error.message.isNotBlank()) {
                        Text(
                            failed.error.message,
                            modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Value sits next to the label (not pushed to the far edge of a wide card).
                    SetRow(Modifier.padding(top = 6.dp), arrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Mode", style = rowText(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ModeValue(health)
                    }
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    SetRow(Modifier.clickable(role = Role.Button, onClick = onReset)) {
                        Text("Reset to default", style = rowText().copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.primary)
                    }
                }

                Section("Appearance")
                SettingsCard {
                    Text("Theme", style = rowText(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ThemeSelector(themeMode, onThemeMode, Modifier.padding(top = 4.dp))
                }

                Section("About")
                SettingsCard {
                    val api = health?.version ?: CLIENT_API_VERSION
                    Text("InvoiceAI $APP_VERSION · API $api", style = aboutText())
                    Text("Built with Kotlin Multiplatform · Compose", style = aboutText(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    REPO_URL?.let { url ->
                        val uri = LocalUriHandler.current
                        Text(
                            "GitHub repository",
                            modifier = Modifier.padding(top = 2.dp).clickable(role = Role.Button) { runCatching { uri.openUri(url) } },
                            style = aboutText().copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable private fun rowText() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)

@Composable private fun aboutText() = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp, lineHeight = 20.sp)

/** Mockup `.setsec`: overline, margin 14 / 2 / 6. */
@Composable
private fun Section(title: String) {
    SectionOverline(title, Modifier.padding(start = 2.dp, end = 2.dp, top = 14.dp, bottom = 6.dp))
}

/** Mockup `.setcard`: surface, 1 dp outlineVariant, radius 16, padding 12/14. */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        content = content,
    )
}

@Composable
private fun SetRow(
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Horizontal = Arrangement.SpaceBetween,
    content: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = arrangement,
    ) { content() }
}

@Composable
private fun ConnectionStatus(connection: ConnectionState, health: Health?) {
    val style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp)
    when (connection) {
        ConnectionState.Testing -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Text("Testing…", style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        is ConnectionState.Failed -> Text(connection.error.title, style = style, color = MaterialTheme.colorScheme.error)
        is ConnectionState.Ok -> Connected(connection.health.version, style)
        ConnectionState.Idle -> if (health != null) Connected(health.version, style)
    }
}

@Composable
private fun Connected(version: String, style: androidx.compose.ui.text.TextStyle) {
    val green = AppTheme.extended.autoApproved.fg
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(end = 6.dp).size(8.dp).background(green, CircleShape))
        Text("Connected · v$version", style = style, color = green)
    }
}

@Composable
private fun ModeValue(health: Health?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val small = MaterialTheme.typography.bodySmall
        when {
            health == null -> Text("Unknown — test the connection", style = small, color = MaterialTheme.colorScheme.onSurfaceVariant)
            health.demoMode -> {
                DemoBadgeWithInfo(true)
                Text("Fake provider — no API key set", style = small)
            }
            else -> Text(
                buildLiveText(health),
                style = small,
            )
        }
    }
}

private fun buildLiveText(health: Health) = "Live · ${health.model}"

/** Mockup `.seg`: 3 equal segments, radius 12, selected = primaryContainer (no check icon). */
@Composable
private fun ThemeSelector(selected: ThemeMode, onSelect: (ThemeMode) -> Unit, modifier: Modifier = Modifier) {
    val modes = ThemeMode.entries
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        modes.forEachIndexed { i, m ->
            SegmentedButton(
                selected = m == selected,
                onClick = { onSelect(m) },
                shape = SegmentedButtonDefaults.itemShape(i, modes.size, MaterialTheme.shapes.medium),
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    activeBorderColor = MaterialTheme.colorScheme.outline,
                    inactiveBorderColor = MaterialTheme.colorScheme.outline,
                ),
                label = { Text(m.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp)) },
            )
        }
    }
}
