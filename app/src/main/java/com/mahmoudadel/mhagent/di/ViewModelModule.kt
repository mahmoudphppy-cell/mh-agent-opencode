package com.mahmoudadel.mhagent.di

import com.mahmoudadel.mhagent.MhAgentApplication
import com.mahmoudadel.mhagent.data.connection.SecureSettingsRepository
import com.mahmoudadel.mhagent.data.settings.AppPreferencesRepository
import com.mahmoudadel.mhagent.feature.activity.ActivityViewModel
import com.mahmoudadel.mhagent.feature.chat.ChatViewModel
import com.mahmoudadel.mhagent.feature.settings.SettingsViewModel
import com.mahmoudadel.mhagent.feature.workspace.WorkspaceViewModel
import com.mahmoudadel.mhagent.runtime.local.CustomProviderModelFetcher
import kotlinx.coroutines.flow.first
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.io.File

val viewModelModule =
    module {

        viewModel {
            val app = androidContext().applicationContext as MhAgentApplication
            val preferences: AppPreferencesRepository = get()
            val settings: SecureSettingsRepository = get()
            ChatViewModel(
                draftRepo = get(),
                pullRequestStatuses = get(),
                // Same Codex fast-mode wiring as the factory in ui/MhAgentApp.kt; keep the two in step.
                onCodexFastModeChanged = preferences::setCodexFastMode,
                initialCodexFastMode = settings.codexFastMode,
                // Kept in step with the hand-rolled factory in ui/MhAgentApp.kt: both construction
                // paths have to park the connection probe and stall watchdog while the app is
                // backgrounded, or whichever one the screen happens to use decides whether those
                // 30-second loops keep polling out of sight.
                awaitForeground = { app.appForeground.foreground.first { visible -> visible } },
                videoNotSupportedMessage = androidContext().getString(com.mahmoudadel.mhagent.R.string.error_video_not_supported),
                workspaceAttachmentNoteTemplate =
                    androidContext().getString(
                        com.mahmoudadel.mhagent.R.string.chat_workspace_attachment_note,
                    ),
            )
        }

        viewModel {
            WorkspaceViewModel(
                registry = get(),
                catalog = get(),
                localRuntimeManager = get(),
                localRuntimeController = get(),
                settings = get(),
                workspaceHostDir = File(androidContext().filesDir, "runtime/workspace"),
                incompleteConnectionMessage = androidContext().getString(com.mahmoudadel.mhagent.R.string.connection_info_incomplete),
            )
        }

        viewModel {
            SettingsViewModel(
                catalog = get(),
                preferences = get(),
                credentials = get(),
                customProviders = get(),
                settings = get(),
                registry = get(),
                voskModels = get(),
                providerDisconnectRejectedMessage =
                    androidContext().getString(com.mahmoudadel.mhagent.R.string.provider_disconnect_rejected),
                customProviderInvalidMessage =
                    androidContext().getString(com.mahmoudadel.mhagent.R.string.provider_custom_invalid),
                modelFetcher = CustomProviderModelFetcher(get()),
                customProviderFetchNeedsBaseUrlMessage =
                    androidContext().getString(com.mahmoudadel.mhagent.R.string.provider_custom_fetch_needs_base_url),
                customProviderFetchEmptyMessage =
                    androidContext().getString(com.mahmoudadel.mhagent.R.string.provider_custom_fetch_empty),
                customProviderFetchFailedMessage =
                    androidContext().getString(com.mahmoudadel.mhagent.R.string.provider_custom_fetch_failed),
            )
        }

        viewModel {
            ActivityViewModel(
                catalog = get(),
                activity = get(),
            )
        }
    }
