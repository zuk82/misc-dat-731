package com.example.asu.data

import android.content.Context
import androidx.room.withTransaction
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.memory.AppDatabase
import com.example.asu.termux.TermuxBridge
import com.example.asu.termux.TermuxJobDao
import com.example.asu.termux.TermuxJobEntity
import com.example.asu.termux.TermuxResult
import com.example.asu.termux.TermuxStatus
import com.example.asu.policy.Redactor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import com.example.asu.ExecutionControl

/**
 * Manajer siklus hidup pekerjaan Termux persisten.
 * Menyimpan status pekerjaan Termux ke Room Database (TermuxJobEntity) secara terorkestrasi dan aman:
 * - Menegakkan transisi status yang valid: CREATED -> DISPATCHED -> SUCCEEDED / FAILED / TIMED_OUT / RESULT_UNKNOWN.
 * - Idempotensi dispatch: mencegah pengiriman ganda untuk pekerjaan atau token yang sama.
 * - Pembaruan atomik bersyarat: status terminal (SUCCEEDED/FAILED/REJECTED/DISPATCH_FAILED) tidak dapat ditimpa oleh callback usang atau timeout.
 * - Rekonsiliasi aman: pekerjaan menggantung dari proses mati ditandai RESULT_UNKNOWN tanpa menjalankan ulang perintah.
 * - Output dan pesan selalu disanitasi menggunakan Redactor sebelum disimpan.
 */
object TermuxJobManager {
    private const val TAG = "TermuxJobManager"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingCallbacks = java.util.concurrent.atomic.AtomicInteger()
    // Cover both gaps around the dynamic receiver, from Room admission through final CAS.
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, String>()

    // A failed journal lookup cannot establish that this process has stopped
    // monitoring a task. This guard may only defer recovery, never grant success.
    internal fun monitoringTask(taskId: String): Boolean =
        taskId.isNotBlank() && inFlight.containsValue(taskId)

    // The task/step slot is deliberately stricter than the evidence identity:
    // a changed command, method or ticket must not evade an unresolved dispatch.
    internal suspend fun claim(db: AppDatabase, row: TermuxJobEntity): Boolean =
        reserve(db,row,null,"") != null

    internal fun operationKey(ticket: ExecutionControl.Ticket, task: String, step: String,
                              goal: String, revision: Long, action: String, command: String, details: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        for (part in listOf("h09-v1",ticket.owner.orEmpty(),ticket.revision,task,step,
                goal,revision.toString(),action,command.trim(),details)) {
            val bytes = part.toByteArray(Charsets.UTF_8)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun reserve(db: AppDatabase, row: TermuxJobEntity, ticket: ExecutionControl.Ticket?,
                                command: String): TermuxJobEntity? {
        val dao = db.termuxJobDao()
        if (row.taskId.isBlank() && row.stepId.isBlank()) return row.takeIf { dao.insertJob(it) != -1L }
        if (row.taskId.isBlank() || row.stepId.isBlank()) return null
        return db.withTransaction {
            val previous = dao.latestForStep(row.taskId,row.stepId)
            if (previous != null && previous.status != "REJECTED") return@withTransaction null
            val plan = if (ticket == null) null else db.plannerDao().getTask(row.taskId)
            val step = plan?.parseStepsStructural()?.singleOrNull { it.stepId == row.stepId }
            if (step != null && step.action in setOf("runTermux","runTermuxScript") &&
                (step.target.trim() != command.trim() || step.stopAfterResult)) return@withTransaction null
            val binding = if (ticket == null) "" else operationKey(ticket,row.taskId,row.stepId,
                plan?.userGoal.orEmpty(),plan?.createdAt ?: 0L,step?.action.orEmpty(),command,step?.details.orEmpty())
            if (dao.insertJob(row) == -1L) return@withTransaction null
            db.openHelper.writableDatabase.execSQL("""INSERT INTO shell_attempt_v1(job_id,operation_key,attempt_no)
                SELECT ?,?,COUNT(*) FROM termux_jobs WHERE task_id=? AND step_id=?""",
                arrayOf(row.jobId,binding,row.taskId,row.stepId))
            row
        }
    }

    private val processStartupReconciled = java.util.concurrent.atomic.AtomicBoolean(false)

    // Never substitute the newest device-wide job. Only persist opaque identifiers.
    // Split create/dispatch retains a short-lived admission in this process only.
    // A Room row alone is never a mandate to run a shell command after restart.
    private data class Admission(val ticket: ExecutionControl.Ticket, val row: TermuxJobEntity, val masked: Boolean, val at: Long, val lease: java.io.Closeable)
    private val admissions = object : LinkedHashMap<String, Admission>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Admission>?): Boolean {
            if (size <= 64) return false
            eldest?.value?.lease?.close()
            return true
        }
    }
    private data class Recent(val ticket: ExecutionControl.Ticket, val id: String, val token: String)
    @Volatile private var recent: Recent? = null

    internal fun visibleToSession(context: Context, job: TermuxJobEntity): Boolean = runCatching {
        val ticket = ExecutionControl.ticket(context)
        val prefs = context.getSharedPreferences("recent_shell", 0)
        val ref = job.jobId + "@" + job.createdAt
        ticket.owner != null && ExecutionControl.valid(context,ticket) && job.token == "tok_" + job.jobId &&
            (prefs.getString(ref,null) == ticket.owner ||
                (prefs.getString("id",null) == job.jobId && prefs.getString("owner",null) == ticket.owner))
    }.getOrDefault(false)

    @Synchronized private fun remember(context: Context, ticket: ExecutionControl.Ticket, job: TermuxJobEntity) {
        if (ticket.owner == null || !ExecutionControl.valid(context, ticket)) return
        recent = Recent(ticket, job.jobId, job.token)
        // Do not persist caller-provided identifiers or command text.
        if (job.jobId.matches(Regex("job_[0-9]+_[a-f0-9]{6}")) && job.token == "tok_" + job.jobId) runCatching {
            val prefs = context.getSharedPreferences("recent_shell", 0)
            val ref = job.jobId + "@" + job.createdAt
            val edit = prefs.edit()
            val refs = prefs.getString("refs", "").orEmpty().split(',').filter { it.isNotEmpty() && it != ref }
            refs.drop(63).forEach { edit.remove(it) }
            edit.putString("refs", (listOf(ref) + refs.take(63)).joinToString(","))
                .putString(ref, ticket.owner)
                .putString("owner", ticket.owner).putString("revision", ticket.revision)
                .putString("id", job.jobId).putString("token", job.token).apply()
        }
    }

    internal fun fileFailureStage(stderr: String): String = stderr.lineSequence().firstOrNull {
            it.matches(Regex("ASU_FILE_(home|probe|temporary|prepare|copy|digest|precondition|publish|replace|delete|cleanup)"))
        }?.let { " Tahap gagal · " + it.removePrefix("ASU_FILE_") + "." }.orEmpty()

    internal data class JobReport(val observed: Boolean, val text: String, val uncertain: Boolean = false,
                                  val process: TermuxStatus? = null)

    internal suspend fun latestStatus(context: Context): String = latestReport(context).text

    /** An observed job state is not evidence that the target effect succeeded. */
    internal suspend fun latestReport(context: Context, period: LongRange? = null): JobReport {
        val missing by lazy {
            val hint = if (period == null) " " + com.example.asu.termux.TermuxReadiness.inspect(context) else ""
            JobReport(false, "Belum ada pekerjaan Termux yang dapat dikaitkan dengan sesi ini." + hint)
        }
        val ref = recent ?: runCatching {
            val prefs = context.getSharedPreferences("recent_shell", 0).all
            val ticket = ExecutionControl.Ticket(prefs["revision"] as String, prefs["owner"] as String)
            Recent(ticket, prefs["id"] as String, prefs["token"] as String)
        }.getOrNull() ?: return missing
        if (!ExecutionControl.valid(context, ref.ticket)) return missing
        val job = getJobById(context, ref.id) ?: return missing
        if (job.token != ref.token || (recent != null && recent != ref) || !ExecutionControl.valid(context, ref.ticket)) return missing
        // Only the session-bound receipt is admissible. Never scan another
        // owner's journal or use a newer outcome as historical evidence.
        if (period != null && (job.createdAt !in period || job.updatedAt !in period ||
                job.updatedAt < job.createdAt || (!job.isTerminal && job.status !in setOf("RESULT_UNKNOWN","TIMED_OUT"))))
            return JobReport(false, "Catatan terakhir tidak membuktikan hasil pada tanggal yang diminta.")
        val detail = when (job.status) {
            "SUCCEEDED" -> if (job.exitCode != 0) return JobReport(false,"Kode keluar belum dapat diverifikasi.")
                else "Kode keluar 0. Perubahan pada target perlu bukti terpisah."
            "DISPATCH_FAILED" -> com.example.asu.termux.TermuxReadiness.inspect(context)
            "REJECTED" -> "Periksa persetujuan, sesi dan aturan Safe Mode. Perintah tidak diulang."
            "FAILED" -> "Periksa keluaran kesalahan di Termux. Sebagian perubahan mungkin sudah terjadi."
            "TIMED_OUT", "RESULT_UNKNOWN", "CANCELLED" -> "Periksa hasil pada target sebelum mencoba lagi."
            else -> "Tidak ada perintah yang diulang."
        }
        val cleanup = if ("ASU_CLEANUP_FAILED" in job.stderr) " Pembersihan berkas sementara gagal." else ""
        val failureStage = fileFailureStage(job.stderr)
        val checkpoint = if (job.taskId.startsWith("probe-") && job.stepId.matches(Regex("(copy|digest)-[1-6]")))
            " Pemeriksaan ke-${job.stepId.substringAfter('-')}. Kode proses saja tidak membuktikan kecocokan. Minta perbandingan baru bila terputus."
            else ""
        val title = if (job.status == "SUCCEEDED") "Proses selesai" else statusLabel(job)
        return if (ExecutionControl.valid(context, ref.ticket) && (recent == null || recent == ref))
            JobReport(true,"Termux • $title. $detail$cleanup$failureStage$checkpoint",
                job.status in setOf("TIMED_OUT","RESULT_UNKNOWN","CANCELLED"),
                TermuxStatus.values().firstOrNull { it.name == job.status }) else missing
    }

    internal fun resetProcessReconciliationForTest() {
        processStartupReconciled.set(false)
    }

    /** Test teardown must wait for callbacks that could otherwise run after the test database is detached. */
    internal suspend fun awaitPendingCallbacksForTest() {
        while (pendingCallbacks.get() > 0) kotlinx.coroutines.delay(10)
    }

    private fun launchCallback(block: suspend () -> Unit) {
        pendingCallbacks.incrementAndGet()
        scope.launch {
            try { block() } finally { pendingCallbacks.decrementAndGet() }
        }
    }

    internal data class Binding(val key: String,val attempt: Long,val sequence: Long)
    internal suspend fun binding(db: AppDatabase, row: TermuxJobEntity): Binding? = db.withTransaction {
        db.openHelper.readableDatabase.query("""SELECT operation_key,attempt_no,sequence
            FROM shell_attempt_v1 JOIN termux_jobs ON job_id=jobId
            WHERE job_id=? AND token=? AND task_id=? AND step_id=? AND created_at=?""",
            arrayOf(row.jobId,row.token,row.taskId,row.stepId,row.createdAt)).use {
            if (it.moveToFirst()) Binding(it.getString(0),it.getLong(1),it.getLong(2)) else null
        }
    }

    suspend fun findJobForStep(context: Context, taskId: String, stepId: String, expectedKey: String? = null): TermuxJobEntity? =
        withContext(Dispatchers.IO) {
            if (taskId.isBlank() || stepId.isBlank()) return@withContext null
            val appContext = context.applicationContext ?: context
            try {
                val db = AppDatabase.getInstance(appContext)
                db.withTransaction {
                    val row = db.termuxJobDao().latestForStep(taskId, stepId) ?: return@withTransaction null
                    if (expectedKey == null) return@withTransaction row
                    val stamp = binding(db,row) ?: return@withTransaction null
                    row.takeIf { stamp.attempt > 0 && stamp.key.isNotBlank() && stamp.key == expectedKey }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Gagal mencari job untuk langkah $stepId", e)
                null
            }
        }

    /**
     * Membuat dan mencatat entitas pekerjaan baru dalam status CREATED ke dalam database.
     * Tidak mengirimkan intent ke Termux sampai dipanggilnya dispatchJob.
     */
    suspend fun createJob(
        context: Context,
        command: String,
        customJobId: String? = null,
        customToken: String? = null
    ): TermuxJobEntity = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val owner = ExecutionControl.ticket(appContext)
        val jobId = customJobId ?: "job_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val token = customToken ?: "tok_${jobId}"
        val redactedCommand = Redactor.redact(command.trim())

        val jobEntity = TermuxJobEntity(
            jobId = jobId,
            token = token,
            command = redactedCommand,
            status = TermuxStatus.CREATED.name,
            summary = "Pekerjaan dicatat, menunggu pengiriman...",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        if (inFlight.putIfAbsent(token, jobEntity.taskId) != null) return@withContext jobEntity.copy(status = TermuxStatus.DISPATCH_FAILED.name,
            summary = "Identitas sedang digunakan.")
        val lease = JobLease.acquire(appContext, token)
        var retained = false
        try {
            if (lease == null) return@withContext jobEntity.copy(status = TermuxStatus.DISPATCH_FAILED.name,
                summary = "Identitas sedang digunakan.")
            if (AppDatabase.getInstance(appContext).termuxJobDao().insertJob(jobEntity) == -1L)
                return@withContext jobEntity.copy(status = TermuxStatus.DISPATCH_FAILED.name, summary = "Identitas sudah digunakan.")
            if (ExecutionControl.valid(appContext, owner)) {
                synchronized(admissions) {
                    val admission = Admission(owner, jobEntity, redactedCommand != command.trim(), System.nanoTime(), lease)
                    admissions.put(jobId, admission)?.lease?.close()
                    retained = true
                    scope.launch {
                        kotlinx.coroutines.delay(120_000)
                        synchronized(admissions) {
                            if (admissions[jobId] === admission) admissions.remove(jobId)?.lease?.close()
                        }
                    }
                }
            }
            remember(appContext, owner, jobEntity)
        } catch (e: Exception) {
            return@withContext jobEntity.copy(status = TermuxStatus.DISPATCH_FAILED.name, summary = "Gagal mencatat pekerjaan.")
        } finally { inFlight.remove(token); if (!retained) lease?.close() }
        jobEntity
    }

    /**
     * Mengirimkan pekerjaan yang telah tercatat (status CREATED) ke Termux RunCommandService.
     * Mencegah pengiriman ganda (idempotensi).
     */
    suspend fun dispatchJob(
        context: Context,
        jobId: String,
        onResult: ((TermuxJobEntity) -> Unit)? = null
    ): TermuxJobEntity = dispatchRecorded(context, jobId, null, onResult)

    // The combined request can validate the original command without saving it.
    // Dispatch by ID has no such payload and must reject a masked journal entry.
    private suspend fun dispatchRecorded(
        context: Context, jobId: String, original: String?, onResult: ((TermuxJobEntity) -> Unit)?
    ): TermuxJobEntity = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val dao = AppDatabase.getInstance(appContext).termuxJobDao()
        val job = dao.getJobById(jobId) ?: run {
            Log.w(TAG, "Pekerjaan tidak ditemukan untuk dispatch: $jobId")
            return@withContext TermuxJobEntity(
                jobId = jobId,
                token = "tok_missing",
                command = "",
                status = TermuxStatus.DISPATCH_FAILED.name,
                summary = "Pekerjaan tidak ditemukan di database."
            )
        }

        // Idempotensi: Jika pekerjaan sudah dikirim atau sedang aktif dimonitor, jangan kirim ulang intent
        if (job.status != TermuxStatus.CREATED.name || TermuxBridge.isCommandMonitored(job.token)) {
            Log.w(TAG, "Pengiriman ganda dicegah untuk jobId: $jobId (Status: ${job.status}, Dimonitor: ${TermuxBridge.isCommandMonitored(job.token)})")
            return@withContext job
        }

        val admission = synchronized(admissions) {
            if (inFlight.putIfAbsent(job.token, job.taskId) != null) return@withContext job
            admissions.remove(jobId)
        }
        val lease = admission?.lease ?: JobLease.acquire(appContext, job.token)
        if (lease == null) {
            inFlight.remove(job.token)
            return@withContext job
        }
        var claimed = false
        try {
            if (admission == null || admission.row != job || (admission.masked && original == null) ||
                (original != null && Redactor.redact(original.trim()) != job.command) ||
                System.nanoTime() - admission.at !in 0L..120_000_000_000L ||
                !ExecutionControl.valid(appContext, admission.ticket)) {
                dao.updateCreatedToDispatched(jobId, TermuxStatus.REJECTED.name,
                    "Perintah atau izin tidak dapat dikonfirmasi. Buat permintaan baru.", System.currentTimeMillis())
                return@withContext requireNotNull(dao.getJobById(jobId))
            }
        // Claim before IPC. A crash here leaves an uncertain job, never a retryable CREATED row.
            claimed = dao.updateCreatedToDispatched(jobId, TermuxStatus.QUEUED.name,
                "Pengiriman dimulai, menunggu konfirmasi.", System.currentTimeMillis()) == 1
            if (!claimed) return@withContext requireNotNull(dao.getJobById(jobId))
        } finally {
            if (!claimed) { inFlight.remove(job.token); lease.close() }
        }
        requireNotNull(admission)
        val dispatchResult = ExecutionControl.bound(admission.ticket) {
            TermuxBridge.executeGuarded(appContext, original ?: job.command, job.token, null,
                { inFlight.containsKey(job.token) && System.nanoTime() - admission.at in 0L..120_000_000_000L }) { result: TermuxResult ->
                if (result.status != TermuxStatus.DISPATCHED && result.status != TermuxStatus.CREATED) {
                    launchCallback {
                        val updated = finish(appContext, job, admission.ticket, result, lease, original ?: job.command)
                        if (updated != null) {
                            onResult?.invoke(updated)
                        } else {
                            Log.w(TAG, "Database gagal menyimpan/mengambil hasil Termux untuk token ${job.token}")
                            val fallbackJob = job.copy(
                                status = TermuxStatus.RESULT_UNKNOWN.name,
                                summary = "Hasil diterima dari Termux tetapi gagal disimpan ke database lokal.",
                                updatedAt = System.currentTimeMillis()
                            )
                            onResult?.invoke(fallbackJob)
                        }
                    }
                }
            }
        }

        val targetStatus = dispatchResult.status.name
        val now = System.currentTimeMillis()
        dao.updateJobNonTerminal(jobId, targetStatus, dispatchResult.message, now)

        val updatedJob = dao.getJobById(jobId) ?: job.copy(
            status = targetStatus,
            summary = dispatchResult.message,
            updatedAt = now
        )
        updatedJob
    }

    /**
     * Membuat entitas pekerjaan dan langsung mengirimkannya ke Termux (non-blocking).
     * Mencegah race condition: Mencatat entitas CREATED terlebih dahulu, kemudian memperbarui
     * status pengiriman secara atomik bersyarat sehingga tidak menimpa status terminal callback yang cepat.
     */
    fun createAndDispatchJob(
        context: Context,
        command: String,
        taskId: String = "",
        stepId: String = "",
        onResult: ((TermuxJobEntity) -> Unit)? = null
    ): TermuxJobEntity = createAndDispatchJobWithTimeout(context, command, taskId, stepId, null, onResult)

    fun createAndDispatchJobWithTimeout(
        context: Context,
        command: String,
        taskId: String = "",
        stepId: String = "",
        timeoutOverrideMs: Long?,
        onResult: ((TermuxJobEntity) -> Unit)? = null
    ): TermuxJobEntity {
        val appContext = context.applicationContext ?: context
        val jobId = "job_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val token = "tok_${jobId}"
        val redactedCommand = if (stepId.startsWith("file-") && command.contains('\n'))
            "[Termux · berkas kerja]" else Redactor.redact(command.trim())
        val now = System.currentTimeMillis()

        val initialJob = TermuxJobEntity(
            jobId = jobId,
            token = token,
            command = redactedCommand,
            status = TermuxStatus.CREATED.name,
            summary = "Pekerjaan dicatat, menunggu pengiriman...",
            createdAt = now,
            updatedAt = now,
            taskId = taskId,
            stepId = stepId
        )

        val owner = ExecutionControl.ticket(appContext)
        val lease = JobLease.acquire(appContext, token)
            ?: return initialJob.copy(status = TermuxStatus.DISPATCH_FAILED.name,
                summary = "Identitas atau pemantauan tidak tersedia.")
        if (inFlight.putIfAbsent(token, initialJob.taskId) != null) {
            lease.close()
            return initialJob.copy(status = TermuxStatus.DISPATCH_FAILED.name)
        }
        val recorded = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            try {
                if (!ExecutionControl.valid(appContext, owner)) null else
                    reserve(AppDatabase.getInstance(appContext),initialJob.copy(status = TermuxStatus.QUEUED.name),owner,command)
            } catch (e: Exception) {
                Log.e(TAG, "Gagal mencatat pekerjaan sebelum pengiriman", e)
                null
            }
        }
        if (recorded == null) {
            inFlight.remove(token)
            lease.close()
            return initialJob.copy(status = TermuxStatus.RESULT_UNKNOWN.name,
                summary = "Langkah sudah tercatat atau izin tidak dapat dikonfirmasi. Tidak dikirim ulang. Periksa target.")
                .also { onResult?.invoke(it) }
        }

        remember(appContext, owner, initialJob)
        val dispatchResult = ExecutionControl.bound(owner) {
            TermuxBridge.executeGuarded(appContext, command, token, timeoutOverrideMs,
                { inFlight.containsKey(token) }) { result: TermuxResult ->
                if (result.status != TermuxStatus.DISPATCHED && result.status != TermuxStatus.CREATED) {
                    launchCallback {
                        val updated = finish(appContext, recorded, owner, result, lease, command)
                        if (updated != null) {
                            onResult?.invoke(updated)
                        } else {
                            val fallbackJob = initialJob.copy(
                                status = TermuxStatus.RESULT_UNKNOWN.name,
                                summary = "Hasil diterima dari Termux tetapi gagal disimpan ke database lokal.",
                                updatedAt = System.currentTimeMillis()
                            )
                            onResult?.invoke(fallbackJob)
                        }
                    }
                }
            }
        }

        val targetStatus = dispatchResult.status.name
        val dispatchedJob = recorded.copy(
            status = targetStatus,
            summary = dispatchResult.message,
            updatedAt = System.currentTimeMillis()
        )

        launchCallback {
            try {
                val dao = AppDatabase.getInstance(appContext).termuxJobDao()
                dao.updateJobNonTerminal(jobId, targetStatus, dispatchResult.message, System.currentTimeMillis())
            } catch (e: Exception) {
                Log.e(TAG, "Gagal memperbarui status pengiriman job: $jobId", e)
            }
        }

        return dispatchedJob
    }

    /**
     * Versi suspend dari pembuatan dan dispatch pekerjaan untuk memastikan seluruh operasi database
     * CREATED -> DISPATCHED/REJECTED selesai secara deterministik.
     */
    suspend fun createAndDispatchJobAsync(
        context: Context,
        command: String,
        onResult: ((TermuxJobEntity) -> Unit)? = null
    ): TermuxJobEntity = withContext(Dispatchers.IO) {
        val job = createJob(context, command)
        if (job.isTerminal) job.also { onResult?.invoke(it) } else dispatchRecorded(context, job.jobId, command, onResult)
    }

    /**
     * Memproses callback hasil eksekusi dari Termux secara atomik dan aman:
     * - Status terminal (SUCCEEDED, FAILED, REJECTED, DISPATCH_FAILED) tidak akan tertimpa atau regresi.
     * - Timeout menutup receiver. Hanya bukti akhir terkait dapat merekonsiliasi TIMED_OUT. RESULT_UNKNOWN tetap terkunci.
     * - Callback duplikat tidak merusak atau menduplikasi data di database.
     * - Stdout dan stderr disanitasi menggunakan Redactor sebelum disimpan.
     */
    internal suspend fun handleExecutionCallback(
        context: Context,
        token: String,
        result: TermuxResult,
        admission: ExecutionControl.Ticket? = null,
        expected: TermuxJobEntity? = null
    ): TermuxJobEntity? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        try {
            val dao = AppDatabase.getInstance(appContext).termuxJobDao()
            var existing = dao.getJobByToken(token)
            if (existing == null) {
                kotlinx.coroutines.delay(50)
                existing = dao.getJobByToken(token)
            }

            if (existing == null) {
                Log.w(TAG, "Callback Termux diterima untuk token tidak dikenal: $token")
                return@withContext null
            }

            // Jika status sudah terminal, jangan timpa atau meregresikan status!
            if (token.isBlank() || result.token != token) return@withContext null
            if (expected != null && (existing.jobId != expected.jobId || existing.command != expected.command ||
                existing.taskId != expected.taskId || existing.stepId != expected.stepId ||
                existing.createdAt != expected.createdAt)) return@withContext null
            if (existing.status == "RESULT_UNKNOWN") return@withContext existing
            if (existing.isTerminal) {
                Log.i(TAG, "Pekerjaan $token sudah berada di status terminal (${existing.status}); callback duplikat diabaikan.")
                return@withContext existing
            }

            val now = System.currentTimeMillis()
            val definitive = result.status in setOf(TermuxStatus.SUCCEEDED, TermuxStatus.FAILED)
            val invalid = admission != null && (!ExecutionControl.valid(appContext, admission) ||
                definitive && !TermuxBridge.permissionCurrent(appContext))
            if (invalid || (definitive && (existing.status == "CREATED" || result.exitCode == null ||
                (result.status == TermuxStatus.SUCCEEDED) != (result.exitCode == 0)))) {
                dao.markJobUnknownIfPending(existing.jobId, "RESULT_UNKNOWN",
                    "Bukti proses tidak konsisten atau izin berubah. Periksa target.", now)
                return@withContext dao.getJobByToken(token)
            }
            if (!definitive && result.status !in setOf(TermuxStatus.REJECTED, TermuxStatus.DISPATCH_FAILED,
                    TermuxStatus.RESULT_UNKNOWN, TermuxStatus.TIMED_OUT)) return@withContext existing
            val safeStdout = if (definitive) Redactor.redactLarge(result.stdout) else ""
            val safeStderr = if (definitive) Redactor.redactLarge(result.stderr) else ""
            val safeSummary = Redactor.redactLarge(result.message)

            if (result.status == TermuxStatus.TIMED_OUT) {
                dao.markTimedOutIfPending(token, safeSummary, now)
            } else {
                val targetStatus = result.status.name
                dao.updateTerminalResult(
                    token = token,
                    status = targetStatus,
                    exitCode = result.exitCode.takeIf { definitive },
                    stdout = safeStdout,
                    stderr = safeStderr,
                    summary = safeSummary,
                    updatedAt = now
                )
            }

            dao.getJobByToken(token) ?: existing
        } catch (e: Exception) {
            Log.e(TAG, "Gagal memproses callback Termux untuk token $token", e)
            null
        }
    }

    private suspend fun finish(ctx: Context, row: TermuxJobEntity, ticket: ExecutionControl.Ticket,
                               result: TermuxResult, lease: java.io.Closeable, command: String): TermuxJobEntity? = try {
        val saved = handleExecutionCallback(ctx, row.token, result, ticket, row)
        saved?.takeIf { ExecutionControl.valid(ctx, ticket) }?.let {
            val receipt = if (it.status == "SUCCEEDED" && result.status == TermuxStatus.SUCCEEDED &&
                it.exitCode == 0 && result.exitCode == 0 && it.stdout == Redactor.redactLarge(result.stdout) &&
                result.stderr.isEmpty() && it.stderr.isEmpty()) TermuxBridge.digestReceipt(command, result.stdout)
                else null
            if (receipt == null) it else it.copy(stdout = receipt)
        }
    } finally { inFlight.remove(row.token); lease.close() }

    suspend fun getRecentJobs(context: Context, limit: Int = 20): List<TermuxJobEntity> =
        withContext(Dispatchers.IO) {
            try {
                AppDatabase.getInstance(context).termuxJobDao().getRecentJobs(limit)
            } catch (e: Exception) {
                Log.e(TAG, "Gagal mengambil daftar pekerjaan Termux", e)
                emptyList()
            }
        }

    suspend fun getJobById(context: Context, jobId: String): TermuxJobEntity? =
        withContext(Dispatchers.IO) {
            try {
                AppDatabase.getInstance(context).termuxJobDao().getJobById(jobId)
            } catch (e: Exception) {
                Log.e(TAG, "Gagal mengambil job by ID: $jobId", e)
                null
            }
        }

    suspend fun getJobByToken(context: Context, token: String): TermuxJobEntity? =
        withContext(Dispatchers.IO) {
            try {
                AppDatabase.getInstance(context).termuxJobDao().getJobByToken(token)
            } catch (e: Exception) {
                Log.e(TAG, "Gagal mengambil job by token: $token", e)
                null
            }
        }

    /**
     * Rekonsiliasi pada saat proses aplikasi dimulai ulang:
     * Membedakan siklus hidup UI (Activity) dari siklus hidup proses aplikasi.
     * Pekerjaan yang masih aktif dipantau oleh proses saat ini (terdaftar di TermuxBridge)
     * TIDAK BOLEH ditandai RESULT_UNKNOWN hanya karena Activity dibuka ulang atau berpindah layar.
     * Hanya pekerjaan menggantung dari proses sebelumnya (tidak lagi dipantau) yang ditandai RESULT_UNKNOWN.
     * PENTING: Perintah TIDAK PERNAH dijalankan ulang secara otomatis saat pemulihan!
     */
    internal fun monitored(context: Context, job: TermuxJobEntity): Boolean {
        if (inFlight.containsKey(job.token) || TermuxBridge.isCommandMonitored(job.token)) return true
        // The dispatch can belong to a sibling process. Probe without waiting.
        val free = JobLease.acquire(context,job.token) ?: return true
        free.close()
        return false
    }

    suspend fun reconcileDanglingJobs(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        if (!force && processStartupReconciled.getAndSet(true)) {
            Log.d(TAG, "Rekonsiliasi startup proses sudah pernah dijalankan; melewati siklus UI recreation.")
            return@withContext
        }

        try {
            val dao = AppDatabase.getInstance(context).termuxJobDao()
            val jobs = dao.pendingJobs()
            val now = System.currentTimeMillis()
            val activelyMonitoredTokens = TermuxBridge.getActiveTokens()

            jobs.filter { job ->
                (job.status == TermuxStatus.QUEUED.name || job.status == TermuxStatus.DISPATCHED.name || job.status == TermuxStatus.CREATED.name || job.status == "RUNNING") &&
                !activelyMonitoredTokens.contains(job.token) &&
                    synchronized(admissions) {
                        val local = admissions[job.jobId]
                        !inFlight.containsKey(job.token) && (local == null || local.row.token != job.token ||
                            System.nanoTime() - local.at !in 0L..120_000_000_000L)
                    }
            }.forEach { dangling ->
                val lease = JobLease.acquire(context, dangling.token) ?: return@forEach
                lease.use {
                    if (dao.getJobById(dangling.jobId)?.token != dangling.token) return@forEach
                    val rowsUpdated = dao.markJobUnknownIfPending(
                        jobId = dangling.jobId,
                        newStatus = TermuxStatus.RESULT_UNKNOWN.name,
                        summary = "Aplikasi dimulai ulang; proses Termux tidak lagi dipantau.",
                        updatedAt = now
                    )
                    if (rowsUpdated > 0) {
                        Log.i(TAG, "Rekonsiliasi pekerjaan Termux menggantung dari proses sebelumnya: ${dangling.jobId} -> RESULT_UNKNOWN")
                    } else {
                        Log.d(TAG, "Pekerjaan ${dangling.jobId} sudah mencapai status terminal secara bersamaan; tidak ditimpa.")
                    }
                }
            }
        } catch (e: Exception) {
            processStartupReconciled.set(false)
            Log.e(TAG, "Gagal melakukan rekonsiliasi pekerjaan Termux menggantung", e)
        }
    }

    suspend fun cancelJob(
        context: Context,
        jobId: String,
        reason: String = "Dibatalkan oleh pengguna"
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        try {
            val dao = AppDatabase.getInstance(appContext).termuxJobDao()
            val job = dao.getJobById(jobId) ?: return@withContext false
            if (job.isTerminal || (appContext.applicationContext is android.app.Application &&
                job.jobId.startsWith("job_") && !visibleToSession(appContext,job))) return@withContext false
            val now = System.currentTimeMillis()
            val rows = dao.updateJobNonTerminal(jobId, TermuxStatus.CANCELLED.name, "$reason. Pemantauan dihentikan. Proses Termux mungkin masih berjalan.", now)
            if (rows > 0) {
                inFlight.remove(job.token)
                synchronized(admissions) { admissions.remove(jobId)?.lease?.close() }
                TermuxBridge.stopMonitoring(appContext, job.token)
            }
            rows > 0
        } catch (e: Exception) {
            Log.e(TAG, "Gagal membatalkan job Termux $jobId", e)
            false
        }
    }

    fun getAllJobsFlow(context: Context): Flow<List<TermuxJobEntity>> =
        AppDatabase.getInstance(context).termuxJobDao().getAllJobsFlow()

    /**
     * CATATAN BATASAN INTEGRASI TERMUX:
     * Termux RunCommandService berkomunikasi secara one-way intent dan PendingIntent broadcast callback.
     * Termux tidak menyediakan API IPC untuk memeriksa proses berjalan/PID secara langsung ataupun membatalkan proses via Intent.
     * Oleh karena itu, status DISPATCHED menandakan perintah berhasil dikirimkan ke Termux RunCommandService,
     * dan status RUNNING tidak pernah diklaim tanpa bukti runtime aktif.
     */
    internal fun statusLabel(job: TermuxJobEntity): String = when (job.status) {
            TermuxStatus.SUCCEEDED.name -> when {
                job.exitCode != 0 -> "Kode keluar tidak konsisten. Periksa hasil."
                "ASU_CLEANUP_FAILED" in job.stderr -> "Proses keluar 0. Pembersihan gagal."
                else -> "✅ Berhasil keluar dengan kode 0. Tujuan perlu bukti terpisah."
            }
            TermuxStatus.FAILED.name -> "❌ Gagal (Kode: ${job.exitCode ?: -1})"
            TermuxStatus.TIMED_OUT.name -> "⏳ Timeout (Perintah mungkin masih berjalan di latar)"
            TermuxStatus.RESULT_UNKNOWN.name -> "❓ Status Tidak Pasti"
            TermuxStatus.REJECTED.name -> "🚫 Ditolak"
            TermuxStatus.DISPATCH_FAILED.name -> "⚠️ Pengiriman Gagal"
            TermuxStatus.DISPATCHED.name -> "📤 Terkirim ke Termux (Menunggu respons)"
            TermuxStatus.QUEUED.name -> "Pengiriman belum terkonfirmasi"
            TermuxStatus.CREATED.name -> "📝 Dalam Antrean (Belum Dikirim)"
            TermuxStatus.CANCELLED.name -> "🛑 Pemantauan dihentikan. Penghentian proses belum terkonfirmasi."
            TermuxStatus.WAITING_APPROVAL.name -> "⏸️ Menunggu Persetujuan"
            TermuxStatus.PAUSED.name -> "⏸️ Dijeda"
            "RUNNING" -> "⚙️ Berjalan (Terverifikasi)"
            else -> "Status belum diketahui"
        }

    fun formatJobSummary(job: TermuxJobEntity): String {
        val statusSymbol = statusLabel(job)
        val builder = StringBuilder()
        builder.append("Job ID: ${job.jobId}\n")
        builder.append("Status: $statusSymbol\n")
        builder.append("Perintah: ${job.command}\n")
        if (job.summary.isNotBlank()) {
            builder.append("Ringkasan: ${job.summary}\n")
        }
        if (job.stdout.isNotBlank()) {
            builder.append("Output:\n${job.stdout.trim()}\n")
        }
        if (job.stderr.isNotBlank()) {
            builder.append("Error:\n${job.stderr.trim()}\n")
        }
        return builder.toString().trim()
    }
}
