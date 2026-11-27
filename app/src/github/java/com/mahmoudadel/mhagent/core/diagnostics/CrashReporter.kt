package com.mahmoudadel.mhagent.core.diagnostics

/**
 * Deliberately empty crash reporter.
 *
 * MH Agent ships no crash-reporting SDK: crashes stay in the on-device log written by
 * [CrashLog] and are visible in Settings -> Diagnostics. Both flavors carry this same no-op
 * implementation.
 */
object CrashReporter {
    fun install() = Unit

    fun setEnabled(enabled: Boolean) = Unit

    fun log(message: String) = Unit

    fun recordException(
        error: Throwable,
        message: String? = null,
        customKeys: Map<String, String> = emptyMap(),
    ) = Unit

    fun recordRuntimeSessionError(
        runtimeId: String,
        errorType: String?,
    ) = Unit
}
