package com.example.asu.termux

import com.example.asu.data.TermuxJobManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ChatDao
import com.example.asu.memory.FactDao
import com.example.asu.policy.Redactor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

/**
 * Pengujian Regresi Otomatis Tahap 4: Keandalan Termux dan Orkestrasi Tugas.
 * Mencakup 14 skenario pengujian wajib untuk siklus hidup pekerjaan, idempotensi,
 * manajemen timeout, penanganan callback, rekonsiliasi restart, dan keamanan.
 */
class TermuxReliabilityPhase4Test {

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

    private class FakeTermuxContext(
        var serviceAvailable: Boolean = true,
        initialSafeMode: Boolean = true,
        var startServiceThrows: Boolean = false
    ) : ContextWrapper(null) {
        val registeredReceivers = object : ConcurrentHashMap<String, BroadcastReceiver>() {
            override fun get(key: String): BroadcastReceiver? {
                return super.get(key) ?: if (size == 1 && key.startsWith("com.example.asu.TERMUX_RESULT.")) values.firstOrNull() else null
            }
        }
        val unregisteredReceivers = mutableListOf<BroadcastReceiver>()
        val sentIntents = mutableListOf<Intent>()
        var unregisterCallCount = 0

        private val memory = mutableMapOf<String, Any?>("termux_safe_mode" to initialSafeMode)

        var safeMode: Boolean
            get() = memory["termux_safe_mode"] as? Boolean ?: true
            set(value) {
                memory["termux_safe_mode"] = value
            }

        private val sharedPrefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getBoolean" -> memory[args[0] as String] as? Boolean ?: (args[1] as Boolean)
                "getString" -> memory[args[0] as String] as? String ?: (args[1] as? String)
                else -> null
            }
        } as SharedPreferences

        override fun getApplicationContext(): Context = this
        override fun getPackageName(): String = "com.example.asu"
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = sharedPrefs

        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? =
            rememberReceiver(receiver, filter)

        var registrations = 0
        var faults = 0
        var starts = 0
        private fun rememberReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? {
            if (++registrations <= faults) throw IllegalStateException("fixture")
            val action = if (filter != null && filter.countActions() > 0) filter.getAction(0) else "default_action"
            if (receiver != null) {
                registeredReceivers[action] = receiver
            }
            return null
        }

        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, flags: Int): Intent? {
            return rememberReceiver(receiver, filter)
        }

        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, broadcastPermission: String?, scheduler: Handler?): Intent? {
            return rememberReceiver(receiver, filter)
        }

        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?, broadcastPermission: String?, scheduler: Handler?, flags: Int): Intent? {
            return rememberReceiver(receiver, filter)
        }

        override fun unregisterReceiver(receiver: BroadcastReceiver?) {
            unregisterCallCount++
            if (receiver != null) {
                unregisteredReceivers.add(receiver)
                val key = registeredReceivers.entries.firstOrNull { it.value == receiver }?.key
                if (key != null) registeredReceivers.remove(key)
            }
        }

        override fun startService(service: Intent?): ComponentName? {
            starts++
            if (startServiceThrows) {
                throw SecurityException("Termux service permission denied")
            }
            if (!serviceAvailable) {
                return null
            }
            if (service != null) {
                sentIntents.add(service)
            }
            return ComponentName("com.termux", "com.termux.app.RunCommandService")
        }
    }

    private lateinit var fakeDao: FakeTermuxJobDao
    private lateinit var fakeDb: FakeAppDatabase
    private lateinit var context: FakeTermuxContext

    @Before
    fun setUp() {
        runBlocking { TermuxJobManager.awaitPendingCallbacksForTest() }
        fakeDao = FakeTermuxJobDao()
        fakeDb = FakeAppDatabase(fakeDao)
        AppDatabase.setInstanceForTest(fakeDb)
        TermuxBridge.clearActiveCommandsForTest()
        TermuxJobManager.resetProcessReconciliationForTest()
        context = FakeTermuxContext(serviceAvailable = true, initialSafeMode = true)
    }

    @After
    fun tearDown() {
        runBlocking { TermuxJobManager.awaitPendingCallbacksForTest() }
        AppDatabase.setInstanceForTest(null)
        TermuxBridge.clearActiveCommandsForTest()
        TermuxJobManager.resetProcessReconciliationForTest()
    }

    // 1. Status awal CREATED / DISPATCHED tercatat di database dengan token unik
    @Test
    fun test1_initialStatusCreatedAndDispatchedRecordedWithUniqueToken() = runBlocking {
        val job = TermuxJobManager.createJob(context, "ls -la")
        assertEquals(TermuxStatus.CREATED.name, job.status)
        assertTrue(job.token.startsWith("tok_"))

        val inDb = fakeDao.getJobById(job.jobId)
        assertNotNull(inDb)
        assertEquals(TermuxStatus.CREATED.name, inDb?.status)
        assertEquals(job.token, inDb?.token)

        val dispatchedJob = TermuxJobManager.dispatchJob(context, job.jobId)
        assertEquals(TermuxStatus.DISPATCHED.name, dispatchedJob.status)
        assertEquals(1, context.sentIntents.size)

        val afterDispatch = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.DISPATCHED.name, afterDispatch?.status)
    }

    // 2. Callback sukses (exit code 0) memperbarui status menjadi SUCCEEDED secara atomik
    @Test
    fun test2_successfulCallbackUpdatesStatusToSucceededAtomically() = runBlocking {
        val job = TermuxJobManager.createJob(context, "pwd")
        TermuxJobManager.dispatchJob(context, job.jobId)

        val successResult = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "/data/data/com.termux/files/home",
            message = "/data/data/com.termux/files/home",
            token = job.token
        )

        val updated = TermuxJobManager.handleExecutionCallback(context, job.token, successResult)
        assertNotNull(updated)
        assertEquals(TermuxStatus.SUCCEEDED.name, updated?.status)
        assertEquals(0, updated?.exitCode)
        assertEquals("/data/data/com.termux/files/home", updated?.stdout)

        val inDb = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.SUCCEEDED.name, inDb?.status)
        assertEquals(0, inDb?.exitCode)
    }

    // 3. Callback gagal (exit code nonzero) memperbarui status menjadi FAILED disertai kode error
    @Test
    fun test3_failedCallbackWithNonzeroExitCodeUpdatesToFailed() = runBlocking {
        val job = TermuxJobManager.createJob(context, "cat ~/file_not_found.txt")
        TermuxJobManager.dispatchJob(context, job.jobId)

        val failedResult = TermuxResult(
            status = TermuxStatus.FAILED,
            exitCode = 1,
            stderr = "No such file or directory",
            message = "No such file or directory",
            token = job.token
        )

        val updated = TermuxJobManager.handleExecutionCallback(context, job.token, failedResult)
        assertNotNull(updated)
        assertEquals(TermuxStatus.FAILED.name, updated?.status)
        assertEquals(1, updated?.exitCode)
        assertEquals("No such file or directory", updated?.stderr)

        val inDb = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.FAILED.name, inDb?.status)
        assertEquals(1, inDb?.exitCode)
    }

    // 4. Timeout mengubah status menjadi TIMED_OUT dengan pesan bahwa proses mungkin masih berjalan
    @Test
    fun test4_timeoutUpdatesStatusToTimedOutWithProcessStillRunningNotice() = runBlocking {
        context.safeMode = false
        val job = TermuxJobManager.createJob(context, "sleep 60")
        TermuxJobManager.dispatchJob(context, job.jobId)

        val timeoutResult = TermuxResult(
            status = TermuxStatus.TIMED_OUT,
            message = "Timeout: Termux tidak memberikan balasan dalam 30 detik. Perintah mungkin masih berjalan di latar belakang.",
            token = job.token
        )

        val updated = TermuxJobManager.handleExecutionCallback(context, job.token, timeoutResult)
        assertNotNull(updated)
        assertEquals(TermuxStatus.TIMED_OUT.name, updated?.status)
        assertTrue(
            "Pesan harus menyatakan proses mungkin masih berjalan di latar belakang",
            updated?.summary?.contains("masih berjalan") == true
        )

        val inDb = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.TIMED_OUT.name, inDb?.status)
    }

    // 5. Callback terlambat setelah TIMED_OUT memperbarui hasil dengan aman jika token cocok
    @Test
    fun test5_lateCallbackAfterTimedOutUpdatesResultSafely() = runBlocking {
        val job = TermuxJobManager.createJob(context, "cat ~/file.txt")
        TermuxJobManager.dispatchJob(context, job.jobId)

        // Status awal berubah jadi TIMED_OUT
        TermuxJobManager.handleExecutionCallback(
            context,
            job.token,
            TermuxResult(
                status = TermuxStatus.TIMED_OUT,
                message = "Timeout: Termux tidak memberikan balasan dalam 30 detik. Perintah mungkin masih berjalan di latar belakang.",
                token = job.token
            )
        )
        assertEquals(TermuxStatus.TIMED_OUT.name, fakeDao.getJobById(job.jobId)?.status)

        // Callback terlambat tiba dengan exitCode 0
        val lateResult = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "Long task finished successfully!",
            message = "Long task finished successfully!",
            token = job.token
        )
        val reconciled = TermuxJobManager.handleExecutionCallback(context, job.token, lateResult)
        assertNotNull(reconciled)
        assertEquals(TermuxStatus.SUCCEEDED.name, reconciled?.status)
        assertEquals(0, reconciled?.exitCode)
        assertEquals("Long task finished successfully!", reconciled?.stdout)

        val inDb = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.SUCCEEDED.name, inDb?.status)
    }

    // 6. Callback duplikat tidak merusak atau menduplikasi entri di database
    @Test
    fun test6_duplicateCallbackDoesNotCorruptOrDuplicateEntry() = runBlocking {
        val job = TermuxJobManager.createJob(context, "date")
        TermuxJobManager.dispatchJob(context, job.jobId)

        val result = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "Thu Oct 29 12:00:00 UTC 2026",
            message = "Thu Oct 29 12:00:00 UTC 2026",
            token = job.token
        )

        // Panggilan callback pertama
        val firstUpdate = TermuxJobManager.handleExecutionCallback(context, job.token, result)
        assertEquals(TermuxStatus.SUCCEEDED.name, firstUpdate?.status)

        // Panggilan callback kedua (duplikat)
        val duplicateUpdate = TermuxJobManager.handleExecutionCallback(context, job.token, result)
        assertEquals(TermuxStatus.SUCCEEDED.name, duplicateUpdate?.status)

        // Jumlah entri di database tetap 1
        assertEquals(1, fakeDao.jobs.size)
        assertEquals(TermuxStatus.SUCCEEDED.name, fakeDao.getJobById(job.jobId)?.status)
    }

    // 7. Callback untuk token yang tidak dikenal atau sudah selesai tidak menyebabkan crash atau regresi status
    @Test
    fun test7_unknownOrAlreadyFinalizedTokenDoesNotCauseCrashOrStatusRegression() = runBlocking {
        // Token tidak dikenal
        val unknownResult = TermuxJobManager.handleExecutionCallback(
            context,
            "tok_unknown_9999",
            TermuxResult(status = TermuxStatus.SUCCEEDED, exitCode = 0, message = "test", token = "tok_unknown_9999")
        )
        assertNull("Token tidak dikenal harus menghasilkan null dengan aman", unknownResult)

        // Pekerjaan yang sudah SUCCEEDED tidak boleh diregresikan oleh callback gagal yang tiba kemudian
        val job = TermuxJobManager.createJob(context, "uptime")
        TermuxJobManager.dispatchJob(context, job.jobId)
        TermuxJobManager.handleExecutionCallback(
            context,
            job.token,
            TermuxResult(status = TermuxStatus.SUCCEEDED, exitCode = 0, stdout = "up 1 day", message = "up 1 day", token = job.token)
        )
        assertEquals(TermuxStatus.SUCCEEDED.name, fakeDao.getJobById(job.jobId)?.status)

        // Callback terlambat yang mengklaim FAILED mencoba menimpa SUCCEEDED
        val lateConflict = TermuxJobManager.handleExecutionCallback(
            context,
            job.token,
            TermuxResult(status = TermuxStatus.FAILED, exitCode = 1, stderr = "error", message = "error", token = job.token)
        )
        assertEquals("Status terminal SUCCEEDED tidak boleh mundur ke FAILED", TermuxStatus.SUCCEEDED.name, lateConflict?.status)
        assertEquals(0, lateConflict?.exitCode)
    }

    // 8. Rekonsiliasi saat restart menandai pekerjaan yang menggantung sebagai RESULT_UNKNOWN / TIMED_OUT tanpa mengeksekusi ulang perintah
    @Test
    fun test8_processRestartReconcilesDanglingJobsConservativelyWithoutReexecution() = runBlocking {
        val danglingJob = TermuxJobEntity(
            jobId = "job_dangling_1",
            token = "tok_dangling_1",
            command = "cat /etc/hosts",
            status = TermuxStatus.DISPATCHED.name,
            createdAt = System.currentTimeMillis() - 40000
        )
        fakeDao.insertOrUpdate(danglingJob)

        context.sentIntents.clear()
        TermuxJobManager.reconcileDanglingJobs(context, force = true)

        val reconciled = fakeDao.getJobById("job_dangling_1")
        assertEquals(TermuxStatus.RESULT_UNKNOWN.name, reconciled?.status)
        assertTrue(reconciled?.summary?.contains("tidak lagi dipantau") == true)
        assertEquals("Perintah TIDAK boleh dieksekusi ulang saat rekonsiliasi restart", 0, context.sentIntents.size)
    }

    // 9. Pengiriman ganda untuk job yang sama dicegah (idempotensi dispatch)
    @Test
    fun test9_duplicateDispatchForSameJobIsPrevented() = runBlocking {
        val job = TermuxJobManager.createJob(context, "ls")
        assertEquals(TermuxStatus.CREATED.name, job.status)

        // Dispatch 1
        val firstDispatch = TermuxJobManager.dispatchJob(context, job.jobId)
        assertEquals(TermuxStatus.DISPATCHED.name, firstDispatch.status)
        assertEquals(1, context.sentIntents.size)

        // Dispatch 2 untuk job yang sama (harus dicegah secara idempotensi)
        val secondDispatch = TermuxJobManager.dispatchJob(context, job.jobId)
        assertEquals(TermuxStatus.DISPATCHED.name, secondDispatch.status)
        assertEquals("Intent kedua TIDAK boleh dikirimkan ke Termux", 1, context.sentIntents.size)

        // Dispatch langsung via TermuxBridge dengan token aktif yang sama
        val duplicateBridgeResult = TermuxBridge.execute(context, "ls", job.token) { }
        assertEquals(TermuxStatus.DISPATCH_FAILED, duplicateBridgeResult.status)
        assertTrue(duplicateBridgeResult.message.contains("Pengiriman ganda dicegah"))
    }

    // 10. Perintah dengan efek samping tidak dieksekusi ulang secara otomatis pada pemulihan
    @Test
    fun test10_commandsWithSideEffectsAreNotReExecutedOnRecovery() = runBlocking {
        val sideEffectJob = TermuxJobEntity(
            jobId = "job_side_effect",
            token = "tok_side_effect",
            command = "rm -f /data/temp_log.txt",
            status = TermuxStatus.DISPATCHED.name,
            createdAt = System.currentTimeMillis() - 50000
        )
        fakeDao.insertOrUpdate(sideEffectJob)

        context.sentIntents.clear()
        TermuxJobManager.reconcileDanglingJobs(context, force = true)

        val reconciled = fakeDao.getJobById("job_side_effect")
        assertEquals(TermuxStatus.RESULT_UNKNOWN.name, reconciled?.status)
        assertEquals("Perintah efek samping tidak boleh dijalankan kembali secara otomatis", 0, context.sentIntents.size)
    }

    // 11. BroadcastReceiver dibersihkan tepat satu kali dan tidak bocor saat sukses, gagal, atau timeout
    @Test
    fun test11_broadcastReceiverCleanedUpExactlyOnceWithoutLeak() {
        val customToken = "tok_lifecycle_clean_1"
        var callbackInvoked = false
        var deliveredResult: TermuxResult? = null

        val result = TermuxBridge.execute(context, "uptime", customToken) { res ->
            callbackInvoked = true
            deliveredResult = res
        }
        assertEquals(TermuxStatus.DISPATCHED, result.status)
        assertTrue(TermuxBridge.isCommandMonitored(customToken))
        assertEquals(1, context.registeredReceivers.size)

        // Dapatkan receiver yang terdaftar
        val action = requireNotNull(TermuxBridge.actionForTest(customToken))
        val receiver = context.registeredReceivers[action]
        assertNotNull(receiver)

        // Simulasikan kedatangan callback broadcast
        val intent = object : Intent(action) {
            private val extras = mutableMapOf<String, Any?>()
            override fun getAction(): String = action
            override fun putExtra(name: String, value: Int): Intent {
                extras[name] = value
                return this
            }
            override fun putExtra(name: String, value: String?): Intent {
                extras[name] = value
                return this
            }
            override fun hasExtra(name: String): Boolean = extras.containsKey(name)
            override fun getIntExtra(name: String, defaultValue: Int): Int = extras[name] as? Int ?: defaultValue
            override fun getStringExtra(name: String): String? = extras[name] as? String
        }.apply {
            putExtra("exitCode", 0)
            putExtra("stdout", "up 2 hours")
        }
        receiver?.onReceive(context, intent)

        assertTrue(callbackInvoked)
        assertEquals(TermuxStatus.SUCCEEDED, deliveredResult?.status)
        assertFalse("Token tidak boleh lagi aktif setelah deliver", TermuxBridge.isCommandMonitored(customToken))
        assertEquals("Receiver harus di-unregister tepat 1 kali", 1, context.unregisterCallCount)

        // Pengiriman ulang Intent broadcast yang sama tidak memicu callback kedua atau crash
        receiver?.onReceive(context, intent)
        assertEquals(1, context.unregisterCallCount)
    }

    // 12. Kegagalan dispatch (misalnya Termux tidak ada) mencatat DISPATCH_FAILED dan tidak menggantung di DISPATCHED
    @Test
    fun test12_dispatchFailureWhenTermuxUnavailableRecordsDispatchFailed() = runBlocking {
        context.serviceAvailable = false // Termux tidak tersedia di perangkat
        val job = TermuxJobManager.createAndDispatchJobAsync(context, "ls")

        assertEquals(TermuxStatus.DISPATCH_FAILED.name, job.status)
        assertTrue(job.summary.contains("Layanan Termux tidak tersedia"))

        // Pastikan di database tidak menggantung di DISPATCHED
        val inDb = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.DISPATCH_FAILED.name, inDb?.status)
    }

    // 13. Policy rejection dan Safe Mode mencatat REJECTED dan tidak mengirim intent ke Termux
    @Test
    fun test13_policyRejectionAndSafeModeRecordsRejectedWithoutSendingIntent() = runBlocking {
        context.safeMode = true // Safe Mode Aktif
        // Perintah non-whitelist dalam safe mode (ssh user@remote.host)
        val job = TermuxJobManager.createAndDispatchJobAsync(context, "ssh user@remote.host")

        assertEquals(TermuxStatus.REJECTED.name, job.status)
        assertTrue(job.summary.contains("Safe Mode aktif"))
        assertEquals("Intent ke Termux tidak boleh dikirim jika ditolak", 0, context.sentIntents.size)

        val inDb = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.REJECTED.name, inDb?.status)
    }

    // 14. Output stdout dan stderr yang mengandung rahasia diredaksi sebelum disimpan ke database atau ditampilkan
    @Test
    fun test14_secretInStdoutAndStderrAreRedactedBeforePersistence() = runBlocking {
        val secretApiKey = "gsk_supersecretkey123456789"
        Redactor.registerSecret(secretApiKey)

        val job = TermuxJobManager.createJob(context, "echo secret")
        TermuxJobManager.dispatchJob(context, job.jobId)

        val leakingResult = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "Output with secret: $secretApiKey",
            stderr = "Warning containing $secretApiKey",
            message = "Message with $secretApiKey",
            token = job.token
        )

        val updated = TermuxJobManager.handleExecutionCallback(context, job.token, leakingResult)
        assertNotNull(updated)

        assertFalse("Stdout tersimpan tidak boleh membocorkan rahasia", updated?.stdout?.contains(secretApiKey) == true)
        assertTrue("Stdout harus memuat [SECRET]", updated?.stdout?.contains("[SECRET]") == true)

        assertFalse("Stderr tersimpan tidak boleh membocorkan rahasia", updated?.stderr?.contains(secretApiKey) == true)
        assertTrue("Stderr harus memuat [SECRET]", updated?.stderr?.contains("[SECRET]") == true)

        assertFalse("Summary tersimpan tidak boleh membocorkan rahasia", updated?.summary?.contains(secretApiKey) == true)
        assertTrue("Summary harus memuat [SECRET]", updated?.summary?.contains("[SECRET]") == true)

        val inDb = fakeDao.getJobById(job.jobId)
        assertFalse(inDb?.stdout?.contains(secretApiKey) == true)
        assertFalse(inDb?.stderr?.contains(secretApiKey) == true)
    }

    // 15. Dua operasi status yang bersaing tidak menimpa hasil terminal yang sah
    @Test
    fun test15_competingOperationsDoNotOverwriteTerminalStatus() = runBlocking {
        val job = TermuxJobManager.createJob(context, "pwd")
        TermuxJobManager.dispatchJob(context, job.jobId)

        // 1. Sukses tercatat (status terminal SUCCEEDED)
        val successResult = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "/home",
            message = "OK",
            token = job.token
        )
        TermuxJobManager.handleExecutionCallback(context, job.token, successResult)
        assertEquals(TermuxStatus.SUCCEEDED.name, fakeDao.getJobById(job.jobId)?.status)

        // 2. Operasi bersaing: timeout terlambat mencoba menandai TIMED_OUT
        val timeoutAffected = fakeDao.markTimedOutIfPending(job.token, "Late timeout", System.currentTimeMillis())
        assertEquals("Timeout tidak boleh mengubah status yang sudah SUCCEEDED", 0, timeoutAffected)

        // 3. Operasi bersaing: dispatch update terlambat mencoba menandai DISPATCHED
        val dispatchAffected = fakeDao.updateJobNonTerminal(job.jobId, TermuxStatus.DISPATCHED.name, "Late dispatch", System.currentTimeMillis())
        assertEquals("Dispatch terlambat tidak boleh mengubah status yang sudah SUCCEEDED", 0, dispatchAffected)

        // 4. Operasi bersaing: rekonsiliasi mencoba menandai RESULT_UNKNOWN
        val reconcileAffected = fakeDao.markJobUnknownIfPending(job.jobId, TermuxStatus.RESULT_UNKNOWN.name, "Reconcile", System.currentTimeMillis())
        assertEquals("Rekonsiliasi tidak boleh mengubah status yang sudah SUCCEEDED", 0, reconcileAffected)

        // Status di database tetap SUCCEEDED
        val finalJob = fakeDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.SUCCEEDED.name, finalJob?.status)
        assertEquals(0, finalJob?.exitCode)
    }

    // 16. Kegagalan database tidak menghasilkan laporan sukses palsu
    @Test
    fun test16_databaseFailureDoesNotProduceFalseSuccessReport() = runBlocking {
        // Mock DB failure by passing a context that throws on DB access or testing handleExecutionCallback error handling
        val failingDb = object : AppDatabase() {
            override fun termuxJobDao(): TermuxJobDao = throw android.database.sqlite.SQLiteDiskIOException("Disk IO error")
            override fun chatDao(): ChatDao = throw NotImplementedError()
            override fun factDao(): FactDao = throw NotImplementedError()
            override fun memoryControlDao(): com.example.asu.memory.MemoryControlDao = throw NotImplementedError()
            override fun dVerifiedMemoryWriteDao(): com.example.asu.memory.DVerifiedMemoryWriteDao =
                throw UnsupportedOperationException("Fake database does not expose D-attested memory writes")
            override fun stageChainRemediationDao(): com.example.asu.planner.StageChainRemediationDao = error("Unexpected remediation access")
            override fun plannerDao(): com.example.asu.planner.PlannerDao = throw NotImplementedError()
            override fun clearAllTables() {}
            override fun createInvalidationTracker(): androidx.room.InvalidationTracker {
                return androidx.room.InvalidationTracker(this, emptyMap(), emptyMap(), "termux_jobs")
            }
            override fun createOpenHelper(config: androidx.room.DatabaseConfiguration): androidx.sqlite.db.SupportSQLiteOpenHelper {
                throw NotImplementedError()
            }
        }
        AppDatabase.setInstanceForTest(failingDb)

        val result = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "Success output",
            message = "Success message",
            token = "tok_fail_db"
        )

        val outcome = TermuxJobManager.handleExecutionCallback(context, "tok_fail_db", result)
        assertNull("Kegagalan database harus menghasilkan null dan tidak mengklaim SUCCEEDED", outcome)
    }

    // 17. Hasil yang belum diketahui tetap dibedakan dari kegagalan yang terkonfirmasi
    @Test
    fun test17_unknownResultIsDistinguishedFromConfirmedFailure() {
        val unknownJob = TermuxJobEntity(
            jobId = "job_unknown",
            token = "tok_unknown",
            command = "ssh server",
            status = TermuxStatus.RESULT_UNKNOWN.name,
            summary = "Proses Termux tidak lagi dipantau."
        )
        val failedJob = TermuxJobEntity(
            jobId = "job_failed",
            token = "tok_failed",
            command = "cat nonexistent",
            status = TermuxStatus.FAILED.name,
            exitCode = 1,
            summary = "Gagal dengan kode: 1"
        )

        assertNotEquals(unknownJob.status, failedJob.status)
        assertNull("Pekerjaan tidak pasti tidak memiliki exitCode", unknownJob.exitCode)
        assertEquals(1, failedJob.exitCode)

        val unknownSummary = TermuxJobManager.formatJobSummary(unknownJob)
        val failedSummary = TermuxJobManager.formatJobSummary(failedJob)

        assertTrue("Summary harus membedakan status tidak pasti", unknownSummary.contains("Status Tidak Pasti"))
        assertFalse("Summary tidak pasti tidak boleh mengklaim gagal terkonfirmasi", unknownSummary.contains("❌ Gagal"))
        assertTrue("Summary failed harus jelas menyatakan kegagalan terkonfirmasi", failedSummary.contains("❌ Gagal"))
    }

    // 18. Dispatch sukses tidak otomatis berarti pekerjaan sukses
    @Test
    fun test18_dispatchSuccessDoesNotMeanJobSuccess() = runBlocking {
        val job = TermuxJobManager.createJob(context, "uptime")
        val dispatched = TermuxJobManager.dispatchJob(context, job.jobId)

        assertEquals(TermuxStatus.DISPATCHED.name, dispatched.status)
        assertFalse("Pekerjaan yang baru di-dispatch tidak boleh berstatus SUCCEEDED", dispatched.status == TermuxStatus.SUCCEEDED.name)
        assertNull("Pekerjaan yang baru di-dispatch belum memiliki exitCode", dispatched.exitCode)
        assertTrue("Summary harus mencerminkan bahwa proses sedang menunggu respons", dispatched.summary.contains("menunggu respons") || dispatched.summary.contains("Terkirim"))
    }

    @Test fun preflight26() {
        fun trial(faults: Int, admit: Boolean, ipc: Boolean, status: TermuxStatus, registers: Int, starts: Int) {
            val ctx = FakeTermuxContext(serviceAvailable=true,initialSafeMode=true)
            ctx.faults = faults
            ctx.startServiceThrows = ipc
            val token = "preflight26"
            val replies = mutableListOf<TermuxStatus>()
            val result = TermuxBridge.executeGuarded(ctx,"uptime",token,null,{ admit }) { replies.add(it.status) }
            try {
                assertEquals(status,result.status)
                assertEquals(registers,ctx.registrations)
                assertEquals(starts,ctx.starts)
                assertEquals(if (status==TermuxStatus.DISPATCHED) emptyList() else listOf(status),replies)
            } finally { TermuxBridge.cancelCommand(ctx,token) }
        }
        trial(1,true,false,TermuxStatus.DISPATCHED,2,1)
        trial(2,true,false,TermuxStatus.DISPATCH_FAILED,2,0)
        trial(1,false,false,TermuxStatus.DISPATCH_FAILED,1,0)
        trial(0,true,true,TermuxStatus.RESULT_UNKNOWN,1,1)
    }

    @Test fun staleReceiverCannotFinishReplacement() {
        val token = "reused"
        TermuxBridge.execute(context, "uptime", token) {}
        val old = context.registeredReceivers.values.single()
        TermuxBridge.cancelCommand(context, token)
        TermuxBridge.execute(context, "uptime", token) { error("stale callback") }
        old.onReceive(context, null)
        assertTrue(TermuxBridge.isCommandMonitored(token))
        TermuxBridge.cancelCommand(context, token)
    }

    @Test fun missingExitAndMismatchedTokenCannotConfirmSuccess() = runBlocking {
        val job = TermuxJobManager.createJob(context, "uptime")
        val result = TermuxResult(TermuxStatus.SUCCEEDED, token = "other")
        assertNull(TermuxJobManager.handleExecutionCallback(context, job.token, result))
        val updated = TermuxJobManager.handleExecutionCallback(context, job.token, result.copy(token = job.token))
        assertEquals("RESULT_UNKNOWN", updated?.status)
    }
}
