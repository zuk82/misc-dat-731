package com.example.asu

import com.example.asu.core.StructuredErrorLogger
import android.app.Application
import android.content.Context
import android.os.Build
import com.example.asu.policy.Redactor
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mencatat penyebab crash ke file agar bisa dibaca lewat Termux, walau aplikasi tidak bisa dibuka lagi:
 * /sdcard/Android/data/<applicationId>/files/crash.txt (dan salinan privat di filesDir).
 * Isi disensor dan dibatasi 64 KB (yang terbaru dipertahankan). Handler bawaan Android tetap dipanggil.
 */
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
        val device = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${context.packageName}"
        val entry = format(threadName, error, now, device)
        val dirs = listOfNotNull(
            try { context.getExternalFilesDir(null) } catch (_: Throwable) { null },
            try { context.filesDir } catch (_: Throwable) { null }
        )
        for (dir in dirs) {
            try {
                val file = File(dir, FILE_NAME)
                val existing = if (file.exists()) file.readText() else ""
                file.writeText(trim(existing + entry, MAX_BYTES))
            } catch (error: Throwable) {
                StructuredErrorLogger.error("CrashLogger", "CRASH_LOG_WRITE_FAILED", error)
            }
        }
    }

    internal fun format(threadName: String, error: Throwable, now: Long, device: String): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now))
        return "=== CRASH $time | thread: $threadName | $device ===\n${Redactor.redactLarge(trace)}\n"
    }

    /** Menjaga ukuran file: bila melebihi [max] karakter, bagian terbaru yang dipertahankan. */
    internal fun trim(text: String, max: Int): String = if (text.length <= max) text else text.takeLast(max)
}
