package com.example.asu.chat

import android.content.Context
import com.example.asu.ExecutionControl
import com.example.asu.TaskUiActions
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** Broad continuation is deliberately smaller than per-task approval. Only
 * replay-free checks on a managed plan can run without a specific selection. */
internal object YesterdayWork {
    fun period(zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)) =
        today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() until
            today.atStartOfDay(zone).toInstant().toEpochMilli()

    // Bound memory and work across profiles. The DAO prioritises uncertain
    // results. Re-check ownership on each page and before any continuation.
    suspend fun scoped(ctx: Context, dao: PlannerDao, range: LongRange): Pair<List<PlannerEntity>, Boolean> {
        val rows = linkedMapOf<String, PlannerEntity>()
        for (page in 0 until 10) {
            val batch = dao.reviewCandidates(range.first, range.last, page * 50)
            for (row in batch) {
                if (ManagedPlan.admitted(ctx,row)) rows.putIfAbsent(row.taskId,row)
                if (rows.size == 50) return rows.values.toList() to true
            }
            if (batch.size < 50) return rows.values.toList() to false
        }
        return rows.values.toList() to true
    }

    private val read = Regex("""(?:test -e|sha256sum) ~/asu-[a-zA-Z0-9_-]{1,48}[.]txt""")
    fun eligible(row: PlannerEntity, now: Long): Boolean {
        if (row.updatedAt <= 0 || row.createdAt > row.updatedAt) return false
        if (row.status != PlannerStatus.READY || !TaskUiActions.resumable(row) ||
            now-row.updatedAt !in 0L..ResumePolicy.TERMUX_MAX_AGE_MS) return false
        val steps = row.parseStepsStrict() ?: return false
        val done = mutableSetOf<String>()
        for ((i,step) in steps.withIndex()) {
            if (!done.containsAll(step.dependencies)) return false
            if (i < row.currentStepIndex) {
                if (step.status != PlannerStatus.SUCCEEDED) return false
            } else if (step.action != "runTermux" || !read.matches(step.target) ||
                step.details.isNotBlank() || step.verifyText.isNotBlank() || step.dispatchStarted != false ||
                step.retryCount != 0 || step.status !in setOf(PlannerStatus.PLANNED,PlannerStatus.READY)) return false
            done.add(step.stepId)
        }
        return true
    }

    // A READY snapshot can lag behind a provider receipt after process death.
    // Never infer overall success, replay, or surface a command from the journal.
    internal suspend fun priorReceipt(row: PlannerEntity,
        lookup: suspend (String,String) -> com.example.asu.termux.TermuxJobEntity?): String? {
        val steps = row.parseStepsStrict() ?: return "Checkpoint tidak dapat dibaca."
        for (step in steps.drop(row.currentStepIndex)) {
            val job = lookup(row.taskId,step.stepId) ?: continue
            if (job.command != step.target || job.taskId != row.taskId || job.stepId != step.stepId ||
                job.createdAt < row.createdAt) return "Catatan berbeda. Tinjau Aktivitas sebelum melanjutkan."
            return when {
                job.status == "SUCCEEDED" && job.exitCode == 0 ->
                    "Proses baca telah melaporkan kode nol. Periksa kembali bukti tujuan."
                job.status == "FAILED" && job.exitCode != null ->
                    "Pemeriksaan sebelumnya gagal. Tinjau izin dan berkas."
                else -> "Hasil terdahulu belum pasti. Tunggu atau periksa tujuan."
            }
        }
        return null
    }

    suspend fun continueChecks(ctx: Context, dao: PlannerDao, planner: MultiStepPlanner,
                               journal: com.example.asu.termux.TermuxJobDao,
                               cancelled: (String) -> Boolean): String {
        val prefs = UserPrefs(ctx)
        val owner = prefs.currentChatHistoryScope() ?: return "Konteks sesi tidak aktif."
        val ticket = ExecutionControl.ticket(ctx)
        fun active() = ExecutionControl.valid(ctx,ticket) && prefs.currentChatHistoryScope() == owner &&
            ModeStore(ctx).get() == AsuMode.ON && prefs.termuxSafeMode &&
            ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") == android.content.pm.PackageManager.PERMISSION_GRANTED
        val range = period()
        val (rows, limited) = scoped(ctx,dao,range)
        val available = rows.filter { eligible(it,System.currentTimeMillis()) }
            .sortedWith(compareByDescending<PlannerEntity> { it.priority }.thenBy { it.queuedAt })
        if (available.isEmpty() && limited) return "Sampel terbatas. Periksa tugas lain di Aktivitas."
        if (available.isEmpty()) return "Tidak ada langkah baca siap yang aman dilanjutkan. Pilih tugas di Aktivitas untuk meninjau izin atau metode lain."
        if (!active()) return "Pemeriksaan tertunda. Periksa mode ON, Safe Mode, sesi dan izin Termux."
        val reports = mutableListOf<String>()
        for (row in available.take(3)) {
            val id = row.taskId
            fun stop() = !active() || cancelled(id) || !eligible(row,System.currentTimeMillis())
            if (stop() || !TaskUiActions.acquire(id)) continue
            try {
                val held = priorReceipt(row,journal::latestForStep)
                if (held != null) {
                    reports += "$held Tidak dikirim ulang."
                    continue
                }
                val result = planner.resumeSnapshot(row,ctx,::stop)
                val after = dao.getTask(id)
                reports += when {
                    after == null || !active() -> "Periksa ulang status di Aktivitas."
                    result.goalVerified && result.status == PlannerStatus.SUCCEEDED && after.status == result.status ->
                        "Tujuan pemeriksaan terverifikasi oleh perencana."
                    after.status in setOf(PlannerStatus.WAITING_RESULT,PlannerStatus.RUNNING) ->
                        "Menunggu hasil pemeriksaan. Periksa jurnal tanpa mengulang perintah."
                    after.status == PlannerStatus.WAITING_APPROVAL -> "Menunggu izin di Aktivitas."
                    after.status == PlannerStatus.FAILED -> "Pemeriksaan gagal. Periksa akses atau keberadaan berkas."
                    else -> "Hasil belum terverifikasi. Periksa jurnal sebelum melanjutkan."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { reports += "Hasil belum diketahui. Jangan ulangi otomatis." }
            finally { TaskUiActions.release(id) }
        }
        return (reports + "Diperiksa ${reports.size} dari ${available.size} tugas baca siap. Jumlah ini mencakup pemeriksaan yang ditahan. Lihat hasil akhir di Aktivitas.").joinToString("\n")
    }
}
