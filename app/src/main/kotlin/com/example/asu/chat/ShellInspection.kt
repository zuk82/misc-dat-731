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
    private const val FILE = "(~/[a-z0-9][a-z0-9_.-]{0,99})"
    private val pair = Regex("""(?i)(?:tolong |coba )?bandingkan (?:berkas|file) $FILE (?:dan|dengan) $FILE di termux[?]?""")
    private val backup = Regex("""(?i)(?:tolong |coba )?(?:pilih|cari|temukan) (?:salinan|cadangan) (?:yang )?cocok (?:untuk|dengan) $FILE (?:antara|dari) $FILE (?:dan|atau) $FILE di termux[?]?""")
    private val chain = Regex("""(?i)(?:tolong |coba )?(?:bandingkan|cocokkan) (?:berkas|file) $FILE (?:dan|dengan) $FILE di termux[.,]? (?:jika|kalau|bila) (?:hasilnya )?(?:sama|cocok|sesuai),? (?:lanjutkan )?(?:bandingkan|cocokkan|cek|periksa) (?:juga |dengan )?(?:berkas |file )?$FILE[?.]?""")
    data class Request(val path: String, val expected: String, val other: String? = null, val fallback: String? = null, val thenCompare: String? = null)
    fun parse(text: String): Request? {
        if (text.length > 420) return null
        chain.matchEntire(text.trim())?.let {
            val paths = it.groupValues.drop(1)
            return Request(paths[0],"",paths[1],thenCompare=paths[2]).takeIf {
                paths.distinct().size == 3 && paths.all { p -> ReadPathPolicy.validateProbePath(p).valid }
            }
        }
        backup.matchEntire(text.trim())?.let {
            val paths = it.groupValues.drop(1)
            return Request(paths[0], "", paths[1], paths[2]).takeIf {
                paths.distinct().size == 3 && paths.all { p -> ReadPathPolicy.validateProbePath(p).valid }
            }
        }
        if (text.length > 260) return null
        pair.matchEntire(text.trim())?.let {
            val (first, second) = it.destructured
            return Request(first, "", second).takeIf { first != second &&
                ReadPathPolicy.validateProbePath(first).valid && ReadPathPolicy.validateProbePath(second).valid }
        }
        val match = intent.matchEntire(text.trim()) ?: return null
        return Request(match.groupValues[1], match.groupValues[2])
    }

    suspend fun inspect(ctx: Context, request: Request, executor: ActionExecutor, current: () -> Boolean = { true }): String {
        val ticket = ExecutionControl.ticket(ctx)
        val id = "probe-" + UUID.randomUUID()
        val unknown = "Hasil pemeriksaan Termux belum pasti. Tidak ada pengulangan otomatis."
        if (listOfNotNull(request.path, request.other, request.fallback, request.thenCompare).any {
                !Regex("(?i)$FILE").matches(it) || !ReadPathPolicy.validateProbePath(it).valid
            })
            return "Jalur tidak dapat diperiksa. Gunakan berkas kerja biasa di home Termux."
        fun live() = current() && ExecutionControl.valid(ctx, ticket) && ModeStore(ctx).get() == AsuMode.ON
        if (!live()) return "Pemeriksaan perlu mode ON dan sesi aktif. Tidak ada perintah yang dikirim."
        fun permitted() = ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!permitted())
            return TermuxReadiness.inspect(ctx)
        suspend fun run(command: String, step: String): ActionResult? {
            currentCoroutineContext().ensureActive()
            if (!live() || !permitted()) return null
            val reply = CompletableDeferred<ActionResult>()
            val initial = executor.executeRunTermux(ctx, command, "Periksa berkas Termux", id, step) { reply.complete(it) }
            val result = if (initial.isDispatched) withTimeoutOrNull(15000) { reply.await() } else initial
            return result?.takeIf { live() && permitted() }
        }
        request.thenCompare?.let { return conditional(request.path,requireNotNull(request.other),it,::run) }
        request.fallback?.let { return chooseCopy(request.path, requireNotNull(request.other), it, ::run) }
        request.other?.let { return comparePair(request.path, it, ::run) }
        val exists = run("test -e " + request.path, "exists") ?: return unknown
        if (exists.status == ActionStatus.NEED_APPROVAL) return "Tinjau izin pemeriksaan Termux di Aktivitas."
        if (!exists.isSuccess || exists.exitCode != 0 || exists.stdout.isNotBlank() || exists.stderr.isNotBlank())
            return "Keberadaan berkas belum terbukti. Periksa jalur, akses dan konfigurasi Termux."
        if (request.expected.isEmpty()) return "Termux mengonfirmasi jalur tersedia. Isi berkas belum diperiksa."
        val result = run("sha256sum " + request.path, "compare") ?: return unknown
        if (result.status == ActionStatus.NEED_APPROVAL) return "Tinjau izin pembandingan di Aktivitas."
        return compare(request, result)
    }

    // The user authorizes two ordered alternatives. A verified first match
    // avoids reading the fallback entirely. No digest or path leaves this turn.
    internal suspend fun chooseCopy(source: String, first: String, second: String,
                                    run: suspend (String, String) -> ActionResult?): String {
        var completed = 0
        var attempted = 0
        var unreadable = false
        suspend fun read(file: String): String? {
            val result = run("sha256sum $file", "copy-${++attempted}") ?: return null
            if (file == first && result.status == ActionStatus.FAILED && result.exitCode == 1 &&
                result.stdout.isBlank()) unreadable = true
            return receipt(file, result)?.also { completed++ }
        }
        fun held() = "$completed pemeriksaan valid. Pilihan belum pasti. Periksa perubahan, izin dan akses. Tidak ada berkas disalin."
        val reference = read(source) ?: return held()
        val preferred = read(first)
        if (preferred == null && !unreadable) return held()
        val alternate = if (preferred == reference) null else read(second) ?: return held()
        if (read(source) != reference) return held()
        val choice = when {
            preferred == reference && read(first) == reference -> "pertama"
            alternate == reference && read(second) == reference -> "kedua"
            preferred != null && alternate != null && alternate != reference && read(first) == preferred && read(second) == alternate ->
                return "Tidak ada salinan yang cocok pada dua pemeriksaan SHA-256. Cek versi sumber."
            else -> return held()
        }
        val explanation = if (unreadable) "Salinan pertama tidak terbaca. " else ""
        return explanation + "Salinan $choice cocok dengan sumber pada dua pemeriksaan SHA-256. Tidak ada berkas disalin."
    }

    // A and B are observed twice. Never turn a changing source into an equality claim.
    // Receipts stay local to this request and cannot authorize a subsequent write.
    internal suspend fun comparePair(first: String, second: String,
                                     run: suspend (String, String) -> ActionResult?): String {
        val unknown = "Perbandingan belum pasti. Periksa berkas, izin dan sesi sebelum mencoba lagi."
        val hashes = mutableMapOf<String, String>()
        for ((index, path) in listOf(first, second, first, second).withIndex()) {
            val result = run("sha256sum $path", "digest-${index + 1}") ?: return unknown
            if (result.status == ActionStatus.NEED_APPROVAL) return "Tinjau izin pembandingan di Aktivitas."
            val hash = receipt(path, result) ?: return unknown
            val previous = hashes.put(path, hash)
            if (previous != null && previous != hash)
                return "Isi berkas berubah saat diperiksa. Bandingkan lagi setelah perubahan selesai."
        }
        return if (hashes[first] == hashes[second]) "SHA-256 kedua berkas cocok pada dua pemeriksaan."
            else "SHA-256 kedua berkas berbeda pada dua pemeriksaan. Periksa versi sebelum mengganti berkas."
    }

    /** The dependency is a matched pair of stable values, never the wording of a previous response. */
    internal suspend fun conditional(a: String, b: String, c: String,
            run: suspend (String,String) -> ActionResult?): String {
        val seen = mutableMapOf<String,String>()
        for ((i,path) in listOf(a,b,a,b,c,a,c,b).withIndex()) {
            if (i == 4 && seen[a] != seen[b]) return "Dua berkas awal berbeda. Berkas ketiga tidak dibaca."
            val result = run("sha256sum $path","conditional-${i+1}")
            val digest = result?.let { receipt(path,it) }
                ?: return "$i pemeriksaan valid. Perbandingan belum pasti. Periksa izin dan jalur."
            if (seen.put(path,digest)?.let { it != digest } == true)
                return "Isi berubah selama pemeriksaan. Hasil belum pasti."
        }
        return if (seen[a] == seen[c]) "SHA-256 ketiga berkas cocok pada pemeriksaan berulang."
            else "Dua berkas awal cocok, berkas ketiga berbeda. Tidak ada perubahan."
    }

    private fun receipt(file: String, result: ActionResult): String? {
        val path = ReadPathPolicy.TERMUX_HOME + file.drop(1)
        val value = result.stdout.removeSuffix("\n").removeSuffix("\r")
        val hash = value.take(64)
        if (!result.isSuccess || result.exitCode != 0 || result.stderr.isNotBlank() ||
            !hash.matches(Regex("[0-9a-fA-F]{64}")) || value != "$hash  $path")
            return null
        return hash.lowercase()
    }

    internal fun compare(request: Request, result: ActionResult): String {
        val hash = receipt(request.path, result) ?: return "Sidik berkas belum dapat diverifikasi."
        return if (hash.equals(request.expected,true)) "SHA-256 berkas cocok dengan nilai yang kamu berikan."
            else "SHA-256 berbeda. Periksa versi berkas sebelum melanjutkan."
    }
}
