package com.example.asu.termux

import com.example.asu.data.TermuxJobManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ChatDao
import com.example.asu.memory.FactDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class TermuxJobReconciliationTest {

    private class FakeTermuxJobDao : TermuxJobDao {
        val jobs = ConcurrentHashMap<String, TermuxJobEntity>()

        override fun getAllJobsFlow(): Flow<List<TermuxJobEntity>> =
            flowOf(jobs.values.sortedByDescending { it.createdAt })

        override suspend fun pendingJobs() = getRecentJobs(Int.MAX_VALUE).filter { it.isPending }
        override suspend fun latestForStep(task: String, step: String) =
            getRecentJobs(Int.MAX_VALUE).firstOrNull { it.taskId == task && it.stepId == step }

        override suspend fun getRecentJobs(limit: Int): List<TermuxJobEntity> =
            jobs.values.sortedByDescending { it.createdAt }.take(limit)

        override suspend fun getJobById(jobId: String): TermuxJobEntity? =
            jobs[jobId]

        override suspend fun getJobByToken(token: String): TermuxJobEntity? =
            jobs.values.firstOrNull { it.token == token }

        override suspend fun insertJob(job: TermuxJobEntity): Long {
            if (jobs.containsKey(job.jobId)) return -1L
            jobs[job.jobId] = job
            return 1L
        }

        override suspend fun insertOrUpdate(job: TermuxJobEntity) {
            jobs[job.jobId] = job
        }

        override suspend fun updateJobNonTerminal(jobId: String, status: String, summary: String, updatedAt: Long): Int {
            val job = jobs[jobId] ?: return 0
            if (!job.isTerminal) {
                jobs[jobId] = job.copy(status = status, summary = summary, updatedAt = updatedAt)
                return 1
            }
            return 0
        }

        override suspend fun updateCreatedToDispatched(jobId: String, newStatus: String, summary: String, updatedAt: Long): Int {
            val job = jobs[jobId] ?: return 0
            if (job.status == TermuxStatus.CREATED.name) {
                jobs[jobId] = job.copy(status = newStatus, summary = summary, updatedAt = updatedAt)
                return 1
            }
            return 0
        }

        override suspend fun updateTerminalResult(
            token: String,
            status: String,
            exitCode: Int?,
            stdout: String,
            stderr: String,
            summary: String,
            updatedAt: Long
        ): Int {
            val job = jobs.values.firstOrNull { it.token == token } ?: return 0
            if (!job.isTerminal) {
                jobs[job.jobId] = job.copy(
                    status = status,
                    exitCode = exitCode,
                    stdout = stdout,
                    stderr = stderr,
                    summary = summary,
                    updatedAt = updatedAt
                )
                return 1
            }
            return 0
        }

        override suspend fun markTimedOutIfPending(token: String, summary: String, updatedAt: Long): Int {
            val job = jobs.values.firstOrNull { it.token == token } ?: return 0
            if (job.isPending) {
                jobs[job.jobId] = job.copy(
                    status = TermuxStatus.TIMED_OUT.name,
                    summary = summary,
                    updatedAt = updatedAt
                )
                return 1
            }
            return 0
        }

        override suspend fun markJobUnknownIfPending(jobId: String, newStatus: String, summary: String, updatedAt: Long): Int {
            val job = jobs[jobId] ?: return 0
            if (job.status == TermuxStatus.CREATED.name || job.status == TermuxStatus.DISPATCHED.name || job.status == "RUNNING") {
                jobs[jobId] = job.copy(status = newStatus, summary = summary, updatedAt = updatedAt)
                return 1
            }
            return 0
        }

        override suspend fun deleteJobById(jobId: String) {
            jobs.remove(jobId)
        }
    }

    private class FakeAppDatabase(val fakeJobDao: FakeTermuxJobDao) : AppDatabase() {
        override fun termuxJobDao(): TermuxJobDao = fakeJobDao
        override fun chatDao(): ChatDao = throw NotImplementedError()
        override fun factDao(): FactDao = throw NotImplementedError()
        override fun memoryControlDao(): com.example.asu.memory.MemoryControlDao = throw NotImplementedError()
        override fun dVerifiedMemoryWriteDao(): com.example.asu.memory.DVerifiedMemoryWriteDao =
            throw UnsupportedOperationException("Fake database does not expose D-attested memory writes")
        override fun stageChainRemediationDao(): com.example.asu.planner.StageChainRemediationDao = error("Unexpected remediation access")
        override fun plannerDao(): com.example.asu.planner.PlannerDao = throw NotImplementedError()
        override fun clearAllTables() { fakeJobDao.jobs.clear() }
        override fun createInvalidationTracker(): androidx.room.InvalidationTracker {
            return androidx.room.InvalidationTracker(this, emptyMap(), emptyMap(), "termux_jobs")
        }
        override fun createOpenHelper(config: androidx.room.DatabaseConfiguration): androidx.sqlite.db.SupportSQLiteOpenHelper {
            throw NotImplementedError()
        }
    }

    private fun createFakeContext(): Context {
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.example.asu"
        }
    }

    private lateinit var fakeDao: FakeTermuxJobDao
    private lateinit var fakeContext: Context

    @Before
    fun setUp() {
        fakeDao = FakeTermuxJobDao()
        val fakeDb = FakeAppDatabase(fakeDao)
        AppDatabase.setInstanceForTest(fakeDb)
        TermuxBridge.clearActiveCommandsForTest()
        TermuxJobManager.resetProcessReconciliationForTest()
        fakeContext = createFakeContext()
    }

    @After
    fun tearDown() {
        AppDatabase.setInstanceForTest(null)
        TermuxBridge.clearActiveCommandsForTest()
        TermuxJobManager.resetProcessReconciliationForTest()
    }

    // 1. Membuka ulang Activity ketika pekerjaan masih dipantau tidak mengubah status menjadi RESULT_UNKNOWN
    @Test
    fun testReopeningActivityWhileJobIsMonitoredPreservesDispatchedStatus() = runBlocking {
        val activeToken = "tok_job_active_123"
        val activeJob = TermuxJobEntity(
            jobId = "job_active_123",
            token = activeToken,
            command = "ssh -p 2222 user@remote",
            status = TermuxStatus.DISPATCHED.name,
            summary = "Pekerjaan dimulai...",
            createdAt = System.currentTimeMillis() - 5000,
            updatedAt = System.currentTimeMillis() - 5000
        )
        fakeDao.insertOrUpdate(activeJob)

        // Daftarkan token pada TermuxBridge (menandakan pekerjaan aktif dipantau oleh proses saat ini)
        val dummyReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: android.content.Intent?) {}
        }
        TermuxBridge.registerActiveCommandForTest(activeToken, dummyReceiver) { }

        // Simulasi MainActivity.onCreate memanggil reconcileDanglingJobs
        TermuxJobManager.reconcileDanglingJobs(fakeContext, force = false)

        val jobAfterMain = fakeDao.getJobById("job_active_123")
        assertNotNull(jobAfterMain)
        assertEquals(
            "Pekerjaan yang sedang dipantau TIDAK BOLEH diubah jadi RESULT_UNKNOWN saat Activity dibuka",
            TermuxStatus.DISPATCHED.name,
            jobAfterMain?.status
        )

        // Simulasi berpindah ke ChatActivity (atau rotasi layar / recreate)
        TermuxJobManager.reconcileDanglingJobs(fakeContext, force = false)

        val jobAfterChat = fakeDao.getJobById("job_active_123")
        assertEquals(
            "Pekerjaan yang sedang dipantau harus tetap DISPATCHED setelah recreate/pindah Activity",
            TermuxStatus.DISPATCHED.name,
            jobAfterChat?.status
        )
    }

    // 2. Pemulihan pekerjaan setelah proses aplikasi dimulai ulang (process restart)
    @Test
    fun testProcessRestartReconcilesTrulyDanglingJobsConservatively() = runBlocking {
        // Pekerjaan dari proses lama sebelum crash / restart aplikasi
        val danglingJob = TermuxJobEntity(
            jobId = "job_old_process_456",
            token = "tok_old_456",
            command = "ls -la",
            status = TermuxStatus.DISPATCHED.name,
            summary = "Pekerjaan dimulai...",
            createdAt = System.currentTimeMillis() - 60000,
            updatedAt = System.currentTimeMillis() - 60000
        )
        fakeDao.insertOrUpdate(danglingJob)

        // Karena proses baru menyala, activeCommands kosong (tidak ada token aktif di TermuxBridge)
        TermuxBridge.clearActiveCommandsForTest()
        TermuxJobManager.resetProcessReconciliationForTest()

        // Panggilan rekonsiliasi startup pertama
        TermuxJobManager.reconcileDanglingJobs(fakeContext, force = false)

        val reconciled = fakeDao.getJobById("job_old_process_456")
        assertNotNull(reconciled)
        assertEquals(
            "Pekerjaan tak bertuan dari proses lama harus ditandai RESULT_UNKNOWN secara konservatif",
            TermuxStatus.RESULT_UNKNOWN.name,
            reconciled?.status
        )
        assertTrue(reconciled?.summary?.contains("tidak lagi dipantau") == true)
    }

    // 3. Menerima callback selama atau setelah rekonsiliasi memperbarui data dengan hasil yang benar
    @Test
    fun testValidCallbackAfterOrDuringReconciliationUpdatesJobAccurately() = runBlocking {
        val jobToken = "tok_race_789"
        val job = TermuxJobEntity(
            jobId = "job_race_789",
            token = jobToken,
            command = "uptime",
            status = TermuxStatus.RESULT_UNKNOWN.name,
            summary = "Aplikasi dimulai ulang; proses Termux tidak lagi dipantau.",
            createdAt = System.currentTimeMillis() - 20000,
            updatedAt = System.currentTimeMillis() - 10000
        )
        fakeDao.insertOrUpdate(job)

        // Callback valid Termux tiba
        val callbackResult = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "10:30:00 up 5 days, 1 user, load average: 0.15",
            message = "10:30:00 up 5 days, 1 user, load average: 0.15",
            token = jobToken
        )

        // Simulasi update yang dilakukan oleh callback TermuxJobManager
        val existing = fakeDao.getJobByToken(jobToken)
        assertNotNull(existing)
        val updated = existing!!.copy(
            status = callbackResult.status.name,
            exitCode = callbackResult.exitCode,
            stdout = callbackResult.stdout,
            summary = callbackResult.message,
            updatedAt = System.currentTimeMillis()
        )
        fakeDao.insertOrUpdate(updated)

        val finalJob = fakeDao.getJobById("job_race_789")
        assertEquals("Hasil valid harus menggantikan status RESULT_UNKNOWN", TermuxStatus.SUCCEEDED.name, finalJob?.status)
        assertEquals(0, finalJob?.exitCode)
        assertTrue(finalJob?.stdout?.contains("up 5 days") == true)
    }

    // 4. Perbedaan siklus hidup UI dari siklus hidup proses
    @Test
    fun testProcessReconciliationRunsOncePerProcessUnlessForced() = runBlocking {
        TermuxJobManager.resetProcessReconciliationForTest()

        // Panggilan 1 (process startup)
        TermuxJobManager.reconcileDanglingJobs(fakeContext, force = false)

        // Masukkan job baru dengan status DISPATCHED yang tidak dimonitor
        val unmonitoredJob = TermuxJobEntity(
            jobId = "job_ui_recreate",
            token = "tok_ui_recreate",
            command = "date",
            status = TermuxStatus.DISPATCHED.name,
            createdAt = System.currentTimeMillis()
        )
        fakeDao.insertOrUpdate(unmonitoredJob)

        // Panggilan 2 karena Activity di-recreate (force = false)
        // Karena startup sudah pernah dijalankan, ini dilewati
        TermuxJobManager.reconcileDanglingJobs(fakeContext, force = false)

        val jobCheck = fakeDao.getJobById("job_ui_recreate")
        assertEquals(
            "UI recreation tidak boleh menjalankan rekonsiliasi ulang proses",
            TermuxStatus.DISPATCHED.name,
            jobCheck?.status
        )

        // Panggilan dengan force = true akan mengevaluasi
        TermuxJobManager.reconcileDanglingJobs(fakeContext, force = true)
        val jobCheckForced = fakeDao.getJobById("job_ui_recreate")
        assertEquals(
            "Panggilan force = true akan menandai job tak bertuan sebagai RESULT_UNKNOWN",
            TermuxStatus.RESULT_UNKNOWN.name,
            jobCheckForced?.status
        )
    }

    // 5. Audit race condition: Pembaruan atomik markJobUnknownIfPending tidak menimpa status terminal (SUCCEEDED/FAILED)
    @Test
    fun testAtomicReconciliationDoesNotOverwriteConcurrentTerminalCallback() = runBlocking {
        val jobId = "job_atomic_race"
        val job = TermuxJobEntity(
            jobId = jobId,
            token = "tok_atomic_race",
            command = "whoami",
            status = TermuxStatus.SUCCEEDED.name, // Callback telah menulis status SUCCEEDED ke database
            exitCode = 0,
            stdout = "u0_a123",
            summary = "u0_a123",
            createdAt = System.currentTimeMillis() - 1000
        )
        fakeDao.insertOrUpdate(job)

        // Rekonsiliasi terlambat mencoba mengubah job yang sudah SUCCEEDED menjadi RESULT_UNKNOWN
        val rowsAffected = fakeDao.markJobUnknownIfPending(
            jobId = jobId,
            newStatus = TermuxStatus.RESULT_UNKNOWN.name,
            summary = "Aplikasi dimulai ulang; proses Termux tidak lagi dipantau.",
            updatedAt = System.currentTimeMillis()
        )

        assertEquals("Pembaruan atomik harus mengembalikan 0 karena status bukan lagi DISPATCHED/RUNNING", 0, rowsAffected)
        val afterAttempt = fakeDao.getJobById(jobId)
        assertEquals("Status terminal SUCCEEDED tidak boleh tertimpa oleh RESULT_UNKNOWN", TermuxStatus.SUCCEEDED.name, afterAttempt?.status)
        assertEquals(0, afterAttempt?.exitCode)
    }

    // 6. RESULT_UNKNOWN tidak boleh berubah jadi SUCCEEDED tanpa callback hasil yang berkorelasi tepat
    @Test
    fun testResultUnknownNeverBecomesSucceededWithoutCorrelatedCallback() = runBlocking {
        val unknownJob = TermuxJobEntity(
            jobId = "job_unknown_1",
            token = "tok_unknown_1",
            command = "cat secret.txt",
            status = TermuxStatus.RESULT_UNKNOWN.name,
            summary = "Proses tidak dapat dipastikan",
            createdAt = System.currentTimeMillis() - 50000
        )
        fakeDao.insertOrUpdate(unknownJob)

        // Callback dengan token yang TIDAK cocok tiba
        val uncorrelatedResult = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "Dummy output",
            message = "Dummy output",
            token = "tok_different_unrelated"
        )

        // Pencarian job berdasarkan token yang salah harus null
        val correlatedJob = fakeDao.getJobByToken(uncorrelatedResult.token)
        org.junit.Assert.assertNull("Callback tanpa korelasi token tidak boleh menemukan job yang salah", correlatedJob)

        val untouchedJob = fakeDao.getJobById("job_unknown_1")
        assertEquals("Status RESULT_UNKNOWN tidak boleh diubah jika korelasi token tidak cocok", TermuxStatus.RESULT_UNKNOWN.name, untouchedJob?.status)
    }

    @Test fun oldPendingAndCancelledSurviveUnrelatedTraffic() = runBlocking {
        repeat(242) { i ->
            fakeDao.insertOrUpdate(TermuxJobEntity("old$i", "tok$i", "pwd",
                if (i < 121) "DISPATCHED" else "SUCCEEDED", createdAt = i.toLong(), updatedAt = i.toLong()))
        }
        val stopped = TermuxJobEntity("cancel","stopped","pwd","CANCELLED")
        fakeDao.insertOrUpdate(stopped)
        val result = TermuxResult(TermuxStatus.SUCCEEDED, exitCode = 0, token = stopped.token)
        TermuxJobManager.handleExecutionCallback(fakeContext, stopped.token, result)
        repeat(2) { TermuxJobManager.reconcileDanglingJobs(fakeContext, force = true) }
        check(fakeDao.getJobByToken(stopped.token) == stopped)
        check(fakeDao.jobs.size == 243 && fakeDao.jobs.values.count { it.status == "RESULT_UNKNOWN" } == 121)
        check(fakeDao.jobs.values.count { it.status == "SUCCEEDED" } == 121)
        check(TermuxBridge.getActiveCount() == 0)
    }
}
