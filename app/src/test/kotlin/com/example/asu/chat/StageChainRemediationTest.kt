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
    private val owner by lazy {
        org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
    }

    @org.junit.After
    fun closeOwner() { owner.close() }


    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var db: AppDatabase
    private lateinit var dao: PlannerDao
    private lateinit var remediationDao: StageChainRemediationDao
    private lateinit var checkpoints: StageChainCheckpointRepository
    private lateinit var repository: StageChainRemediationRepository
    @Test fun bindingConflictRollsBackNewStageAndPreservesPredecessor() = runBlocking {
        val prefs = com.example.asu.prefs.UserPrefs(context)
        val scope = requireNotNull(prefs.currentChatHistoryScope())
        val first = validRow("start", "c")
        val second = validRow("next", "c", 2)
        assertTrue(ManagedPlan.publish(db, context, first, scope))
        assertTrue(AttestationAuthority.bindNewTask(context, second, "foreign", "c"))
        assertFalse(ManagedPlan.publish(db, context, second, scope, first))
        reopen()
        assertEquals(first, dao.getTask(first.taskId))
        assertNull(dao.getTask(second.taskId))
        assertFalse(ManagedPlan.publish(db, context, second, scope))
        assertNull(dao.getTask(second.taskId))
        assertTrue(ManagedPlan.publish(db, context, validRow("third", "c", 2), scope, first))
        assertEquals(com.example.asu.planner.RETIRED_CHAIN, dao.getTask(first.taskId)!!.stageChainState)
        assertFalse(ManagedPlan.admitted(context, dao.getTask(first.taskId)!!))
    }

    @Test fun retirementSurvivesRestartAndLossOfLedger() = runBlocking {
        val row = validRow("retire")
        assertTrue(ManagedPlan.publish(db, context, row, com.example.asu.prefs.UserPrefs(context).currentChatHistoryScope()))
        assertTrue(checkpoints.clear(context, row.taskId))
        reopen()
        val retired = dao.getTask(row.taskId)!!
        assertEquals(com.example.asu.planner.RETIRED_CHAIN, retired.stageChainState)
        val blank = row.copy(stageChainState = "")
        assertFalse(ManagedPlan.admitted(context, blank))
        assertFalse(ManagedPlan.admitted(context, blank.copy(createdAt = row.createdAt + 1)))
        assertTrue(ManagedPlan.admitted(context, blank.copy(taskId = "independent")))
        AttestationAuthority.resetForTest(context)
        assertFalse(ManagedPlan.admitted(context, retired))
        assertEquals(PlannerStatus.BLOCKED, com.example.asu.planner.MultiStepPlanner(dao).resumeTask(row.taskId, context).status)
    }

    @Test fun profileSwitchAndMissingBindingBlockPlannerBeforeClaim() = runBlocking {
        val prefs = com.example.asu.prefs.UserPrefs(context)
        val scope = requireNotNull(prefs.currentChatHistoryScope())
        val row = validRow("managed")
        assertTrue(ManagedPlan.publish(db, context, row, scope))
        val memory = com.example.asu.memory.ActiveMemoryManager.fromDatabase(db)
        val planner = com.example.asu.planner.MultiStepPlanner(dao, memory)
        assertTrue(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
        assertEquals(PlannerStatus.BLOCKED, planner.resumeTask(row.taskId, context).status)
        assertEquals(PlannerStatus.BLOCKED, planner.executeQueuedPlan(row, context).status)
        assertTrue(com.example.asu.TaskUiActions.cancelPlannerTask(context, dao, row).contains("profil pemilik"))
        assertEquals(row, dao.getTask(row.taskId))
        assertTrue(prefs.selectChatHistoryProfile(scope.profileId))
        AttestationAuthority.resetForTest(context)
        assertEquals(PlannerStatus.BLOCKED, planner.resumeTask(row.taskId, context).status)
        assertEquals(row, dao.getTask(row.taskId))
    }
    @Test
    fun roomRollbackAfterDurableSealIsRetryable() = runBlocking {
        val row = attributableCorruptRow("rollback")
        insertOwned(row)
        dispatchOperation("first", row.taskId)
        val failCommit = object : RemediationTransaction {
            override suspend fun <T> run(block: suspend () -> T): T =
                RoomRemediationTransaction(db).run {
                    block()
                    error("interrupted after D commit")
                }
        }
        repository = StageChainRemediationRepository(dao, checkpoints, remediationDao, failCommit)
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)
        reopen()
        assertEquals(row, dao.getTask(row.taskId))
        assertEquals("REVOKED", remediationDao.all().single().state)
        assertEquals(digests(row), AttestationAuthority.binding(context, row)?.seal)
        assertTrue(repository.scan(context).recoveryBlocked)
        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
        assertFalse(repository.scan(context).recoveryBlocked)
    }

    @Test
    fun upgradeSixRetainsAttemptsWithoutAdoptingLegacyTasks() {
        val row = attributableCorruptRow("legacy")
        dispatchOperation("legacy-op", row.taskId)
        com.example.asu.policy.AttestationLedger(context).use { helper ->
            helper.writableDatabase.apply {
                execSQL("ALTER TABLE recovery_binding RENAME TO unused_fixture")
                version = 6
            }
        }
        com.example.asu.policy.AttestationLedger(context).use { helper ->
            assertEquals(7, helper.writableDatabase.version)
            assertEquals(setOf("legacy-op"), helper.operationIdsForTask(row.taskId))
            assertNull(AttestationAuthority.binding(context, row))
        }
    }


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


    private suspend fun insertOwned(row: PlannerEntity, chain: String = row.taskId) {
        val profile = requireNotNull(com.example.asu.prefs.UserPrefs(context).currentChatHistoryScope())
        dao.insertOrUpdateTask(row)
        assertTrue(AttestationAuthority.bindNewTask(context, row, profile.profileId, chain))
    }

    @Test
    fun disabledHistoryPreservesBoundOwnerButNeverAdoptsLegacy() = runBlocking {
        val prefs = com.example.asu.prefs.UserPrefs(context)
        val row = attributableCorruptRow("owned")
        insertOwned(row)
        val legacy = attributableCorruptRow("legacy")
        dao.insertOrUpdateTask(legacy)
        try {
            assertTrue(prefs.setChatHistoryContextPermission(false))
            assertNull(prefs.currentChatHistoryScope())
            assertEquals(StageChainRemediationRepository.Outcome.UNKNOWN, remediate(legacy).outcome)
            assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
            assertNull(prefs.currentChatHistoryScope())
            assertEquals(legacy, dao.getTask("legacy"))
            assertEquals(1, repository.scan(context).hidden)
        } finally { prefs.setChatHistoryContextPermission(true) }
    }

    @Test
    fun wrongProfileCannotListOrRevokeAndLateDispatchIsDenied() = runBlocking {
        val row = attributableCorruptRow("owner")
        insertOwned(row, "siblings")
        insertOwned(validRow("old", chainId = "siblings"))
        dispatchOperation("prior", row.taskId)
        val prefs = com.example.asu.prefs.UserPrefs(context)
        val original = prefs.recoveryScope()!!.profileId
        assertTrue(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
        assertTrue(repository.scan(context).candidates.isEmpty())
        assertEquals(StageChainRemediationRepository.Outcome.REJECTED, remediate(row).outcome)
        assertFalse(AttestationAuthority.isOperationClosed(context, "prior")!!)
        assertTrue(prefs.selectChatHistoryProfile(original))
        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
        reopen()
        assertTrue(checkpoints.latest(context).isEmpty())
        assertNull(AttestationAuthority.beginAttempt(context, AttemptRequest(
            operationId = "new", taskId = row.taskId, stepId = "s", action = ToolRegistry.OPEN_APP,
            target = "Spotify", targetPackage = "com.spotify.music")))
    }

    @Test
    fun repeatedBlockedAttemptsPreserveHistoryWithoutDuplicateLines() = runBlocking {
        val row = unreadableCorruptRow("repeat")
        insertOwned(row)
        assertEquals(StageChainRemediationRepository.Outcome.BLOCKED, remediate(row).outcome)
        val first = remediationDao.all().single()
        repeat(250) { assertEquals(StageChainRemediationRepository.Outcome.BLOCKED, remediate(row).outcome) }
        reopen()
        val last = remediationDao.all().single()
        assertEquals(first.transitionLog, last.transitionLog)
        assertEquals(first.evidence, last.evidence)
        assertTrue(last.updatedAt >= first.updatedAt)
    }

    private fun reopen() {
        db.close()
        db = AppDatabase.create(context, dbName, allowMainThreadQueries = true)
        dao = db.plannerDao()
        remediationDao = db.stageChainRemediationDao()
        checkpoints = StageChainCheckpointRepository(dao)
        repository = StageChainRemediationRepository(dao, checkpoints, remediationDao, RoomRemediationTransaction(db))
    }

    @Test
    fun reopenAcrossIntentPartialRevokedAndResolved() = runBlocking {
        val row = attributableCorruptRow("persist").copy(
            status = PlannerStatus.SUCCEEDED, stepsJson = """[{"outcomeEvidence":"preserved"}]"""
        )
        insertOwned(row)
        dispatchOperation("first", row.taskId)
        dispatchOperation("second", row.taskId)
        repository.faults.beforeTransitionRevoking = { error("interrupt") }
        assertTrue(runCatching { remediate(row) }.isFailure)
        reopen()
        assertEquals("INTENT", remediationDao.all().single().state)
        assertEquals(row, dao.getTask(row.taskId))
        repository.faults.beforeRevoke = { if (it == "second") error("interrupt") }
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)
        reopen()
        val partial = remediationDao.all().single()
        assertEquals("REVOKING", partial.state)
        assertEquals("""["first","second"]""", partial.latestIds)
        assertEquals("""["first"]""", partial.revokedIds)
        assertTrue(repository.scan(context).recoveryBlocked)
        repository.faults.beforeCommit = { error("rollback both writes") }
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)
        reopen()
        assertEquals("REVOKED", remediationDao.all().single().state)
        assertEquals(row, dao.getTask(row.taskId))
        com.example.asu.policy.AttestationLedger(context).use { ledger ->
            assertTrue(ledger.operationClosures(setOf("first", "second")).values.all { it.closed })
        }
        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
        val audit = remediationDao.all().single()
        reopen()
        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
        assertEquals(audit, remediationDao.all().single())
        assertEquals(row, dao.getTask(row.taskId)!!.copy(stageChainState = row.stageChainState))
        assertEquals(row.stageChainState, audit.evidence)
        assertFalse(repository.scan(context).recoveryBlocked)
    }

    @Test
    fun missingFenceAndMalformedInventoryNeverCountAsProof() = runBlocking {
        assertFalse(AttestationAuthority.operationClosures(context, setOf("missing"))!!.getValue("missing").closed)
        val row = attributableCorruptRow("missing")
        insertOwned(row)
        dispatchOperation("gone", row.taskId)
        repository.faults.beforeCommit = { error("interrupt") }
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)
        AttestationAuthority.resetForTest(context)
        reopen()
        assertEquals(StageChainRemediationRepository.Outcome.UNKNOWN, remediate(row).outcome)
        db.openHelper.writableDatabase.execSQL("UPDATE stage_chain_remediations SET latestIds = 'broken'")
        dispatchOperation("gone", row.taskId)
        assertEquals(StageChainRemediationRepository.Outcome.UNKNOWN, remediate(row).outcome)
        assertEquals(row, dao.getTask(row.taskId))
        assertFalse(AttestationAuthority.isOperationClosed(context, "gone")!!)
    }

    @Test
    fun sessionRotationBeforeCommitRollsBackRoomOnly() = runBlocking {
        val row = attributableCorruptRow("rotation")
        insertOwned(row)
        dispatchOperation("closed", row.taskId)
        repository.faults.beforeCommit = { assertTrue(com.example.asu.prefs.UserPrefs(context).rotateChatHistorySession()) }
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)
        assertTrue(AttestationAuthority.isOperationClosed(context, "closed")!!)
        assertEquals(row, dao.getTask(row.taskId))
        assertEquals("REVOKED", remediationDao.all().single().state)
    }

    @Test
    fun lateOperationPreventsCommitAndIsRecoveredOnRetry() = runBlocking {
        val row = attributableCorruptRow("late")
        insertOwned(row)
        repository.faults.beforeCommit = { dispatchOperation("late-id", row.taskId) }
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)
        reopen()
        assertEquals(row, dao.getTask(row.taskId))
        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
        assertEquals("""["late-id"]""", remediationDao.all().single().revokedIds)
    }

    @Test
    fun staleAuditCasCannotEraseInventoryAndInvalidMarkerIsUnknown() = runBlocking {
        val row = attributableCorruptRow("stale")
        insertOwned(row)
        repository.faults.beforeTransitionRevoking = { error("interrupt") }
        assertTrue(runCatching { remediate(row) }.isFailure)
        val intent = remediationDao.all().single()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("UPDATE stage_chain_remediations SET transitionLog = 'newer'")
        assertEquals(0, remediationDao.compareAndSetState(
            row.taskId, intent.evidenceSha256, intent.state, intent.revokedIds, intent.latestIds,
            intent.failedIds, intent.transitionLog, "REVOKING", "[]", "[]", "[]", "", "lost", 123L
        ))
        reopen()
        assertEquals("newer", remediationDao.all().single().transitionLog)
        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
        val marker = dao.getTask(row.taskId)!!
        val invalid = JSONObject(marker.stageChainState).put("closed", false).toString()
        assertEquals(1, dao.compareAndSet(marker, marker.copy(stageChainState = invalid)))
        assertEquals(StageChainRemediationRepository.Outcome.UNKNOWN, remediate(row).outcome)
    }

    @Test
    fun sharedOperationCannotRevokeAnotherTasksAttempt() = runBlocking {
        val row = attributableCorruptRow("mine")
        insertOwned(row)
        dispatchOperation("shared-op", row.taskId)
        dispatchOperation("shared-op", "other")
        assertEquals(StageChainRemediationRepository.Outcome.BLOCKED, remediate(row).outcome)
        assertFalse(AttestationAuthority.isOperationClosed(context, "shared-op")!!)
        assertEquals(row, dao.getTask(row.taskId))
    }

    private suspend fun race(same: Boolean) {
        // Two calls to the fixture constructor can straddle a millisecond.
        // D binds taskId + createdAt. Race identical persisted snapshots, not
        // two incarnations of the same identifier rejected during setup.
        val left = attributableCorruptRow("left")
        val rows = listOf(left, if (same) left.copy() else attributableCorruptRow("right"))
        assertEquals(if (same) 1 else 2, rows.distinct().size)
        rows.distinct().forEach {
            insertOwned(it)
            dispatchOperation("op-" + it.taskId, it.taskId)
        }
        val barrier = java.util.concurrent.CyclicBarrier(2)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val results = rows.map { row ->
                val repo = StageChainRemediationRepository(dao, checkpoints, remediationDao, RoomRemediationTransaction(db))
                repo.faults.beforeIntentWrite = { barrier.await(15, java.util.concurrent.TimeUnit.SECONDS) }
                val req = StageChainRemediationRepository.Request(row.taskId, digests(row), ticketFor(row), "race")
                pool.submit<StageChainRemediationRepository.Outcome> {
                    runBlocking { repo.remediate(context, req).outcome }
                }
            }.map { it.get(30, java.util.concurrent.TimeUnit.SECONDS) }
            assertTrue(results.toString(), results.any { it == StageChainRemediationRepository.Outcome.RESOLVED })
            assertTrue(results.toString(), results.all { it == StageChainRemediationRepository.Outcome.RESOLVED ||
                (same && it == StageChainRemediationRepository.Outcome.PARTIAL) })
            reopen()
            assertEquals(rows.distinct().size, remediationDao.all().size)
            remediationDao.all().forEach {
                assertEquals("RESOLVED", it.state)
                assertEquals(1, it.transitionLog.lines().count { line -> "RESOLVED" in line })
                assertTrue(AttestationAuthority.isOperationClosed(context, "op-" + it.taskId)!!)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun simultaneousSameSnapshot() = runBlocking { race(true) }
    @Test fun simultaneousIndependentTasks() = runBlocking { race(false) }

    @Test
    fun competingWriterBeforeFinalTransactionWinsWithoutLostUpdate() = runBlocking {
        val row = attributableCorruptRow("writer")
        val changed = row.copy(updatedAt = row.updatedAt + 1000)
        insertOwned(row)
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            repository.faults.beforeRevalidation = {
                val writer = pool.submit<Int> { runBlocking { dao.compareAndSet(row, changed) } }
                assertEquals(1, writer.get(10, java.util.concurrent.TimeUnit.SECONDS))
            }
            assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)
            reopen()
            assertEquals(changed, dao.getTask(row.taskId))
            assertEquals("REVOKED", remediationDao.all().single().state)
        } finally {
            pool.shutdownNow()
        }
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
            activity = (if (resumed) owner else owner.pause()).get(),
            // The UI passes the live scope; a test that omits it gets exactly that.
            scope = scope ?: com.example.asu.prefs.UserPrefs(context).recoveryScope()
        )
        return (issue as? OwnerRemediationApproval.Issue.Issued)?.ticket
    }

    // ---------- barrier before remediation ----------

    @Test
    fun corruptRowBlocksRecoveryBeforeRemediation() = runBlocking {
        insertOwned(validRow("chain-row", chainId = "chain-1"))
        insertOwned(attributableCorruptRow("corrupt"))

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
        insertOwned(attributableCorruptRow("corrupt"))

        val candidate = repository.scan(context).candidates.single()

        assertEquals(setOf("op-1", "op-2"), (candidate.discovery as StageChainRemediationRepository.Discovery.Found).ids)
        assertEquals(repository.sha256("{fake}"), repository.sha256("{fake}"))
        assertEquals(64, candidate.evidenceSha256.length)
    }

    @Test
    fun unreadableCheckpointKeepsRemediationBlocked() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = unreadableCorruptRow("corrupt")
        insertOwned(row)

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
        insertOwned(row)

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
        insertOwned(row)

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
        insertOwned(valid)
        val row = attributableCorruptRow("corrupt")
        insertOwned(row)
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
        insertOwned(row)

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
        insertOwned(row)

        val result = remediate(row)

        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, result.outcome)
        assertEquals(0, result.revoked)
        assertFalse(repository.scan(context).recoveryBlocked)
        assertEquals(StageChainRemediationRepository.Outcome.RESOLVED, remediate(row).outcome)
        assertEquals(row.stageChainState, remediationDao.get("corrupt", digests(row))!!.evidence)
        assertTrue(checkpoints.latest(context).isEmpty())
    }

    // ---------- partial revocation ----------

    @Test
    fun partialRevocationKeepsPendingStateAndBarrier() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        dispatchOperation("op-2", "corrupt")
        val row = attributableCorruptRow("corrupt")
        insertOwned(row)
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
        insertOwned(row)
        val digest = digests(row)
        repository.faults.beforeRevoke = { id -> if (id == "op-2") throw IllegalStateException("proses mati") }
        assertEquals(StageChainRemediationRepository.Outcome.PARTIAL, remediate(row).outcome)

        // Simulated interruption: fresh repository instance, same durable state.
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
        insertOwned(row)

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
        insertOwned(row)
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
        // A same-transaction mutation must abort both local writes.
        assertEquals(row, dao.getTask(row.taskId))
        assertEquals("REVOKED", remediationDao.all().single().state)
        assertNotEquals(StageChainRemediationRepository.Outcome.RESOLVED, result.outcome)
    }

    @Test
    fun concurrencyGuardRejectsASecondRemediationOfTheSameSnapshot() = runBlocking {
        dispatchOperation("op-1", "corrupt")
        val row = attributableCorruptRow("corrupt")
        insertOwned(row)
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
        insertOwned(row)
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
        insertOwned(row)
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
        insertOwned(row)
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
        insertOwned(validRow("pending", chainId = "chain-9"))
        insertOwned(attributableCorruptRow("corrupt"))

        val scan = checkpoints.pendingRevocations()

        assertTrue("uncertain durable state must be reported, never as empty success", scan.blocked)
        assertTrue(scan.chains.isEmpty())
    }

    @Test
    fun remediatedRowIsExcludedFromRecoveryButKeepsItsArchivedEvidence() = runBlocking {
        val row = attributableCorruptRow("corrupt")
        insertOwned(row)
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
            expectedLatestIds: String,
            expectedFailedIds: String,
            expectedLog: String,
            nextState: String,
            latestIds: String,
            revokedIds: String,
            failedIds: String,
            blockedReason: String,
            transitionLog: String,
            updatedAt: Long
        ) = delegate.compareAndSetState(
            taskId, evidenceSha256, expectedState, expectedRevokedIds, expectedLatestIds, expectedFailedIds, expectedLog,
            nextState, latestIds, revokedIds, failedIds, blockedReason, transitionLog, updatedAt
        )
    }
}
