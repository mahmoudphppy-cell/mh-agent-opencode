package com.mahmoudadel.mhagent.feature.assistant

import android.speech.SpeechRecognizer
import org.junit.Assert.*
import org.junit.Test

class SpeechRecognitionFallbackTest {
    @Test fun networkFailureUsesAvailableOfflineServiceOnlyOnce() {
        assertTrue(SpeechRecognitionFallback.shouldTryOnDevice(SpeechRecognizer.ERROR_NETWORK, false, true))
        assertTrue(SpeechRecognitionFallback.shouldTryOnDevice(SpeechRecognizer.ERROR_NETWORK_TIMEOUT, false, true))
        assertFalse(SpeechRecognitionFallback.shouldTryOnDevice(SpeechRecognizer.ERROR_NETWORK, true, true))
        assertFalse(SpeechRecognitionFallback.shouldTryOnDevice(SpeechRecognizer.ERROR_NETWORK, false, false))
    }
    @Test fun otherErrorsNeverTriggerOfflineNetworkRecovery() {
        assertFalse(SpeechRecognitionFallback.shouldTryOnDevice(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, false, true))
        assertFalse(SpeechRecognitionFallback.shouldTryOnDevice(SpeechRecognizer.ERROR_NO_MATCH, false, true))
        assertFalse(SpeechRecognitionFallback.shouldTryOnDevice(null, false, true))
    }
}
