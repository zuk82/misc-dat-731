package com.example.asu.core

import android.util.Log

/**
 * Shared structured failure logging for best-effort cleanup and diagnostics.
 *
 * Event names should be stable identifiers; contextual data belongs in the
 * structured message, while the Throwable is retained for stack-trace review.
 */
object StructuredErrorLogger {
    fun warn(tag: String, event: String, error: Throwable) {
        Log.w(tag, event, error)
    }

    fun error(tag: String, event: String, error: Throwable) {
        Log.e(tag, event, error)
    }
}
