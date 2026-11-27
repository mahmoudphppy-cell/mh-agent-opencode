package com.mahmoudadel.mhagent.runtime.local

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.json.JSONObject

internal object PiEvents {
    private val json = Json { ignoreUnknownKeys = true }
    fun parse(line: String): Pair<String, String>? = runCatching {
        val root = json.parseToJsonElement(line).jsonObject
        val type = root["type"]?.jsonPrimitive?.content ?: return null
        when (type) {
            "message_update" -> {
                val event = root["assistantMessageEvent"]?.jsonObject ?: return null
                if (event["type"]?.jsonPrimitive?.content == "text_delta") "text" to (event["delta"]?.jsonPrimitive?.content ?: "") else null
            }
            "message_end" -> {
                val msg = root["message"]?.jsonObject ?: return null
                if (msg["role"]?.jsonPrimitive?.content == "assistant" && msg["stopReason"]?.jsonPrimitive?.content == "error")
                    "fatal" to (msg["errorMessage"]?.jsonPrimitive?.content ?: "Model request failed") else null
            }
            "tool_execution_start" -> "tool" to (root["toolName"]?.jsonPrimitive?.content ?: "")
            "tool_execution_end" -> if (root["isError"]?.jsonPrimitive?.content == "true") "error" to "Tool failed" else null
            else -> null
        }
    }.getOrNull()
}

/** Runs a genuine Pi CLI against an on-device llama.cpp server; no cloud credentials. */
internal class OfflinePiRuntime(
    private val context: Context,
    private val runtimeDirectory: File,
    private val installed: () -> LocalRuntimeInstaller.InstalledRuntime?,
    private val access: LocalRuntimeAccessCoordinator,
    private val commandRunner: LocalRuntimeCommandRunner,
) {
    @Volatile private var server: Process? = null
    @Volatile private var agent: Process? = null
    @Volatile private var cancelled = false
    fun install(): LocalRuntimeCommandResult {
        val script = context.assets.open("scripts/install-offline-pi.sh").bufferedReader().use { it.readText() }
        return commandRunner.runExclusiveShell(script, 1800)
    }
    fun version(): LocalRuntimeCommandResult = commandRunner.runShell("test -s /root/.mh-agent-local/models/qwen3-0.6b-q8.gguf && test -x /usr/bin/llama-server && /usr/local/bin/pi --version", 40)
    fun stop() { cancelled = true; agent?.destroyForcibly(); server?.destroyForcibly() }
    suspend fun prompt(text: String, continueSession: Boolean, allowEdits: Boolean, onEvent: (String, String) -> Unit): String? = withContext(Dispatchers.IO) {
        require(text.isNotBlank())
        cancelled = false
        val watchdog = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "offline-agent-timeout").apply { isDaemon = true } }
        val logs = File(runtimeDirectory, "logs").apply { mkdirs() }
        val serverLog = File.createTempFile("local-model-", ".log", logs)
        val agentLog = File.createTempFile("local-agent-", ".log", logs)
        try {
            access.read {
                val runtime = installed() ?: error("Install the Android Linux environment first")
                val home = File(runtime.rootfs, "root/.mh-agent-local").apply { mkdirs() }
                val sessionDir = File(home, "sessions").apply { mkdirs() }
                val config = File(home, "pi-config").apply { mkdirs() }
                val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                val port = ServerSocket(0).use { it.localPort }
                val provider = JSONObject().put("baseUrl", "http://127.0.0.1:$port/v1").put("api", "openai-completions").put("apiKey", key)
                    .put("compat", JSONObject().put("supportsDeveloperRole", false).put("supportsReasoningEffort", false))
                    .put("models", JSONArray().put(JSONObject().put("id", "local-model").put("name", "Qwen3 Local").put("reasoning", false).put("contextWindow", 4096).put("maxTokens", 512)))
                File(config, "models.json").writeText(JSONObject().put("providers", JSONObject().put("local", provider)).toString())
                val workspace = File(runtimeDirectory, "workspace").apply { mkdirs() }
                val tmp = File(runtimeDirectory, "proot-tmp").apply { mkdirs() }
                fun makeProcess(args: List<String>, err: File): ProcessBuilder = ProcessBuilder(
                    listOf(runtime.commandSuite.proot.absolutePath, "--kill-on-exit", "--link2symlink", "-0", "-r", runtime.rootfs.absolutePath,
                        "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "${workspace.absolutePath}:/workspace", "-w", "/workspace") + args)
                    .redirectError(err).apply {
                        environment().clear()
                        environment().putAll(localRuntimeEnvironment(runtime.commandSuite.environment(), tmp))
                        environment()["PI_CODING_AGENT_DIR"] = "/root/.mh-agent-local/pi-config"
                        environment()["PI_TELEMETRY"] = "0"
                        environment()["PI_OFFLINE"] = "1"
                        environment()["NO_COLOR"] = "1"
                    }
                try {
                    if (cancelled) return@read "Stopped"
                    val model = makeProcess(listOf("/usr/bin/llama-server", "-m", "/root/.mh-agent-local/models/qwen3-0.6b-q8.gguf", "--host", "127.0.0.1", "--port", port.toString(), "--api-key", key, "-c", "4096", "-t", "2", "-np", "1", "-ngl", "0", "--no-webui", "--no-warmup", "--cache-ram", "0", "--jinja", "--reasoning-budget", "0"), serverLog)
                        .redirectErrorStream(true).redirectOutput(serverLog).start().also { server = it }
                    watchdog.schedule({ stop() }, 600, TimeUnit.SECONDS)
                    onEvent("status", "Loading local model")
                    var ready = false
                    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120)
                    while (!ready && model.isAlive && !cancelled && System.nanoTime() < deadline) {
                        ready = runCatching {
                            val c = URL("http://127.0.0.1:$port/v1/models").openConnection() as HttpURLConnection
                            c.connectTimeout = 1000; c.readTimeout = 1000; c.setRequestProperty("Authorization", "Bearer $key")
                            try { c.responseCode == 200 } finally { c.disconnect() }
                        }.getOrDefault(false)
                        if (!ready) Thread.sleep(500)
                    }
                    if (!ready) return@read if (cancelled) "Stopped" else "Local model could not start: " + serverLog.readText().takeLast(1200).replace(key, "[redacted]")
                    val args = mutableListOf("/usr/local/bin/pi", "--offline", "--no-extensions", "--no-skills", "--no-prompt-templates", "--no-context-files", "--session-dir", "/root/.mh-agent-local/sessions", "--model", "local/local-model", "--tools", if (allowEdits) "read,write,edit" else "read,grep,find,ls", "--mode", "json", "--print", "--system-prompt", "You are a coding assistant. Use available tools when asked. /no_think")
                    if (continueSession && sessionDir.listFiles()?.isNotEmpty() == true) args.add("--continue")
                    args.add(text + "\n/no_think")
                    val running = makeProcess(args, agentLog).start().also { agent = it }
                    running.outputStream.close()
                    var fatal: String? = null
                    running.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach { line ->
                        PiEvents.parse(line)?.let { event -> if (event.first == "fatal") fatal = event.second.replace(key, "[redacted]") else onEvent(event.first, event.second) }
                    } }
                    val exit = running.waitFor()
                    if (cancelled) "Stopped" else if (fatal != null) fatal else if (exit == 0) null else agentLog.readText().takeLast(1200).replace(key, "[redacted]").ifBlank { "Pi failed ($exit)" }
                } finally {
                    agent?.destroyForcibly(); agent = null
                    server?.destroyForcibly(); server = null
                    File(config, "models.json").delete()
                }
            }
        } finally { watchdog.shutdownNow(); serverLog.delete(); agentLog.delete() }
    }
}
