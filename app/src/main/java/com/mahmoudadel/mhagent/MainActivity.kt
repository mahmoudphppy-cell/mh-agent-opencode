package com.mahmoudadel.mhagent

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mahmoudadel.mhagent.core.locale.AppLanguage
import com.mahmoudadel.mhagent.core.notification.RuntimeNotificationHelper
import com.mahmoudadel.mhagent.feature.assistant.AssistantStatus
import com.mahmoudadel.mhagent.feature.assistant.MhAgentVoiceInteractionService
import com.mahmoudadel.mhagent.ui.ChatDeepLink
import com.mahmoudadel.mhagent.ui.MhAgentApp
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var chatDeepLink by mutableStateOf<ChatDeepLink?>(null)
    private var deepLinkToken = 0L
    private var assistantActive by mutableStateOf(false)

    private val app: MhAgentApplication
        get() = application as MhAgentApplication

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.applyTo(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleDeepLink(intent)
        assistantActive = AssistantStatus.isActive(this)

        if (intent?.getBooleanExtra(EXTRA_START_VOICE, false) == true) {
            // Long-press launcher shortcut: straight into a spoken conversation.
            openAssistantSettings()
            intent.removeExtra(EXTRA_START_VOICE)
        }

        setContent {
            Box {
                MhAgentApp(
                    onOpenAssistantSettings = ::openAssistantSettings,
                    assistantActive = assistantActive,
                    chatDeepLink = chatDeepLink,
                    onChatDeepLinkConsumed = { chatDeepLink = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        assistantActive = AssistantStatus.isActive(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        intent ?: return
        val sessionId =
            intent.getStringExtra(RuntimeNotificationHelper.EXTRA_TARGET_SESSION_ID)
                ?.takeIf(String::isNotBlank) ?: return
        deepLinkToken += 1
        chatDeepLink =
            ChatDeepLink(
                sessionId = sessionId,
                runtimeId = intent.getStringExtra(RuntimeNotificationHelper.EXTRA_RUNTIME_ID),
                token = deepLinkToken,
            )
        // Consume the extras at once: the activity keeps this intent across configuration changes,
        // and re-delivering it would yank the user back to a chat they have already left.
        intent.removeExtra(RuntimeNotificationHelper.EXTRA_TARGET_SESSION_ID)
        intent.removeExtra(RuntimeNotificationHelper.EXTRA_RUNTIME_ID)
    }

    /** Opens the voice conversation UI, or the system assistant picker when MH Agent is not the
     * default assistant yet. */
    private fun openAssistantSettings() {
        if (assistantActive) {
            MhAgentVoiceInteractionService.show(this, UUID.randomUUID().toString())
            return
        }
        val opened =
            listOf(
                Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            ).any { intent ->
                runCatching {
                    startActivity(intent)
                    true
                }.getOrDefault(false)
            }

        if (!opened) {
            Toast.makeText(this, R.string.could_not_open_settings, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val EXTRA_START_VOICE = "com.mahmoudadel.mhagent.extra.START_VOICE"
    }
}
