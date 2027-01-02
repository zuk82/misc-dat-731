package com.example.asu.memory

import android.content.Context
import com.example.asu.core.ActiveMemoryContext
import com.example.asu.core.DVerifiedExperienceRequest
import com.example.asu.core.MemoryCategories
import com.example.asu.core.MemoryFactSummary
import com.example.asu.core.MemoryProvenance
import com.example.asu.core.MemoryVerification
import com.example.asu.policy.Redactor
import com.example.asu.policy.ConsumedAttestation
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AuthorizationGeneration
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Manajer Memori Aktif (Active Memory) aSu.
 * Bertanggung jawab atas:
 * 1. Pemisahan kategori (PREFERENCE, DECISION, TASK_MEMORY, FACT).
 * 2. Pelacakan asal usul informasi (USER_STATED, ACTION_OBSERVED, INFERENCE) dan verifikasi (VERIFIED, UNVERIFIED, SUPERSEDED, REFUTED).
 * 3. Sanitasi rahasia (Redactor) sebelum persistensi.
 * 4. Pencegahan duplikasi data identik dan penanganan superseding.
 * 5. Pengambilan memori kontekstual yang relevan sebelum interaksi AI / perencana.
 */

/** Exact D/E1 operation identity required to publish verified task experience. */
internal data class DVerifiedExperienceBinding(
 val operationId: String, val taskId: String, val stepId: String,
 val action: String, val target: String, val targetPackage: String?,
 val grantId: String?, val authorizationGeneration: Long,
 val profileId: String?, val conversationSessionId: String?, val profileGeneration: Long,
 val providerPackage: String?, val providerInstallTime: Long?, val providerVersion: String?
)

class ActiveMemoryManager internal constructor(
    private val factDao: FactDao,
    private val chatDao: ChatDao? = null,
    private val memoryEnabled: () -> Boolean = { true },
    private val memoryControlDao: MemoryControlDao? = null,
    private val currentHistoryScope: () -> com.example.asu.prefs.ChatHistoryScope? = { null },
    private val dVerifiedMemoryWriteDao: DVerifiedMemoryWriteDao? = null
) : ActiveMemoryContext {

    /** Deterministic race seam used by tests between the Room read and its final validity check. */
    internal var beforeDVerifiedExperienceReadRecheck: suspend () -> Unit = {}
    /** Deterministic race seam for revocation between snapshot validation and Room transaction. */
    internal var beforeDVerifiedExperienceWriteRecheck: suspend () -> Unit = {}
    /** Deterministic race seam between the context reads and the final scope recheck. */
    internal var duringContextRetrieval: suspend () -> Unit = {}

    override suspend fun captureMemoryConsentGeneration(): Long? = withContext(Dispatchers.IO) {
        if (!memoryEnabled()) return@withContext null
        val state = memoryControlDao?.selectConsentState() ?: return@withContext null
        state.consentGeneration.takeIf { state.enabled && it > 0L }
    }

    override suspend fun registerDExperienceConsentSnapshot(attemptId: String, generation: Long): Boolean =
        withContext(Dispatchers.IO) {
            if (!memoryEnabled() || attemptId.isBlank() || generation <= 0L) return@withContext false
            dVerifiedMemoryWriteDao?.registerMemoryConsentSnapshot(
                attemptId = attemptId,
                consentGeneration = generation,
                createdAt = System.currentTimeMillis()
            ) ?: false
        }

    private suspend fun memoryPermitted(): Boolean = try {
        memoryEnabled() && (memoryControlDao?.isEnabled() ?: true)
    } catch (_: Exception) {
        false
    }

    object Categories {
        const val PREFERENCE = MemoryCategories.PREFERENCE
        const val DECISION = MemoryCategories.DECISION
        const val TASK_MEMORY = MemoryCategories.TASK_MEMORY
        const val FACT = MemoryCategories.FACT
    }

    object Provenance {
        const val USER_STATED = MemoryProvenance.USER_STATED
        const val ACTION_OBSERVED = MemoryProvenance.ACTION_OBSERVED
        const val D_ATTESTED_ACTION = MemoryProvenance.D_ATTESTED_ACTION
        const val INFERENCE = MemoryProvenance.INFERENCE
        const val LEGACY_UNVERIFIED = MemoryProvenance.LEGACY_UNVERIFIED
    }

    object Verification {
        const val VERIFIED = MemoryVerification.VERIFIED
        const val UNVERIFIED = MemoryVerification.UNVERIFIED
        const val SUPERSEDED = MemoryVerification.SUPERSEDED
        const val REFUTED = MemoryVerification.REFUTED
    }

    /**
     * Durable owner for new memory. Absence fails closed: a row without a verifiable
     * profile must never be written, because a profile-less row would read as global.
     */
    private fun activeProfileId(): String? =
        currentHistoryScope()?.profileId?.takeIf { it.isNotBlank() }

    private fun requireActiveProfileId(): String =
        requireNotNull(activeProfileId()) { "Active profile identity unavailable" }

    private fun profileDigestOf(profileId: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(profileId.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }.take(24)

    private suspend fun saveFact(
        key: String,
        value: String,
        category: String = Categories.FACT,
        source: String = Provenance.USER_STATED,
        verificationStatus: String = Verification.VERIFIED,
        confidence: Double = 1.0
    ): FactEntity = withContext(Dispatchers.IO) {
        check(memoryPermitted()) { "Active memory is disabled" }
        val profileId = requireActiveProfileId()
        val safeKey = Redactor.redact(key.trim())
        val safeValue = Redactor.redact(value.trim())

        require(safeKey.isNotBlank() && safeKey.length <= 160) { "Invalid memory key" }
        require(safeValue.isNotBlank() && safeValue.length <= MAX_FACT_VALUE_CHARS) { "Invalid memory value" }
        require(category in ALLOWED_CATEGORIES) { "Unsupported memory category" }
        require(source in ALLOWED_PROVENANCE) { "Unsupported memory provenance" }
        require(verificationStatus in ALLOWED_VERIFICATION) { "Unsupported verification status" }
        require(confidence.isFinite() && confidence in 0.0..1.0) { "Invalid memory confidence" }
        require(category != Categories.TASK_MEMORY ||
            (source == Provenance.D_ATTESTED_ACTION && verificationStatus == Verification.VERIFIED)
        ) { "Task memory requires a verified action outcome" }

        val now = System.currentTimeMillis()
        val saved = factDao.upsertMergedFact(
            FactEntity(
                factKey = safeKey,
                profileId = profileId,
                factValue = safeValue,
                timestamp = now,
                category = category,
                source = source,
                verificationStatus = verificationStatus,
                confidence = confidence,
                updatedAt = now
            )
        )
        return@withContext saved
    }

    suspend fun savePreference(key: String, value: String): FactEntity {
        return saveFact(
            key = key,
            value = value,
            category = Categories.PREFERENCE,
            source = Provenance.USER_STATED,
            verificationStatus = Verification.VERIFIED
        )
    }

    suspend fun saveDecision(key: String, value: String): FactEntity {
        return saveFact(
            key = key,
            value = value,
            category = Categories.DECISION,
            source = Provenance.USER_STATED,
            verificationStatus = Verification.VERIFIED
        )
    }

    suspend fun getFact(key: String): String? = withContext(Dispatchers.IO) {
        val profileId = activeProfileId() ?: return@withContext null
        val safeKey = Redactor.redact(key.trim())
        factDao.getFact(profileId, safeKey)
    }

    suspend fun deleteFact(key: String) = withContext(Dispatchers.IO) {
        val profileId = activeProfileId() ?: return@withContext
        val safeKey = Redactor.redact(key.trim())
        factDao.deleteFact(profileId, safeKey)
    }

    override suspend fun deleteMemory(key: String): Boolean = withContext(Dispatchers.IO) {
        val profileId = activeProfileId() ?: return@withContext false
        val safeKey = Redactor.redact(key.trim())
        if (safeKey.isBlank()) return@withContext false
        factDao.deleteFactAndCount(profileId, safeKey) > 0
    }

    override suspend fun clearMemories(): Int = withContext(Dispatchers.IO) {
        val profileId = activeProfileId() ?: return@withContext 0
        clearProfileMemory(profileId)
    }

    /**
     * Clear the memory of an exact [expectedScope] — the owner a UI rendered earlier.
     * Returns null when that scope is no longer current, so a stale page can never clear
     * whichever profile happens to be active now.
     */
    suspend fun clearMemoriesForScope(expectedScope: com.example.asu.prefs.ChatHistoryScope): Int? =
        withContext(Dispatchers.IO) {
            if (currentHistoryScope() != expectedScope) return@withContext null
            clearProfileMemory(expectedScope.profileId)
        }

    /**
     * Delete one key for an exact [expectedScope]. Returns null when that scope is stale and
     * the affected row count otherwise (0 means the row was already gone).
     */
    suspend fun deleteMemoryForScope(
        expectedScope: com.example.asu.prefs.ChatHistoryScope,
        key: String
    ): Int? = withContext(Dispatchers.IO) {
        if (currentHistoryScope() != expectedScope) return@withContext null
        val safeKey = Redactor.redact(key.trim())
        if (safeKey.isBlank()) return@withContext 0
        factDao.deleteFactAndCount(expectedScope.profileId, safeKey)
    }

    /** Read-only listing for one explicit owner; never resolves the active profile. */
    suspend fun getFactsForScope(profileId: String, limit: Int): List<FactEntity> =
        withContext(Dispatchers.IO) {
            if (profileId.isBlank()) return@withContext emptyList()
            factDao.getAllFacts(profileId, limit.coerceAtLeast(0))
        }

    private suspend fun clearProfileMemory(profileId: String): Int {
        val now = System.currentTimeMillis()
        val profileDigest = profileDigestOf(profileId)
        return dVerifiedMemoryWriteDao?.clearProfileMemoryDataAndRevokePending(profileId, profileDigest, now)
            ?: factDao.clearProfileFactsAndRevoke(profileId, profileDigest, now)
    }

    override suspend fun retrieveRelevantContext(query: String, limit: Int) =
        contextFor(query,limit,export=false)

    override suspend fun retrieveForExport(query: String, limit: Int) =
        contextFor(query,limit,export=true)

    private suspend fun contextFor(query: String, limit: Int, export: Boolean): String = withContext(Dispatchers.IO) {
        if (limit <= 0 || !memoryPermitted()) return@withContext ""
        val consent = memoryControlDao?.selectConsentState()
        if (consent != null && !consent.enabled) return@withContext ""
        val generation = AuthorizationGeneration.snapshot()
        // One immutable snapshot establishes the owner for this entire retrieval. Reading
        // the scope twice would let a profile switch mix two owners in one result.
        val activeScope = currentHistoryScope()?.takeIf { it.profileId.isNotBlank() }
            ?: return@withContext ""
        val profileId = activeScope.profileId
        val cleanQuery = query.trim().lowercase(Locale.ROOT)
        val sb = StringBuilder()

        // Jangan masukkan fakta yang belum terverifikasi atau berkeyakinan rendah
        // ke konteks model tanpa penanda yang jelas.
        val taskMemoryPrefix = run {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest((activeScope.profileId + ":" + activeScope.sessionId + ":" + activeScope.generation).toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte) }.take(24)
            "verified_action_${digest}_"
        }
        fun isContextEligible(fact: FactEntity): Boolean =
            (fact.category != Categories.TASK_MEMORY ||
                (fact.source == Provenance.D_ATTESTED_ACTION && taskMemoryPrefix != null &&
                    fact.factKey.startsWith(taskMemoryPrefix))) &&
                fact.confidence >= MIN_CONTEXT_CONFIDENCE &&
                fact.verificationStatus == Verification.VERIFIED

        fun words(text: String) = Regex("""[\p{L}\p{N}_]+""").findAll(text.lowercase(Locale.ROOT))
            .map { it.value }.filter { it.length > 2 && it !in QUERY_STOP_WORDS }.toSet()
        val queryTokens = words(cleanQuery).take(32).toSet()
        fun relevant(text: String) = words(text).any(queryTokens::contains)
        val preferences = factDao.getFactsByCategory(profileId, Categories.PREFERENCE)
            .filter(::isContextEligible)
            .filter { it.factKey in setOf("gaya","bahasa","gaya_bahasa") || relevant(it.factKey) }
            .take(5)

        // D/E1 authorizes local recall and owner inspection, not provider export.
        val pendingMemories = if (export) emptyList() else factDao.getFactsByCategory(profileId, Categories.TASK_MEMORY)
            .filter(::isContextEligible)

        val matchingFacts = mutableMapOf<String, FactEntity>()

        for (token in queryTokens) {
            val results = factDao.searchFacts(profileId, token, limit)
            for (fact in results) {
                if (isContextEligible(fact) && fact.category == Categories.FACT &&
                    (relevant(fact.factKey) || relevant(fact.factValue))) {
                    matchingFacts[fact.factKey] = fact
                }
            }
            if (matchingFacts.size >= limit) break
        }

        duringContextRetrieval()
        // A profile/session switch or history reset invalidates everything read above.
        if (currentHistoryScope() != activeScope) return@withContext ""

        val now = System.currentTimeMillis()
        val taskMemories = mutableListOf<FactEntity>()
        for (fact in pendingMemories) {
            val row = dVerifiedMemoryWriteDao?.getExperienceEntity(fact.factKey) ?: continue
            val target = row.targetSummary.trim().lowercase(Locale.ROOT)
            if (target.isNotEmpty() && Regex("""(?<![\p{L}\p{N}_])${Regex.escape(target)}(?![\p{L}\p{N}_])""")
                .containsMatchIn(cleanQuery) && row.verifiedAt in (now-30L*86_400_000)..now &&
                trusted(row, profileId) && fact.factValue ==
                Redactor.redact("Tujuan tindakan ${row.action} pada ${row.targetSummary} diverifikasi.")) {
                taskMemories += fact
                if (taskMemories.size == 3) break
            }
        }
        if (preferences.isEmpty() && taskMemories.isEmpty() && matchingFacts.isEmpty()) {
            return@withContext ""
        }

        sb.append("[MEMORI AKTIF aSu]\n")

        if (preferences.isNotEmpty()) {
            sb.append("• PREFERENSI PENGGUNA:\n")
            preferences.forEach { pref ->
                sb.append("  - ${pref.factKey}: ${pref.factValue}\n")
            }
        }

        if (matchingFacts.isNotEmpty()) {
            sb.append("• FAKTA TERKAIT:\n")
            matchingFacts.values.take(limit).forEach { fact ->
                sb.append("  - ${fact.factKey}: ${fact.factValue} (status: ${fact.verificationStatus}, asal: ${fact.source})\n")
            }
        }

        if (taskMemories.isNotEmpty()) {
            sb.append("• MEMORI TUGAS TERAKHIR:\n")
            taskMemories.forEach { task ->
                sb.append("  - ${task.factKey}: ${task.factValue}\n")
            }
        }

        // Batas keras agar memori tidak membanjiri prompt atau mengurangi ruang
        // untuk instruksi pengguna dan hasil perencanaan.
        val stillAuthorized = memoryPermitted() && currentHistoryScope() == activeScope &&
            generation == AuthorizationGeneration.snapshot() && consent == memoryControlDao?.selectConsentState()
        return@withContext if (stillAuthorized) sb.toString().trim().take(MAX_CONTEXT_CHARS) else ""
    }


    override suspend fun persistDVerifiedExperience(
        context: Context, request: DVerifiedExperienceRequest
    ): Boolean = withContext(Dispatchers.IO) {
        if (request.handle.isBlank() || request.operationId.isBlank() || request.taskId.isBlank() ||
            request.stepId.isBlank() || request.action.isBlank() || request.profileId.isBlank() ||
            request.profileSessionId.isBlank() || request.authorizationGeneration <= 0L
        ) return@withContext false

        val claim = AttestationAuthority.consume(context, request.handle, D_ATTESTATION_CONSUMER_ID)
            ?: return@withContext false
        val scope = currentHistoryScope()
        if (scope == null || scope.profileId != request.profileId || scope.sessionId != request.profileSessionId ||
            scope.generation != request.profileGeneration || !memoryPermitted()
        ) {
            discardMemoryProjection(context, claim)
            return@withContext false
        }
        val provider = AttestationAuthority.providerIdentityFor(context, request.targetPackage)
        val binding = DVerifiedExperienceBinding(
            operationId = request.operationId, taskId = request.taskId, stepId = request.stepId,
            action = request.action, target = request.target, targetPackage = request.targetPackage,
            grantId = request.grantId, authorizationGeneration = request.authorizationGeneration,
            profileId = request.profileId, conversationSessionId = request.profileSessionId,
            profileGeneration = request.profileGeneration, providerPackage = provider.packageName,
            providerInstallTime = provider.installTime, providerVersion = provider.version
        )
        val bound = claim.operationId == request.operationId && claim.taskId == request.taskId &&
            claim.stepId == request.stepId && claim.action == request.action && claim.target == request.target &&
            claim.targetPackage == request.targetPackage && claim.grantId == request.grantId &&
            claim.authorizationGeneration == request.authorizationGeneration && claim.profileId == request.profileId &&
            claim.profileSessionId == request.profileSessionId && claim.profileGeneration == request.profileGeneration &&
            claim.providerPackage == provider.packageName && claim.providerInstallTime == provider.installTime &&
            claim.providerVersion == provider.version && claim.authorizationGeneration == AuthorizationGeneration.snapshot()
        if (!bound) {
            discardMemoryProjection(context, claim)
            return@withContext false
        }
        saveDVerifiedExperience(context, claim, binding)
    }

    /**
     * The projection gate covers validation, Room's atomic permit+fact transaction and
     * the D PERSISTED acknowledgement. A cancelled operation cannot publish from a
     * previously copied ConsumedAttestation after its durable outbox row was discarded.
     */
    internal suspend fun saveDVerifiedExperience(
        context: Context, claim: ConsumedAttestation, expected: DVerifiedExperienceBinding
    ): Boolean {
        val result = AttestationAuthority.withPendingExperienceProjection(context, claim.handle, claim.operationId) {
            val written = try {
                saveDVerifiedExperienceCore(context, claim, expected)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                com.example.asu.core.DiagnosticLog.e("aSuMemory", "D_EXPERIENCE_ATTESTED_WRITE_FAILED", error)
                false
            }
            if (written) {
                AttestationAuthority.acknowledgeExperienceProjection(context, claim.handle, "PERSISTED")
            } else false
        }
        if (result == null || result == true) {
            // A closed D gate is terminal; a persisted projection no longer needs its
            // pre-dispatch E consent snapshot. A transient Room failure keeps the snapshot.
            dVerifiedMemoryWriteDao?.deleteMemoryConsentSnapshot(claim.attemptId)
        }
        return result == true
    }

    private suspend fun discardMemoryProjection(
        context: Context,
        claim: ConsumedAttestation,
        projectionGateHeld: Boolean = false
    ) {
        if (projectionGateHeld) {
            // saveDVerifiedExperienceCore already runs under D's mutex; do not
            // re-enter withPendingExperienceProjection or the coroutine will deadlock.
            AttestationAuthority.acknowledgeExperienceProjection(context, claim.handle, "DISCARDED")
        } else {
            AttestationAuthority.discardPendingExperienceProjection(context, claim.handle, claim.operationId)
        }
        dVerifiedMemoryWriteDao?.deleteMemoryConsentSnapshot(claim.attemptId)
    }

    /** Actual Room write; caller must hold D's pending-projection gate. */
    private suspend fun saveDVerifiedExperienceCore(
        context: Context, claim: ConsumedAttestation, expected: DVerifiedExperienceBinding
    ): Boolean {
        val now = System.currentTimeMillis()
        val writer = dVerifiedMemoryWriteDao ?: return false
        val consentSnapshot = writer.getMemoryConsentSnapshot(claim.attemptId)
        val consentState = memoryControlDao?.selectConsentState()
        if (consentSnapshot == null || !memoryEnabled() || consentState?.enabled != true ||
            consentSnapshot.consentGeneration <= 0L ||
            consentState.consentGeneration != consentSnapshot.consentGeneration
        ) {
            discardMemoryProjection(context, claim, projectionGateHeld = true)
            return false
        }
        val claimValid = claim.consumerId == D_ATTESTATION_CONSUMER_ID &&
            claim.outcome == AttestationAuthority.OUTCOME_VERIFIED &&
            claim.authorizationGeneration == AuthorizationGeneration.snapshot() &&
            claim.authorizationGeneration > 0L && claim.evidenceDigest.matches(Regex("[0-9a-f]{64}")) &&
            claim.verifiedAt in 0L..claim.issuedAt && claim.issuedAt < claim.expiresAt &&
            now in claim.issuedAt until claim.expiresAt
        if (!claimValid) {
            discardMemoryProjection(context, claim, projectionGateHeld = true)
            return false
        }
        // `expected` is caller-supplied. A mismatch means this caller bound the claim
        // wrongly, not that D's proof is void: reject the write but leave the claim
        // PENDING so authoritative outbox recovery can still publish it with D's true
        // identity. Discarding here would let a buggy caller destroy verified evidence.
        val bindingMatches = claim.operationId == expected.operationId &&
            claim.taskId == expected.taskId &&
            claim.stepId == expected.stepId && claim.action == expected.action &&
            claim.target == expected.target && claim.targetPackage == expected.targetPackage &&
            claim.grantId == expected.grantId && claim.authorizationGeneration == expected.authorizationGeneration &&
            claim.profileId == expected.profileId && expected.profileId != null &&
            claim.profileSessionId == expected.conversationSessionId &&
            claim.profileGeneration == expected.profileGeneration &&
            claim.providerPackage == expected.providerPackage &&
            claim.providerInstallTime == expected.providerInstallTime &&
            claim.providerVersion == expected.providerVersion
        if (!bindingMatches) return false
        val activeScope = currentHistoryScope()
        if (activeScope == null || activeScope.profileId != expected.profileId ||
            activeScope.sessionId != expected.conversationSessionId ||
            activeScope.generation != expected.profileGeneration || !memoryPermitted()
        ) {
            discardMemoryProjection(context, claim, projectionGateHeld = true)
            return false
        }
        val scopeDigest = MessageDigest.getInstance("SHA-256")
            .digest((activeScope.profileId + ":" + activeScope.sessionId + ":" + activeScope.generation).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(24)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((claim.operationId + ":" + claim.attemptId).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val target = Redactor.redact(claim.target).take(160)
        val value = Redactor.redact("Tujuan tindakan ${claim.action} pada $target diverifikasi.")
        if (!memoryPermitted()) {
            discardMemoryProjection(context, claim, projectionGateHeld = true)
            return false
        }
        beforeDVerifiedExperienceWriteRecheck()
        val factKey = "verified_action_${scopeDigest}_${digest}"
        val nowForWrite = System.currentTimeMillis()
        val fact = FactEntity(
            factKey = factKey,
            profileId = activeScope.profileId,
            factValue = value,
            timestamp = nowForWrite,
            category = Categories.TASK_MEMORY,
            source = Provenance.D_ATTESTED_ACTION,
            verificationStatus = Verification.VERIFIED,
            confidence = 0.90,
            updatedAt = nowForWrite
        )
        val permit = DVerifiedMemoryWritePermitEntity(
            factKey = factKey,
            evidenceDigest = claim.evidenceDigest,
            authorizationGeneration = claim.authorizationGeneration,
            createdAt = nowForWrite
        )
        val profileDigest = MessageDigest.getInstance("SHA-256")
            .digest(activeScope.profileId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(24)
        val experience = DVerifiedActionExperienceEntity(
            factKey = factKey,
            profileDigest = profileDigest,
            scopeDigest = scopeDigest,
            action = Redactor.redact(claim.action).take(64),
            targetSummary = target,
            targetPackage = claim.targetPackage,
            providerPackage = claim.providerPackage,
            providerInstallTime = claim.providerInstallTime,
            providerVersion = claim.providerVersion,
            authorizationGeneration = claim.authorizationGeneration,
            evidenceDigest = claim.evidenceDigest,
            verifiedAt = claim.verifiedAt,
            issuedAt = claim.issuedAt,
            attestationExpiresAt = claim.expiresAt,
            recordedAt = nowForWrite
        )
        val saved = try {
            writer.persistDVerifiedTaskMemory(
                fact, permit, experience, claim.taskId, consentSnapshot.consentGeneration
            )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            com.example.asu.core.DiagnosticLog.e("aSuMemory", "D_EXPERIENCE_ATTESTED_WRITE_FAILED", error)
            return false
        }
        if (saved == null) {
            // The canonical planner row is cancelled/non-successful; it must not keep
            // a replayable PENDING outbox entry that could resurrect on process restart.
            AttestationAuthority.acknowledgeExperienceProjection(context, claim.handle, "DISCARDED")
            writer.deleteMemoryConsentSnapshot(claim.attemptId)
            return false
        }
        return saved.factKey == factKey &&
            saved.category == Categories.TASK_MEMORY &&
            saved.source == Provenance.D_ATTESTED_ACTION &&
            saved.verificationStatus == Verification.VERIFIED
    }

    /** Outbox recovery shares the same D→Room gate as new writes and user cancellation. */
    internal suspend fun recoverDVerifiedExperienceOutbox(context: Context): Int = withContext(Dispatchers.IO) {
        val pending = AttestationAuthority.pendingExperienceClaims(context)
        var persisted = 0
        for (claim in pending) {
            val scope = currentHistoryScope()
            if (scope == null || claim.profileId != scope.profileId ||
                claim.profileSessionId != scope.sessionId || claim.profileGeneration != scope.generation ||
                !memoryPermitted()
            ) {
                discardMemoryProjection(context, claim)
                continue
            }
            val now = System.currentTimeMillis()
            if (now !in claim.issuedAt until claim.expiresAt ||
                claim.authorizationGeneration != AuthorizationGeneration.snapshot()
            ) {
                discardMemoryProjection(context, claim)
                continue
            }
            val provider = AttestationAuthority.providerIdentityFor(context, claim.providerPackage)
            val binding = DVerifiedExperienceBinding(
                operationId = claim.operationId,
                taskId = claim.taskId,
                stepId = claim.stepId,
                action = claim.action,
                target = claim.target,
                targetPackage = claim.targetPackage,
                grantId = claim.grantId,
                authorizationGeneration = claim.authorizationGeneration,
                profileId = claim.profileId,
                conversationSessionId = claim.profileSessionId,
                profileGeneration = claim.profileGeneration,
                providerPackage = provider.packageName,
                providerInstallTime = provider.installTime,
                providerVersion = provider.version
            )
            if (saveDVerifiedExperience(context, claim, binding)) persisted++
        }
        persisted
    }

    override suspend fun saveStructuredFact(
        key: String,
        value: String,
        category: String,
        source: String,
        verificationStatus: String,
        confidence: Double
    ): MemoryFactSummary {
        // The generic public writer is only for user/inference facts. It cannot mint
        // verified action memories; D's opaque attestation is required for that path.
        require(category == Categories.FACT) { "Task/decision/preference writes require their scoped APIs" }
        require(source in setOf(Provenance.USER_STATED, Provenance.INFERENCE, Provenance.LEGACY_UNVERIFIED)) {
            "Action-observed memory requires the Stage D attestation"
        }
        require(source != Provenance.INFERENCE || verificationStatus != Verification.VERIFIED) {
            "Inference cannot be promoted to verified truth"
        }
        require(source != Provenance.LEGACY_UNVERIFIED || verificationStatus == Verification.UNVERIFIED) {
            "Legacy provenance must remain unverified"
        }
        val saved = saveFact(key, value, category, source, verificationStatus, confidence)
        return MemoryFactSummary(saved.factKey, saved.factValue, saved.category, saved.verificationStatus)
    }

    override suspend fun saveStructuredPreference(key: String, value: String): MemoryFactSummary {
        val saved = savePreference(key, value)
        return MemoryFactSummary(saved.factKey, saved.factValue, saved.category, saved.verificationStatus)
    }

    override suspend fun listMemorySummaries(limit: Int): List<MemoryFactSummary> =
        getAllFacts().take(limit.coerceAtLeast(0)).map { fact ->
            MemoryFactSummary(fact.factKey, fact.factValue, fact.category, fact.verificationStatus)
        }

    private fun trusted(row: DVerifiedActionExperienceEntity, profile: String): Boolean {
        val claim = AttestationAuthority.liveProjection(profile, row.evidenceDigest, row.verifiedAt, row.factKey)
            ?: return false
        return claim.authorizationGeneration == AuthorizationGeneration.snapshot() &&
            claim.authorizationGeneration == row.authorizationGeneration &&
            claim.action == row.action && Redactor.redact(claim.target).take(160) == row.targetSummary &&
            claim.providerPackage == row.providerPackage && claim.providerVersion == row.providerVersion &&
            claim.providerInstallTime == row.providerInstallTime && claim.targetPackage == row.targetPackage
    }

    override suspend fun listDVerifiedExperiences(
        providerPackage: String?,
        providerInstallTime: Long?,
        providerVersion: String?,
        action: String?,
        targetPackage: String?,
        limit: Int
    ): List<com.example.asu.core.DVerifiedExperienceSummary> = withContext(Dispatchers.IO) {
        if (limit <= 0 || !memoryPermitted()) return@withContext emptyList()
        val scope = currentHistoryScope() ?: return@withContext emptyList()
        val consentState = memoryControlDao?.selectConsentState() ?: return@withContext emptyList()
        if (!consentState.enabled || consentState.consentGeneration <= 0L) return@withContext emptyList()
        val authorizationGeneration = AuthorizationGeneration.snapshot()
        if (authorizationGeneration <= 0L) return@withContext emptyList()
        val profileDigest = MessageDigest.getInstance("SHA-256")
            .digest(scope.profileId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(24)
        val rows = dVerifiedMemoryWriteDao?.listProfileExperiences(
            profileDigest = profileDigest,
            authorizationGeneration = authorizationGeneration,
            providerPackage = providerPackage,
            providerInstallTime = providerInstallTime,
            providerVersion = providerVersion,
            action = action,
            targetPackage = targetPackage,
            limit = limit.coerceIn(1, 20),
            consentGeneration = consentState.consentGeneration
        ).orEmpty()
        beforeDVerifiedExperienceReadRecheck()
        // A late DB result must not survive consent revoke, profile/session switch or auth rotation.
        if (currentHistoryScope() != scope ||
            AuthorizationGeneration.snapshot() != authorizationGeneration ||
            memoryControlDao?.selectConsentState()?.let {
                !it.enabled || it.consentGeneration != consentState.consentGeneration
            } != false ||
            !memoryPermitted()
        ) return@withContext emptyList()
        rows.filter { trusted(it, scope.profileId) }.map { row ->
            com.example.asu.core.DVerifiedExperienceSummary(
                action = row.action,
                target = row.targetSummary,
                targetPackage = row.targetPackage,
                providerPackage = row.providerPackage,
                providerInstallTime = row.providerInstallTime,
                providerVersion = row.providerVersion,
                verifiedAt = row.verifiedAt
            )
        }
    }

    override suspend fun isMemoryEnabled(): Boolean = withContext(Dispatchers.IO) {
        memoryPermitted()
    }

    override suspend fun setMemoryEnabled(enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        memoryControlDao?.setEnabled(enabled) ?: false
    }

    suspend fun getAllFacts(): List<FactEntity> = withContext(Dispatchers.IO) {
        val profileId = activeProfileId() ?: return@withContext emptyList()
        factDao.getAllFacts(profileId, 100)
    }

    suspend fun getFactsByCategory(category: String): List<FactEntity> = withContext(Dispatchers.IO) {
        val profileId = activeProfileId() ?: return@withContext emptyList()
        factDao.getFactsByCategory(profileId, category)
    }

    companion object {
        const val D_ATTESTATION_CONSUMER_ID = "e1-active-memory-experience-v1"
        private const val MIN_CONTEXT_CONFIDENCE = 0.70
        private const val MAX_CONTEXT_CHARS = 4_000
        private const val MAX_FACT_VALUE_CHARS = 4_000
        private val ALLOWED_CATEGORIES = setOf(
            Categories.PREFERENCE, Categories.DECISION, Categories.FACT, Categories.TASK_MEMORY
        )
        private val ALLOWED_PROVENANCE = setOf(
            Provenance.USER_STATED, Provenance.INFERENCE, Provenance.LEGACY_UNVERIFIED, Provenance.D_ATTESTED_ACTION
        )
        private val ALLOWED_VERIFICATION = setOf(
            Verification.VERIFIED, Verification.UNVERIFIED, Verification.SUPERSEDED, Verification.REFUTED
        )
        private val QUERY_STOP_WORDS = setOf(
            "yang", "dan", "atau", "untuk", "dengan", "dari", "pada", "ini", "itu",
            "saya", "aku", "kamu", "anda", "the", "and", "or", "for", "with", "from",
            "apa", "siapa", "jelaskan", "tentang", "bagaimana", "this", "that", "please", "tolong", "bisa", "buat", "lakukan", "mohon"
        )

        fun fromDatabase(
            database: AppDatabase,
            memoryEnabled: () -> Boolean = { true },
            currentHistoryScope: () -> com.example.asu.prefs.ChatHistoryScope? = { null }
        ): ActiveMemoryManager {
            return ActiveMemoryManager(
                database.factDao(), database.chatDao(), memoryEnabled, database.memoryControlDao(),
                currentHistoryScope, database.dVerifiedMemoryWriteDao()
            )
        }

        fun fromContext(context: Context): ActiveMemoryManager {
            val app = context.applicationContext
            val db = AppDatabase.getInstance(app)
            val prefs = com.example.asu.prefs.UserPrefs(app)
            return fromDatabase(db, { prefs.activeMemoryEnabled }, { prefs.currentChatHistoryScope() })
        }
    }
}
