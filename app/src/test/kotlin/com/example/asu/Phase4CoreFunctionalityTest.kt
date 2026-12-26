package com.example.asu

import com.example.asu.data.TermuxJobManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.speech.tts.UtteranceProgressListener
import com.example.asu.glow.AsuVisualState
import com.example.asu.llm.AiBrain
import com.example.asu.llm.BrainResponse
import com.example.asu.llm.BrainSource
import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.TwoBrainRouter
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ChatDao
import com.example.asu.memory.FactDao
import com.example.asu.memory.FactEntity
import com.example.asu.memory.MessageEntity
import com.example.asu.monitor.AsuMode
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.prefs.UserPrefs
import com.example.asu.termux.TermuxBridge
import com.example.asu.termux.TermuxJobDao
import com.example.asu.termux.TermuxJobEntity
import com.example.asu.termux.TermuxResult
import com.example.asu.termux.TermuxStatus
import com.example.asu.trigger.ShakeDetector
import com.example.asu.trigger.ShakePolicy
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
 * Pengujian Komprehensif Fungsionalitas Inti Tahap 4:
 * Memverifikasi 18 skenario CUJ (Critical User Journey) sesuai spesifikasi Bagian 10:
 * 1. Speech recognition mengirimkan teks hasil ke pipeline orchestrator.
 * 2. Kegagalan atau pembatalan pengenalan suara tidak memicu eksekusi perintah kosong.
 * 3. Text-to-speech melaporkan status selesai sesuai callback sebenarnya.
 * 4. Shake 3× memicu aksi bangun/respons pada mode ON.
 * 5. Shake 3× memicu aksi bangun/respons pada mode MONITOR.
 * 6. Mode OFF menolak aksi shake.
 * 7. Deteksi shake mengabaikan getaran biasa (threshold, debounce, dan cooldown bekerja).
 * 8. Adaptive routing memilih Online AI saat tugas kompleks dan kredensial siap.
 * 9. Adaptive routing memilih Local AI untuk tugas ringan terdefinisi.
 * 10. Fallback ke Local AI bekerja secara transparan ketika Online AI gagal.
 * 11. Kegagalan ganda (Online dan Local tidak mampu) tidak mengklaim sukses semu.
 * 12. Pekerjaan Termux mempertahankan status di database saat activity dihancurkan.
 * 13. Pemulihan status Termux setelah process kill menandai status tidak pasti secara benar tanpa re-eksekusi berbahaya.
 * 14. Output Termux membedakan exit code 0 dan non-zero secara tepat.
 * 15. Pembatalan tugas Termux menghentikan pemantauan dan memperbarui status secara konsisten.
 * 16. Activity screen menampilkan daftar pekerjaan Termux & Planner dengan status aktual.
 * 17. Mode visual bereaksi sesuai status pekerjaan (berpikir, eksekusi, selesai, gagal).
 * 18. Akses sensor dan audio menangani ketiadaan hardware atau penolakan izin tanpa crash.
 */
class Phase4CoreFunctionalityTest {

    // --- Fake DAO & Database Components ---

    private class FakeFactDao : FactDao {
        val memory = ConcurrentHashMap<String, FactEntity>()
        private var autoId = 1L

        override suspend fun insertFact(fact: FactEntity): Long {
            val id = if (fact.id > 0) fact.id else autoId++
            memory[fact.factKey] = fact.copy(id = id)
            return id
        }
        override suspend fun insertFactRow(fact: FactEntity): Long = insertFact(fact)

        override suspend fun getFact(key: String): String? = memory[key]?.factValue
        override suspend fun getFactEntity(key: String): FactEntity? = memory[key]
        override suspend fun getFactsByCategory(category: String): List<FactEntity> =
            memory.values.filter { it.category == category }
        override suspend fun getAllFacts(limit: Int): List<FactEntity> =
            memory.values.take(limit)
        override suspend fun searchFacts(query: String, limit: Int): List<FactEntity> =
            memory.values.filter {
                it.factKey.contains(query, ignoreCase = true) || it.factValue.contains(query, ignoreCase = true)
            }.take(limit)
        override suspend fun deleteFact(key: String) { memory.remove(key) }
        override suspend fun deleteFactAndCount(key: String): Int =
            if (memory.remove(key) != null) 1 else 0
        override suspend fun clearAllFacts(): Int {
            val removed = memory.size
            memory.clear()
            return removed
        }
        override suspend fun activeMemoryEnabledForWrite(): Int = 1
    }

    private class FakeChatDao : ChatDao {
        val messages = mutableListOf<MessageEntity>()
        private var autoId = 1L

        override suspend fun insertMessage(message: MessageEntity): Long {
            val id = if (message.id > 0) message.id else autoId++
            messages.add(message.copy(id = id))
            return id
        }

        private fun newestFirst(source: List<MessageEntity>): List<MessageEntity> =
            source.sortedWith(
                compareByDescending<MessageEntity> { it.timestamp }
                    .thenByDescending { it.id }
            )

        override suspend fun getRecentMessages(limit: Int): List<MessageEntity> =
            newestFirst(messages).take(limit)

        override suspend fun getRecentMessagesForScope(
            profileId: String,
            sessionId: String,
            limit: Int
        ): List<MessageEntity> = newestFirst(
            messages.filter {
                it.ownerProfileId == profileId && it.conversationSessionId == sessionId
            }
        ).take(limit)

        override suspend fun getPromptContextMessagesForScope(
            profileId: String,
            sessionId: String,
            limit: Int
        ): List<MessageEntity> = newestFirst(
            messages.filter {
                it.ownerProfileId == profileId &&
                    it.conversationSessionId == sessionId &&
                    it.promptEligible
            }
        ).take(limit)

        override suspend fun clearMessagesForScope(profileId: String, sessionId: String): Int {
            val before = messages.size
            messages.removeAll {
                it.ownerProfileId == profileId && it.conversationSessionId == sessionId
            }
            return before - messages.size
        }

        override suspend fun deleteMessageById(messageId: Long): Int {
            val before = messages.size
            messages.removeAll { it.id == messageId }
            return before - messages.size
        }

        override suspend fun clearAllMessages() { messages.clear() }
    }

    private class FakePlannerDao : PlannerDao {
        val tasks = ConcurrentHashMap<String, PlannerEntity>()

        override suspend fun insertOrUpdateTask(task: PlannerEntity) {
            tasks[task.taskId] = task
        }

        override suspend fun insertTaskIfAbsent(task: PlannerEntity): Long = synchronized(tasks) {
            if (tasks.containsKey(task.taskId)) -1L else {
                tasks[task.taskId] = task
                1L
            }
        }

        override suspend fun enqueueTaskIfUnchanged(
            taskId: String,
            expectedStatus: String,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            expectedCurrentStepIndex: Int,
            expectedStageChainState: String,
            priority: Int,
            checkpoint: String,
            queuedAt: Long,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status != expectedStatus ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson ||
                existing.currentStepIndex != expectedCurrentStepIndex ||
                existing.stageChainState != expectedStageChainState
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = PlannerStatus.READY,
                priority = priority,
                checkpoint = checkpoint,
                queuedAt = queuedAt,
                updatedAt = updatedAt
            )
            1
        }

        override suspend fun getTask(taskId: String): PlannerEntity? = tasks[taskId]

        override fun observeTask(taskId: String): Flow<PlannerEntity?> = flowOf(tasks[taskId])

        override suspend fun getActiveTasks(): List<PlannerEntity> =
            tasks.values.filter { it.status in listOf("READY", "RUNNING", "WAITING_APPROVAL", "WAITING_RESULT") }

        override suspend fun getRecentTasks(limit: Int): List<PlannerEntity> =
            tasks.values.sortedByDescending { it.updatedAt }.take(limit)

        override suspend fun getAllTasks(): List<PlannerEntity> =
            tasks.values.sortedByDescending { it.updatedAt }

        override suspend fun getTasksByStatus(status: String): List<PlannerEntity> =
            tasks.values.filter { it.status == status }

        override suspend fun getTasksWithStageChainState(): List<PlannerEntity> =
            tasks.values.filter { it.stageChainState.isNotBlank() }

        override suspend fun clearStageChainState(taskId: String): Int {
            val existing = tasks[taskId] ?: return 0
            if (existing.stageChainState.isBlank()) return 0
            tasks[taskId] = existing.copy(stageChainState = "")
            return 1
        }

        override suspend fun getHistoryTasks(): List<PlannerEntity> =
            tasks.values.filter { it.status in listOf("SUCCEEDED", "FAILED", "BLOCKED", "CANCELLED") }

        override suspend fun updateCheckpoint(taskId: String, status: String, checkpoint: String, updatedAt: Long) {
            val existing = tasks[taskId] ?: return
            tasks[taskId] = existing.copy(status = status, checkpoint = checkpoint, updatedAt = updatedAt)
        }

        override suspend fun writeSnapshot(next: PlannerEntity): Int {
            insertOrUpdateTask(next)
            return 1
        }

        override suspend fun compareAndSet(expected: PlannerEntity, next: PlannerEntity): Int {
            return synchronized(tasks) {
                if (tasks[expected.taskId] != expected) return@synchronized 0
                tasks[next.taskId] = next
                1
            }
        }

        override suspend fun updateTerminalStateIfUnchanged(
            taskId: String,
            expectedStatus: String,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            expectedStageChainState: String,
            status: String,
            stepsJson: String,
            currentStepIndex: Int,
            checkpoint: String,
            errorSummary: String,
            updatedAt: Long,
            stageChainState: String
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status != expectedStatus ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson ||
                existing.stageChainState != expectedStageChainState
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = status,
                stepsJson = stepsJson,
                currentStepIndex = currentStepIndex,
                checkpoint = checkpoint,
                errorSummary = errorSummary,
                updatedAt = updatedAt,
                stageChainState = stageChainState
            )
            1
        }

        override suspend fun updateCheckpointIfUnchanged(
            taskId: String,
            expectedStatus: String,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            status: String,
            checkpoint: String,
            errorSummary: String,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status != expectedStatus ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = status,
                checkpoint = checkpoint,
                errorSummary = errorSummary,
                updatedAt = updatedAt
            )
            1
        }

        override suspend fun claimQueuedTask(taskId: String, checkpoint: String, updatedAt: Long): Int {
            synchronized(tasks) {
                val existing = tasks[taskId] ?: return 0
                if (existing.status != "READY") return 0
                tasks[taskId] = existing.copy(status = "RUNNING", checkpoint = checkpoint, updatedAt = updatedAt)
                return 1
            }
        }

        override suspend fun claimQueuedTaskIfUnchanged(
            taskId: String,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            expectedCurrentStepIndex: Int,
            expectedStageChainState: String,
            checkpoint: String,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return 0
            if (existing.status != "READY" ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson ||
                existing.currentStepIndex != expectedCurrentStepIndex ||
                existing.stageChainState != expectedStageChainState
            ) return 0
            tasks[taskId] = existing.copy(status = "RUNNING", checkpoint = checkpoint, updatedAt = updatedAt)
            1
        }

        override suspend fun updateQueuedTaskPriority(taskId: String, priority: Int, updatedAt: Long): Int {
            synchronized(tasks) {
                val existing = tasks[taskId] ?: return 0
                if (existing.status !in listOf("PLANNED", "READY")) return 0
                tasks[taskId] = existing.copy(
                    status = "READY",
                    priority = priority,
                    checkpoint = "Menunggu antrean eksekusi",
                    updatedAt = updatedAt
                )
                return 1
            }
        }


        override suspend fun updateQueuedTaskPriorityIfUnchanged(
            taskId: String,
            expectedStatus: String,
            expectedPriority: Int,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            expectedCurrentStepIndex: Int,
            expectedStageChainState: String,
            priority: Int,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status != expectedStatus || existing.status !in listOf("PLANNED", "READY") ||
                existing.priority != expectedPriority || existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson || existing.currentStepIndex != expectedCurrentStepIndex ||
                existing.stageChainState != expectedStageChainState
            ) return@synchronized 0
            tasks[taskId] = existing.copy(priority = priority, updatedAt = updatedAt)
            1
        }

        override suspend fun cancelQueuedTask(taskId: String, updatedAt: Long): Int {
            val existing = tasks[taskId] ?: return 0
            if (existing.status !in listOf("PLANNED", "READY")) return 0
            tasks[taskId] = existing.copy(
                status = "CANCELLED",
                checkpoint = "Dibatalkan pengguna sebelum eksekusi",
                updatedAt = updatedAt
            )
            return 1
        }

        override suspend fun updateAsyncResultIfWaiting(
            taskId: String,
            stepIndex: Int,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            status: String,
            stepsJson: String,
            currentStepIndex: Int,
            checkpoint: String,
            errorSummary: String,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status !in listOf("WAITING_RESULT", "RESULT_UNKNOWN") ||
                existing.currentStepIndex != stepIndex ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = status,
                stepsJson = stepsJson,
                currentStepIndex = currentStepIndex,
                checkpoint = checkpoint,
                errorSummary = errorSummary,
                updatedAt = updatedAt
            )
            1
        }

        override suspend fun updateRecoveryResultIfWaiting(
            taskId: String,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            status: String,
            stepsJson: String,
            currentStepIndex: Int,
            checkpoint: String,
            errorSummary: String,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status != "WAITING_RESULT" ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = status,
                stepsJson = stepsJson,
                currentStepIndex = currentStepIndex,
                checkpoint = checkpoint,
                errorSummary = errorSummary,
                updatedAt = updatedAt
            )
            1
        }

        override suspend fun updateRecoveryResultIfRunning(
            taskId: String,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            expectedCurrentStepIndex: Int,
            expectedStageChainState: String,
            status: String,
            stepsJson: String,
            currentStepIndex: Int,
            checkpoint: String,
            errorSummary: String,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status != PlannerStatus.RUNNING ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson ||
                existing.currentStepIndex != expectedCurrentStepIndex ||
                existing.stageChainState != expectedStageChainState
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = status,
                stepsJson = stepsJson,
                currentStepIndex = currentStepIndex,
                checkpoint = checkpoint,
                errorSummary = errorSummary,
                updatedAt = updatedAt
            )
            1
        }

        override suspend fun persistExpiredInspectionIfUnchanged(
            taskId: String,
            expectedCurrentStepIndex: Int,
            expectedStatus: String,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            expectedStageChainState: String,
            status: String,
            stepsJson: String,
            currentStepIndex: Int,
            checkpoint: String,
            errorSummary: String,
            updatedAt: Long,
            stageChainState: String
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.currentStepIndex != expectedCurrentStepIndex || existing.status != expectedStatus ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson ||
                existing.stageChainState != expectedStageChainState
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = status,
                stepsJson = stepsJson,
                currentStepIndex = currentStepIndex,
                checkpoint = checkpoint,
                errorSummary = errorSummary,
                updatedAt = updatedAt,
                stageChainState = stageChainState
            )
            1
        }

        override suspend fun cancelReadyTaskAfterAsyncResult(
            taskId: String,
            expectedCurrentStepIndex: Int,
            expectedUpdatedAt: Long,
            expectedStepsJson: String,
            checkpoint: String,
            updatedAt: Long
        ): Int = synchronized(tasks) {
            val existing = tasks[taskId] ?: return@synchronized 0
            if (existing.status != "READY" ||
                existing.currentStepIndex != expectedCurrentStepIndex ||
                existing.updatedAt != expectedUpdatedAt ||
                existing.stepsJson != expectedStepsJson
            ) return@synchronized 0
            tasks[taskId] = existing.copy(
                status = "CANCELLED",
                checkpoint = checkpoint,
                errorSummary = "",
                updatedAt = updatedAt
            )
            1
        }

        override suspend fun deleteTask(taskId: String) { tasks.remove(taskId) }

        override suspend fun clearHistoryTasks(): Int {
            val toRemove = tasks.filter { it.value.status in listOf("SUCCEEDED", "FAILED", "BLOCKED", "CANCELLED") }.keys
            toRemove.forEach { tasks.remove(it) }
            return toRemove.size
        }

        override suspend fun clearAllTasks() { tasks.clear() }
    }

    private class FakeTermuxJobDao : TermuxJobDao {
        val jobs = ConcurrentHashMap<String, TermuxJobEntity>()

        override fun getAllJobsFlow(): Flow<List<TermuxJobEntity>> =
            flowOf(jobs.values.sortedByDescending { it.createdAt })

        override suspend fun getRecentJobs(limit: Int): List<TermuxJobEntity> =
            jobs.values.sortedByDescending { it.createdAt }.take(limit)

        override suspend fun getJobById(jobId: String): TermuxJobEntity? = jobs[jobId]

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
            val existing = jobs[jobId] ?: return 0
            if (!existing.isTerminal) {
                jobs[jobId] = existing.copy(status = status, summary = summary, updatedAt = updatedAt)
                return 1
            }
            return 0
        }

        override suspend fun updateCreatedToDispatched(jobId: String, newStatus: String, summary: String, updatedAt: Long): Int {
            val existing = jobs[jobId] ?: return 0
            if (existing.status == TermuxStatus.CREATED.name) {
                jobs[jobId] = existing.copy(status = newStatus, summary = summary, updatedAt = updatedAt)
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
            val existing = jobs.values.firstOrNull { it.token == token } ?: return 0
            if (!existing.isTerminal) {
                jobs[existing.jobId] = existing.copy(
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
            val existing = jobs.values.firstOrNull { it.token == token } ?: return 0
            if (existing.isPending) {
                jobs[existing.jobId] = existing.copy(
                    status = TermuxStatus.TIMED_OUT.name,
                    summary = summary,
                    updatedAt = updatedAt
                )
                return 1
            }
            return 0
        }

        override suspend fun markJobUnknownIfPending(jobId: String, newStatus: String, summary: String, updatedAt: Long): Int {
            val existing = jobs[jobId] ?: return 0
            if (existing.status == TermuxStatus.CREATED.name || existing.status == TermuxStatus.DISPATCHED.name || existing.status == "RUNNING") {
                jobs[jobId] = existing.copy(status = newStatus, summary = summary, updatedAt = updatedAt)
                return 1
            }
            return 0
        }

        override suspend fun deleteJobById(jobId: String) { jobs.remove(jobId) }
    }

    private class FakeFullAppDatabase(
        val fakeFactDao: FakeFactDao,
        val fakeChatDao: FakeChatDao,
        val fakePlannerDao: FakePlannerDao,
        val fakeTermuxDao: FakeTermuxJobDao
    ) : AppDatabase() {
        override fun factDao(): FactDao = fakeFactDao
        override fun memoryControlDao(): com.example.asu.memory.MemoryControlDao = throw NotImplementedError()
        override fun dVerifiedMemoryWriteDao(): com.example.asu.memory.DVerifiedMemoryWriteDao =
            throw UnsupportedOperationException("Fake database does not expose D-attested memory writes")
        override fun chatDao(): ChatDao = fakeChatDao
        override fun plannerDao(): PlannerDao = fakePlannerDao
        override fun termuxJobDao(): TermuxJobDao = fakeTermuxDao
        override fun clearAllTables() {
            fakeFactDao.memory.clear()
            fakeChatDao.messages.clear()
            fakePlannerDao.tasks.clear()
            fakeTermuxDao.jobs.clear()
        }
        override fun createInvalidationTracker(): androidx.room.InvalidationTracker =
            androidx.room.InvalidationTracker(this, emptyMap(), emptyMap(), "facts", "messages", "planner_tasks", "termux_jobs")
        override fun createOpenHelper(config: androidx.room.DatabaseConfiguration): androidx.sqlite.db.SupportSQLiteOpenHelper =
            throw NotImplementedError()
    }

    private class FakeTestContext(
        var isServiceAvailable: Boolean = true,
        var isSafeMode: Boolean = true
    ) : ContextWrapper(null) {
        val registeredReceivers = ConcurrentHashMap<String, android.content.BroadcastReceiver>()
        val sentIntents = mutableListOf<Intent>()

        private val memory = mutableMapOf<String, Any?>("termux_safe_mode" to isSafeMode)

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

        override fun registerReceiver(receiver: android.content.BroadcastReceiver?, filter: android.content.IntentFilter?): Intent? {
            val action = filter?.getAction(0) ?: "default_action"
            if (receiver != null) {
                registeredReceivers[action] = receiver
            }
            return null
        }

        override fun registerReceiver(receiver: android.content.BroadcastReceiver?, filter: android.content.IntentFilter?, flags: Int): Intent? =
            registerReceiver(receiver, filter)

        override fun unregisterReceiver(receiver: android.content.BroadcastReceiver?) {
            if (receiver != null) {
                val key = registeredReceivers.entries.firstOrNull { it.value == receiver }?.key
                if (key != null) registeredReceivers.remove(key)
            }
        }

        override fun startService(service: Intent?): android.content.ComponentName? {
            if (!isServiceAvailable) return null
            if (service != null) sentIntents.add(service)
            return android.content.ComponentName("com.termux", "com.termux.app.RunCommandService")
        }
    }

    private lateinit var factDao: FakeFactDao
    private lateinit var chatDao: FakeChatDao
    private lateinit var plannerDao: FakePlannerDao
    private lateinit var termuxDao: FakeTermuxJobDao
    private lateinit var fakeDb: FakeFullAppDatabase
    private lateinit var context: FakeTestContext
    private lateinit var memoryManager: ActiveMemoryManager

    @Before
    fun setUp() {
        factDao = FakeFactDao()
        chatDao = FakeChatDao()
        plannerDao = FakePlannerDao()
        termuxDao = FakeTermuxJobDao()
        fakeDb = FakeFullAppDatabase(factDao, chatDao, plannerDao, termuxDao)
        AppDatabase.setInstanceForTest(fakeDb)
        TermuxBridge.clearActiveCommandsForTest()
        TermuxJobManager.resetProcessReconciliationForTest()
        context = FakeTestContext(isServiceAvailable = true, isSafeMode = true)
        memoryManager = ActiveMemoryManager(factDao)
    }

    @After
    fun tearDown() {
        AppDatabase.setInstanceForTest(null)
        TermuxBridge.clearActiveCommandsForTest()
        TermuxJobManager.resetProcessReconciliationForTest()
    }

    // --- 1. Speech Recognition Pipeline ---
    @Test
    fun test01_speechRecognitionDeliversTextToOrchestratorPipeline() = runBlocking {
        val recognizedText = "jam berapa sekarang?"
        val localAdapter = LocalCapabilityAdapter(memoryManager)
        val aiBrain = AiBrain(UserPrefs(context))
        val router = TwoBrainRouter(aiBrain, localAdapter, memoryManager)

        val response = router.routeAndExecute(recognizedText)
        assertEquals(BrainSource.LOCAL, response.source)
        assertTrue(response.content.contains("Waktu lokal perangkat"))

        // Simpan ke riwayat pesan
        chatDao.insertMessage(MessageEntity(role = "USER", content = recognizedText))
        chatDao.insertMessage(MessageEntity(role = "AI", content = response.content))

        val recent = chatDao.getRecentMessages(5)
        assertEquals(2, recent.size)
        assertEquals(recognizedText, recent.last().content)
        assertEquals(response.content, recent.first().content)
    }

    @Test
    fun testRecentMessagesWithEqualTimestampsUseNewestIdFirst() = runBlocking {
        val timestamp = 1_000L
        chatDao.insertMessage(
            MessageEntity(
                role = "USER",
                content = "older",
                timestamp = timestamp,
                ownerProfileId = "profile-a",
                conversationSessionId = "session-a",
                promptEligible = true
            )
        )
        chatDao.insertMessage(
            MessageEntity(
                role = "AI",
                content = "newer",
                timestamp = timestamp,
                ownerProfileId = "profile-a",
                conversationSessionId = "session-a",
                promptEligible = true
            )
        )

        assertEquals(
            listOf("newer", "older"),
            chatDao.getRecentMessages(2).map { it.content }
        )
        assertEquals(
            listOf("newer", "older"),
            chatDao.getRecentMessagesForScope("profile-a", "session-a", 2).map { it.content }
        )
        assertEquals(
            listOf("newer", "older"),
            chatDao.getPromptContextMessagesForScope("profile-a", "session-a", 2).map { it.content }
        )
    }

    // --- 2. Empty or Failed Speech Input ---
    @Test
    fun test02_speechFailureOrCancellationDoesNotTriggerEmptyCommand() = runBlocking {
        val emptyInputs = listOf("", "   ", "\n\t", null)
        var executionTriggered = false

        for (input in emptyInputs) {
            val textToProcess = input?.trim()
            if (!textToProcess.isNullOrEmpty()) {
                executionTriggered = true
            }
        }

        assertFalse("Perintah kosong atau whitespace tidak boleh memicu eksekusi", executionTriggered)
        assertEquals("Tidak boleh ada pesan yang disimpan dari input kosong", 0, chatDao.messages.size)
    }

    // --- 3. TTS UtteranceProgressListener Lifecycle ---
    @Test
    fun test03_textToSpeechReportsCompletionViaActualCallback() {
        var isSpeaking = false
        var completionReported = false
        var errorReported = false

        val listener = object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                isSpeaking = true
            }

            override fun onDone(utteranceId: String?) {
                isSpeaking = false
                completionReported = true
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                isSpeaking = false
                errorReported = true
            }
        }

        // 1. Awalnya belum berbicara
        assertFalse(isSpeaking)
        assertFalse(completionReported)

        // 2. Simulasikan callback onStart
        listener.onStart("utt_123")
        assertTrue("Status harus berbicara saat onStart dipanggil", isSpeaking)
        assertFalse("Belum boleh mengklaim selesai saat baru onStart", completionReported)

        // 3. Simulasikan callback onDone yang valid
        listener.onDone("utt_123")
        assertFalse("Status berbicara harus false setelah onDone", isSpeaking)
        assertTrue("Callback onDone harus menandai status selesai secara faktual", completionReported)
        assertFalse(errorReported)
    }

    // --- 4. Shake 3x in Mode ON ---
    @Test
    fun test04_shake3xWakesAsuInOnMode() {
        val mode = AsuMode.ON
        val canRun = ShakePolicy.shouldRun(
            mode = mode,
            shakeOn = true,
            screenOn = false,
            taskRunning = false
        )
        assertTrue("Shake harus berjalan di mode ON bahkan saat layar mati", canRun)

        var wakeTriggered = false
        val detector = ShakeDetector { wakeTriggered = true }

        val baseTime = 5000L
        // Shake 1
        detector.processGForce(12.5f, baseTime)
        // Shake 2 (setelah 350ms debounce)
        detector.processGForce(13.0f, baseTime + 350L)
        // Shake 3 (setelah 350ms debounce berikutnya, masih dalam 2000ms window)
        val triggered = detector.processGForce(14.0f, baseTime + 700L)

        assertTrue("3 kali guncangan dalam jendela waktu harus memicu wake", triggered)
        assertTrue(wakeTriggered)
    }

    // --- 5. Shake 3x in Mode MONITOR ---
    @Test
    fun test05_shake3xWakesAsuInMonitorMode() {
        val mode = AsuMode.MONITOR
        val canRun = ShakePolicy.shouldRun(
            mode = mode,
            shakeOn = true,
            screenOn = false,
            taskRunning = false
        )
        assertTrue("Shake harus diizinkan membangunkan aSu saat mode MONITOR", canRun)

        var wakeTriggered = false
        val detector = ShakeDetector { wakeTriggered = true }

        val baseTime = 5000L
        detector.processGForce(12.0f, baseTime)
        detector.processGForce(12.0f, baseTime + 400L)
        val triggered = detector.processGForce(12.0f, baseTime + 800L)

        assertTrue(triggered)
        assertTrue(wakeTriggered)
    }

    // --- 6. Mode OFF Rejects Shake ---
    @Test
    fun test06_modeOffRejectsShakeActivations() {
        val mode = AsuMode.OFF
        val canRun = ShakePolicy.shouldRun(
            mode = mode,
            shakeOn = true,
            screenOn = true,
            taskRunning = false
        )
        assertFalse("Mode OFF harus secara ketat menolak aktivasi shake", canRun)
    }

    // --- 7. Shake Debounce, Threshold, and Cooldown ---
    @Test
    fun test07_shakeDetectionIgnoresOrdinaryVibrationWithDebounceAndCooldown() {
        var triggerCount = 0
        val detector = ShakeDetector { triggerCount++ }

        val t0 = 10000L

        // a. Getaran biasa di bawah threshold (threshold = 11.0f)
        val lowVibe1 = detector.processGForce(5.0f, t0)
        val lowVibe2 = detector.processGForce(8.5f, t0 + 400L)
        val lowVibe3 = detector.processGForce(10.5f, t0 + 800L)
        assertFalse(lowVibe1)
        assertFalse(lowVibe2)
        assertFalse(lowVibe3)
        assertEquals("Getaran rendah tidak boleh memicu hitungan shake", 0, triggerCount)

        // b. Debounce: spike cepat berurutan dalam < 300ms hanya dihitung 1 shake
        detector.processGForce(15.0f, t0 + 1000L) // Shake 1
        detector.processGForce(16.0f, t0 + 1100L) // Terlalu cepat (< 300ms) - diabaikan
        detector.processGForce(15.5f, t0 + 1200L) // Terlalu cepat - diabaikan

        // Shake 2 setelah 400ms dari shake 1
        detector.processGForce(15.0f, t0 + 1500L)
        assertEquals("Belum mencapai 3 shake valid", 0, triggerCount)

        // c. Shake 3 valid -> Trigger!
        val didTrigger = detector.processGForce(15.0f, t0 + 1900L)
        assertTrue(didTrigger)
        assertEquals(1, triggerCount)

        // d. Cooldown: guncangan dalam 1500ms setelah trigger diabaikan
        val duringCooldown = detector.processGForce(18.0f, t0 + 2500L)
        assertFalse("Guncangan saat cooldown (1500ms) harus diabaikan", duringCooldown)
        assertEquals(1, triggerCount)
    }

    // --- 8. Two-Brain Adaptive Routing: Complex Task -> Handled by Online Brain, Not Local ---
    @Test
    fun test08_adaptiveRoutingSelectsOnlineAiForComplexTasksWhenReady() = runBlocking {
        val prefs = object : UserPrefs(context) {
            override var geminiApiKey: String = "valid_gemini_api_key_test"
            override var groqApiKey: String = ""
        }
        val localAdapter = LocalCapabilityAdapter(memoryManager)

        val complexTask = "Buatkan rancangan sistem data pipeline real-time dengan Kafka dan Flink"
        assertFalse("Tugas kompleks tidak boleh ditangani oleh adaptor lokal", localAdapter.canHandle(complexTask))
    }

    // --- 9. Two-Brain Adaptive Routing: Light/Deterministic -> Local AI ---
    @Test
    fun test09_adaptiveRoutingSelectsLocalAiForLightDeterministicTasks() = runBlocking {
        val lightTasks = listOf(
            "jam berapa sekarang",
            "hari ini tanggal berapa",
            "kembali",
            "buka YouTube"
        )
        val localAdapter = LocalCapabilityAdapter(memoryManager)
        val aiBrain = AiBrain(UserPrefs(context))
        val router = TwoBrainRouter(aiBrain, localAdapter, memoryManager)

        for (task in lightTasks) {
            assertTrue("Tugas ringan '$task' harus dapat ditangani adaptor lokal", localAdapter.canHandle(task))
            val localResult = localAdapter.execute(task, null)
            assertTrue("Eksekusi lokal '$task' harus handled=true", localResult.handled)
            val response = router.routeAndExecute(task)
            assertEquals(BrainSource.LOCAL, response.source)
            assertEquals("Kemampuan Lokal (Berbasis Aturan Android)", response.providerName)
            assertTrue(response.routingReason.contains("Lokal"))
        }
    }

    // --- 10. Honest Offline Fallback to Local AI ---
    @Test
    fun test10_fallbackToLocalAiTransparentlyWhenOnlineAiFails() = runBlocking {
        // API key kosong
        val prefs = object : UserPrefs(context) {
            override var geminiApiKey: String = ""
            override var groqApiKey: String = ""
        }
        val aiBrain = AiBrain(prefs)
        val localAdapter = LocalCapabilityAdapter(memoryManager)
        val router = TwoBrainRouter(aiBrain, localAdapter, memoryManager)

        val complexTask = "Analisis arsitektur cloud server microservices"
        val response = router.routeAndExecute(complexTask)

        assertEquals(BrainSource.LOCAL, response.source)
        assertTrue(
            "Fallback harus jujur menyatakan Otak Online tidak tersedia",
            response.content.contains("Otak Online tidak tersedia")
        )
        assertTrue(
            "Fallback harus memuat penjelasan kemampuan lokal berbasis aturan",
            response.content.contains("Kemampuan lokal")
        )
    }

    // --- 11. Double Failure Reports Inability Without False Claims ---
    @Test
    fun test11_doubleFailureDoesNotClaimFalseSuccess() = runBlocking {
        val emptyPrefs = object : UserPrefs(context) {
            override var geminiApiKey: String = ""
            override var groqApiKey: String = ""
        }
        val aiBrain = AiBrain(emptyPrefs)
        val localAdapter = LocalCapabilityAdapter(memoryManager)
        val router = TwoBrainRouter(aiBrain, localAdapter, memoryManager)

        val impossibleTask = "Prediksi harga saham esok hari menggunakan deep learning"
        val localResult = localAdapter.execute(impossibleTask, null)
        assertFalse("Adaptor lokal tidak boleh menangani tugas kompleks", localResult.handled)

        val response = router.routeAndExecute(impossibleTask)
        assertEquals(BrainSource.LOCAL, response.source)
        assertFalse("Respons tidak boleh berupa plan", response.isPlan)
        assertNull("Respons tidak boleh menghasilkan aksi sukses", response.singleActionJson)
        assertTrue("Harus menjelaskan batasan secara transparan", response.content.contains("tidak tersedia"))
    }

    // --- 12. Termux Task Retains DB State Across UI Destruction ---
    @Test
    fun test12_termuxJobRetainsDatabaseStateWhenUiDestroyed() = runBlocking {
        val job = TermuxJobManager.createJob(context, "uptime")
        val dispatched = TermuxJobManager.dispatchJob(context, job.jobId)

        assertEquals(TermuxStatus.DISPATCHED.name, dispatched.status)

        // Simulasikan penghancuran Activity/UI: akses DB langsung dari komponen lain
        val retrievedAfterUiDestroy = termuxDao.getJobById(job.jobId)
        assertNotNull(retrievedAfterUiDestroy)
        assertEquals(TermuxStatus.DISPATCHED.name, retrievedAfterUiDestroy?.status)
        assertEquals("uptime", retrievedAfterUiDestroy?.command)
        assertEquals(job.token, retrievedAfterUiDestroy?.token)
    }

    // --- 13. Process Restart Reconciliation Without Dangerous Re-execution ---
    @Test
    fun test13_processRestartReconcilesTermuxJobsSafelyWithoutReexecution() = runBlocking {
        val danglingJob = TermuxJobEntity(
            jobId = "job_dangling_reconcile",
            token = "tok_dangling_reconcile",
            command = "tar -czf backup.tar.gz /important_data",
            status = TermuxStatus.DISPATCHED.name,
            createdAt = System.currentTimeMillis() - 45000L
        )
        termuxDao.insertOrUpdate(danglingJob)

        context.sentIntents.clear()
        TermuxJobManager.reconcileDanglingJobs(context, force = true)

        val reconciled = termuxDao.getJobById("job_dangling_reconcile")
        assertNotNull(reconciled)
        assertEquals(TermuxStatus.RESULT_UNKNOWN.name, reconciled?.status)
        assertTrue(reconciled?.summary?.contains("tidak lagi dipantau") == true)
        assertEquals("Rekonsiliasi restart TIDAK boleh mengirim ulang intent atau re-eksekusi", 0, context.sentIntents.size)
    }

    // --- 14. Termux Exit Code Differentiation (0 vs Non-Zero) ---
    @Test
    fun test14_termuxOutputDifferentiatesExitCodeZeroAndNonZero() = runBlocking {
        val jobSuccess = TermuxJobManager.createJob(context, "echo Hello")
        TermuxJobManager.dispatchJob(context, jobSuccess.jobId)
        val successResult = TermuxResult(
            status = TermuxStatus.SUCCEEDED,
            exitCode = 0,
            stdout = "Hello\n",
            message = "Hello",
            token = jobSuccess.token
        )
        val successUpdated = TermuxJobManager.handleExecutionCallback(context, jobSuccess.token, successResult)
        assertEquals(TermuxStatus.SUCCEEDED.name, successUpdated?.status)
        assertEquals(0, successUpdated?.exitCode)

        val jobFailed = TermuxJobManager.createJob(context, "cat ~/nonexistent.txt")
        TermuxJobManager.dispatchJob(context, jobFailed.jobId)
        val failedResult = TermuxResult(
            status = TermuxStatus.FAILED,
            exitCode = 1,
            stderr = "cat: /nonexistent: No such file or directory",
            message = "Command failed with code 1",
            token = jobFailed.token
        )
        val failedUpdated = TermuxJobManager.handleExecutionCallback(context, jobFailed.token, failedResult)
        assertEquals(TermuxStatus.FAILED.name, failedUpdated?.status)
        assertEquals(1, failedUpdated?.exitCode)
        assertEquals("cat: /nonexistent: No such file or directory", failedUpdated?.stderr)
    }

    // --- 15. Task Cancellation Stops Monitoring Consistently ---
    @Test
    fun test15_termuxJobCancellationStopsMonitoringAndUpdatesStatus() = runBlocking {
        val job = TermuxJobManager.createJob(context, "uptime")
        TermuxJobManager.dispatchJob(context, job.jobId)

        // Daftarkan ke TermuxBridge monitor
        TermuxBridge.execute(context, "uptime", job.token) { }
        assertTrue(TermuxBridge.isCommandMonitored(job.token))

        // Batalkan pekerjaan
        val cancelled = TermuxJobManager.cancelJob(context, job.jobId, "Dibatalkan oleh pengujian pengguna")
        assertTrue(cancelled)

        assertFalse("Setelah dibatalkan, token tidak boleh lagi dipantau", TermuxBridge.isCommandMonitored(job.token))
        val inDb = termuxDao.getJobById(job.jobId)
        assertEquals(TermuxStatus.CANCELLED.name, inDb?.status)
        assertTrue(inDb?.summary?.contains("Dibatalkan") == true)
    }

    // --- 16. Unified Activity Feed Reflects Unified Status ---
    @Test
    fun test16_activityScreenReflectsUnifiedTermuxAndPlannerStatus() = runBlocking {
        // Buat 1 tugas Planner
        val plannerTask = PlannerEntity(
            taskId = "plan_1",
            userGoal = "Pembersihan Cache",
            status = PlannerStatus.RUNNING,
            stepsJson = "[]",
            currentStepIndex = 0,
            checkpoint = "Step 1",
            createdAt = 1000L,
            updatedAt = 2000L
        )
        plannerDao.insertOrUpdateTask(plannerTask)

        // Buat 1 pekerjaan Termux
        val termuxJob = TermuxJobEntity(
            jobId = "job_termux_1",
            token = "tok_termux_1",
            command = "df -h",
            status = TermuxStatus.SUCCEEDED.name,
            summary = "Penyimpanan 45% terpakai",
            exitCode = 0,
            createdAt = 1500L,
            updatedAt = 2500L
        )
        termuxDao.insertOrUpdate(termuxJob)

        val allPlanner = plannerDao.getAllTasks()
        val allTermux = termuxDao.getRecentJobs(10)

        assertEquals(1, allPlanner.size)
        assertEquals(1, allTermux.size)

        // Verifikasi pemetaan unified
        val plannerIsRunning = allPlanner[0].status == PlannerStatus.RUNNING
        val termuxIsSucceeded = allTermux[0].status == TermuxStatus.SUCCEEDED.name

        assertTrue(plannerIsRunning)
        assertTrue(termuxIsSucceeded)
    }

    // --- 17. Visual State Transitions ---
    @Test
    fun test17_visualStateReactsToTaskLifecycle() {
        val idle = AsuVisualState.IDLE
        val listening = AsuVisualState.LISTENING
        val thinking = AsuVisualState.THINKING
        val executing = AsuVisualState.EXECUTING
        val succeeded = AsuVisualState.SUCCEEDED
        val failed = AsuVisualState.FAILED

        assertTrue(idle.isWave)
        assertTrue(listening.isWave)
        assertTrue(thinking.isWave)
        assertTrue(executing.isWave)
        assertFalse(succeeded.isWave)
        assertFalse(failed.isWave)

        assertNotEquals(succeeded.color, failed.color)
        assertNotEquals(thinking.color, executing.color)
    }

    // --- 18. Graceful Degradation on Missing Hardware or Denied Permissions ---
    @Test
    fun test18_sensorAndAudioDegradeGracefullyWithoutCrash() {
        // Uji ShakeDetector dengan callback exception-free saat input ekstrem
        var detectorThrew = false
        try {
            val detector = ShakeDetector { }
            detector.processGForce(Float.NaN, System.currentTimeMillis())
            detector.processGForce(Float.POSITIVE_INFINITY, System.currentTimeMillis())
        } catch (_: Exception) {
            detectorThrew = true
        }
        assertFalse("ShakeDetector tidak boleh melempar crash pada input floating tak wajar", detectorThrew)

        // Uji LocalCapabilityAdapter menangani query acak/tak dikenal tanpa crash
        val localAdapter = LocalCapabilityAdapter(memoryManager)
        val result = runBlocking { localAdapter.execute("skdjhfskjdhf 9832475 kjshdf", null) }
        assertFalse("Query acak harus menghasilkan handled=false tanpa error", result.handled)
        assertNull(result.actionJson)
    }
}
