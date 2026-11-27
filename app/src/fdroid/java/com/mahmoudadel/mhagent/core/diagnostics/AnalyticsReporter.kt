package com.mahmoudadel.mhagent.core.diagnostics

import android.content.Context

/**
 * Deliberately empty analytics sink.
 *
 * MH Agent ships no analytics SDK: nothing about how the app is used leaves the device, and the
 * call sites that would have recorded an event stay in place so the surrounding code reads the
 * same either way. Both flavors carry this same no-op implementation.
 */
object AnalyticsReporter {
    fun install(
        context: Context,
        enabled: Boolean = false,
    ) = Unit

    fun setEnabled(enabled: Boolean) = Unit

    fun recordRuntimeSessionCompleted() = Unit

    fun recordRuntimeSessionError() = Unit

    fun recordRuntimeSessionStalled(reason: StallReason) = Unit
}
