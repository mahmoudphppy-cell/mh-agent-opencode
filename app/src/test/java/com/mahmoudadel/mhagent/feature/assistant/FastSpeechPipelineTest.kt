package com.mahmoudadel.mhagent.feature.assistant

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class FastSpeechPipelineTest {
    @Test fun chunksPreserveTextAndKeepWordsAndEmojiIntact() {
        val text = ("أهلاً بك في المحادثة الصوتية. " + "هذا اختبار طويل ومفيد للغاية 😊 ".repeat(40))
        val chunks = FastSpeechChunks.split(text)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.size > 2)
        assertTrue(chunks.first().length <= 160)
        assertTrue(chunks.all { it.length <= 300 })
        assertTrue(chunks.none { it.isNotEmpty() && (Character.isLowSurrogate(it.first()) || Character.isHighSurrogate(it.last())) })
    }
    @Test fun networkPrefetchRunsBeforeCurrentPlaybackEnds() = runBlocking {
        val secondStarted = CompletableDeferred<Unit>()
        val played = mutableListOf<String>()
        val result = async {
            prefetchSpeech(listOf("first", "second"),
                synthesize = { text -> if (text == "second") secondStarted.complete(Unit); text },
                play = { audio -> if (audio == "first") secondStarted.await(); played += audio; true },
            )
        }
        assertTrue(result.await())
        assertEquals(listOf("first", "second"), played)
    }
    @Test fun failedPlaybackCancelsPendingWork() = runBlocking {
        val block = CompletableDeferred<Unit>()
        val task = async {
            prefetchSpeech(listOf("first", "second"),
                synthesize = { if (it == "second") block.await(); it },
                play = { yield(); false },
            )
        }
        assertFalse(task.await())
    }
}
