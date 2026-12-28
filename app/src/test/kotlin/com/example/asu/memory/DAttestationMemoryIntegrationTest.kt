package com.example.asu.memory

import android.content.Context
import com.example.asu.core.DVerifiedExperienceRequest
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AttemptRequest
import com.example.asu.policy.AuthorizationGeneration
import com.example.asu.policy.ProofKind
import com.example.asu.policy.SingleActionProof
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.planner.PlanStep
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DAttestationMemoryIntegrationTest {
 @Test fun revokedAfterProjectionIsExcludedFromRecallAndPrompt() = runBlocking {
  val claim = AttestationAuthority.consume(context, issue().handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID)!!
  assertTrue(memory.saveDVerifiedExperience(context, claim, expected()))
  assertTrue(memory.retrieveRelevantContext("Spotify", 4).contains("Spotify"))
  assertFalse(memory.retrieveRelevantContext("cuaca besok", 4).contains("Spotify"))
  assertFalse(memory.retrieveForExport("Spotify", 4).contains("Spotify"))
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)
  AttestationAuthority.revoke(context, claim.operationId, "owner stop")
  val fresh = ActiveMemoryManager.fromDatabase(database, { true }, { historyScope })
  assertTrue(fresh.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  assertFalse(fresh.retrieveRelevantContext("Spotify", 4).contains("Spotify"))
 }
 private lateinit var context: Context
 private lateinit var memory: ActiveMemoryManager
 private lateinit var database: AppDatabase
 private lateinit var historyScope: com.example.asu.prefs.ChatHistoryScope
 @Before fun setUp() = runBlocking {
  context = RuntimeEnvironment.getApplication()
  AuthorizationGeneration.resetForTest()
  AttestationAuthority.resetForTest(context)
  AttestationAuthority.clock = System::currentTimeMillis
  val prefs = com.example.asu.prefs.UserPrefs(context)
  historyScope = prefs.currentChatHistoryScope() ?: error("profile/session scope unavailable")
  database = AppDatabase.getInstance(context)
  database.factDao().clearAllFacts()
  database.dVerifiedMemoryWriteDao().clearAllMemoryConsentSnapshots()
  memory = ActiveMemoryManager.fromDatabase(database, { true }, { historyScope })
  assertTrue(memory.setMemoryEnabled(true))
 }
 @After fun tearDown() {
  AttestationAuthority.resetForTest(context)
  AttestationAuthority.clock = System::currentTimeMillis
 }
 private suspend fun issue(
  taskId: String = "task-integration-1",
  operationId: String = "op-integration-1",
  registerMemoryConsent: Boolean = true
 ): com.example.asu.policy.GoalAttestation {
  val memoryConsentGeneration = memory.captureMemoryConsentGeneration()
  val live = AttestationAuthority.beginAttempt(context, AttemptRequest(
   operationId = operationId, taskId = taskId, stepId = "single-action",
   action = ToolRegistry.OPEN_APP, target = "Spotify", targetPackage = "com.spotify.music", grantId = null,
   authorizationGeneration = AuthorizationGeneration.snapshot(), profileId = historyScope.profileId,
   profileSessionId = historyScope.sessionId, profileGeneration = historyScope.generation, requiresPlayback = true
  )) ?: error("D refused valid attempt")
  if (registerMemoryConsent) {
   assertNotNull("Memory consent should be on for this fixture", memoryConsentGeneration)
   assertTrue(memory.registerDExperienceConsentSnapshot(live.attemptId, memoryConsentGeneration!!))
  }
  val proof = SingleActionProof(kind = ProofKind.PLAYBACK, attemptId = live.attemptId, operationId = live.operationId,
   action = live.action, target = live.target, targetPackage = "com.spotify.music", detail = "Orbit",
   verifiedAt = System.currentTimeMillis())
  return AttestationAuthority.issue(context, live, proof, "putar lagu Orbit di Spotify") ?: error("D refused proof")
 }
 private fun expected(taskId: String = "task-integration-1", operationId: String = "op-integration-1") = DVerifiedExperienceBinding(operationId, taskId, "single-action",
  ToolRegistry.OPEN_APP, "Spotify", "com.spotify.music", null, AuthorizationGeneration.snapshot(),
        historyScope.profileId, historyScope.sessionId, historyScope.generation,
        "com.spotify.music",
        AttestationAuthority.providerIdentityFor(context, "com.spotify.music").installTime,
        AttestationAuthority.providerIdentityFor(context, "com.spotify.music").version)
 @Test fun realDConsumeWritesOneIdempotentRoomExperience() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID)!!
  // Simulate process death after D.consume(): Room has not been written or acknowledged.
  assertEquals(1, memory.recoverDVerifiedExperienceOutbox(context))
  assertEquals(0, memory.recoverDVerifiedExperienceOutbox(context))
  val rows = memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY)
  assertEquals(1, rows.size)
  assertEquals(ActiveMemoryManager.Provenance.D_ATTESTED_ACTION, rows.single().source)
  assertEquals(ActiveMemoryManager.Verification.VERIFIED, rows.single().verificationStatus)
  val experiences = memory.listDVerifiedExperiences(
   providerPackage = "com.spotify.music",
   targetPackage = "com.spotify.music",
   action = ToolRegistry.OPEN_APP
  )
  assertEquals("D consume must project exactly one E record with the Room task fact", 1, experiences.size)
  assertEquals(ToolRegistry.OPEN_APP, experiences.single().action)
  assertEquals("Spotify", experiences.single().target)
  assertEquals("com.spotify.music", experiences.single().providerPackage)
  assertEquals("com.spotify.music", experiences.single().targetPackage)
  assertNull(AttestationAuthority.consume(context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID))
 }
 @Test fun consumedDClaimWithoutPreDispatchConsentSnapshotCannotWriteE() = runBlocking {
  val attestation = issue(registerMemoryConsent = false)
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid attestation")
  assertFalse(memory.saveDVerifiedExperience(context, claim, expected()))
  assertTrue(memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).isEmpty())
  assertTrue(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  assertNull(database.dVerifiedMemoryWriteDao().getMemoryConsentSnapshot(claim.attemptId))
 }

 @Test fun foreignOperationCannotWriteExperience() = runBlocking {
  val a = issue(); val claim = AttestationAuthority.consume(context, a.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID)!!
  assertFalse(memory.saveDVerifiedExperience(context, claim, expected().copy(operationId = "foreign")))
 }
 @Test fun untrustedConsumerCannotPublishExperience() = runBlocking {
  val a = issue(); val claim = AttestationAuthority.consume(context, a.handle, "untrusted-consumer")!!
  assertFalse(memory.saveDVerifiedExperience(context, claim, expected()))
 }

 @Test fun changedConversationSessionCannotReceiveAnOldClaim() = runBlocking {
  val a = issue()
  val claim = AttestationAuthority.consume(context, a.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID)!!
  val oldScope = expected()
  historyScope = historyScope.copy(sessionId = java.util.UUID.randomUUID().toString())
  assertFalse(memory.saveDVerifiedExperience(context, claim, oldScope))
  assertEquals(0, memory.recoverDVerifiedExperienceOutbox(context))
  assertTrue(memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).isEmpty())
 }


 @Test fun staleProviderVersionCannotPublishExperience() = runBlocking {
  val a = issue()
  val claim = AttestationAuthority.consume(context, a.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID)!!
  assertFalse(memory.saveDVerifiedExperience(context, claim, expected().copy(providerVersion = "stale-version")))
  assertEquals(1, memory.recoverDVerifiedExperienceOutbox(context))
  assertEquals(1, memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).size)
 }

 @Test fun cancelledConsumedClaimCannotPublishExperienceAfterUserStop() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E1 claim")

  assertTrue(AttestationAuthority.cancelWithProjectionBarrier(
   context, "op-integration-1", "late user stop"
  ))
  assertFalse(memory.saveDVerifiedExperience(context, claim, expected()))
  assertEquals(0, memory.recoverDVerifiedExperienceOutbox(context))
  assertTrue(memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).isEmpty())
 }

 @Test fun verifiedPlannerRoomTaskAllowsAttestedE1Projection() = runBlocking {
  val taskId = "task-succeeded-room-row"
  val operationId = "op-succeeded-room-row"
  val attestation = issue(taskId, operationId)
  val step = PlanStep(
   stepId = "single-action", description = "Open Spotify", action = ToolRegistry.OPEN_APP,
   target = "Spotify", status = PlannerStatus.SUCCEEDED
  )
  val succeeded = PlannerEntity(
   taskId = taskId, userGoal = "Open Spotify", status = PlannerStatus.SUCCEEDED,
   stepsJson = PlannerEntity.serializeSteps(listOf(step)), currentStepIndex = 1
  )
  database.plannerDao().insertOrUpdateTask(succeeded)
  val request = DVerifiedExperienceRequest(
   handle = attestation.handle,
   operationId = operationId,
   taskId = taskId,
   stepId = "single-action",
   action = ToolRegistry.OPEN_APP,
   target = "Spotify",
   targetPackage = "com.spotify.music",
   grantId = null,
   authorizationGeneration = AuthorizationGeneration.snapshot(),
   profileId = historyScope.profileId,
   profileSessionId = historyScope.sessionId,
   profileGeneration = historyScope.generation
  )

  assertTrue(memory.persistDVerifiedExperience(context, request))
  assertEquals(1, memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).size)
  assertEquals(0, memory.recoverDVerifiedExperienceOutbox(context))
 }

 @Test fun cancelledRoomPlannerRowCannotPublishPendingDExperienceAfterProcessRestartBoundary() = runBlocking {
  val taskId = "task-cancelled-room-row"
  val operationId = "op-cancelled-room-row"
  val attestation = issue(taskId, operationId)
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E1 claim")
  val step = PlanStep(
   stepId = "single-action", description = "Open Spotify", action = ToolRegistry.OPEN_APP,
   target = "Spotify", status = PlannerStatus.RUNNING
  )
  val running = PlannerEntity(
   taskId = claim.taskId, userGoal = "Open Spotify", status = PlannerStatus.RUNNING,
   stepsJson = PlannerEntity.serializeSteps(listOf(step)), currentStepIndex = 0
  )
  database.plannerDao().insertOrUpdateTask(running)
  assertEquals(1, database.plannerDao().compareAndSet(
   running, running.copy(status = PlannerStatus.CANCELLED)
  ))

  // Deliberately do not call D cancellation: the Room task row must independently
  // prevent an old pending outbox claim from being projected after restart/recovery.
  assertFalse(memory.saveDVerifiedExperience(context, claim, expected(taskId, operationId)))
  assertEquals(0, memory.recoverDVerifiedExperienceOutbox(context))
  assertTrue(memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).isEmpty())
 }

 @Test fun concurrentDProjectionAndCancellationAreLinearized() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E1 claim")
  val start = java.util.concurrent.CountDownLatch(1)
  val projection = async(Dispatchers.IO) {
   start.await()
   memory.saveDVerifiedExperience(context, claim, expected())
  }
  val cancellation = async(Dispatchers.IO) {
   start.await()
   AttestationAuthority.cancelWithProjectionBarrier(context, "op-integration-1", "concurrent user stop")
  }
  start.countDown()

  val projected = projection.await()
  assertTrue("D cancellation barrier must commit", cancellation.await())
  val rows = memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY)
  assertEquals(
   "Exactly one linearized outcome is allowed: committed E1 write or discarded projection",
   if (projected) 1 else 0,
   rows.size
  )
  assertEquals(0, memory.recoverDVerifiedExperienceOutbox(context))
 }

 @Test fun EReadIsProfileScopedAcrossSessionsAndIsolatedAcrossProfiles() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E claim")
  assertTrue(memory.saveDVerifiedExperience(context, claim, expected()))
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)

  val original = historyScope
  // E history survives a new conversation session for the same profile.
  historyScope = historyScope.copy(sessionId = java.util.UUID.randomUUID().toString())
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)
  // Switching profile must hide the previous profile's structured history.
  historyScope = historyScope.copy(profileId = java.util.UUID.randomUUID().toString())
  assertTrue(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  historyScope = original
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)
 }

 @Test fun EReadFailsClosedOnConsentRevocationAndClearRemovesBothRoomRows() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E claim")
  assertTrue(memory.saveDVerifiedExperience(context, claim, expected()))
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)

  assertTrue(memory.setMemoryEnabled(false))
  assertTrue("Revoked memory consent must hide E rows immediately",
   memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  assertTrue(memory.setMemoryEnabled(true))
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)

  assertEquals(1, memory.clearMemories())
  assertTrue(memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).isEmpty())
  assertTrue(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
 }

 @Test fun delayedEReadIsDiscardedAfterProfileSwitchAndConsentRevocation() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E claim")
  assertTrue(memory.saveDVerifiedExperience(context, claim, expected()))
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)

  val originalScope = historyScope
  memory.beforeDVerifiedExperienceReadRecheck = {
   historyScope = historyScope.copy(profileId = java.util.UUID.randomUUID().toString())
  }
  assertTrue("A delayed read from the former profile must be discarded",
   memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  historyScope = originalScope

  memory.beforeDVerifiedExperienceReadRecheck = {
   assertTrue(memory.setMemoryEnabled(false))
  }
  assertTrue("A delayed read after consent revocation must be discarded",
   memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  memory.beforeDVerifiedExperienceReadRecheck = {}
  assertTrue(memory.setMemoryEnabled(true))
  assertEquals(1, memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).size)
 }

 @Test fun pendingDWriteCannotCrossMemoryConsentOffOnGeneration() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E claim")

  memory.beforeDVerifiedExperienceWriteRecheck = {
   assertTrue(memory.setMemoryEnabled(false))
   assertTrue(memory.setMemoryEnabled(true))
  }
  assertFalse("A result started under the prior consent generation must not write after off/on",
   memory.saveDVerifiedExperience(context, claim, expected()))
  memory.beforeDVerifiedExperienceWriteRecheck = {}

  assertTrue(memory.getFactsByCategory(ActiveMemoryManager.Categories.TASK_MEMORY).isEmpty())
  assertTrue(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  assertNull("A stale write must not retain its one-shot consent snapshot",
   database.dVerifiedMemoryWriteDao().getMemoryConsentSnapshot(claim.attemptId))
 }

 @Test fun clearingMemoryInvalidatesAlreadyPendingDProjection() = runBlocking {
  val attestation = issue()
  val claim = AttestationAuthority.consume(
   context, attestation.handle, ActiveMemoryManager.D_ATTESTATION_CONSUMER_ID
  ) ?: error("D did not consume the valid E claim")
  assertEquals(0, memory.clearMemories())
  assertFalse("A D result pending before memory clear must not repopulate cleared memory",
   memory.saveDVerifiedExperience(context, claim, expected()))
  assertTrue(memory.getAllFacts().isEmpty())
  assertTrue(memory.listDVerifiedExperiences(action = ToolRegistry.OPEN_APP).isEmpty())
  assertNull(database.dVerifiedMemoryWriteDao().getMemoryConsentSnapshot(claim.attemptId))
 }

 @Test fun consentSnapshotRegistryExpiresAndIsBounded() = runBlocking {
  val dao = database.dVerifiedMemoryWriteDao()
  val generation = memory.captureMemoryConsentGeneration() ?: error("Consent should be active")
  val now = System.currentTimeMillis()
  assertTrue(dao.registerMemoryConsentSnapshot("attempt-expired", generation, now - 25L * 60L * 60L * 1000L))
  assertTrue(dao.registerMemoryConsentSnapshot("attempt-fresh", generation, now))
  assertNull("Expired pre-dispatch snapshots should be removed on next registration",
   dao.getMemoryConsentSnapshot("attempt-expired"))

  repeat(520) { index ->
   assertTrue(dao.registerMemoryConsentSnapshot("attempt-cap-$index", generation, now + index))
  }
  assertEquals(512, dao.countMemoryConsentSnapshots())
  assertNull("Oldest consent snapshot should be evicted first", dao.getMemoryConsentSnapshot("attempt-cap-0"))
  assertNotNull("Newest consent snapshot should remain", dao.getMemoryConsentSnapshot("attempt-cap-519"))
 }

 @Test fun structuredExperienceCapacityIsBoundedPerProfile() = runBlocking {
  val dao = database.dVerifiedMemoryWriteDao()
  val scope = historyScope
  val scopeDigest = java.security.MessageDigest.getInstance("SHA-256")
   .digest((scope.profileId + ":" + scope.sessionId + ":" + scope.generation).toByteArray(Charsets.UTF_8))
   .joinToString("") { "%02x".format(it) }.take(24)
  val profileDigest = java.security.MessageDigest.getInstance("SHA-256")
   .digest(scope.profileId.toByteArray(Charsets.UTF_8))
   .joinToString("") { "%02x".format(it) }.take(24)
  val generation = AuthorizationGeneration.snapshot().coerceAtLeast(1L)
  val memoryConsentGeneration = database.memoryControlDao().selectConsentState()!!.consentGeneration
  val base = System.currentTimeMillis()

  repeat(520) { index ->
   val suffix = index.toString(16).padStart(64, '0')
   val factKey = "e_capacity_$suffix"
   val fact = FactEntity(
    factKey = factKey, profileId = scope.profileId, factValue = "verified capacity fixture $index",
    timestamp = base + index, category = ActiveMemoryManager.Categories.TASK_MEMORY,
    source = ActiveMemoryManager.Provenance.D_ATTESTED_ACTION,
    verificationStatus = ActiveMemoryManager.Verification.VERIFIED, confidence = 0.9,
    updatedAt = base + index
   )
   val permit = DVerifiedMemoryWritePermitEntity(
    factKey = factKey, evidenceDigest = suffix, authorizationGeneration = generation,
    createdAt = base + index
   )
   val experience = DVerifiedActionExperienceEntity(
    factKey = factKey, profileDigest = profileDigest, scopeDigest = scopeDigest, action = ToolRegistry.OPEN_APP,
    targetSummary = "Capacity target $index", targetPackage = "com.spotify.music",
    providerPackage = "com.spotify.music", providerInstallTime = 1L, providerVersion = "1",
    authorizationGeneration = generation, evidenceDigest = suffix,
    verifiedAt = base + index, issuedAt = base + index,
    attestationExpiresAt = base + index + 10_000L, recordedAt = base + index
   )
   assertNotNull(dao.persistDVerifiedTaskMemory(
    fact, permit, experience, "capacity-fixture-task", memoryConsentGeneration
   ))
  }

  assertEquals(512, dao.countProfileExperiences(profileDigest))
  val oldestKey = "e_capacity_" + 0.toString(16).padStart(64, '0')
  val newestKey = "e_capacity_" + 519.toString(16).padStart(64, '0')
  assertNull(
   "Oldest experience fact must be evicted with its E projection",
   dao.getFactEntity(scope.profileId, oldestKey)
  )
  assertNull(dao.getExperienceEntity(oldestKey))
  assertNotNull("Newest experience fact must remain", dao.getFactEntity(scope.profileId, newestKey))
  assertNotNull(dao.getExperienceEntity(newestKey))
 }

 @Test fun rawRoomInsertCannotForgeAnEExperienceWithoutDPermit() {
  try {
   database.openHelper.writableDatabase.execSQL("""
    INSERT INTO d_verified_action_experiences (
     fact_key, profile_digest, scope_digest, action, target_summary, target_package,
     provider_package, provider_install_time, provider_version,
     authorization_generation, evidence_digest, verified_at, issued_at,
     attestation_expires_at, recorded_at
    ) VALUES (
     'forged', '111111111111111111111111', '000000000000000000000000', 'OPEN_APP', 'Spotify', 'com.spotify.music',
     'com.spotify.music', 1, '1', 1,
     'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
     100, 100, 200, 100
    )
   """.trimIndent())
   fail("E table must reject a row without the one-shot D permit")
  } catch (_: android.database.sqlite.SQLiteException) { }
 }

 @Test fun genericWriterCannotMintVerifiedTaskExperience() = runBlocking {
  try {
   memory.saveStructuredFact("task", "success", ActiveMemoryManager.Categories.TASK_MEMORY,
    ActiveMemoryManager.Provenance.D_ATTESTED_ACTION, ActiveMemoryManager.Verification.VERIFIED, 1.0)
   fail("generic API must reject D-attested task memory")
  } catch (_: IllegalArgumentException) { }
 }
}
