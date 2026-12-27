package com.example.asu.chat

import com.example.asu.planner.ownedFixture

import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * (WO#8) Uji konkurensi deterministik untuk CAS jalur F-2 di `inspectExpiredTask`.
 *
 * Tidak memakai sleep atau balapan probabilistik: penulis konkuren disisipkan lewat
 * `beforeExpiredInspectionPersist`, tepat sebelum CAS menulis.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@LooperMode(LooperMode.Mode.LEGACY)
class ExpiredInspectionCasTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "expired-inspection-orch-${System.nanoTime()}.db"
    private lateinit var database: AppDatabase
    private lateinit var orchestrator: AsuChatOrchestrator

    private class RecordingListener : ChatOrchestratorListener {
        val aiMessages = mutableListOf<String>()
        override fun onUserMessageAdded(text: String) {}
        override fun onAiMessageAdded(text: String) { aiMessages += text }
        override fun onAiMessageUpdated(text: String) {}
        override fun onSpeechRequested(text: String) {}
        override fun onProcessingStateChanged(isProcessing: Boolean) {}
    }

    @Before
    fun setUp() {
        com.example.asu.policy.AttestationAuthority.resetForTest(context)
        context.getSharedPreferences("asu_stage_chains", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        StageChainStore.clearAllForTest()
        database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        orchestrator = AsuChatOrchestrator(database, UserPrefs(context))
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(databaseName)
    }

    private fun readyTask(taskId: String, stepsJson: String, updatedAt: Long) = PlannerEntity(
        taskId = taskId,
        userGoal = "Buka Settings",
        status = PlannerStatus.READY,
        stepsJson = stepsJson,
        currentStepIndex = 1,
        checkpoint = "checkpoint-lama",
        errorSummary = "",
        createdAt = updatedAt,
        updatedAt = updatedAt,
        queuedAt = updatedAt
    )

    private fun expiredAt(): Long = System.currentTimeMillis() - 20 * 60_000L

    /** Rencana valid dengan satu langkah UI tersisa: memicu cabang plan-valid pada inspeksi. */
    private fun validPlan(): String = PlannerEntity.serializeSteps(
        listOf(
            PlanStep("s0", "Buka", "openApp", "Settings", status = PlannerStatus.SUCCEEDED),
            PlanStep("s1", "Buka lagi", "openApp", "Settings", status = PlannerStatus.WAITING_RESULT)
        )
    )

    /** JSON yang lolos parser permisif tetapi gagal parser struktural (entri `null` di ekor). */
    private val structurallyInvalidPlan =
        """[{"stepId":"s1","description":"Buka","action":"openApp","target":"Settings","details":"","dependencies":[],"status":"WAITING_RESULT","result":"","retryCount":0,"maxRetries":1,"verifyText":"","verifyPackage":"","verifyExact":false,"verifyTimeoutMs":3000,"evidenceBinding":""},null]"""

    @Test
    fun cancelWinsOverExpiredInspectionAndSuppressesSideEffects() = runBlocking {
        val dao = database.plannerDao()
        val taskId = "f2-cancel"
        val original = structurallyInvalidPlan
        dao.insertOrUpdateTask(readyTask(taskId, original, expiredAt()))
        val listener = RecordingListener()

        orchestrator.beforeExpiredInspectionPersist = {
            dao.updateCheckpoint(taskId, PlannerStatus.CANCELLED, "Dibatalkan oleh pengguna", 999L)
        }

        orchestrator.resumePendingWork(context, listener)

        val saved = dao.getTask(taskId)!!
        assertEquals("Pembatalan pengguna harus menang", PlannerStatus.CANCELLED, saved.status)
        assertEquals("Dibatalkan oleh pengguna", saved.checkpoint)
        assertEquals("stepsJson asli tidak boleh ditulis ulang", original, saved.stepsJson)
        assertTrue("CAS loss tidak boleh memposting pesan", listener.aiMessages.isEmpty())
    }

    @Test
    fun newerAsyncResultWinsAndStaleInspectionDoesNotRevertProgress() = runBlocking {
        val dao = database.plannerDao()
        val taskId = "f2-async"
        val original = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("s0", "Buka", "openApp", "Settings", status = PlannerStatus.SUCCEEDED),
                PlanStep("s1", "Buka lagi", "openApp", "Settings", status = PlannerStatus.WAITING_RESULT)
            )
        )
        dao.insertOrUpdateTask(readyTask(taskId, original, expiredAt()))
        val listener = RecordingListener()

        val waiting = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("s0", "Buka", "openApp", "Settings", status = PlannerStatus.SUCCEEDED),
                PlanStep("s1", "Buka lagi", "openApp", "Settings", status = PlannerStatus.WAITING_RESULT)
            )
        )
        val completed = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("s0", "Buka", "openApp", "Settings", status = PlannerStatus.SUCCEEDED),
                PlanStep("s1", "Buka lagi", "openApp", "Settings", status = PlannerStatus.SUCCEEDED)
            )
        )
        orchestrator.beforeExpiredInspectionPersist = {
            val current = dao.getTask(taskId)!!
            dao.insertOrUpdateTask(
                current.copy(
                    status = PlannerStatus.WAITING_RESULT,
                    currentStepIndex = 1,
                    stepsJson = waiting,
                    updatedAt = 5_000L
                )
            )
            val applied = dao.updateAsyncResultIfWaiting(
                taskId = taskId,
                stepIndex = 1,
                expectedUpdatedAt = 5_000L,
                expectedStepsJson = waiting,
                status = PlannerStatus.READY,
                stepsJson = completed,
                currentStepIndex = 2,
                checkpoint = "Hasil asinkron diterapkan",
                errorSummary = "",
                updatedAt = 6_000L
            )
            assertEquals("Prasyarat: hasil asinkron harus tersimpan", 1, applied)
        }

        orchestrator.resumePendingWork(context, listener)

        val saved = dao.getTask(taskId)!!
        assertEquals("Status hasil asinkron tidak boleh dikembalikan", PlannerStatus.READY, saved.status)
        assertEquals("Kemajuan langkah asinkron tidak boleh hilang", completed, saved.stepsJson)
        assertEquals(2, saved.currentStepIndex)
        assertEquals("Hasil asinkron diterapkan", saved.checkpoint)
        assertTrue("CAS loss tidak boleh memposting pesan", listener.aiMessages.isEmpty())
        assertTrue(
            "CAS loss tidak boleh meluncurkan rantai INSPECT",
            listener.aiMessages.none { it.contains("Pemeriksaan INSPECT") }
        )
    }

    @Test
    fun casSuccessDemotesOnceAndRepeatedInspectionDoesNotDuplicateSideEffects() = runBlocking {
        val dao = database.plannerDao()
        val taskId = "f2-success"
        val original = structurallyInvalidPlan
        dao.insertOrUpdateTask(readyTask(taskId, original, expiredAt()))
        val listener = RecordingListener()

        orchestrator.resumePendingWork(context, listener)

        val saved = dao.getTask(taskId)!!
        assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
        assertEquals("Cabang struktural tidak boleh menulis ulang stepsJson", original, saved.stepsJson)
        assertTrue(saved.checkpoint.contains("struktur rencana tersimpan tidak valid"))
        assertEquals("Inspeksi yang berhasil harus memposting tepat satu pesan", 1, listener.aiMessages.size)

        orchestrator.resumePendingWork(context, listener)

        assertEquals("Inspeksi berulang tidak boleh menduplikasi pesan", 1, listener.aiMessages.size)
        assertEquals("Inspeksi berulang tidak boleh mengubah baris", saved, dao.getTask(taskId))
    }

    /**
     * (WO#9/M1) Pengguna membersihkan `stage_chain_state` tepat sebelum CAS. Snapshot lama harus
     * ditolak: tidak ada pesan, tidak ada StageChainStore.save, tidak ada launch, dan metadata
     * chain yang sudah dibersihkan tidak boleh hidup kembali.
     */
    @Test
    fun concurrentStageChainClearWinsAndClearedMetadataStaysCleared() = runBlocking {
        val dao = database.plannerDao()
        val taskId = "m1-chain-clear"
        val plan = validPlan()
        val updatedAt = expiredAt()
        val oldChain = ChainState(
            taskId = taskId,
            goal = "Buka Settings",
            wantsContinue = false,
            stage = 1,
            repairsLeft = 0,
            checksLeft = 3,
            notes = "chain-lama"
        )
        val oldEncoded = StageChainCheckpointRepository(dao).encode(oldChain)
        dao.insertOrUpdateTask(readyTask(taskId, plan, updatedAt).copy(stageChainState = oldEncoded).ownedFixture(context))
        val listener = RecordingListener()
        var saves = 0
        var launches = 0
        orchestrator.onExpiredInspectionChainSaved = { saves++ }
        orchestrator.expiredInspectionChainLauncher = { launches++ }
        orchestrator.beforeExpiredInspectionPersist = {
            assertEquals("Prasyarat: clear harus mengenai satu baris", 1, dao.clearStageChainState(taskId))
            val row = dao.getTask(taskId)!!
            assertEquals("Hanya stage_chain_state yang berubah (status)", PlannerStatus.READY, row.status)
            assertEquals("Hanya stage_chain_state yang berubah (updated_at)", updatedAt, row.updatedAt)
            assertEquals("Hanya stage_chain_state yang berubah (steps_json)", plan, row.stepsJson)
            assertEquals("", row.stageChainState)
        }

        orchestrator.resumePendingWork(context, listener)

        val saved = dao.getTask(taskId)!!
        assertEquals("CAS harus kalah: status tetap READY", PlannerStatus.READY, saved.status)
        assertEquals("steps_json tidak boleh ditulis ulang", plan, saved.stepsJson)
        assertEquals("updated_at tidak boleh berubah", updatedAt, saved.updatedAt)
        assertEquals("Metadata chain yang dibersihkan tidak boleh hidup kembali", "", saved.stageChainState)
        assertTrue("CAS loss tidak boleh memposting pesan", listener.aiMessages.isEmpty())
        assertEquals("StageChainStore.save tidak boleh dipanggil", 0, saves)
        assertEquals("launchChain tidak boleh dipanggil", 0, launches)
        assertTrue(
            "Tidak boleh ada snapshot chain untuk task ini",
            StageChainStore.all(context).none { it.taskId == taskId }
        )
    }

    /**
     * (WO#9/F5) Cabang plan-valid: CAS sukses tepat sekali, demosi + metadata chain tersimpan,
     * StageChainStore.save dan launchChain masing-masing tepat satu kali (tanpa duplikasi).
     */
    @Test
    fun validPlanInspectionCommitsOnceAndLaunchesExactlyOneInspectionChain() = runBlocking {
        val dao = database.plannerDao()
        val taskId = "f5-valid-success"
        val plan = validPlan()
        val updatedAt = expiredAt()
        dao.insertOrUpdateTask(readyTask(taskId, plan, updatedAt))
        val listener = RecordingListener()
        var saves = 0
        var launches = 0
        var launchedChain: ChainState? = null
        orchestrator.onExpiredInspectionChainSaved = { saves++ }
        orchestrator.expiredInspectionChainLauncher = { chain -> launches++; launchedChain = chain }

        orchestrator.resumePendingWork(context, listener)

        val saved = dao.getTask(taskId)!!
        assertEquals("Plan valid harus didemosikan ke RESULT_UNKNOWN", PlannerStatus.RESULT_UNKNOWN, saved.status)
        assertEquals("Langkah yang diperiksa harus menjadi indeks saat ini", 1, saved.currentStepIndex)
        assertEquals("Tepat satu pesan INSPECT", 1, listener.aiMessages.count { it.contains("Pemeriksaan INSPECT") })
        assertEquals("StageChainStore.save tepat satu kali", 1, saves)
        assertEquals("launchChain tepat satu kali", 1, launches)
        val persistedChain = StageChainCheckpointRepository(dao).decode(saved.stageChainState)
        assertNotNull("stage_chain_state harus terisi", persistedChain)
        assertEquals(taskId, persistedChain!!.taskId)
        assertEquals(1, persistedChain.stage)
        assertFalse(persistedChain.wantsContinue)
        assertEquals(
            "Chain yang diluncurkan harus sama dengan yang dipersist",
            persistedChain.chainId,
            launchedChain!!.chainId
        )
        assertEquals(
            "StageChainStore harus menyimpan tepat satu snapshot untuk task ini",
            1,
            StageChainStore.all(context).count { it.taskId == taskId }
        )
    }
}
