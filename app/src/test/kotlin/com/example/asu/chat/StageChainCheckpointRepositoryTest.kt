package com.example.asu.chat

import android.content.Context
import com.example.asu.TaskUiActions
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.EvidenceBinding
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * CP-08D: a non-empty but undecodable (or identity-mismatched) checkpoint is an integrity
 * failure, never an absent checkpoint. These tests use the real Room database so the
 * production DAO contract is exercised, not a stand-in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class StageChainCheckpointRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var dao: PlannerDao
    private lateinit var repository: StageChainCheckpointRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        StageChainStore.clearAllForTest()
        dbName = "stage-chain-${System.nanoTime()}.db"
        db = AppDatabase.create(context, dbName, allowMainThreadQueries = true)
        dao = db.plannerDao()
        repository = StageChainCheckpointRepository(dao)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
        StageChainStore.clearAllForTest()
    }

    private fun chainState(
        taskId: String,
        chainId: String,
        stage: Int,
        goal: String,
        opIds: Set<String>? = null
    ) = ChainState(
        taskId = taskId,
        goal = goal,
        wantsContinue = true,
        stage = stage,
        repairsLeft = 1,
        checksLeft = 1,
        notes = "",
        chainId = chainId,
        dAttestationOperationIds = opIds ?: setOf(taskId)
    )

    /** Valid checkpoint whose encoded goal is copied onto the owning row, so identity holds. */
    private fun validRow(
        taskId: String,
        chainId: String = taskId,
        stage: Int = 1,
        goal: String = "goal-$taskId",
        status: String = PlannerStatus.READY,
        opIds: Set<String>? = null,
        mutate: (JSONObject) -> Unit = {}
    ): PlannerEntity {
        val encoded = repository.encode(chainState(taskId, chainId, stage, goal, opIds))
        val storedGoal = requireNotNull(repository.decode(encoded)) { "fixture must encode" }.goal
        val json = JSONObject(encoded)
        mutate(json)
        return PlannerEntity(
            taskId = taskId,
            userGoal = storedGoal,
            status = status,
            stepsJson = "",
            stageChainState = json.toString()
        )
    }

    private fun corruptRow(taskId: String, userGoal: String = "goal-$taskId") = PlannerEntity(
        taskId = taskId,
        userGoal = userGoal,
        status = PlannerStatus.READY,
        stepsJson = "",
        stageChainState = "{not valid json"
    )

    @Test
    fun normalValidCheckpointsSelectLatestStage() = runBlocking {
        dao.insertOrUpdateTask(validRow("t1", chainId = "chain-1", stage = 1))
        dao.insertOrUpdateTask(validRow("t2", chainId = "chain-1", stage = 2))

        val latest = repository.latest(context)

        assertEquals(1, latest.size)
        assertEquals(2, latest.single().stage)
        assertEquals("t2", latest.single().taskId)
        assertFalse(repository.pendingRevocations().blocked)
    }

    @Test
    fun malformedSiblingBlocksRecoveryOfOtherwiseValidChain() = runBlocking {
        dao.insertOrUpdateTask(validRow("t1", chainId = "chain-1", stage = 1))
        dao.insertOrUpdateTask(corruptRow("t-corrupt"))

        assertTrue(
            "a corrupt row could belong to any chain, so no chain may be offered for recovery",
            repository.latest(context).isEmpty()
        )
        assertNull(repository.latest(context).firstOrNull { it.taskId == "t1" })
        assertEquals(
            "corrupt evidence must be preserved for inspection",
            "{not valid json",
            dao.getTask("t-corrupt")!!.stageChainState
        )
    }

    @Test
    fun malformedPendingRevocationIsNotSilentlySkipped() = runBlocking {
        dao.insertOrUpdateTask(
            validRow("t1", chainId = "chain-1", stage = 1) {
                it.put("closed", true).put("revocationPending", true)
            }
        )
        dao.insertOrUpdateTask(corruptRow("t-corrupt"))

        val scan = repository.pendingRevocations()

        assertTrue("uncertain durable state must be reported, not returned as empty success", scan.blocked)
        assertTrue(scan.chains.isEmpty())
    }

    @Test
    fun plannerRowTaskIdentityMismatchBlocksRecovery() = runBlocking {
        val encoded = repository.encode(chainState("other-task", "chain-1", 1, "shared goal"))
        dao.insertOrUpdateTask(
            PlannerEntity(
                taskId = "t1",
                userGoal = repository.decode(encoded)!!.goal,
                status = PlannerStatus.READY,
                stepsJson = "",
                stageChainState = encoded
            )
        )

        assertTrue(repository.latest(context).isEmpty())
        assertTrue(repository.pendingRevocations().blocked)
        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            repository.markRevocationPending(context, "chain-1", setOf("op-1"))
        )
        assertFalse(repository.clear(context, "chain-1"))
    }

    @Test
    fun goalMismatchBlocksRecovery() = runBlocking {
        val encoded = repository.encode(chainState("t1", "chain-1", 1, "goal a"))
        dao.insertOrUpdateTask(
            PlannerEntity(
                taskId = "t1",
                userGoal = "goal b",
                status = PlannerStatus.READY,
                stepsJson = "",
                stageChainState = encoded
            )
        )

        assertTrue(repository.latest(context).isEmpty())
        assertTrue(repository.pendingRevocations().blocked)
        assertFalse(repository.clear(context, "chain-1"))
    }

    @Test
    fun clearCannotReportSuccessWhileCorruptEvidenceRemains() = runBlocking {
        val valid = validRow("t1", chainId = "chain-1", stage = 1)
        dao.insertOrUpdateTask(valid)
        dao.insertOrUpdateTask(corruptRow("t-corrupt"))

        assertFalse("cleanup must not claim success over unreadable durable evidence", repository.clear(context, "chain-1"))
        assertEquals(
            "valid row must not be erased while the barrier is active",
            valid.stageChainState,
            dao.getTask("t1")!!.stageChainState
        )
        assertEquals("{not valid json", dao.getTask("t-corrupt")!!.stageChainState)
    }

    @Test
    fun blankCheckpointIsTreatedAsAbsentNotCorrupt() = runBlocking {
        dao.insertOrUpdateTask(
            PlannerEntity(
                taskId = "t-blank",
                userGoal = "no chain",
                status = PlannerStatus.READY,
                stepsJson = "",
                stageChainState = ""
            )
        )
        dao.insertOrUpdateTask(validRow("t1", chainId = "chain-1", stage = 1))

        val latest = repository.latest(context)

        assertEquals("blank state must not block a healthy chain", 1, latest.size)
        assertEquals("t1", latest.single().taskId)
        assertFalse(repository.pendingRevocations().blocked)
        assertTrue(repository.clear(context, "chain-1"))
    }

    @Test
    fun validCheckpointStillFencesEveryPersistedOperationId() = runBlocking {
        dao.insertOrUpdateTask(validRow("t1", chainId = "chain-1", stage = 1, opIds = setOf("op-1")))
        dao.insertOrUpdateTask(validRow("t2", chainId = "chain-1", stage = 2, opIds = setOf("op-2")))

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FENCED,
            repository.markRevocationPending(context, "chain-1", setOf("op-3"))
        )

        val scan = repository.pendingRevocations()
        assertFalse(scan.blocked)
        val chain = scan.chains.single { it.chainId == "chain-1" }
        assertTrue(chain.dAttestationOperationIds.containsAll(setOf("op-1", "op-2", "op-3")))
    }

    @Test
    fun blockedCheckpointIsNotOfferedForAutomaticContinuation() = runBlocking {
        dao.insertOrUpdateTask(validRow("t1", chainId = "chain-1", stage = 1))
        dao.insertOrUpdateTask(corruptRow("t-corrupt"))

        val task = dao.getTask("t1")!!
        val chains = repository.latest(context)

        // resumePendingWork skips a task with a non-blank checkpoint that latest() does not offer.
        assertTrue(task.stageChainState.isNotBlank())
        assertNull(chains.firstOrNull { it.taskId == task.taskId })
    }

    @Test
    fun daoReadFailureNeverBecomesFalseRecoveryOrRevocation() = runBlocking {
        dao.insertOrUpdateTask(validRow("t1", chainId = "chain-1", stage = 1))
        val failing = StageChainCheckpointRepository(FailingReadDao(dao))

        assertTrue(failing.latest(context).isEmpty())
        assertTrue(failing.pendingRevocations().blocked)
        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            failing.markRevocationPending(context, "chain-1", setOf("op-1"))
        )
        assertFalse(failing.clear(context, "chain-1"))
    }

    @Test
    fun daoWriteFailureNeverReportsFencedOrCleared() = runBlocking {
        dao.insertOrUpdateTask(validRow("t1", chainId = "chain-1", stage = 1))
        val failing = StageChainCheckpointRepository(FailingWriteDao(dao))

        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            failing.markRevocationPending(context, "chain-1", setOf("op-1"))
        )
        assertFalse(failing.clear(context, "chain-1"))
    }

    // ---------- CP-08D-R1: strict persisted checkpoint integrity ----------

    /** Required fields only; every optional/legacy field is deliberately left out. */
    private fun minimalJson(taskId: String, goal: String, savedAt: Long = System.currentTimeMillis()) =
        JSONObject()
            .put("taskId", taskId)
            .put("goal", goal)
            .put("wantsContinue", true)
            .put("stage", 1)
            .put("repairsLeft", 1)
            .put("checksLeft", 1)
            .put("notes", "")
            .put("savedAt", savedAt)

    private fun row(taskId: String, goal: String, stageChainState: String) = PlannerEntity(
        taskId = taskId,
        userGoal = goal,
        status = PlannerStatus.READY,
        stepsJson = "",
        stageChainState = stageChainState
    )

    @Test
    fun onlyTaskIdAndGoalIsCorrupt() = runBlocking {
        val state = JSONObject().put("taskId", "t1").put("goal", "g").toString()
        val entity = row("t1", "g", state)
        dao.insertOrUpdateTask(entity)

        assertEquals(StageChainCheckpointRepository.RowState.CORRUPT, repository.inspect(entity).state)
        assertNull(repository.inspect(entity).chain)
        assertTrue(repository.latest(context).isEmpty())
        assertTrue(repository.pendingRevocations().blocked)
        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            repository.markRevocationPending(context, "t1", setOf("op-1"))
        )
        assertFalse(repository.clear(context, "t1"))
        assertEquals(
            "incomplete but parseable evidence must be preserved",
            state,
            dao.getTask("t1")!!.stageChainState
        )
    }

    @Test
    fun missingSavedAtIsCorrupt() = runBlocking {
        val state = minimalJson("t1", "g").also { it.remove("savedAt") }.toString()
        val entity = row("t1", "g", state)
        dao.insertOrUpdateTask(entity)

        assertEquals(StageChainCheckpointRepository.RowState.CORRUPT, repository.inspect(entity).state)
        assertTrue(repository.latest(context).isEmpty())
    }

    @Test
    fun missingStageMetadataIsCorrupt() = runBlocking {
        val state = minimalJson("t1", "g").also { it.remove("stage") }.toString()
        val entity = row("t1", "g", state)
        dao.insertOrUpdateTask(entity)

        assertEquals(StageChainCheckpointRepository.RowState.CORRUPT, repository.inspect(entity).state)
        assertTrue(repository.latest(context).isEmpty())
    }

    @Test
    fun wrongTypedOperationIdsDoesNotDegradeToTaskIdentity() = runBlocking {
        val state = minimalJson("t1", "g").put("dAttestationOperationIds", "op-1").toString()
        val entity = row("t1", "g", state)
        dao.insertOrUpdateTask(entity)

        assertEquals(StageChainCheckpointRepository.RowState.CORRUPT, repository.inspect(entity).state)
        assertNull("the D identity set must not be inferred from taskId", repository.inspect(entity).chain)
        assertTrue(repository.pendingRevocations().blocked)
        assertEquals(
            StageChainCheckpointRepository.RevocationFence.FAILED,
            repository.markRevocationPending(context, "t1", setOf("op-1"))
        )
    }

    @Test
    fun invalidOperationIdEntriesAreCorrupt() = runBlocking {
        listOf(
            JSONArray(listOf("op-1", "")),
            JSONArray(listOf("op-1", 7)),
            JSONArray()
        ).forEach { bad ->
            val state = minimalJson("t1", "g").put("dAttestationOperationIds", bad).toString()
            val entity = row("t1", "g", state)
            dao.insertOrUpdateTask(entity)
            assertEquals(
                "collection=$bad",
                StageChainCheckpointRepository.RowState.CORRUPT,
                repository.inspect(entity).state
            )
        }
        assertTrue(repository.latest(context).isEmpty())
    }

    @Test
    fun wrongTypedRevocationFlagsAreCorrupt() = runBlocking {
        val closedAsText = minimalJson("t1", "g").put("closed", "true").toString()
        val pendingAsNumber = minimalJson("t2", "g").put("revocationPending", 1).toString()
        dao.insertOrUpdateTask(row("t1", "g", closedAsText))
        dao.insertOrUpdateTask(row("t2", "g", pendingAsNumber))

        assertTrue(repository.latest(context).isEmpty())
        assertTrue(repository.pendingRevocations().blocked)
        assertEquals(
            StageChainCheckpointRepository.RowState.CORRUPT,
            repository.inspect(dao.getTask("t1")!!).state
        )
        assertEquals(
            StageChainCheckpointRepository.RowState.CORRUPT,
            repository.inspect(dao.getTask("t2")!!).state
        )
    }

    @Test
    fun legacyCheckpointWithoutChainIdAndOptionalFieldsStaysValid() = runBlocking {
        val state = minimalJson("t-legacy", "legacy goal").toString()
        dao.insertOrUpdateTask(row("t-legacy", "legacy goal", state))

        val check = repository.inspect(dao.getTask("t-legacy")!!)

        assertEquals(StageChainCheckpointRepository.RowState.VALID, check.state)
        val chain = check.chain!!
        assertEquals("absent chainId must fall back to taskId", "t-legacy", chain.chainId)
        assertEquals("absent requestSequence must default to 0", 0L, chain.requestSequence)
        assertEquals(
            "absent operation ids must fall back to the task identity",
            setOf("t-legacy"),
            chain.dAttestationOperationIds
        )
        assertEquals("absent outcome fields must stay empty", emptySet<String>(), chain.provenOutcomes)
        assertEquals(1, repository.latest(context).size)
        assertFalse(repository.pendingRevocations().blocked)
    }

    @Test
    fun cancellationWithIncompleteCheckpointNeverClaimsFullRevocation() = runBlocking {
        val state = JSONObject().put("taskId", "t-cancel").put("goal", "stop me").toString()
        val steps = PlannerEntity.serializeSteps(
            listOf(PlanStep(stepId = "s1", description = "read", action = "openApp", target = "com.example"))
        )
        val entity = row("t-cancel", "stop me", state).copy(stepsJson = steps, currentStepIndex = 0)
        dao.insertOrUpdateTask(entity)

        val message = TaskUiActions.cancelPlannerTask(context, dao, entity)

        assertTrue(message, message.contains("Identitas rantai tidak dapat dibaca"))
        assertTrue(message, message.contains("Periksa hasil penghentian"))
        assertFalse(
            "an unreadable checkpoint must never be reported as a fully revoked D set",
            message.contains("seluruh identitas D telah dipagari")
        )
        assertEquals(
            "unreadable checkpoint evidence must survive cancellation",
            state,
            dao.getTask("t-cancel")!!.stageChainState
        )
    }

    // ---------- CP-08D-R2: strict null semantics and evidence structure ----------

    /** One assertion set every malformed case must satisfy: blocked, uncertain, evidence kept. */
    private suspend fun assertCorruptBlocksEverything(entity: PlannerEntity) {
        dao.insertOrUpdateTask(entity)
        val stored = dao.getTask(entity.taskId)!!
        assertEquals("inspect", StageChainCheckpointRepository.RowState.CORRUPT, repository.inspect(stored).state)
        assertNull("no chain identity may be trusted", repository.inspect(stored).chain)
        assertTrue("automatic recovery must be blocked", repository.latest(context).isEmpty())
        val scan = repository.pendingRevocations()
        assertTrue("durable revocation state must be uncertain", scan.blocked)
        assertTrue("no complete revocation set may be reported", scan.chains.isEmpty())
        assertEquals(
            "fence must fail closed",
            StageChainCheckpointRepository.RevocationFence.FAILED,
            repository.markRevocationPending(context, entity.taskId, setOf("op-1"))
        )
        assertFalse("cleanup must not claim success", repository.clear(context, entity.taskId))
        assertEquals(
            "corrupt evidence must be preserved",
            entity.stageChainState,
            dao.getTask(entity.taskId)!!.stageChainState
        )
    }

    @Test
    fun nullOperationIdsIsCorruptNotTaskFallback() = runBlocking {
        val state = minimalJson("t1", "g").put("dAttestationOperationIds", JSONObject.NULL).toString()
        assertCorruptBlocksEverything(row("t1", "g", state))
        assertNull(
            "an explicit null must never degrade to the task identity",
            repository.inspect(dao.getTask("t1")!!).chain
        )
    }

    @Test
    fun nullClosedFlagIsCorrupt() = runBlocking {
        val state = minimalJson("t1", "g").put("closed", JSONObject.NULL).toString()
        assertCorruptBlocksEverything(row("t1", "g", state))
    }

    @Test
    fun nullRevocationPendingFlagIsCorrupt() = runBlocking {
        val state = minimalJson("t1", "g").put("revocationPending", JSONObject.NULL).toString()
        assertCorruptBlocksEverything(row("t1", "g", state))
    }

    @Test
    fun nullChainIdIsCorrupt() = runBlocking {
        val state = minimalJson("t1", "g").put("chainId", JSONObject.NULL).toString()
        assertCorruptBlocksEverything(row("t1", "g", state))
        assertNull(
            "an explicit null chainId must not fall back to taskId",
            repository.inspect(dao.getTask("t1")!!).chain
        )
    }

    @Test
    fun nullRequestSequenceIsCorrupt() = runBlocking {
        val state = minimalJson("t1", "g").put("requestSequence", JSONObject.NULL).toString()
        assertCorruptBlocksEverything(row("t1", "g", state))
    }

    @Test
    fun explicitNullOptionalFieldsAreCorrupt() = runBlocking {
        listOf("provenOutcomes", "draftProven", "recipientSelected", "application", "attachmentHash")
            .forEachIndexed { index, field ->
                val id = "t-null-$index"
                val goal = "g-$id"
                val state = minimalJson(id, goal).put(field, JSONObject.NULL).toString()
                assertCorruptBlocksEverything(row(id, goal, state))
            }
    }

    @Test
    fun incompleteEvidenceBindingIsCorrupt() = runBlocking {
        val partial = JSONObject()
            .put("chainId", "t1")
            .put("mandateHash", "a".repeat(64))
        val state = minimalJson("t1", "g").put("evidenceBinding", partial).toString()
        assertCorruptBlocksEverything(row("t1", "g", state))
    }

    @Test
    fun wrongTypedEvidenceBindingFieldIsCorrupt() = runBlocking {
        val numericHash = JSONObject()
            .put("chainId", "t1")
            .put("mandateHash", "a".repeat(64))
            .put("recipientHash", 42)
            .put("payloadHash", "c".repeat(64))
            .put("appIdentity", "com.example")
            .put("sourceStage", 1)
            .put("attachmentHash", "")
        assertCorruptBlocksEverything(
            row("t1", "g", minimalJson("t1", "g").put("evidenceBinding", numericHash).toString())
        )

        val nonHexHash = JSONObject()
            .put("chainId", "t2")
            .put("mandateHash", "not-a-canonical-hash")
            .put("recipientHash", "b".repeat(64))
            .put("payloadHash", "c".repeat(64))
            .put("appIdentity", "")
            .put("sourceStage", 1)
            .put("attachmentHash", "")
        assertCorruptBlocksEverything(
            row("t2", "g2", minimalJson("t2", "g2").put("evidenceBinding", nonHexHash).toString())
        )
    }

    @Test
    fun canonicalNullEvidenceBindingIsValid() = runBlocking {
        val state = minimalJson("t1", "g").put("evidenceBinding", JSONObject.NULL).toString()
        dao.insertOrUpdateTask(row("t1", "g", state))

        val check = repository.inspect(dao.getTask("t1")!!)

        assertEquals(StageChainCheckpointRepository.RowState.VALID, check.state)
        assertNull("JSON null is the canonical 'no binding' representation", check.chain!!.evidenceBinding)
        assertFalse(repository.pendingRevocations().blocked)
    }

    @Test
    fun canonicalEvidenceBindingRoundTripsAsValid() = runBlocking {
        val binding = EvidenceBinding(
            chainId = "chain-1",
            mandateHash = "a".repeat(64),
            recipientHash = "b".repeat(64),
            payloadHash = "c".repeat(64),
            appIdentity = "com.example.chat",
            sourceStage = 1,
            attachmentHash = ""
        )
        val encoded = repository.encode(
            ChainState(
                taskId = "t1",
                goal = "goal-t1",
                wantsContinue = true,
                stage = 1,
                repairsLeft = 1,
                checksLeft = 1,
                notes = "",
                chainId = "chain-1",
                evidenceBinding = binding
            )
        )
        val storedGoal = repository.decode(encoded)!!.goal
        dao.insertOrUpdateTask(
            PlannerEntity(
                taskId = "t1",
                userGoal = storedGoal,
                status = PlannerStatus.READY,
                stepsJson = "",
                stageChainState = encoded
            )
        )

        val check = repository.inspect(dao.getTask("t1")!!)

        assertEquals(StageChainCheckpointRepository.RowState.VALID, check.state)
        assertEquals(binding, check.chain!!.evidenceBinding)
    }

    // ---------- CP-08D-R2A: lossless long parsing and monotonic sequence ----------

    @Test
    fun largeRequestSequenceRoundTripsWithoutPrecisionLoss() = runBlocking {
        val sequence = 1_798_240_000_123_000_000L
        assertTrue("fixture must exceed the exact-double range", sequence > (1L shl 53))

        val encoded = repository.encode(
            ChainState(
                taskId = "t-seq",
                goal = "g-seq",
                wantsContinue = true,
                stage = 1,
                repairsLeft = 1,
                checksLeft = 1,
                notes = "",
                chainId = "t-seq",
                requestSequence = sequence
            )
        )
        val storedGoal = repository.decode(encoded)!!.goal
        val entity = PlannerEntity(
            taskId = "t-seq",
            userGoal = storedGoal,
            status = PlannerStatus.READY,
            stepsJson = "",
            stageChainState = encoded
        )
        dao.insertOrUpdateTask(entity)

        assertTrue("encoded checkpoint must keep the exact digits: $encoded", encoded.contains(sequence.toString()))

        val check = repository.inspect(dao.getTask("t-seq")!!)
        assertEquals(StageChainCheckpointRepository.RowState.VALID, check.state)
        assertEquals(
            "requestSequence must survive encode -> Room -> inspect bit-for-bit",
            sequence,
            check.chain!!.requestSequence
        )
        assertEquals(
            "the raw decode path must agree",
            sequence,
            repository.decode(dao.getTask("t-seq")!!.stageChainState)!!.requestSequence
        )
    }

    @Test
    fun negativeRequestSequenceIsCorrupt() = runBlocking {
        val state = minimalJson("t-neg", "g-neg").put("requestSequence", -1).toString()

        assertCorruptBlocksEverything(row("t-neg", "g-neg", state))

        assertNull(
            "a negative order must never be accepted as a valid chain",
            repository.inspect(dao.getTask("t-neg")!!).chain
        )
    }

    @Test
    fun legacyZeroRequestSequenceStaysValid() = runBlocking {
        val explicitZero = minimalJson("t-zero", "g-zero").put("requestSequence", 0).toString()
        dao.insertOrUpdateTask(row("t-zero", "g-zero", explicitZero))

        val zeroCheck = repository.inspect(dao.getTask("t-zero")!!)
        assertEquals(StageChainCheckpointRepository.RowState.VALID, zeroCheck.state)
        assertEquals("legacy explicit 0 must stay valid", 0L, zeroCheck.chain!!.requestSequence)

        val absent = minimalJson("t-absent", "g-absent").toString()
        dao.insertOrUpdateTask(row("t-absent", "g-absent", absent))
        val absentCheck = repository.inspect(dao.getTask("t-absent")!!)
        assertEquals(StageChainCheckpointRepository.RowState.VALID, absentCheck.state)
        assertEquals("an absent key keeps the documented 0 default", 0L, absentCheck.chain!!.requestSequence)
    }

    @Test
    fun ambiguousFloatingRequestSequenceIsCorrupt() = runBlocking {
        // 1e19 is integral but far outside the exact-double range, and 1.5 is not integral.
        listOf(1.0E19, 1.5).forEachIndexed { index, value ->
            val id = "t-float-$index"
            val goal = "g-$id"
            val state = minimalJson(id, goal).put("requestSequence", value).toString()
            assertCorruptBlocksEverything(row(id, goal, state))
        }
    }

    /** Delegates the whole DAO contract; only the read under test fails, loudly. */
    private class FailingReadDao(delegate: PlannerDao) : PlannerDao by delegate {
        override suspend fun getTasksWithStageChainState(): List<PlannerEntity> =
            throw IllegalStateException("room read unavailable")
    }

    /** Delegates the whole DAO contract; only the compare-and-set under test fails, loudly. */
    private class FailingWriteDao(delegate: PlannerDao) : PlannerDao by delegate {
        override suspend fun compareAndSet(expected: PlannerEntity, next: PlannerEntity): Int =
            throw IllegalStateException("room write unavailable")
    }
}
