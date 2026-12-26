package com.example.asu.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.asu.core.TaskLifecycleStatus

/**
 * The only Room projection path for a consumed Stage D claim. The D permit protects
 * both the TASK_MEMORY fact and E's structured experience row in one transaction.
 */
@Dao
internal interface DVerifiedMemoryWriteDao {
    companion object {
        /** Mirrors the production digest so an owner/digest mismatch cannot pass silently. */
        internal fun profileDigestOf(profileId: String): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(profileId.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte) }
                .take(24)

        private const val MAX_E_EXPERIENCES_PER_PROFILE = 512
        private const val MAX_CONSENT_SNAPSHOTS = 512
        private const val CONSENT_SNAPSHOT_RETENTION_MS = 24L * 60L * 60L * 1000L
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPermitRow(permit: DVerifiedMemoryWritePermitEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFactRow(fact: FactEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertExperienceRow(experience: DVerifiedActionExperienceEntity): Long

    @Query("SELECT * FROM memory_facts WHERE profile_id = :profileId AND fact_key = :factKey LIMIT 1")
    suspend fun getFactEntity(profileId: String, factKey: String): FactEntity?

    @Query("SELECT * FROM d_verified_action_experiences WHERE fact_key = :factKey LIMIT 1")
    suspend fun getExperienceEntity(factKey: String): DVerifiedActionExperienceEntity?

    @Query("SELECT COUNT(*) FROM d_verified_action_experiences WHERE profile_digest = :profileDigest")
    suspend fun countProfileExperiences(profileDigest: String): Int

    /**
     * Evicts only D-owned TASK_MEMORY rows of [profileId]. Since v15 the same fact_key may
     * exist in other profiles, so deleting by key alone could destroy an unrelated row.
     */
    @Query("""
        DELETE FROM memory_facts
        WHERE profile_id = :profileId
          AND category = 'TASK_MEMORY'
          AND fact_key IN (
              SELECT fact_key FROM d_verified_action_experiences
              WHERE profile_digest = :profileDigest
              ORDER BY recorded_at ASC, fact_key ASC
              LIMIT :count
          )
    """)
    suspend fun evictOldestProfileExperiences(profileId: String, profileDigest: String, count: Int): Int

    @Query("SELECT * FROM memory_consent_snapshots WHERE attempt_id = :attemptId LIMIT 1")
    suspend fun getMemoryConsentSnapshot(attemptId: String): MemoryConsentSnapshotEntity?

    @Query("DELETE FROM memory_consent_snapshots WHERE attempt_id = :attemptId")
    suspend fun deleteMemoryConsentSnapshot(attemptId: String)

    @Query("DELETE FROM memory_consent_snapshots WHERE created_at < :cutoff")
    suspend fun deleteExpiredMemoryConsentSnapshots(cutoff: Long): Int

    @Query("""
        DELETE FROM memory_consent_snapshots
        WHERE attempt_id IN (
            SELECT attempt_id FROM memory_consent_snapshots
            ORDER BY created_at ASC, attempt_id ASC
            LIMIT :count
        )
    """)
    suspend fun evictOldestMemoryConsentSnapshots(count: Int): Int

    @Query("SELECT COUNT(*) FROM memory_consent_snapshots")
    suspend fun countMemoryConsentSnapshots(): Int

    @Query("UPDATE active_memory_control SET consent_generation = CASE WHEN consent_generation < 9223372036854775807 THEN consent_generation + 1 ELSE 1 END, updated_at = :now WHERE id = 1")
    suspend fun rotateConsentGenerationForClear(now: Long): Int

    @Query("DELETE FROM memory_facts")
    suspend fun deleteAllMemoryFactRows(): Int

    @Query("DELETE FROM memory_facts WHERE profile_id = :profileId")
    suspend fun deleteProfileMemoryFactRows(profileId: String): Int

    @Query("DELETE FROM d_verified_action_experiences WHERE profile_digest = :profileDigest")
    suspend fun deleteProfileExperienceRows(profileDigest: String): Int

    /**
     * Clear only [profileId]'s memory. Consent generation rotates so any in-flight D
     * projection is invalidated; other profiles' rows and their permits are untouched.
     */
    @Transaction
    suspend fun clearProfileMemoryDataAndRevokePending(profileId: String, profileDigest: String, now: Long): Int {
        if (profileId.isBlank() || !profileDigest.matches(Regex("[0-9a-f]{24}"))) return 0
        rotateConsentGenerationForClear(now)
        val removed = deleteProfileMemoryFactRows(profileId)
        deleteProfileExperienceRows(profileDigest)
        return removed
    }

    @Query("DELETE FROM d_verified_action_experiences")
    suspend fun deleteAllExperienceRows()

    @Query("DELETE FROM d_verified_memory_write_permits")
    suspend fun deleteAllDWritePermits()

    @Transaction
    suspend fun clearAllMemoryDataAndRevokePending(now: Long): Int {
        rotateConsentGenerationForClear(now)
        val removed = deleteAllMemoryFactRows()
        // Keep explicit deletes as defensive cleanup if a historical trigger was absent.
        deleteAllExperienceRows()
        clearAllMemoryConsentSnapshots()
        deleteAllDWritePermits()
        return removed
    }

    @Query("DELETE FROM memory_consent_snapshots")
    suspend fun clearAllMemoryConsentSnapshots()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMemoryConsentSnapshot(snapshot: MemoryConsentSnapshotEntity): Long

    @Transaction
    suspend fun registerMemoryConsentSnapshot(
        attemptId: String, consentGeneration: Long, createdAt: Long
    ): Boolean {
        if (attemptId.isBlank() || consentGeneration <= 0L || activeMemoryEnabledForWrite() != 1) return false
        val current = selectMemoryConsentState() ?: return false
        if (!current.enabled || current.consentGeneration != consentGeneration) return false
        val existing = getMemoryConsentSnapshot(attemptId)
        if (existing != null) return existing.consentGeneration == consentGeneration
        deleteExpiredMemoryConsentSnapshots(createdAt - CONSENT_SNAPSHOT_RETENTION_MS)
        val excess = (countMemoryConsentSnapshots() - MAX_CONSENT_SNAPSHOTS + 1).coerceAtLeast(0)
        if (excess > 0) evictOldestMemoryConsentSnapshots(excess)
        return insertMemoryConsentSnapshot(
            MemoryConsentSnapshotEntity(attemptId, consentGeneration, createdAt)
        ) != -1L
    }

    @Query("SELECT consent_generation FROM active_memory_control WHERE id = 1 AND enabled = 1")
    suspend fun activeMemoryConsentGeneration(): Long?

    @Query("SELECT enabled, consent_generation FROM active_memory_control WHERE id = 1")
    suspend fun selectMemoryConsentState(): ActiveMemoryConsentState?

    @Query("DELETE FROM d_verified_memory_write_permits WHERE fact_key = :factKey")
    suspend fun deletePermit(factKey: String)

    @Query("SELECT COALESCE((SELECT enabled FROM active_memory_control WHERE id = 1), 0)")
    suspend fun activeMemoryEnabledForWrite(): Int

    /** Existing planner row is the durable cancellation/terminal authority, not a second ledger. */
    @Query("SELECT status FROM planner_tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun plannerTaskStatusForWrite(taskId: String): String?

    @Query("""
        SELECT * FROM d_verified_action_experiences
        WHERE profile_digest = :profileDigest
          AND authorization_generation = :authorizationGeneration
          AND (:providerPackage IS NULL OR provider_package = :providerPackage)
          AND (:providerInstallTime IS NULL OR provider_install_time = :providerInstallTime)
          AND (:providerVersion IS NULL OR provider_version = :providerVersion)
          AND (:action IS NULL OR action = :action)
          AND (:targetPackage IS NULL OR target_package = :targetPackage)
        ORDER BY verified_at DESC
        LIMIT :limit
    """)
    suspend fun selectProfileExperiences(
        profileDigest: String,
        authorizationGeneration: Long,
        providerPackage: String?,
        providerInstallTime: Long?,
        providerVersion: String?,
        action: String?,
        targetPackage: String?,
        limit: Int
    ): List<DVerifiedActionExperienceEntity>

    @Transaction
    suspend fun listProfileExperiences(
        profileDigest: String,
        authorizationGeneration: Long,
        providerPackage: String?,
        providerInstallTime: Long?,
        providerVersion: String?,
        action: String?,
        targetPackage: String?,
        limit: Int,
        consentGeneration: Long
    ): List<DVerifiedActionExperienceEntity> {
        val state = selectMemoryConsentState()
        if (state?.enabled != true || state.consentGeneration != consentGeneration ||
            authorizationGeneration <= 0L || consentGeneration <= 0L
        ) return emptyList()
        return selectProfileExperiences(
            profileDigest, authorizationGeneration, providerPackage, providerInstallTime,
            providerVersion, action, targetPackage, limit.coerceIn(1, 20)
        )
    }

    @Transaction
    suspend fun persistDVerifiedTaskMemory(
        fact: FactEntity,
        permit: DVerifiedMemoryWritePermitEntity,
        experience: DVerifiedActionExperienceEntity,
        taskId: String,
        memoryConsentGeneration: Long
    ): FactEntity? {
        val profileId = fact.profileId
        require(!profileId.isNullOrBlank() && fact.category == ActiveMemoryManager.Categories.TASK_MEMORY)
        require(profileDigestOf(profileId) == experience.profileDigest) {
            "Task-memory owner does not match the projected profile digest"
        }
        require(fact.source == ActiveMemoryManager.Provenance.D_ATTESTED_ACTION)
        require(fact.verificationStatus == ActiveMemoryManager.Verification.VERIFIED)
        require(permit.factKey == fact.factKey && experience.factKey == fact.factKey)
        require(permit.evidenceDigest.matches(Regex("[0-9a-f]{64}")))
        require(experience.evidenceDigest == permit.evidenceDigest)
        require(experience.authorizationGeneration == permit.authorizationGeneration)
        require(experience.authorizationGeneration > 0L && permit.createdAt > 0L)
        require(experience.profileDigest.matches(Regex("[0-9a-f]{24}")) &&
            experience.scopeDigest.matches(Regex("[0-9a-f]{24}")))
        require(experience.action.isNotBlank() && experience.action.length <= 64)
        require(experience.targetSummary.isNotBlank() && experience.targetSummary.length <= 160)
        require(experience.verifiedAt in 0L..experience.issuedAt &&
            experience.issuedAt < experience.attestationExpiresAt)
        require(experience.recordedAt > 0L)
        val consentState = selectMemoryConsentState()
        if (consentState?.enabled != true ||
            consentState.consentGeneration != memoryConsentGeneration ||
            memoryConsentGeneration <= 0L
        ) return null
        require(taskId.isNotBlank())

        // Retry after Room commit but before D acknowledgement is idempotent.
        val existing = getFactEntity(profileId, fact.factKey)
        if (existing != null) {
            check(existing.category == fact.category &&
                existing.source == fact.source &&
                existing.verificationStatus == fact.verificationStatus &&
                existing.factValue == fact.factValue
            ) { "Conflicting task-memory key" }
            val priorExperience = getExperienceEntity(fact.factKey)
            if (priorExperience == null) {
                // Backfill only from a freshly consumed D claim after an older process died mid-outbox.
                insertPermitRow(permit)
                try {
                    val excess = (countProfileExperiences(experience.profileDigest) - MAX_E_EXPERIENCES_PER_PROFILE + 1)
                        .coerceAtLeast(0)
                    if (excess > 0) evictOldestProfileExperiences(profileId, experience.profileDigest, excess)
                    insertExperienceRow(experience)
                } finally {
                    deletePermit(fact.factKey)
                }
            } else {
                check(
                    priorExperience.profileDigest == experience.profileDigest &&
                    priorExperience.scopeDigest == experience.scopeDigest &&
                    priorExperience.action == experience.action &&
                    priorExperience.targetSummary == experience.targetSummary &&
                    priorExperience.targetPackage == experience.targetPackage &&
                    priorExperience.providerPackage == experience.providerPackage &&
                    priorExperience.providerInstallTime == experience.providerInstallTime &&
                    priorExperience.providerVersion == experience.providerVersion &&
                    priorExperience.authorizationGeneration == experience.authorizationGeneration &&
                    priorExperience.evidenceDigest == experience.evidenceDigest &&
                    priorExperience.verifiedAt == experience.verifiedAt &&
                    priorExperience.issuedAt == experience.issuedAt &&
                    priorExperience.attestationExpiresAt == experience.attestationExpiresAt
                ) { "Conflicting E projection for D-attested fact" }
            }
            return existing
        }

        // Existing planner rows must be SUCCEEDED before the first projection.
        val taskStatus = plannerTaskStatusForWrite(taskId)
        if (taskStatus != null && taskStatus != TaskLifecycleStatus.SUCCEEDED) return null

        insertPermitRow(permit)
        try {
            // Keep structured experience bounded per profile scope. Eviction and
            // new row insertion share this transaction and sort ties deterministically.
            val excess = (countProfileExperiences(experience.profileDigest) - MAX_E_EXPERIENCES_PER_PROFILE + 1)
                .coerceAtLeast(0)
            if (excess > 0) evictOldestProfileExperiences(profileId, experience.profileDigest, excess)
            // E insertion is checked against this permit. The following fact insert
            // consumes it via the existing AFTER INSERT trigger; any failure rolls back both.
            insertExperienceRow(experience)
            val id = insertFactRow(fact)
            val stored = getFactEntity(profileId, fact.factKey)
                ?: error("D-attested task-memory row was not persisted")
            val storedExperience = getExperienceEntity(fact.factKey)
                ?: error("D-attested E experience row was not persisted")
            check(stored.category == ActiveMemoryManager.Categories.TASK_MEMORY &&
                stored.source == ActiveMemoryManager.Provenance.D_ATTESTED_ACTION &&
                stored.verificationStatus == ActiveMemoryManager.Verification.VERIFIED &&
                stored.factValue == fact.factValue
            ) { "D-attested task-memory read-back mismatch" }
            check(storedExperience.evidenceDigest == experience.evidenceDigest &&
                storedExperience.profileDigest == experience.profileDigest &&
                storedExperience.scopeDigest == experience.scopeDigest &&
                storedExperience.authorizationGeneration == experience.authorizationGeneration
            ) { "D-attested E read-back mismatch" }
            return stored.copy(id = id)
        } finally {
            deletePermit(fact.factKey)
        }
    }
}
