package com.example.asu

import com.example.asu.core.StructuredErrorLogger
import android.app.Application
import android.content.Context
import com.example.asu.core.DiagnosticLog
import java.io.File

/** Only a fixed code and category survive. Replace legacy raw reports on write. */
object CrashLogger {
    const val FILE_NAME = "crash.txt"
    const val MAX_BYTES = 64 * 1024

    @Volatile
    private var installed = false

    fun install(app: Application) {
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                record(app, thread.name, error)
            } catch (error: Throwable) {
                StructuredErrorLogger.error("CrashLogger", "CRASH_LOG_CAPTURE_FAILED", error)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun record(context: Context, threadName: String, error: Throwable, now: Long = System.currentTimeMillis()) {
        val entry = format(threadName, error, now, "")
        val dirs = listOfNotNull(
            try { context.getExternalFilesDir(null) } catch (_: Throwable) { null },
            try { context.filesDir } catch (_: Throwable) { null }
        )
        for (dir in dirs) {
            try {
                val file = File(dir, FILE_NAME)
                file.writeText(entry)
            } catch (error: Throwable) {
                StructuredErrorLogger.error("CrashLogger", "CRASH_LOG_WRITE_FAILED", error)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    internal fun format(threadName: String, error: Throwable, now: Long, device: String): String =
        "ASU-CRASH-01 ${DiagnosticLog.category(error)}\n"

    /** Menjaga ukuran file: bila melebihi [max] karakter, bagian terbaru yang dipertahankan. */
    internal fun trim(text: String, max: Int): String = if (text.length <= max) text else text.takeLast(max)
}
