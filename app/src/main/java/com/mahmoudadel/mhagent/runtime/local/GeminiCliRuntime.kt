package com.mahmoudadel.mhagent.runtime.local

import android.content.Context
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal object GeminiCliEvents {
    private val json = Json { ignoreUnknownKeys = true }
    sealed interface Event {
        data class Init(val session: String) : Event
        data class Text(val content: String) : Event
        data class Tool(val name: String) : Event
        data class ToolFailure(val message: String) : Event
        data class Result(val status: String) : Event
        data object Other : Event
    }
    fun parse(line: String): Event = runCatching {
        val obj = json.parseToJsonElement(line).jsonObject
        fun field(name: String): String = obj[name]?.jsonPrimitive?.content.orEmpty()
        when (field("type")) {
            "init" -> Event.Init(field("session_id"))
            "message" -> if (field("role") == "assistant") Event.Text(field("content")) else Event.Other
            "tool_use" -> Event.Tool(field("tool_name"))
            "tool_result" -> if (field("status") == "error") Event.ToolFailure(field("output").ifBlank { "Tool failed" }.take(1200)) else Event.Other
            "result" -> Event.Result(field("status"))
            else -> Event.Other
        }
    }.getOrDefault(Event.Other)
}

internal class GeminiCliRuntime(
    private val context: Context,
    private val runtimeDirectory: File,
    private val installed: () -> LocalRuntimeInstaller.InstalledRuntime?,
    private val access: LocalRuntimeAccessCoordinator,
    private val commandRunner: LocalRuntimeCommandRunner,
) {
    @Volatile private var process: Process? = null
    fun install(): LocalRuntimeCommandResult {
        val script = context.assets.open("scripts/install-gemini-cli.sh").bufferedReader().use { it.readText() }
        return commandRunner.runExclusiveShell(script, 900)
    }
    fun version(): LocalRuntimeCommandResult = commandRunner.runShell("/usr/local/bin/gemini --version", 20)
    fun stop() { process?.destroyForcibly() }
    suspend fun prompt(prompt: String, apiKey: String, sessionId: String?, allowEdits: Boolean, onEvent: (GeminiCliEvents.Event) -> Unit): String? = withContext(Dispatchers.IO) {
        require(prompt.isNotBlank() && apiKey.isNotBlank())
        val safeSession = sessionId?.takeIf { it.matches(Regex("[0-9a-fA-F-]{36}")) }
        val logDirectory = File(runtimeDirectory, "logs").apply { mkdirs() }
        val errorFile = File.createTempFile("gemini-cli-", ".log", logDirectory)
        val timeout = AtomicBoolean(false)
        var startedProcess: Process? = null
        val watchdog = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "gemini-timeout").apply { isDaemon = true } }
        try {
            access.read {
                val runtime = installed() ?: error("Install the Android Linux environment first")
                val workspace = File(runtimeDirectory, "workspace").apply { mkdirs() }
                val home = File(runtime.rootfs, "root/.mhagent-gemini-home/.gemini").apply { mkdirs() }
                val config = File(home, "settings.json")
                if (!config.exists()) config.writeText("""{"security":{"auth":{"selectedType":"gemini-api-key"}},"general":{"disableAutoUpdate":true,"disableAutoUpdateNotification":true}}""")
                val tmp = File(runtimeDirectory, "proot-tmp").apply { mkdirs() }
                val command = prootCommandPrefix(runtime.commandSuite, runtime.rootfs, workspace) +
                    listOf("-w", "/workspace", "/usr/local/bin/gemini", "--skip-trust", "-m", "gemini-2.5-flash", "-p", "", "--output-format", "stream-json", "--approval-mode", if (allowEdits) "auto_edit" else "default") +
                    (safeSession?.let { listOf("--resume", it) } ?: emptyList())
                val started = ProcessBuilder(command).redirectError(errorFile).apply {
                    environment().clear()
                    environment().putAll(localRuntimeEnvironment(runtime.commandSuite.environment(), tmp))
                    environment()["HOME"] = "/root/.mhagent-gemini-home"
                    environment()["GEMINI_API_KEY"] = apiKey
                    environment()["NO_COLOR"] = "1"
                    environment()["TERM"] = "xterm-256color"
                }.start().also { process = it }
                startedProcess = started
                watchdog.schedule({ timeout.set(true); started.destroyForcibly() }, 180, TimeUnit.SECONDS)
                started.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(prompt) }
                var success = false
                started.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        val event = GeminiCliEvents.parse(line)
                        if (event is GeminiCliEvents.Event.Result) success = event.status == "success"
                        if (event != GeminiCliEvents.Event.Other) onEvent(event)
                    }
                }
                val exit = started.waitFor()
                if (exit == 0 && success) null else if (timeout.get()) "Gemini CLI timed out" else {
                    errorFile.readText().takeLast(2500).replace(apiKey, "[redacted]").ifBlank { "Gemini CLI failed (exit $exit)" }
                }
            }
        } finally {
            startedProcess?.let { if (it.isAlive) it.destroyForcibly() }
            process = null
            watchdog.shutdownNow()
            errorFile.delete()
        }
    }
}
