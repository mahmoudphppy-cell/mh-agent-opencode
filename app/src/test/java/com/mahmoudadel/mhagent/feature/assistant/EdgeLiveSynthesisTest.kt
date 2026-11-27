package com.mahmoudadel.mhagent.feature.assistant

import android.content.Context
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.mockito.Mockito.mock

/** Explicitly enabled integration test: uses the real production WebSocket and Microsoft endpoint. */
class EdgeLiveSynthesisTest {
    @Test fun liveArabicVoiceProducesMp3() = runBlocking {
        assumeTrue("Live Edge test is opt-in", System.getenv("MH_RUN_EDGE_LIVE_TEST") == "1")
        for (voice in listOf("ar-EG-SalmaNeural", "ar-EG-ShakirNeural")) {
            val provider = EdgeTTSProvider(mock(Context::class.java), OkHttpClient(), TTSProviderConfig.Edge(voice = voice, speechRate = 1.2f))
            try {
                val audio = withTimeout(45_000) { provider.synthesize("أهلاً، أنا مساعدك الصوتي. كيف أقدر أساعدك؟", 0L) }
                assertTrue("$voice returned too little audio", audio.size > 1000)
                val mp3Header = audio.size >= 3 && audio[0] == 'I'.code.toByte() && audio[1] == 'D'.code.toByte() && audio[2] == '3'.code.toByte()
                val frame = audio.size >= 2 && (audio[0].toInt() and 0xff) == 0xff && (audio[1].toInt() and 0xe0) == 0xe0
                assertTrue("$voice did not return MP3", mp3Header || frame)
                println("$voice: ${audio.size} bytes of MP3")
            } finally { provider.shutdown() }
        }
    }
}
