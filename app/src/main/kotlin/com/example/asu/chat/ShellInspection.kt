package com.example.asu.chat

import android.content.Context
import com.example.asu.ExecutionControl
import com.example.asu.core.AsuMode
import com.example.asu.executor.*
import com.example.asu.monitor.ModeStore
import com.example.asu.termux.TermuxReadiness
import kotlinx.coroutines.*
import java.util.UUID

/** Explicit read-only request. No arbitrary command, path expansion or model-provided payload. */
internal object ShellInspection {
    private val intent = Regex("""(?i)(?:tolong |coba )?(?:cek|periksa|pastikan|verifikasi) (?:apakah )?(?:berkas|file) (~/[a-z0-9][a-z0-9_.-]{0,99}) (?:ada )?di termux(?: (?:dengan |sesuai )?sha256 ([a-f0-9]{64}))?[?]?""")
    data class Request(val path: String, val expected: String)
    fun parse(text: String): Request? {
        if (text.length > 260) return null
        val match = intent.matchEntire(text.trim()) ?: return null
        return Request(match.groupValues[1], match.groupValues[2])
    }

    suspend fun inspect(ctx: Context, request: Request, executor: ActionExecutor): String {
        val ticket = ExecutionControl.ticket(ctx)
        val id = "probe-" + UUID.randomUUID()
        val unknown = "Hasil pemeriksaan Termux belum pasti. Tidak ada pengulangan otomatis."
        if (!ReadPathPolicy.validateProbePath(request.path).valid)
            return "Jalur tidak dapat diperiksa. Gunakan berkas kerja biasa di home Termux."
        fun live() = ExecutionControl.valid(ctx, ticket) && ModeStore(ctx).get() == AsuMode.ON
        if (!live()) return "Pemeriksaan perlu mode ON dan sesi aktif. Tidak ada perintah yang dikirim."
        if (ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            return TermuxReadiness.inspect(ctx)
        suspend fun run(command: String, step: String): ActionResult? {
            currentCoroutineContext().ensureActive()
            if (!live()) return null
            val reply = CompletableDeferred<ActionResult>()
            val initial = executor.executeRunTermux(ctx, command, "Periksa berkas Termux", id, step) { reply.complete(it) }
            val result = if (initial.isDispatched) withTimeoutOrNull(15000) { reply.await() } else initial
            return result?.takeIf { live() }
        }
        val exists = run("test -e " + request.path, "exists") ?: return unknown
        if (exists.status == ActionStatus.NEED_APPROVAL) return "Tinjau izin pemeriksaan Termux di Aktivitas."
        if (!exists.isSuccess || exists.exitCode != 0 || exists.stdout.isNotBlank() || exists.stderr.isNotBlank())
            return "Keberadaan berkas belum terbukti. Periksa jalur, akses dan konfigurasi Termux."
        if (request.expected.isEmpty()) return "Termux mengonfirmasi jalur tersedia. Isi berkas belum diperiksa."
        val result = run("sha256sum " + request.path, "compare") ?: return unknown
        if (result.status == ActionStatus.NEED_APPROVAL) return "Tinjau izin pembandingan di Aktivitas."
        return compare(request, result)
    }

    internal fun compare(request: Request, result: ActionResult): String {
        val path = ReadPathPolicy.TERMUX_HOME + request.path.drop(1)
        val value = result.stdout.trimEnd('\r','\n')
        val hash = value.take(64)
        if (!result.isSuccess || result.exitCode != 0 || result.stderr.isNotBlank() ||
            !hash.matches(Regex("[0-9a-fA-F]{64}")) || value != "$hash  $path")
            return "Sidik berkas belum dapat diverifikasi."
        return if (hash.equals(request.expected,true)) "SHA-256 berkas cocok dengan nilai yang kamu berikan."
            else "SHA-256 berbeda. Periksa versi berkas sebelum melanjutkan."
    }
}
