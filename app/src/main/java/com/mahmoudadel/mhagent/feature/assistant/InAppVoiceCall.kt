package com.mahmoudadel.mhagent.feature.assistant

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mahmoudadel.mhagent.MhAgentApplication
import com.mahmoudadel.mhagent.R
import com.mahmoudadel.mhagent.core.api.OpenCodeEvent
import com.mahmoudadel.mhagent.core.api.PermissionRequest
import com.mahmoudadel.mhagent.core.api.PromptRequest
import com.mahmoudadel.mhagent.feature.wakeword.WakeWordService
import com.mahmoudadel.mhagent.runtime.OpenCodeBackend
import com.mahmoudadel.mhagent.runtime.PermissionResponse
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import java.util.UUID

/** In-app call uses the same assistant configuration, speech recognizer and event flow as the system assistant. */
private class InAppVoiceCall(private val context: Context) {
    private val app = context.applicationContext as MhAgentApplication
    private val settings = app.settings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val speech = SpeechRecognizerManager(context)
    private val tts = TTSManager(context, ttsConfiguration())
    private var backend: OpenCodeBackend? = null
    private var preferredWorkspace: String? = null
    private var eventJob: Job? = null
    private var listeningJob: Job? = null
    private var responseJob: Job? = null
    private var sessionToken: String? = null
    private var sessionVisible = false
    private var sessionId: String? = null
    private val responseParts = linkedMapOf<String, String>()
    private val textPartIds = mutableSetOf<String>()
    private var responseHandled = false
    @Volatile private var bargedIn = false
    val assistantState = mutableStateOf(InAppCallState.IDLE)
    val userText = mutableStateOf("")
    val responseText = mutableStateOf("")
    val partialText = mutableStateOf("")
    val errorText = mutableStateOf<String?>(null)
    val permissionRequest = mutableStateOf<PermissionRequest?>(null)
    val recognitionHelp = mutableStateOf(false)
    val recognitionNotice = mutableStateOf<String?>(null)
    val selectedVoice = mutableStateOf(settings.ttsEdgeVoice)
    val selectedRate = mutableFloatStateOf(TtsTuning.rate(settings.ttsSpeechRate))

    private fun ttsConfiguration(): TTSProviderConfig = TTSProviderConfig.Edge(
        voice = settings.ttsEdgeVoice.ifBlank { TTSProviderConfig.Edge.DEFAULT_EDGE_VOICE },
        speechRate = TtsTuning.rate(settings.ttsSpeechRate),
        pitch = TtsTuning.pitch(settings.ttsPitch),
    )
    fun selectRate(rate: Float) {
        app.preferences.setTtsSpeechRate(rate)
        selectedRate.floatValue = TtsTuning.rate(rate)
    }
    fun selectVoice(voice: String) {
        app.preferences.setTtsEdgeVoice(voice)
        app.preferences.setTtsProvider("edge")
        selectedVoice.value = voice
        // Applied to the next response; never interrupt speech or change the selected LLM.
    }
    fun start() {
        sessionVisible = true
        sessionToken = UUID.randomUUID().toString()
        sessionToken?.let(WakeWordService::pauseForSession)
        sessionToken?.let(WakeWordService::confirmSession)
        WakeWordService.setInterruptListener(::onWakeWordInterrupt)
        val target = app.runtimeRegistry.targets.value.firstOrNull { it.id == settings.assistantRuntimeId }
            ?: app.runtimeRegistry.selected.value
        if (target == null) { showError(context.getString(R.string.voice_no_runtime_configured)); return }
        backend = target
        preferredWorkspace = settings.assistantWorkspacePath?.takeIf { it.isNotBlank() } ?: "/workspace"
        sessionId = settings.assistantSessionId.takeIf { settings.continuousConversation }
        startEventCollection()
        startListening()
    }
    fun close() {
        sessionVisible = false
        listeningJob?.cancel(); responseJob?.cancel(); eventJob?.cancel()
        speech.destroy(); tts.shutdown(); scope.cancel()
        WakeWordService.setInterruptListener(null)
        sessionToken?.let(WakeWordService::resumeAfterSession)
        sessionToken = null
    }
    private fun startEventCollection() {
        val activeBackend = backend ?: return
        eventJob?.cancel()
        eventJob =
            scope.launch {
                activeBackend.events()
                    .catch { error -> showError(error.message ?: context.getString(R.string.voice_event_connection_failed)) }
                    .collect { event ->
                        when (event) {
                            is OpenCodeEvent.MessagePartUpdated -> {
                                if (event.part.sessionId == sessionId && event.part.type == "text") {
                                    val partKey = event.part.id ?: event.part.messageId ?: "text"
                                    textPartIds += partKey
                                    responseParts[partKey] = event.part.text.orEmpty()
                                    responseText.value = responseParts.values.joinToString("")
                                    assistantState.value = InAppCallState.THINKING
                                }
                            }
                            is OpenCodeEvent.MessagePartDelta -> {
                                if (
                                    event.sessionId == sessionId &&
                                    event.field == "text" &&
                                    event.partId in textPartIds
                                ) {
                                    responseParts[event.partId] = responseParts[event.partId].orEmpty() + event.delta
                                    responseText.value = responseParts.values.joinToString("")
                                    assistantState.value = InAppCallState.THINKING
                                }
                            }
                            is OpenCodeEvent.PermissionAsked -> {
                                if (event.request.sessionId == sessionId) {
                                    if (settings.autoAcceptPermissions) {
                                        val request = event.request
                                        val activeBackend = backend ?: return@collect
                                        scope.launch {
                                            runCatching {
                                                activeBackend.respondToPermission(
                                                    request.sessionId,
                                                    request.id,
                                                    PermissionResponse.ONCE,
                                                    false,
                                                )
                                            }
                                        }
                                    } else {
                                        permissionRequest.value = event.request
                                        assistantState.value = InAppCallState.PERMISSION
                                    }
                                }
                            }
                            is OpenCodeEvent.SessionIdle -> {
                                if (event.sessionId == sessionId) onResponseComplete()
                            }
                            is OpenCodeEvent.SessionError -> {
                                if (event.sessionId == null || event.sessionId == sessionId) {
                                    // A deliberate stop arrives here too; it is a decision, not a
                                    // failure, and the idle that follows settles the turn.
                                    if (event.isAbort) return@collect
                                    showError(event.message ?: context.getString(R.string.voice_processing_failed))
                                }
                            }
                            is OpenCodeEvent.PermissionReplied -> {
                                if (
                                    event.sessionId == sessionId &&
                                    permissionRequest.value?.id == event.requestId
                                ) {
                                    permissionRequest.value = null
                                }
                            }
                            // session.idle above is the single completion signal for voice;
                            // handling session.status too would finish the same turn twice.
                            OpenCodeEvent.ServerConnected,
                            is OpenCodeEvent.MessageUpdated,
                            is OpenCodeEvent.SessionCreated,
                            is OpenCodeEvent.SessionUpdated,
                            is OpenCodeEvent.SessionStatusChanged,
                            is OpenCodeEvent.QuestionAsked,
                            is OpenCodeEvent.Unknown,
                            -> Unit
                        }
                    }
            }
    }

    fun startListening() {
        if (backend == null) return
        listeningJob?.cancel()
        userText.value = ""
        responseParts.clear()
        textPartIds.clear()
        responseText.value = ""
        partialText.value = ""
        errorText.value = null
        permissionRequest.value = null
        responseHandled = false
        recognitionHelp.value = false
        recognitionNotice.value = null
        assistantState.value = InAppCallState.LISTENING

        listeningJob =
            scope.launch {
                var silentSegments = 0
                var onDevice = false
                var triedOnDevice = false
                var networkFailure = false
                while (isActive) {
                    var outcome = VoiceDictationOutcome.REPORT
                    speech.startListening(language = inAppSpeechLanguageTag(context), onDevice = onDevice).collect { result ->
                        when (result) {
                            SpeechResult.Ready,
                            SpeechResult.Listening,
                            -> assistantState.value = InAppCallState.LISTENING
                            SpeechResult.Processing -> assistantState.value = InAppCallState.THINKING
                            is SpeechResult.PartialResult -> partialText.value = result.text
                            is SpeechResult.Result -> {
                                silentSegments = 0
                                submitRecognizedText(result.text)
                                outcome = VoiceDictationOutcome.FINISH
                            }
                            is SpeechResult.Error -> {
                                // Some recognisers deliver a partial utterance followed by an
                                // empty final bundle. Keep that utterance instead of discarding it.
                                val partial = partialText.value.trim()
                                val isNetworkError = SpeechRecognitionFallback.isNetworkError(result.code)
                                if (isNetworkError) networkFailure = true
                                if (isNetworkError && partial.isNotBlank()) {
                                    submitRecognizedText(partial)
                                    outcome = VoiceDictationOutcome.FINISH
                                } else if (SpeechRecognitionFallback.shouldTryOnDevice(result.code, triedOnDevice, speech.isOnDeviceAvailable())) {
                                    triedOnDevice = true
                                    onDevice = true
                                    silentSegments = 0
                                    recognitionNotice.value = context.getString(R.string.voice_trying_on_device)
                                    outcome = VoiceDictationOutcome.RESTART
                                } else {
                                    outcome = VoiceDictationPolicy.outcomeFor(
                                        code = result.code,
                                        hasTranscript = partial.isNotBlank(),
                                        consecutiveFailures = silentSegments + 1,
                                    )
                                    when (outcome) {
                                        VoiceDictationOutcome.RESTART -> silentSegments++
                                        VoiceDictationOutcome.FINISH -> submitRecognizedText(partial)
                                        VoiceDictationOutcome.REPORT -> {
                                            recognitionNotice.value = null
                                            if (isNetworkError || networkFailure) {
                                                recognitionHelp.value = true
                                                showError(context.getString(R.string.voice_recognition_network_help))
                                            } else showError(result.message)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (outcome != VoiceDictationOutcome.RESTART) break
                    partialText.value = ""
                    assistantState.value = InAppCallState.LISTENING
                    delay(IN_APP_SPEECH_RESTART_DELAY_MS)
                }
            }
    }

    private fun submitRecognizedText(text: String) {
        userText.value = text
        partialText.value = ""
        sendToOpenCode(text)
    }

    private fun sendToOpenCode(text: String) {
        val activeBackend = backend ?: return
        assistantState.value = InAppCallState.THINKING
        responseText.value = ""
        scope.launch {
            runCatching {
                val targetSessionId =
                    sessionId ?: activeBackend.createSession(
                        title = "Voice: ${text.take(48)}",
                        directory = preferredWorkspace,
                    ).id
                sessionId = targetSessionId
                if (settings.continuousConversation) settings.assistantSessionId = targetSessionId
                activeBackend.sendMessage(
                    targetSessionId,
                    PromptRequest(
                        text = text,
                        providerId = settings.assistantProviderId ?: settings.selectedProviderId,
                        modelId = settings.assistantModelId ?: settings.selectedModelId,
                        agent = settings.selectedAgentId,
                    ),
                )
            }.onFailure { showError(it.message ?: context.getString(R.string.voice_send_failed)) }
        }
    }

    private fun onResponseComplete() {
        if (responseHandled) return
        responseHandled = true
        val answer = responseText.value.trim()
        if (answer.isEmpty()) {
            showError(context.getString(R.string.voice_no_answer_text))
            return
        }
        responseJob =
            scope.launch {
                assistantState.value = InAppCallState.SPEAKING
                tts.configure(ttsConfiguration())
                val spoken = speakInterruptibly(answer)
                if (!sessionVisible) return@launch
                if (bargedIn) {
                    // The wake word cut in. Take the question that prompted it rather than
                    // announcing the answer nobody is still listening to.
                    bargedIn = false
                    assistantState.value = InAppCallState.DONE
                    if (sessionVisible) startListening()
                    return@launch
                }
                if (!spoken) {
                    showError(context.getString(R.string.tts_error))
                    return@launch
                }
                assistantState.value = InAppCallState.DONE
                if (sessionVisible) {
                    delay(300)
                    if (sessionVisible) startListening()
                }
            }
    }

    /**
     * Reads [answer] out with the wake word left listening, so it can be cut short.
     *
     * The wake-word service is otherwise stopped for the whole session; it is handed the
     * microphone back for exactly the stretch where this session is not using it, and told to give
     * it up again the moment playback ends however it ends.
     */
    private suspend fun speakInterruptibly(answer: String): Boolean {
        val token = sessionToken
        token?.let { WakeWordService.setSpeaking(it, true) }
        return try {
            tts.speak(answer)
        } finally {
            token?.let { WakeWordService.setSpeaking(it, false) }
        }
    }

    private fun onWakeWordInterrupt() {
        if (!sessionVisible) return
        bargedIn = true
        tts.stop()
    }

    fun respondPermission(response: PermissionResponse) {
        val activeBackend = backend ?: return
        val request = permissionRequest.value ?: return
        scope.launch {
            runCatching {
                activeBackend.respondToPermission(
                    sessionId = request.sessionId,
                    permissionId = request.id,
                    response = response,
                    remember = response == PermissionResponse.ALWAYS,
                )
            }.onSuccess {
                permissionRequest.value = null
                assistantState.value = InAppCallState.THINKING
            }.onFailure { showError(it.message ?: context.getString(R.string.voice_permission_send_failed)) }
        }
    }

    private fun showError(message: String) {
        assistantState.value = InAppCallState.ERROR
        errorText.value = message
    }
}

private enum class InAppCallState { IDLE, LISTENING, THINKING, PERMISSION, SPEAKING, DONE, ERROR }
private const val IN_APP_SPEECH_RESTART_DELAY_MS = 200L
private fun inAppSpeechLanguageTag(context: Context): String =
    context.resources.configuration.locales[0]?.toLanguageTag()?.takeIf { it.isNotBlank() } ?: "en-US"

@Composable
fun InAppVoiceCallDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val call = remember { InAppVoiceCall(context.applicationContext) }
    var expanded by remember { mutableStateOf(false) }
    var speedExpanded by remember { mutableStateOf(false) }
    DisposableEffect(call) { call.start(); onDispose { call.close() } }
    Dialog(onDismissRequest = onClose) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.voice_call_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(when (call.assistantState.value) {
                    InAppCallState.LISTENING -> R.string.voice_state_listening
                    InAppCallState.THINKING -> R.string.voice_state_thinking
                    InAppCallState.PERMISSION -> R.string.permission_required
                    InAppCallState.SPEAKING -> R.string.voice_state_speaking
                    InAppCallState.DONE -> R.string.voice_state_done
                    InAppCallState.ERROR -> R.string.voice_state_error
                    InAppCallState.IDLE -> R.string.voice_state_idle
                }))
                Box {
                    OutlinedButton(onClick = { expanded = true }) { Text(stringResource(R.string.voice_call_change_voice)) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        listOf("ar-EG-SalmaNeural" to "Salma · مصرية", "ar-EG-ShakirNeural" to "Shakir · مصري", "ar-SA-ZariyahNeural" to "Zariyah · سعودية", "ar-SA-HamedNeural" to "Hamed · سعودي", "en-US-AriaNeural" to "Aria · English", "en-US-GuyNeural" to "Guy · English").forEach { (id, label) ->
                            DropdownMenuItem(text = { Text((if (id == call.selectedVoice.value) "✓ " else "") + label) }, onClick = { call.selectVoice(id); expanded = false })
                        }
                    }
                }
                Box {
                    OutlinedButton(onClick = { speedExpanded = true }) {
                        Text(stringResource(R.string.tts_speech_rate_label) + " · " + String.format(java.util.Locale.US, "%.1fx", call.selectedRate.floatValue))
                    }
                    DropdownMenu(expanded = speedExpanded, onDismissRequest = { speedExpanded = false }) {
                        listOf(0.8f, 1.0f, 1.2f, 1.4f, 1.6f, 2.0f).forEach { rate ->
                            DropdownMenuItem(text = { Text(String.format(java.util.Locale.US, "%.1fx", rate)) }, onClick = { call.selectRate(rate); speedExpanded = false })
                        }
                    }
                }
                Text(stringResource(R.string.tts_edge_disclosure), style = MaterialTheme.typography.bodySmall)
                call.recognitionNotice.value?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                val spoken = call.partialText.value.ifBlank { call.userText.value }
                if (spoken.isNotBlank()) Text(spoken, style = MaterialTheme.typography.bodyMedium)
                if (call.responseText.value.isNotBlank()) Text(call.responseText.value, style = MaterialTheme.typography.bodyLarge)
                call.permissionRequest.value?.let { request ->
                    Text(request.permission)
                    request.patterns.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Row { TextButton(onClick = { call.respondPermission(PermissionResponse.REJECT) }) { Text(stringResource(R.string.reject)) }; TextButton(onClick = { call.respondPermission(PermissionResponse.ONCE) }) { Text(stringResource(R.string.allow_once)) } }
                }
                call.errorText.value?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = { call.startListening() }) { Text(stringResource(R.string.voice_retry_button)) } }
                if (call.recognitionHelp.value) {
                    TextButton(onClick = {
                        val settingsIntent = android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(settingsIntent) }.onFailure {
                            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }) { Text(stringResource(R.string.voice_open_recognition_settings)) }
                }
                Row { OutlinedButton(onClick = { call.startListening() }, enabled = call.assistantState.value == InAppCallState.DONE) { Text(stringResource(R.string.cd_microphone)) }; Spacer(Modifier.weight(1f)); Button(onClick = onClose) { Text(stringResource(R.string.voice_call_end)) } }
            }
        }
    }
}
