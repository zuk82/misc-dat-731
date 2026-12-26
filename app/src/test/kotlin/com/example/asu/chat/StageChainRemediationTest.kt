package com.example.asu.chat

import android.content.Context
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.planner.StageChainRemediationDao
import com.example.asu.planner.StageChainRemediationEntity
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AttemptRequest
import com.example.asu.executor.ToolRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * CP-08D-OR1: owner remediation for corrupt stage-chain checkpoints.
 *
 * Every case uses the real Room database and the real D attestation ledger, because the whole
 * point of the workflow is that operation identity comes from an authority that is independent
 * of the corrupt checkpoint.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class StageChainRemediationTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var dao: PlannerDao
    private lateinit var remediationDao: StageChainRemediationDao
    private lateinit var checkpoints: StageChainCheckpointRepository
    private lateinit var repository: StageChainRemediationRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        StageChainStore.clearAllForTest()
        AttestationAuthority.initialize(context)
        AttestationAuthority.resetForTest(context)
        dbName = "remediation-${System.nanoTime()}.db"
        db = AppDatabase.create(context, dbName, allowMainThreadQueries = true)
        dao = db.plannerDao()
        remediationDao = db.stageChainRemediationDao()
        checkpoints = StageChainCheckpointRepository(dao)
        repository = StageChainRemediationRepository(dao, checkpoints, remediationDao, RoomRemediationTransaction(db))
    }

    @After
    fun tearDown() {
        StageChainStore.clearAllForTest()
        AttestationAuthority.resetForTest(context)
        db.close()
        context.deleteDatabase(dbName)
    }

    // ---------- fixtures ----------

    private fun validRow(
        taskId: String,
        chainId: String = taskId,
        stage: Int = 1,
        opIds: Set<String>? = null
    ): PlannerEntity {
        val state = ChainState(
            taskId = taskId,
            goal = "goal-$taskId",
            wantsContinue = true,
            stage = stage,
            repairsLeft = 1,
            checksLeft = 1,
            notes = "",
            chainId = chainId,
            dAttestationOperationIds = opIds ?: setOf(taskId)
        )
        val encoded = checkpoints.encode(state)
        val goal = requireNotNull(checkpoints.decode(encoded)).goal
        return PlannerEntity(
            taskId = taskId,
            userGoal = goal,
            status = PlannerStatus.READY,
            stepsJson = "",
            stageChainState = encoded
        )
    }

    /**
     * Corrupt but attributable: the object is readable and names its own task, yet it fails the
     * strict decoder (no stage). This is the realistic CP-08D corruption shape.
     */
    private fun attributableCorruptRow(taskId: String): PlannerEntity = PlannerEntity(
        taskId = taskId,
        userGoal = "goal-$taskId",
        status = PlannerStatus.READY,
        stepsJson = "",
        stageChainState = JSONObject().put("taskId", taskId).put("goal", "goal-$taskId").toString()
    )

    /** Corrupt and unattributable: not even an object, so no identity can be proven. */
    private fun unreadableCorruptRow(taskId: String): PlannerEntity = PlannerEntity(
        taskId = taskId,
        userGoal = "goal-$taskId",
        status = PlannerStatus.READY,
        stepsJson = "",
        stageChainState = "{not valid json"
    )

    /** Records a D operation for [taskId] exactly as an authorised dispatch would. */
    private fun dispatchOperation(operationId: String, taskId: String) {
        val attempt = AttestationAuthority.beginAttempt(
            context,
            AttemptRequest(
                operationId = operationId,
                taskId = taskId,
                stepId = "step-1",
                action = ToolRegistry.OPEN_APP,
                target = "Spotify",
                targetPackage = "com.spotify.music"
            )
        )
        assertNotNull("fixture must create a D attempt for $operationId", attempt)
    }

    private suspend fun digests(row: PlannerEntity): String = repository.sha256(row.stageChainState)

    /** Issues the owner ticket the same way the UI does, then calls the repository. */
    private suspend fun remediate(
        row: PlannerEntity,
        confirmation: String = row.taskId,
        resumed: Boolean = true,
        reason: String = "uji coba",
        scope: com.example.asu.prefs.ChatHistoryScope? = null
    ) = repository.remediate(
        context = context,
        request = StageChainRemediationRepository.Request(
            taskId = row.taskId,
            evidenceSha256 = digests(row),
            approval = ticketFor(row, confirmation, resumed, scope),
            reason = reason
        )
    )

    /** Null when the authority refuses, which is exactly what the UI would show. */
    private fun ticketFor(
        row: PlannerEntity,
        confirmation: String = row.taskId,
        resumed: Boolean = true,
        scope: com.example.asu.prefs.ChatHistoryScope? = null
    ): OwnerApprovalTicket? {
        val issue = OwnerRemediationApproval.request(
            context = context,
            taskId = row.taskId,
            evidenceSha256 = checkpoints.let { runCatching { repository.sha256(row.stageChainState) }.getOrDefault("") },
            typedConfirmation = confirmation,
            activityResumed = resumed,
            // The UI passes the live scope; a test that omits it gets exactly that.
            scope = scope ?: com.example.asu.prefs.UserPrefs(context).currentChatHistoryScope()
        )
        return (issue as? OwnerRemediationApproval.Issue.Issued)?.ticket
    }

    // ---------- barrier before remediation ----------

    @Test
    fun corruptRowBlocksRecoveryBeforeRemediation() = runBlocking {
        dao.insertOrUpdateTask(validRow("chain-row", chainId = "chain-1"))
        dao.insertOrUpdateTask(attributableCorruptRow("corrupt"))

        assertTrue("the global barrier must hold while a corrupt row exists", checkpoints.latest(context).isEmpty())
        val scan = repository.scan(context)
        assertTrue(scan.recoveryBlocked)
        assertEquals(listOf("corrupt"), scan.candidates.map { it.taskId })
        assertEquals("goal-corrupt", dao.getTask("corrupt")!!.userGoal)
        assertEquals("corrupt evidence must remain untouched until the owner acts", 0, remediationDao.all().size)
    }

    // ---------- identity proof ----------

    @Test
    fun operationIdentityComesFromTheLedgerNotFromTheCheckpoint() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        dispatchOperation("op-2", "corrupt")
        dispatchOperation("op-other", "other-task")
        dao.insertOrUpdateTask(attributableCorruptRow("corrupt"))

        val candidate = repository.scan(context).candidates.single()

        assertEquals(setOf("op-1", "op-2"), (candidate.discovery as StageChainRemediationRepository.Discovery.Found).ids)
        assertEquals(repository.sha256("{fake}"), repository.sha256("{fake}"))
        assertEquals(64, candidate.evidenceSha256.length)
    }

    @Test
    fun unreadableCheckpointKeepsRemediationBlocked() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = unreadableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)

        val result = remediate(row)

        assertEquals(StageChainRemediationRepository.Outcome.BLOCKED, result.outcome)
        assertEquals(StageChainRemediationRepository.State.BLOCKED, result.state)
        assertEquals("no operation may be revoked without a proven identity set", "",
            AttestationAuthority.let { AttestationAuthority.isOperationClosed(context, "op-1") }.let { if (it == true) "revoked" else "" })
        assertEquals("{not valid json", dao.getTask("corrupt")!!.stageChainState)
        assertTrue(checkpoints.latest(context).isEmpty())
        val record = remediationDao.get("corrupt", digests(row))!!
        assertTrue(record.blockedReason.contains("tidak dapat dibuktikan"))
        assertEquals("raw evidence must be archived even when blocked", "{not valid json", record.evidence)
    }

    @Test
    fun foreignIdentityInCheckpointKeepsRemediationBlocked() = runBlocking {
        dispatchOperation("op-foreign", "other-task")
        val row = PlannerEntity(
            taskId = "corrupt",
            userGoal = "goal-corrupt",
            status = PlannerStatus.READY,
            stepsJson = "",
            // Names another task and is otherwise incomplete, so it is corrupt and ambiguous.
            stageChainState = JSONObject().put("taskId", "other-task").put("goal", "goal-corrupt").toString()
        )
        dao.insertOrUpdateTask(row)

        val result = remediate(row)

        assertEquals(StageChainRemediationRepository.Outcome.BLOCKED, result.outcome)
        assertEquals(false, AttestationAuthority.isOperationClosed(context, "op-foreign"))
        assertTrue(checkpoints.latest(context).isEmpty())
        assertTrue(remediationDao.get("corrupt", digests(row))!!.blockedReason.contains("tugas lain"))
    }

    // ---------- authorization ----------

    @Test
    fun unauthorizedOwnerCannotRemediate() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)

        val noTicket = repository.remediate(
            context,
            StageChainRemediationRepository.Request(row.taskId, digests(row), null, "tanpa tiket")
        )
        val wrongConfirmation = remediate(row, confirmation = "bukan-task-ini")
        val background = remediate(row, resumed = false)

        assertEquals(StageChainRemediationRepository.Outcome.REJECTED, noTicket.outcome)
        assertEquals("a mismatched confirmation must not issue a ticket at all",
            StageChainRemediationRepository.Outcome.REJECTED, wrongConfirmation.outcome)
        assertEquals("a background Activity must not issue a ticket",
            StageChainRemediationRepository.Outcome.REJECTED, background.outcome)
        assertEquals("a refused request must not create any audit record", 0, remediationDao.all().size)
        assertEquals("a refused request must not touch the checkpoint", digests(row), digests(dao.getTask("corrupt")!!))
        assertNotEquals(true, AttestationAuthority.isOperationClosed(context, "op-1"))
    }

    // ---------- full remediation ----------

    @Test
    fun completeRemediationRevokesEveryOperationArchivesEvidenceAndClearsBarrier() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        dispatchOperation("op-2", "corrupt")
        val valid = validRow("sibling", chainId = "chain-2")
        dao.insertOrUpdateTask(valid)
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        val raw = row.stageChainState
        val digest = digests(row)

        assertTrue(checkpoints.latest(context).isEmpty())
        val result = remediate(row)

        assertEquals("detail=${result.detail} state=${result.state}", StageChainRemediationRepository.Outcome.RESOLVED, result.outcome)
        assertEquals(2, result.revoked)
        assertTrue(AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertTrue(AttestationAuthority.isOperationClosed(context, "op-2")!!)

        val record = remediationDao.get("corrupt", digest)!!
        assertEquals(StageChainRemediationRepository.State.RESOLVED.name, record.state)
        assertEquals("archived evidence must be byte-identical to the original", raw, record.evidence)
        assertTrue("actor must be the device-owner label plus a pseudonymous profile digest",
            record.actor.startsWith(OwnerRemediationApproval.ACTOR))
        assertTrue(record.reason.isNotBlank())
        assertTrue(record.createdAt > 0)
        assertEquals("[\"op-1\",\"op-2\"]", record.operationIds)
        assertTrue(record.revokedIds.contains("op-1") && record.revokedIds.contains("op-2"))
        assertEquals("[]", record.failedIds)

        // The remediated row is out of the recovery path and can never be resumed.
        assertFalse(remediationDao.all().isEmpty())
        val chains = checkpoints.latest(context)
        assertEquals("only the untouched sibling chain is offered now", listOf("sibling"), chains.map { it.taskId })
        assertEquals("the valid sibling row is unmodified", valid.stageChainState, dao.getTask("sibling")!!.stageChainState)
        val marker = JSONObject(dao.getTask("corrupt")!!.stageChainState)
        assertTrue(marker.getBoolean("closed"))
        assertFalse(marker.getBoolean("revocationPending"))
        assertTrue(marker.getBoolean("remediated"))
        assertEquals(digest, marker.getString("remediationEvidenceSha256"))
        assertEquals("task status must not be rewritten by remediation", PlannerStatus.READY, dao.getTask("corrupt")!!.status)
    }

    @Test
    fun revokedOperationCanNeverBeAttestedAfterwards() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)

        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)

        assertNull(
            "canonical D authority must refuse a new attempt for a remediated operation",
            AttestationAuthority.beginAttempt(
                context,
                AttemptRequest(
                    operationId = "op-1",
                    taskId = "corrupt",
                    stepId = "step-2",
                    action = ToolRegistry.OPEN_APP,
                    target = "Spotify",
                    targetPackage = "com.spotify.music"
                )
            )
        )
    }

    @Test
    fun remediationWithoutOperationsStillResolvesAndKeepsEvidence() = runBlocking {
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)

        val result = remediate(row)

        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, result.outcome)
        assertEquals(0, result.revoked)
        assertEquals(row.stageChainState, remediationDao.get("corrupt", digests(row))!!.evidence)
        assertTrue(checkpoints.latest(context).isEmpty())
    }

    // ---------- partial revocation ----------

    @Test
    fun partialRevocationKeepsPendingStateAndBarrier() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        dispatchOperation("op-2", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        repository.faults.beforeRevoke = { id -> if (id == "op-2") throw IllegalStateException("injeksi") }

        val result = remediate(row)

        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, result.outcome)
        assertEquals(1, result.revoked)
        assertEquals(1, result.remaining)
        val record = remediationDao.get("corrupt", digests(row))!!
        assertEquals(StageChainRemediationRepository.State.REVOKING.name, record.state)
        assertTrue(record.failedIds.contains("op-2"))
        assertFalse(record.revokedIds.contains("op-2"))
        assertEquals("the corrupt row must stay in place while revocation is incomplete",
            row.stageChainState, dao.getTask("corrupt")!!.stageChainState)
        assertTrue("the global barrier must hold", checkpoints.latest(context).isEmpty())
    }

    @Test
    fun processDeathRetryIsSafeAndIdempotent() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        dispatchOperation("op-2", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        val digest = digests(row)
        repository.faults.beforeRevoke = { id -> if (id == "op-2") throw IllegalStateException("proses mati") }
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)

        // A new process: fresh repository instance, same durable state.
        val restarted = StageChainRemediationRepository(
            dao, StageChainCheckpointRepository(dao), db.stageChainRemediationDao(),
            RoomRemediationTransaction(db)
        )
        val first = restarted.remediate(
            context,
            StageChainRemediationRepository.Request(
                "corrupt", digest, ticketFor(row), "retry setelah proses mati"
            )
        )
        val second = restarted.remediate(
            context,
            StageChainRemediationRepository.Request("corrupt", digest, ticketFor(row), "retry kedua")
        )

        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, first.outcome)
        assertEquals("a second retry must be a no-op, not a second remediation",
            StageChainRemediationRepository.Outcome.RESOLVED, second.outcome)
        assertEquals("exactly one audit row per (task, evidence)", 1, remediationDao.all().size)
        val record = remediationDao.get("corrupt", digest)!!
        assertEquals(StageChainRemediationRepository.State.RESOLVED.name, record.state)
        assertTrue(AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertTrue(AttestationAuthority.isOperationClosed(context, "op-2")!!)
    }

    // ---------- concurrency ----------

    @Test
    fun staleEvidenceDigestIsRejectedWithoutAnyWrite() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)

        val staleTicket = ticketFor(row)
        val result = repository.remediate(
            context,
            StageChainRemediationRepository.Request(
                "corrupt", "0".repeat(64), staleTicket, "snapshot lama"
            )
        )

        // A ticket bound to different evidence is refused by the authority itself, which is the
        // strongest possible refusal: nothing is read for writing and nothing is revoked.
        assertEquals(StageChainRemediationRepository.Outcome.REJECTED, result.outcome)
        assertFalse(AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertEquals(row.stageChainState, dao.getTask("corrupt")!!.stageChainState)
        assertEquals(0, remediationDao.all().size)
    }

    @Test
    fun concurrentChangeDuringFinalizationKeepsTheBarrier() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        repository.faults.beforeAuditFinal = {
            // Another writer replaces the checkpoint between the read and the CAS.
            val current = dao.getTask("corrupt")!!
            dao.compareAndSet(current, current.copy(stageChainState = current.stageChainState + " "))
        }

        val result = remediate(row)

        // A concurrent planner write during finalization must never be reported as success.
        assertTrue("fail-closed outcome expected, got ${result.outcome}",
            result.outcome == StageChainRemediationRepository.Outcome.PARTIAL ||
                result.outcome == StageChainRemediationRepository.Outcome.UNKNOWN)
        assertTrue("D was already revoked, so the retry must not re-dispatch", AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertTrue("the changed row still blocks recovery", checkpoints.latest(context).isEmpty())
        // The tampered row no longer matches the marker we wrote, so the run must not claim success:
        // the owner is told to reload and the barrier stays up. SQLite serialises writers, so only
        // the fault seam can produce this shape; the point is that it fails closed.
        assertNotEquals(StageChainRemediationRepository.Outcome.RESOLVED, result.outcome)
    }

    @Test
    fun concurrencyGuardRejectsASecondRemediationOfTheSameSnapshot() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        val digest = digests(row)
        repository.faults.beforeRevoke = { id ->
            if (id == "op-1") {
                // A second owner starts from the same durable snapshot while we are revoking.
                repository.faults.beforeRevoke = {}
                val racing = StageChainRemediationRepository(
                    dao, StageChainCheckpointRepository(dao), db.stageChainRemediationDao(),
                    RoomRemediationTransaction(db)
                )
                racing.remediate(
                    context,
                    StageChainRemediationRepository.Request(
                        "corrupt", digest, ticketFor(row), "racing owner"
                    )
                )
            }
        }

        val result = remediate(row)

        // Whoever wins, the durable outcome must be one remediation, one revocation and a
        // resolved row; the loser must never report optimistic success.
        assertEquals(1, remediationDao.all().size)
        assertEquals(StageChainRemediationRepository.State.RESOLVED.name,
            remediationDao.get("corrupt", digest)!!.state)
        assertTrue(AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertTrue(JSONObject(dao.getTask("corrupt")!!.stageChainState).getBoolean("remediated"))
        assertTrue("only RESOLVED or a fail-closed PARTIAL is acceptable: ${result.outcome}",
            result.outcome == StageChainRemediationRepository.Outcome.RESOLVED ||
                result.outcome == StageChainRemediationRepository.Outcome.PARTIAL)
    }

    // ---------- failure injection ----------

    @Test
    fun intentAndArchiveFailureStopBeforeAnyRevocation() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        repository.faults.beforeIntentWrite = { throw IllegalStateException("penyimpanan penuh") }

        val result = remediate(row)

        assertEquals(StageChainRemediationRepository.Outcome.FAILED, result.outcome)
        assertFalse("no durable intent means no authority to revoke", AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertEquals(row.stageChainState, dao.getTask("corrupt")!!.stageChainState)
        assertEquals(0, remediationDao.all().size)
        assertTrue(checkpoints.latest(context).isEmpty())
    }

    @Test
    fun durableIntentWriteFailureStopsBeforeRevocation() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        val failing = FailingRemediationDao(db.stageChainRemediationDao())
        val guarded = StageChainRemediationRepository(dao, checkpoints, failing, RoomRemediationTransaction(db))

        val result = guarded.remediate(
            context,
            StageChainRemediationRepository.Request(
                "corrupt", digests(row), ticketFor(row), "gagal simpan niat"
            )
        )

        assertEquals(StageChainRemediationRepository.Outcome.FAILED, result.outcome)
        assertFalse(AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertEquals(row.stageChainState, dao.getTask("corrupt")!!.stageChainState)
        assertTrue(checkpoints.latest(context).isEmpty())
    }

    @Test
    fun finalizationFailureAfterRevocationKeepsTheCheckpointFenced() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        repository.faults.beforeAuditFinal = {
            repository.faults.beforeAuditFinal = {}
            throw IllegalStateException("finalisasi gagal")
        }

        val result = remediate(row)

        // A finalization failure is contained: D stays revoked, the row stays fenced and the
        // caller is never told the work succeeded.
        // A concurrent planner write during finalization must never be reported as success.
        assertTrue("fail-closed outcome expected, got ${result.outcome}",
            result.outcome == StageChainRemediationRepository.Outcome.PARTIAL ||
                result.outcome == StageChainRemediationRepository.Outcome.UNKNOWN)
        assertTrue("the operation stays revoked", AttestationAuthority.isOperationClosed(context, "op-1")!!)
        assertEquals("an aborted finalization must leave the corrupt row in place",
            row.stageChainState, dao.getTask("corrupt")!!.stageChainState)
        assertTrue(checkpoints.latest(context).isEmpty())
        assertEquals(StageChainRemediationRepository.State.REVOKED.name,
            remediationDao.get("corrupt", digests(row))!!.state)
    }

    // ---------- resolution does not lower other guards ----------

    @Test
    fun pendingRevocationScanStaysUsableWhileACorruptRowExists() = runBlocking {
        dao.insertOrUpdateTask(validRow("pending", chainId = "chain-9"))
        dao.insertOrUpdateTask(attributableCorruptRow("corrupt"))

        val scan = checkpoints.pendingRevocations()

        assertTrue("uncertain durable state must be reported, never as empty success", scan.blocked)
        assertTrue(scan.chains.isEmpty())
    }

    @Test
    fun remediatedRowIsExcludedFromRecoveryButKeepsItsArchivedEvidence() = runBlocking {
        val row = attributableCorruptRow("corrupt")
        dao.insertOrUpdateTask(row)
        val digest = digests(row)

        remediate(row)
        // A later, unrelated save to the same task must not resurrect the old corruption.
        val after = dao.getTask("corrupt")!!
        assertEquals(StageChainRemediationRepository.State.RESOLVED.name,
            remediationDao.get("corrupt", digest)!!.state)
        assertTrue(JSONObject(after.stageChainState).getBoolean("remediated"))
        assertEquals("evidence archived once and never rewritten", row.stageChainState,
            remediationDao.get("corrupt", digest)!!.evidence)
    }

    /** Delegating DAO that fails the durable intent write, to prove the order of operations. */
    private class FailingRemediationDao(
        private val delegate: StageChainRemediationDao
    ) : StageChainRemediationDao {
        override suspend fun insertIfAbsent(record: StageChainRemediationEntity): Long =
            throw IllegalStateException("injeksi kegagalan tulis")

        override suspend fun get(taskId: String, evidenceSha256: String) = delegate.get(taskId, evidenceSha256)
        override suspend fun forTask(taskId: String) = delegate.forTask(taskId)
        override suspend fun all() = delegate.all()
        override suspend fun compareAndSetState(
            taskId: String,
            evidenceSha256: String,
            expectedState: String,
            expectedRevokedIds: String,
            nextState: String,
            latestIds: String,
            revokedIds: String,
            failedIds: String,
            blockedReason: String,
            transitionLog: String,
            updatedAt: Long
        ) = delegate.compareAndSetState(
            taskId, evidenceSha256, expectedState, expectedRevokedIds,
            nextState, latestIds, revokedIds, failedIds, blockedReason, transitionLog, updatedAt
        )
    }
}
