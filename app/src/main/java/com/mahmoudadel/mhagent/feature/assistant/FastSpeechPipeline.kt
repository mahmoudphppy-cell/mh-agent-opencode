package com.mahmoudadel.mhagent.feature.assistant

import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

/** Short first segment minimizes time to first audio; never split a word or a surrogate pair if avoidable. */
internal object FastSpeechChunks {
    fun split(text: String): List<String> {
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val limit = minOf(text.length, start + if (chunks.isEmpty()) 160 else 300)
            var end = limit
            if (limit < text.length) {
                // Prefer a complete sentence, but don't turn tiny phrases into dozens of network requests.
                val sentence = (start + 35 until limit).firstOrNull { i ->
                    text[i] in ".!?؟؛\n" && (i + 1 == text.length || text[i + 1].isWhitespace())
                }
                val space = (limit downTo start + 1).firstOrNull { text[it - 1].isWhitespace() }
                end = when {
                    sentence != null -> sentence + 1
                    space != null && space > start + 30 -> space
                    else -> limit
                }
                if (end < text.length && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) end--
            }
            chunks += text.substring(start, end)
            start = end
        }
        return chunks
    }
}

/** One segment ahead, bounded: network synthesis of the next runs during current playback. */
internal suspend fun <T> prefetchSpeech(
    chunks: List<String>,
    synthesize: suspend (String) -> T,
    play: suspend (T) -> Boolean,
): Boolean = supervisorScope {
    if (chunks.isEmpty()) return@supervisorScope true
    var pending = async { synthesize(chunks[0]) }
    try {
        for (i in chunks.indices) {
            val audio = pending.await()
            if (i + 1 < chunks.size) pending = async { synthesize(chunks[i + 1]) }
            if (!play(audio)) return@supervisorScope false
        }
        true
    } finally {
        pending.cancel()
    }
}
