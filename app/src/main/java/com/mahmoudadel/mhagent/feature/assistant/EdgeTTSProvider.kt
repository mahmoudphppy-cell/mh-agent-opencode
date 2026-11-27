package com.mahmoudadel.mhagent.feature.assistant

import android.content.Context
import android.media.MediaPlayer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlin.coroutines.resume

/** Edge read-aloud. Network synthesis is optional and text is sent to Microsoft. */
internal class EdgeTTSProvider(
    private val context: Context,
    httpClient: OkHttpClient,
    private val config: TTSProviderConfig.Edge,
) : TTSProvider {
    private val client = httpClient.newBuilder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS).build()
    private val mutex = Mutex()
    private val generation = AtomicLong()
    private val lock = Any()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var stopPlayback: (() -> Unit)? = null
    @Volatile private var closed = false
    override val isReady: Boolean get() = !closed

    override suspend fun speak(text: String, queueMode: TTSQueueMode, onPlaybackStarted: () -> Unit): Boolean {
        if (queueMode == TTSQueueMode.FLUSH) stop()
        val current = generation.get()
        return mutex.withLock {
            if (closed || current != generation.get()) return@withLock false
            try {
                prefetchSpeech(
                    chunks = FastSpeechChunks.split(text),
                    synthesize = { chunk ->
                        withTimeoutOrNull(60_000) { synthesize(chunk, current) }
                            ?: throw IOException("Edge synthesis timed out")
                    },
                    play = { audio -> current == generation.get() && play(audio, current, onPlaybackStarted) },
                )
            } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
        }
    }

    internal suspend fun synthesize(text: String, current: Long): ByteArray = suspendCancellableCoroutine { cont ->
        val output = ByteArrayOutputStream()
        val completed = AtomicBoolean(false)
        fun fail(e: Throwable) {
            if (completed.compareAndSet(false, true) && cont.isActive) cont.resumeWith(Result.failure(e))
        }
        val connection = UUID.randomUUID().toString().replace("-", "")
        val token = EdgeDrm.generate(System.currentTimeMillis() / 1000.0)
        val url = "https://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
            "?TrustedClientToken=6A5AA1D4EAFF4E9FB37E23D68491D6F4&ConnectionId=$connection" +
            "&Sec-MS-GEC=$token&Sec-MS-GEC-Version=2-143.0.3650.75"
        val request = Request.Builder().url(url)
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("Pragma", "no-cache").header("Cache-Control", "no-cache")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cookie", "muid=${UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US)};")
            .build()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val timestamp = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
                    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
                webSocket.send("X-Timestamp:$timestamp\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n" +
                    "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n")
                val rate = ((config.speechRate - 1f) * 100).toInt().coerceIn(-80, 100)
                val pitch = ((config.pitch - 1f) * 50).toInt().coerceIn(-50, 50)
                val escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
                    .filter { it == '\n' || it == '\r' || it == '\t' || it >= ' ' }
                val voice = config.voice.replace(Regex("[^A-Za-z0-9-]"), "")
                val ssml = "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"en-US\"><voice name=\"$voice\"><prosody pitch=\"${if (pitch >= 0) "+" else ""}${pitch}Hz\" rate=\"${if (rate >= 0) "+" else ""}${rate}%\" volume=\"+0%\">$escaped</prosody></voice></speak>"
                webSocket.send("X-RequestId:$connection\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:${timestamp}Z\r\nPath:ssml\r\n\r\n$ssml")
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val data = bytes.toByteArray()
                if (data.size < 2) { fail(IOException("Invalid Edge audio frame")); webSocket.cancel(); return }
                val header = ((data[0].toInt() and 255) shl 8) or (data[1].toInt() and 255)
                val start = header + 2
                if (start > data.size || output.size() + data.size - start > 25 * 1024 * 1024) {
                    fail(IOException("Invalid or oversized Edge audio")); webSocket.cancel(); return
                }
                val headers = String(data, 2, header, Charsets.UTF_8)
                if (headers.contains("Path:audio")) output.write(data, start, data.size - start)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("Path:turn.end")) {
                    if (completed.compareAndSet(false, true) && cont.isActive) {
                        if (output.size() > 0) cont.resume(output.toByteArray())
                        else cont.resumeWith(Result.failure(IOException("Edge returned no audio")))
                    }
                    webSocket.close(1000, null)
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { fail(t) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { fail(IOException("Edge closed before audio completed")) }
        }
        synchronized(lock) {
            if (current != generation.get() || closed) fail(IOException("Stopped"))
            else socket = client.newWebSocket(request, listener)
        }
        cont.invokeOnCancellation { synchronized(lock) { socket?.cancel(); socket = null } }
    }

    private suspend fun play(audio: ByteArray, current: Long, started: () -> Unit): Boolean {
        val file = withContext(Dispatchers.IO) { File.createTempFile("edge-tts-", ".mp3", context.cacheDir).apply { writeBytes(audio) } }
        try {
            return withTimeoutOrNull(120_000) {
                suspendCancellableCoroutine { cont ->
                    val player = MediaPlayer()
                    val done = AtomicBoolean(false)
                    fun finish(ok: Boolean) {
                        if (done.compareAndSet(false, true)) {
                            stopPlayback = null
                            runCatching { player.release() }
                            if (cont.isActive) cont.resume(ok)
                        }
                    }
                    player.setOnPreparedListener { if (cont.isActive) { started(); it.start() } else finish(false) }
                    player.setOnCompletionListener { finish(true) }
                    player.setOnErrorListener { _, _, _ -> finish(false); true }
                    cont.invokeOnCancellation { finish(false) }
                    synchronized(lock) {
                        if (current != generation.get() || closed) finish(false)
                        else {
                            stopPlayback = { finish(false) }
                            runCatching { player.setDataSource(file.absolutePath); player.prepareAsync() }.onFailure { finish(false) }
                        }
                    }
                }
            } ?: false
        } finally { withContext(NonCancellable + Dispatchers.IO) { file.delete() } }
    }
    override fun stop() = synchronized(lock) {
        generation.incrementAndGet()
        socket?.cancel(); socket = null
        stopPlayback?.invoke()
        Unit
    }
    override fun shutdown() { closed = true; stop() }
}
