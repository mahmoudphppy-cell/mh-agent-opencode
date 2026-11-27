package com.mahmoudadel.mhagent.feature.assistant

import android.speech.SpeechRecognizer

/** Android recognizers can need the network; do not mistake their failure for Edge TTS failure. */
internal object SpeechRecognitionFallback {
    fun isNetworkError(code: Int?): Boolean =
        code == SpeechRecognizer.ERROR_NETWORK || code == SpeechRecognizer.ERROR_NETWORK_TIMEOUT

    fun shouldTryOnDevice(code: Int?, alreadyTried: Boolean, onDeviceAvailable: Boolean): Boolean =
        isNetworkError(code) && !alreadyTried && onDeviceAvailable
}
