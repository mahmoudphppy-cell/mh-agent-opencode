package com.mahmoudadel.mhagent.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mahmoudadel.mhagent.MhAgentApplication
import com.mahmoudadel.mhagent.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OfflinePiState(val prompt: String = "", val transcript: String = "", val version: String? = null, val status: String? = null, val error: String? = null, val installing: Boolean = false, val sending: Boolean = false, val allowEdits: Boolean = false)
class OfflinePiViewModel(private val app: MhAgentApplication): ViewModel() {
    private val mutable = MutableStateFlow(OfflinePiState())
    val state = mutable.asStateFlow()
    private var sessionStarted = false
    init { refresh() }
    fun setPrompt(value: String) { mutable.update { it.copy(prompt = value) } }
    fun setEdits(value: Boolean) { mutable.update { it.copy(allowEdits = value) } }
    fun refresh() { viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { app.offlinePiRuntime.version() }.getOrNull() }
        mutable.update { it.copy(version = result?.takeIf { r -> r.exitCode == 0 }?.output?.trim()?.takeLast(80)) }
    } }
    fun install() {
        if (state.value.installing || state.value.sending) return
        mutable.update { it.copy(installing = true, error = null, status = null) }
        viewModelScope.launch {
            val result = runCatching { app.runtimeWork.withLease("offline-pi-install") { withContext(Dispatchers.IO) { app.offlinePiRuntime.install() } } }
            mutable.update { current -> result.fold(
                onSuccess = { if (it.exitCode == 0) current.copy(installing = false, status = it.output.takeLast(1000)) else current.copy(installing = false, error = it.output.takeLast(2500)) },
                onFailure = { current.copy(installing = false, error = it.message ?: "Install failed") },
            ) }
            refresh()
        }
    }
    fun send() {
        val current = state.value; val message = current.prompt.trim()
        if (current.sending || current.installing || current.version == null || message.isBlank()) return
        mutable.update { it.copy(sending = true, prompt = "", error = null, transcript = (it.transcript + "\n\nYou: " + message + "\nPi: ").takeLast(40_000)) }
        viewModelScope.launch {
            val result = runCatching { app.runtimeWork.withLease("offline-pi-turn") {
                app.offlinePiRuntime.prompt(message, sessionStarted, current.allowEdits) { kind, value ->
                    when (kind) {
                        "text" -> mutable.update { it.copy(transcript = (it.transcript + value).takeLast(40_000)) }
                        "tool", "status" -> mutable.update { it.copy(status = value.take(100)) }
                        "error" -> mutable.update { it.copy(transcript = (it.transcript + "\n⚠ " + value + "\n").takeLast(40_000)) }
                    }
                }
            } }
            val error = result.fold(onSuccess = { it }, onFailure = { it.message ?: "Agent failed" })
            if (error == null) sessionStarted = true
            mutable.update { it.copy(sending = false, error = error, status = null) }
        }
    }
    fun stop() { app.offlinePiRuntime.stop() }
    fun newChat() { if (!state.value.sending) { sessionStarted = false; mutable.update { it.copy(transcript = "", error = null) } } }
    override fun onCleared() { app.offlinePiRuntime.stop() }
}
@Composable
fun OfflinePiScreen(state: OfflinePiState, model: OfflinePiViewModel, onBack: () -> Unit) {
    SettingsScaffold(title = stringResource(R.string.offline_pi_title), onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.offline_pi_explanation), style = MaterialTheme.typography.bodyMedium)
            Text(if (state.version != null) stringResource(R.string.offline_pi_installed, state.version) else stringResource(R.string.offline_pi_not_installed))
            Button(onClick = model::install, enabled = !state.installing && !state.sending, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (state.version == null) R.string.offline_pi_install else R.string.offline_pi_reinstall)) }
            if (state.installing) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.offline_pi_installing)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(checked = state.allowEdits, onCheckedChange = model::setEdits, enabled = !state.sending)
                Text(stringResource(R.string.offline_pi_edit_warning), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(top = 10.dp))
            }
            if (state.transcript.isNotBlank()) Text(state.transcript, style = MaterialTheme.typography.bodyMedium)
            state.status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (state.sending) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(value = state.prompt, onValueChange = model::setPrompt, label = { Text(stringResource(R.string.offline_pi_prompt)) }, enabled = !state.sending, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = model::send, enabled = state.version != null && !state.sending && !state.installing && state.prompt.isNotBlank()) { Text(stringResource(R.string.gemini_cli_send)) }
                if (state.sending) OutlinedButton(onClick = model::stop) { Text(stringResource(R.string.gemini_cli_stop)) }
                else OutlinedButton(onClick = model::newChat) { Text(stringResource(R.string.gemini_cli_new_chat)) }
            }
        }
    }
}
