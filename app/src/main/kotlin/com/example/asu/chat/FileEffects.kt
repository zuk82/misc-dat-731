package com.example.asu.chat

import android.content.Context
import android.os.SystemClock
import com.example.asu.ExecutionControl
import com.example.asu.chat.FileGoal.Kind
import com.example.asu.core.AsuMode
import com.example.asu.core.DVerifiedExperienceRequest
import com.example.asu.data.TermuxJobManager
import com.example.asu.executor.*
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/** One consumable preview per conversation. No executable payload in the recovery index. */
internal class FileEffects(private val prefs: UserPrefs, private val executor: ActionExecutor,
                           private val memory: ActiveMemoryManager, private val database: AppDatabase) {
    private val history = FileHistory(database)
    private data class Preview(val goal: FileGoal, val code: String, val binding: String, val at: Long)
    private val pending = java.util.concurrent.atomic.AtomicReference<Preview?>()
    fun clearPreview() { pending.set(null) }
    private companion object {
        val mutex = Mutex()
        const val PKG = "com.termux"
        const val STEP = "file-effect"
        const val ACTION = ToolRegistry.RUN_TERMUX_SCRIPT
        const val NONE = "Tidak ada bukti berkas Termux terkini untuk sesi ini."
        const val BUSY = "Pemeriksaan berkas sedang berjalan. Tidak dikirim ulang."
        const val UNKNOWN = "Efek berkas belum pasti. Periksa ulang hasil Termux. Tidak ada pengulangan otomatis."
    }

    suspend fun handle(ctx: Context, request: FileGoal): String {
        if (!mutex.tryLock()) return BUSY
        try {
            RandomAccessFile(File(ctx.noBackupFilesDir, "effect.lock"), "rw").use { file ->
                val lock = file.channel.tryLock() ?: return BUSY
                try { return process(ctx, request) } finally { lock.release() }
            }
        } finally { mutex.unlock() }
    }

    private suspend fun process(ctx: Context, request: FileGoal): String {
        val previous = pending.getAndSet(null)
        if (request.kind == Kind.HOLD)
            return "Ditahan. Pilih satu berkas ~/asu-nama.txt dan satu perubahan. Buat atau salin sudah mencakup pemeriksaan hash hasil. Pisahkan permintaan tambahan. Periksa pemasangan, akses Termux dan Safe Mode. Untuk ubah atau hapus, sebutkan isi lama."
        val owner = prefs.currentChatHistoryScope() ?: return "Perlu sesi dengan riwayat aktif untuk bukti berkas."
        val ticket = ExecutionControl.ticket(ctx)
        val generation = AuthorizationGeneration.snapshot()
        val provider = AttestationAuthority.providerIdentityFor(ctx, PKG)
        val scope = FileGoal.digest(ticket.owner ?: return NONE)
        val binding = FileGoal.digest("$scope/${ticket.revision}/$generation/$provider")
        fun current() = prefs.currentChatHistoryScope() == owner && ExecutionControl.valid(ctx, ticket)
        if (!current()) return NONE
        val snapshot = history.open(ctx, scope)
        if (!current()) return NONE
        if (request.kind == Kind.LIST) {
            if (snapshot.records.isEmpty()) return NONE
            return snapshot.records.joinToString("\n", transform = FileHistory.Companion::summary) +
                "\nPilih ID untuk melihat, memeriksa ulang, atau mencabut satu bukti."
        }
        val selected = snapshot.matches(request.reference)
        if (selected.size > 1) return "Ada beberapa catatan. Pilih satu ID.\n" +
            selected.joinToString("\n", transform = FileHistory.Companion::summary)
        val record = selected.singleOrNull()
        // Only an unqualified result can mean process status. A path, ID,
        // explicit recheck or conditional continuation needs file evidence.
        if (record == null && request.allowProcessSummary && request.reference.isEmpty() &&
            request.next == null && request.continuation == null && request.kind in setOf(Kind.RECHECK, Kind.STATUS)) {
            val status = TermuxJobManager.latestStatus(ctx)
            return if (current()) "$status $NONE Untuk pemeriksaan berkas, pilih bukti berdasarkan ID." else NONE
        }
        if (request.kind == Kind.STATUS) {
            record ?: return NONE
            val job = database.termuxJobDao().latestForStep(record.getString("id"), STEP)
            if (!current()) return NONE
            val process = job?.let { row ->
                com.example.asu.termux.TermuxStatus.values().firstOrNull { it.name == row.status }?.let {
                    "Proses $it" + (row.exitCode?.let { code -> " · kode keluar $code" } ?: "") + "." +
                        TermuxJobManager.fileFailureStage(row.stderr) + " "
                }
            }.orEmpty()
            return "Termux · ${FileHistory.summary(record)} · ${java.util.Date(record.getLong("time"))}. " +
                process + "Catatan saat itu, periksa ulang untuk kondisi sekarang."
        }
        if (request.kind == Kind.REVOKE) {
            record ?: return NONE
            val id = record.getString("id")
            if (!AttestationAuthority.cancelWithProjectionBarrier(ctx, id, "file evidence", id, ::current))
                return "Pencabutan bukti belum dapat dipastikan."
            history.forget(record)
            return "Bukti berkas dicabut. Riwayat proses tetap ada."
        }

        val now = SystemClock.elapsedRealtime()
        fun live() = current() && ModeStore(ctx).get() == AsuMode.ON && !prefs.termuxSafeMode &&
            generation == AuthorizationGeneration.snapshot() && provider.installTime != null &&
            provider == AttestationAuthority.providerIdentityFor(ctx, PKG) &&
            ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!live()) return "Ditahan. Periksa mode ON, Safe Mode, penyedia Termux dan izin RUN_COMMAND."
        val id = UUID.randomUUID().toString()
        val recheck = request.kind == Kind.RECHECK
        val plan = when (request.kind) {
            Kind.RECHECK -> if (request.continuation != null) request else {
                if (record == null || record.optString("provider") != FileGoal.digest(provider.toString())) return NONE
                FileGoal(Kind.valueOf(record.getString("kind")), record.getString("path"), record.getString("source"))
            }
            Kind.APPROVE -> {
                if (previous == null || previous.code != request.code || previous.binding != binding ||
                    now - previous.at !in 0L..60000L) return "Persetujuan berkas tidak berlaku. Tidak dikirim ulang."
                previous.goal
            }
            else -> {
                val code = id.replace("-", "").take(12)
                pending.set(Preview(request, code, binding, now))
                val effect = when (request.kind) {
                    Kind.COPY -> "Salin ${request.source} tanpa menimpa"
                    Kind.CREATE -> "Buat baru"
                    Kind.UPDATE -> "Ganti isi jika isi lama cocok"
                    else -> "Hapus jika isi lama cocok"
                }
                val detail = if (request.content.isEmpty()) "" else " · ${request.content.length} karakter, tanpa baris baru"
                return "$effect → ${request.path}$detail. Berlaku sekali selama 60 detik. Ketik setujui berkas $code"
            }
        }
        fun fresh() = live() && SystemClock.elapsedRealtime() - (if (recheck) now else previous!!.at) in 0L..60000L
        var stage = ""
        suspend fun run(script: String, step: String): String? {
            currentCoroutineContext().ensureActive()
            if (!fresh()) return null
            val reply = CompletableDeferred<ActionResult>()
            val first = executor.executeRunTermuxScript(ctx, script, "Berkas kerja Termux", id, step) { reply.complete(it) }
            val result = if (first.isDispatched) withTimeoutOrNull(15000) { reply.await() } else first
            if (result != null && !result.isSuccess) stage = TermuxJobManager.fileFailureStage(result.stderr)
            return result?.takeIf { fresh() && it.isSuccess && it.exitCode == 0 && it.stderr.isEmpty() &&
                it.packageName == PKG && it.action == ACTION && it.target == "Script" }?.stdout
        }
        suspend fun observe(path: String, step: String): String? =
            run(FileGoal.probe(path), step)?.let { FileGoal.receipt(path, it) }
        request.continuation?.let {
            val records = if (snapshot.latest != null || it.explicitSelection) snapshot.records else emptyList()
            return it.inspect(records, FileGoal.digest(provider.toString()), ::observe, ::fresh)
        }
        val path = plan.path
        val copy = plan.kind == Kind.COPY
        val expected = when {
            recheck -> record!!.getString("expected")
            copy -> observe(plan.source, "file-source")?.takeUnless { it == FileGoal.ABSENT }
                ?: return "Sumber belum terbaca. Penyalinan ditahan."
            plan.kind == Kind.DELETE -> FileGoal.ABSENT
            else -> FileGoal.digest(plan.content)
        }
        suspend fun matches(): Boolean = observe(path, "file-after") == expected &&
            (!copy || observe(plan.source, "file-source-after") == expected) &&
            observe(path, "file-confirm") == expected && fresh()
        if (recheck) {
            if (!matches()) return "Kondisi belum cocok atau akses tidak pasti. Tidak ada perubahan."
            val report = "Kondisi sekarang cocok pada dua pemeriksaan Termux. Asal perubahan tidak disimpulkan. Tidak ada pengulangan."
            val next = request.next ?: return report
            // The new instruction can authorize inspection only. Never reconstruct an old write.
            val result = ShellInspection.inspect(ctx, next, executor, ::fresh)
            return "$report\nLangkah berikutnya · $result"
        }
        val before = observe(path, "file-before") ?: return "Kondisi awal tidak pasti. Perubahan ditahan."
        if (before == expected) return if (matches()) "Kondisi sudah sesuai. Tidak ada perubahan."
            else "Kondisi tidak stabil. Perubahan ditahan."
        if (before != plan.old.ifEmpty { FileGoal.ABSENT }) return "Isi awal berbeda. Perubahan ditahan."
        if (!fresh()) return "Izin kedaluwarsa. Perubahan ditahan."
        val target = "file-${plan.kind}-" + FileGoal.digest("$path/${plan.source}/$before/$expected")
        val consent = memory.captureMemoryConsentGeneration()
        val grant = request.code
        val attempt = AttestationAuthority.beginAttempt(ctx, AttemptRequest(id, id, STEP, ACTION,
            target, PKG, grant, generation, owner.profileId, owner.sessionId, owner.generation)) ?: return UNKNOWN
        var issued = false
        try {
            if (consent != null) memory.registerDExperienceConsentSnapshot(attempt.attemptId, consent)
            val data = JSONObject().put("scope", scope).put("id", id).put("time", System.currentTimeMillis())
                .put("kind", plan.kind.name).put("path", path).put("source", plan.source).put("expected", expected)
                .put("provider", FileGoal.digest(provider.toString())).put("status", "belum terverifikasi")
            if (!fresh()) return UNKNOWN
            history.begin(data, ::current)
            if (run(plan.script(expected), STEP) != "" || !matches()) return UNKNOWN + stage + " " + FileHistory.tag(data)
            val proof = SingleActionProof(ProofKind.TERMUX, attempt.attemptId, id, ACTION, target,
                PKG, "$STEP/$before/$expected/file-after/file-confirm", System.currentTimeMillis())
            val seal = AttestationAuthority.issue(ctx, attempt, proof, target) ?: return UNKNOWN
            issued = true
            if (!fresh()) return UNKNOWN
            val learned = memory.persistDVerifiedExperience(ctx, DVerifiedExperienceRequest(
                seal.handle, id, id, STEP, ACTION, target, PKG, grant, generation,
                owner.profileId, owner.sessionId, owner.generation))
            if (!fresh()) return UNKNOWN
            val effect = if (expected == FileGoal.ABSENT) "ketiadaan" else "SHA-256"
            history.verify(data.put("status", "D terverifikasi · $effect dua kali"))
            return "Termux · $path · $effect terverifikasi dua kali. ${FileHistory.tag(data)} · " +
                if (learned) "Pengalaman tersimpan." else "Penyimpanan pengalaman belum dikonfirmasi."
        } finally {
            if (!issued) AttestationAuthority.abandonAttempt(ctx, attempt.attemptId)
        }
    }
}
