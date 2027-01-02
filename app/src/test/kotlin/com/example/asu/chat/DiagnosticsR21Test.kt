package com.example.asu.chat

import android.app.Application
import com.example.asu.CrashLogger
import com.example.asu.core.StructuredErrorLogger
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DiagnosticsR21Test {
    @Test fun noRawContentInEitherCopyOrLog() {
        val app = RuntimeEnvironment.getApplication()
        val marker = "SYNTHETIC_PRIVATE_314"
        val files = listOf(app.filesDir, requireNotNull(app.getExternalFilesDir(null)))
            .map { File(it, CrashLogger.FILE_NAME) }
        files.forEach { it.writeText(marker) }
        val error = IllegalArgumentException(marker, RuntimeException(marker))
        error.stackTrace = arrayOf(StackTraceElement(marker, marker, marker, 13))
        CrashLogger.record(app, marker, error)
        files.forEach {
            val data = it.readText()
            check("CRASH" in data && "INPUT" in data && marker !in data)
        }
        val n = ShadowLog.getLogs().size
        StructuredErrorLogger.error(marker, marker, error)
        val entry = ShadowLog.getLogs().drop(n).single()
        check(entry.throwable == null && marker !in entry.msg && marker !in entry.tag && "INPUT" in entry.msg)
    }
}
