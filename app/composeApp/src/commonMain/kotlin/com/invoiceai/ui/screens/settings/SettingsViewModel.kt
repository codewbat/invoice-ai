package com.invoiceai.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.invoiceai.data.model.Health
import com.invoiceai.domain.Outcome
import com.invoiceai.domain.UiError
import com.invoiceai.platform.normalizeBaseUrl
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Connection test result (frontend-design 3.7: Idle, Testing, Ok(health), Failed(UiError)). */
sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Testing : ConnectionState
    data class Ok(val health: Health) : ConnectionState
    data class Failed(val error: UiError) : ConnectionState
}

const val URL_HELPER = "http:// or https://, no trailing slash"
const val URL_INVALID = "Enter a URL that starts with http:// or https://"

data class SettingsUiState(
    val urlText: String,
    val savedUrl: String,
    val urlError: String? = null,
    val connection: ConnectionState = ConnectionState.Idle,
) {
    /** The typed URL differs from the saved one: the button saves before testing. */
    val dirty: Boolean get() = (normalizeBaseUrl(urlText) ?: urlText.trim()) != savedUrl
}

/**
 * Backend URL + connection test. Test = validate → persist if changed (`AppContainer.setBaseUrl`) →
 * GET /health → `AppStatus.refresh()` ([onBackendChanged]). Theme is applied directly through the container.
 */
class SettingsViewModel(
    private val baseUrl: StateFlow<String>,
    private val saveBaseUrl: (String) -> Unit,
    private val resetBaseUrl: () -> Unit,
    private val checkHealth: suspend () -> Outcome<Health>,
    private val onBackendChanged: () -> Unit,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState(urlText = baseUrl.value, savedUrl = baseUrl.value))
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private var testJob: Job? = null

    fun onUrlChange(text: String) {
        _state.update { it.copy(urlText = text, urlError = null) }
    }

    /** "Test connection" (or "Save & test" when the URL was edited; also the keyboard Done action). */
    fun testConnection() {
        val normalized = normalizeBaseUrl(_state.value.urlText)
        if (normalized == null) {
            _state.update { it.copy(urlError = URL_INVALID, connection = ConnectionState.Idle) }
            return
        }
        if (normalized != baseUrl.value) saveBaseUrl(normalized)
        _state.update { it.copy(urlText = normalized, savedUrl = baseUrl.value, urlError = null) }
        runTest()
    }

    /** "Reset to default": back to the platform default URL, then test it. */
    fun reset() {
        resetBaseUrl()
        _state.update { it.copy(urlText = baseUrl.value, savedUrl = baseUrl.value, urlError = null) }
        runTest()
    }

    private fun runTest() {
        testJob?.cancel()
        _state.update { it.copy(connection = ConnectionState.Testing) }
        testJob = viewModelScope.launch {
            val result = checkHealth()
            _state.update {
                it.copy(
                    connection = when (result) {
                        is Outcome.Ok -> ConnectionState.Ok(result.value)
                        is Outcome.Err -> ConnectionState.Failed(result.error)
                    },
                )
            }
            onBackendChanged()
        }
    }
}
