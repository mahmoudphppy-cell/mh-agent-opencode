package com.mahmoudadel.mhagent.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mahmoudadel.mhagent.MhAgentApplication
import com.mahmoudadel.mhagent.R
import com.mahmoudadel.mhagent.runtime.local.GeminiCliEvents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GeminiScreenState(val apiKey: String = "", val input: String = "", val transcript: String = "", val version: String? = null, val status: String? = null, val error: String? = null, val installing: Boolean = false, val sending: Boolean = false, val allowEdits: Boolean = false)
class GeminiCliViewModel(private val app: MhAgentApplication) : ViewModel() {
    private val stateMutable = MutableStateFlow(GeminiScreenState())
    val state = stateMutable.asStateFlow()
    private var session: String? = null
    init { refresh() }
    fun setKey(value: String) { stateMutable.update { it.copy(apiKey = value) } }
    fun setInput(value: String) { stateMutable.update { it.copy(input = value) } }
    fun setAllowEdits(value: Boolean) { stateMutable.update { it.copy(allowEdits = value) } }
    fun refresh() { viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { app.geminiCliRuntime.version() }.getOrNull() }
        stateMutable.update { it.copy(version = result?.takeIf { r -> r.exitCode == 0 }?.output?.trim()?.take(80)) }
    } }
    fun install() {
        if (state.value.installing || state.value.sending) return
        stateMutable.update { it.copy(installing = true, status = null, error = null) }
        viewModelScope.launch {
            val result = runCatching { app.runtimeWork.withLease("gemini-cli-install") { withContext(Dispatchers.IO) { app.geminiCliRuntime.install() } } }
            stateMutable.update { current -> result.fold(
                onSuccess = { if (it.exitCode == 0) current.copy(installing = false, status = it.output.takeLast(1200), error = null) else current.copy(installing = false, error = it.output.takeLast(2500)) },
                onFailure = { current.copy(installing = false, error = it.message ?: "Install failed") },
            ) }
            refresh()
        }
    }
    fun send() {
        val current = state.value; val prompt = current.input.trim(); val key = current.apiKey.trim()
        if (current.sending || current.installing || current.version == null || prompt.isBlank() || key.isBlank()) return
        stateMutable.update { it.copy(sending = true, input = "", error = null, status = null, transcript = (it.transcript + "\n\nYou: " + prompt + "\nGemini: ").takeLast(40_000)) }
        viewModelScope.launch {
            val result = runCatching { app.runtimeWork.withLease("gemini-cli-turn") {
                app.geminiCliRuntime.prompt(prompt, key, session, current.allowEdits) { event ->
                    when (event) {
                        is GeminiCliEvents.Event.Init -> session = event.session.takeIf { it.isNotBlank() }
                        is GeminiCliEvents.Event.Text -> stateMutable.update { it.copy(transcript = (it.transcript + event.content).takeLast(40_000)) }
                        is GeminiCliEvents.Event.Tool -> stateMutable.update { it.copy(status = event.name.take(120)) }
                        is GeminiCliEvents.Event.ToolFailure -> stateMutable.update { it.copy(transcript = (it.transcript + "\n⚠ " + event.message.replace(key, "[redacted]") + "\n").takeLast(40_000)) }
                        else -> Unit
                    }
                }
            } }
            val error = result.fold(onSuccess = { it }, onFailure = { it.message ?: "Gemini CLI failed" })?.replace(key, "[redacted]")
            stateMutable.update { it.copy(sending = false, error = error, status = null) }
        }
    }
    fun stop() { app.geminiCliRuntime.stop() }
    fun newChat() { if (!state.value.sending) { session = null; stateMutable.update { it.copy(transcript = "", error = null) } } }
    override fun onCleared() { app.geminiCliRuntime.stop(); stateMutable.update { it.copy(apiKey = "") } }
}
@Composable
fun GeminiCliScreen(state: GeminiScreenState, model: GeminiCliViewModel, onBack: () -> Unit) {
    SettingsScaffold(title = stringResource(R.string.gemini_cli_title), onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.gemini_cli_explanation), style = MaterialTheme.typography.bodyMedium)
            Text(if (state.version != null) stringResource(R.string.gemini_cli_installed, state.version) else stringResource(R.string.gemini_cli_not_installed))
            Button(onClick = model::install, enabled = !state.installing && !state.sending, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (state.version == null) R.string.gemini_cli_install else R.string.gemini_cli_reinstall)) }
            if (state.installing) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.gemini_cli_installing)) }
            OutlinedTextField(value = state.apiKey, onValueChange = model::setKey, label = { Text(stringResource(R.string.gemini_cli_key)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.gemini_cli_key_info), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(checked = state.allowEdits, onCheckedChange = model::setAllowEdits, enabled = !state.sending)
                Text(stringResource(R.string.gemini_cli_allow_edits), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(top = 10.dp))
            }
            if (state.transcript.isNotBlank()) Text(state.transcript, style = MaterialTheme.typography.bodyMedium)
            state.status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (state.sending) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(value = state.input, onValueChange = model::setInput, label = { Text(stringResource(R.string.gemini_cli_prompt)) }, enabled = !state.sending, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = model::send, enabled = state.version != null && !state.sending && !state.installing && state.apiKey.isNotBlank() && state.input.isNotBlank()) { Text(stringResource(R.string.gemini_cli_send)) }
                if (state.sending) OutlinedButton(onClick = model::stop) { Text(stringResource(R.string.gemini_cli_stop)) }
                else OutlinedButton(onClick = model::newChat) { Text(stringResource(R.string.gemini_cli_new_chat)) }
            }
        }
    }
}
