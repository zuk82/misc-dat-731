package com.example.asu.core


/** Never forward text, exception messages, identifiers or caller-supplied
 * stack frames to logcat. A runtime call site is stable within this build. */
internal object DiagnosticLog {
    fun category(error: Throwable?) = when (error) {
        null -> "EVENT"
        is SecurityException -> "DENIED"
        is IllegalArgumentException -> "INPUT"
        is java.io.IOException -> "IO"
        is java.util.concurrent.CancellationException -> "CANCEL"
        is IllegalStateException -> "STATE"
        is OutOfMemoryError -> "MEMORY"
        else -> "OTHER"
    }

    private fun code(error: Throwable?): String {
        val site = Throwable().stackTrace.firstOrNull {
            it.className != DiagnosticLog::class.java.name && it.className != StructuredErrorLogger::class.java.name
        }
        return "ASU-${category(error)}-${site?.className?.hashCode()}-${site?.lineNumber}"
    }

    @Suppress("UNUSED_PARAMETER")
    fun w(tag: String?, msg: String?, error: Throwable? = null) = android.util.Log.w("aSu",code(error))
    @Suppress("UNUSED_PARAMETER")
    fun e(tag: String?, msg: String?, error: Throwable? = null) = android.util.Log.e("aSu",code(error))
    @Suppress("UNUSED_PARAMETER")
    fun d(tag: String?, msg: String?, error: Throwable? = null) = android.util.Log.d("aSu",code(error))
    @Suppress("UNUSED_PARAMETER")
    fun i(tag: String?, msg: String?, error: Throwable? = null) = android.util.Log.i("aSu",code(error))
}

object StructuredErrorLogger {
    fun warn(tag: String, event: String, error: Throwable) {
        DiagnosticLog.w(tag, event, error)
    }

    fun error(tag: String, event: String, error: Throwable) {
        DiagnosticLog.e(tag, event, error)
    }
}
