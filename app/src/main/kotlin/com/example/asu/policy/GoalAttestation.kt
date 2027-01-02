package com.example.asu.policy

import com.example.asu.core.SearchPublication
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.asu.core.DiagnosticLog as Log
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap
import java.security.SecureRandom
import java.util.Locale

/**
 * Opaque proof that Stage D verified one goal for one attempt.
 *
 * The handle carries no claims: everything an authorised consumer may learn lives in
 * the durable ledger and is returned only by [AttestationAuthority.consume], which
 * spends the attestation exactly once. A caller can hold, copy or log a handle without
 * learning anything it could replay; a guessed or fabricated handle simply does not
 * exist in the ledger.
 */
class GoalAttestation internal constructor(
    val handle: String,
    /** Wall-clock deadline after which the ledger refuses the handle. */
    val expiresAt: Long
) {
    /** True when this attestation can no longer be consumed. Metadata only, not a claim. */
    fun isExpired(now: Long): Boolean = now >= expiresAt

    override fun toString(): String =
        "GoalAttestation(handle=${handle.take(8)}…, expiresAt=$expiresAt)"
}

/**
 * Opaque handle for one dispatch attempt. Created by [AttestationAuthority.beginAttempt]
 * immediately before an external action is dispatched and required by
 * [AttestationAuthority.issue], so an attestation can never describe an attempt that
 * was never started, or one that already produced an attestation.
 */
class LiveAttempt internal constructor(
    val attemptId: String,
    val operationId: String,
    val taskId: String,
    val stepId: String,
    val action: String,
    val target: String,
    val dispatchedAt: Long,
    val targetPackage: String? = null,
    val grantId: String? = null,
    val authorizationGeneration: Long = 0L
) {
    override fun toString(): String = "LiveAttempt($attemptId, $action, ${target.take(24)})"
}

/**
 * Process-scoped authorization epoch. Grant revocation/issuance advances this value;
 * consumption of a valid single-use grant does not. The ledger also binds the process
 * session, so a new process cannot reuse an earlier epoch as the same authorization.
 */
internal object AuthorizationGeneration {
    private var value = 1L
    @Synchronized fun snapshot(): Long = value
    @Synchronized fun advance(): Long {
        com.example.asu.core.DeliveryAuthority.revoke()
        check(value < Long.MAX_VALUE) { "Authorization generation exhausted" }
        value += 1L
        return value
    }
    @Synchronized fun <T> change(block: () -> T): T =
        com.example.asu.core.DeliveryAuthority.changing {
            try {
                block()
            } finally {
                check(value < Long.MAX_VALUE) { "Authorization generation exhausted" }
                value += 1L
            }
        }
    @Synchronized fun <T> withSnapshot(block: (Long) -> T): T = block(value)
    @Synchronized internal fun resetForTest() { value = 1L }
}

/** What the dispatcher knows about the attempt it is about to start. */
data class AttemptRequest(
    val operationId: String,
    val taskId: String,
    val stepId: String,
    val action: String,
    val target: String,
    val targetPackage: String? = null,
    val grantId: String? = null,
    val authorizationGeneration: Long = AuthorizationGeneration.snapshot(),
    val profileId: String? = null,
    val profileSessionId: String? = null,
    val profileGeneration: Long = 0L,
    /**
     * Proof requirement fixed at dispatch time from the goal classifiers
     * (`MediaPlaybackVerificationPolicy` / `GoalCoveragePolicy`). Recorded here so the
     * ledger stays self-contained and a later caller cannot weaken the requirement.
     */
    val requiresPlayback: Boolean = false,
    val requiresCamera: Boolean = false
)

/**
 * Every live row the ledger still holds for one operation.
 *
 * "Live" means a row that can still produce, spend or route a proof: an attempt that is not
 * terminal, an issued (unconsumed) attestation, or a claimed operation. Absence of live rows alone
 * does not prove a durable fence against another attempt.
 */
internal data class OperationClosure(
    val operationId: String,
    val liveAttempts: Int,
    val liveAttestations: Int,
    val liveClaims: Int,
    val fenced: Boolean
) {
    val closed: Boolean get() = fenced && liveAttempts == 0 && liveAttestations == 0 && liveClaims == 0

    companion object {
        /** A blank operation id refers to no ledger row at all. */
        internal val UNPROVEN = OperationClosure("", 0, 0, 0, false)
    }
}

/** Claims handed to a consumer that successfully spent an attestation. */
internal data class SpecialistOperationClaimBinding(
    val taskId: String,
    val stepId: String,
    val action: String,
    val targetPackage: String?,
    val grantId: String?,
    val authorizationGeneration: Long,
    val profileId: String? = null,
    val requiresTaskGrant: Boolean = true
)

class ConsumedAttestation internal constructor(
    val handle: String,
    val operationId: String,
    val attemptId: String,
    val taskId: String,
    val stepId: String,
    val action: String,
    val target: String,
    val targetPackage: String?,
    val profileId: String?,
    val profileSessionId: String?,
    val profileGeneration: Long,
    val sessionId: String,
    val providerPackage: String?,
    val providerInstallTime: Long?,
    val providerVersion: String?,
    val authorizationGeneration: Long,
    val grantId: String?,
    val outcome: String,
    val evidenceDigest: String,
    val verifiedAt: Long,
    val issuedAt: Long,
    val expiresAt: Long,
    val consumerId: String
)

/**
 * Stage D authority that issues and spends [GoalAttestation]s.
 *
 * Threat model: the failure this prevents is a derived or fabricated success claim
 * (model text, tool output, a stale observation, a reused attempt) reaching the
 * learning layer. It is not a defence against a compromised app process, which can
 * always call its own code; that is why the consumer trusts only the durable ledger
 * and never a proof object, a boolean or a status string.
 *
 * Durability: replay protection and single-use are enforced by SQLite
 * (`asu-attestation.db`), so they survive process death and are not RAM-only.
 * The live-attempt registry and the session id are process-scoped by design.
 */
object AttestationAuthority {

    const val OUTCOME_VERIFIED = "VERIFIED"
    const val OUTCOME_UNKNOWN = "UNKNOWN"
    const val EXPERIENCE_MEMORY_CONSUMER_ID = "e1-active-memory-experience-v1"

    /** Attestations older than this are refused even if the ledger row survives. */
    const val DEFAULT_TTL_MS = 5 * 60 * 1000L

    /** A proof must describe an observation close to the attestation request. */
    const val MAX_PROOF_AGE_MS = 120 * 1000L

    private const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000
    private const val PRUNE_INTERVAL_MS = 10L * 60 * 1000
    private const val MAX_ROWS = 512

    @Volatile
    private var lastPruneAt = 0L

    private const val DB_NAME = "asu-attestation.db"
    private const val TAG = "aSuAttestation"

    private val random = SecureRandom()
    private val sessionId: String = newHandle()

    @Volatile
    private var ledger: AttestationLedger? = null

    // One process-wide gate serializes D cancellation and E1's Room projection.
    // Durable PENDING/DISCARDED state remains in the existing D SQLite ledger.
    private val experienceProjectionMutex = Mutex()
    // Fail-closed process-local fence if the durable cancellation transaction itself fails.
    private val unconfirmedCancelledOperations = ConcurrentHashMap.newKeySet<String>()

    /** Injected clock, tests only. */
    internal var clock: () -> Long = System::currentTimeMillis


    internal fun claimSpecialistOperation(
        context: Context,
        operationId: String,
        proposalDigest: String,
        binding: SpecialistOperationClaimBinding
    ): String {
        if (operationId.isBlank() || operationId.length > 128 || operationId.any { it.isISOControl() } ||
            !proposalDigest.matches(Regex("[0-9a-f]{64}")) || binding.taskId.isBlank() ||
            binding.stepId.isBlank() || binding.action.isBlank() || binding.authorizationGeneration <= 0L
        ) return "UNAVAILABLE"
        val store = ledgerOrNull(context) ?: return "UNAVAILABLE"
        return try {
            AuthorizationGeneration.withSnapshot { generation ->
                if (generation != binding.authorizationGeneration) return@withSnapshot "DENIED"
                if (binding.requiresTaskGrant) {
                    val pkg = binding.targetPackage ?: return@withSnapshot "DENIED"
                    val grant = binding.grantId ?: return@withSnapshot "DENIED"
                    if (TaskGrantStore.authorizationGrantId(context, binding.taskId, pkg) != grant ||
                        AuthorizationGeneration.snapshot() != generation
                    ) return@withSnapshot "DENIED"
                }
                store.claimSpecialistOperation(operationId, proposalDigest, binding, sessionId, clock())
            }
        } catch (error: Exception) {
            Log.e(TAG, "SPECIALIST_OPERATION_CLAIM_FAILED", error)
            "UNAVAILABLE"
        }
    }

    internal fun completeSpecialistOperation(
        context: Context,
        operationId: String,
        proposalDigest: String,
        binding: SpecialistOperationClaimBinding,
        outcome: String
    ): Boolean {
        if (operationId.isBlank() || !proposalDigest.matches(Regex("[0-9a-f]{64}")) ||
            outcome !in setOf("DENIED", "DUPLICATE", "UNKNOWN", "FAILED", "UNAVAILABLE")
        ) return false
        val store = ledgerOrNull(context) ?: return false
        return try {
            AuthorizationGeneration.withSnapshot { generation ->
                if (generation != binding.authorizationGeneration) return@withSnapshot false
                if (binding.requiresTaskGrant) {
                    val pkg = binding.targetPackage ?: return@withSnapshot false
                    val grant = binding.grantId ?: return@withSnapshot false
                    if (TaskGrantStore.authorizationGrantId(context, binding.taskId, pkg) != grant ||
                        AuthorizationGeneration.snapshot() != generation
                    ) return@withSnapshot false
                }
                store.completeSpecialistOperation(
                    operationId, proposalDigest, binding, outcome, sessionId, clock()
                )
            }
        } catch (error: Exception) {
            Log.e(TAG, "SPECIALIST_OPERATION_COMPLETE_FAILED", error)
            false
        }
    }

    internal fun liveProjection(profile: String, digest: String, at: Long, key: String): ConsumedAttestation? =
        runCatching { ledger?.liveProjection(profile, digest, at, key) }.getOrNull()
            ?.takeUnless { it.operationId in unconfirmedCancelledOperations }

    internal fun initialize(context: Context) {
        if (ledger == null) {
            synchronized(this) {
                if (ledger == null) ledger = AttestationLedger(context.applicationContext)
            }
        }
    }

    private fun ledgerOrNull(context: Context): AttestationLedger? {
        initialize(context)
        return ledger
    }

    /**
     * Registers an attempt as live. Must be called before dispatch. The returned handle
     * is the only thing [issue] accepts, and it is single-use: once an attestation is
     * issued the attempt is closed and cannot be attested again.
     */
    fun beginAttempt(context: Context, request: AttemptRequest): LiveAttempt? {
        val store = ledgerOrNull(context) ?: return null
        if (request.operationId.isBlank() || request.action.isBlank() ||
            request.authorizationGeneration <= 0L ||
            request.authorizationGeneration != AuthorizationGeneration.snapshot() ||
            request.grantId?.isBlank() == true ||
            (request.profileId == null && (request.profileSessionId != null || request.profileGeneration != 0L)) ||
            (request.profileId != null && (request.profileId.isBlank() || request.profileSessionId.isNullOrBlank() || request.profileGeneration < 0L))
        ) return null
        // Cancellation and revocation are terminal for an operation: a later attempt
        // for the same operation can never be attested.
        val existingStatus = try {
            store.operationStatus(request.operationId)
        } catch (error: Exception) {
            Log.e(TAG, "OPERATION_STATUS_READ_FAILED", error)
            AttestationLedger.ATTEMPT_REVOKED
        }
        if (existingStatus == AttestationLedger.ATTEMPT_CANCELLED ||
            existingStatus == AttestationLedger.ATTEMPT_REVOKED
        ) return null
        prune(store)
        val attemptId = newHandle()
        val now = clock()
        val provider = providerIdentity(context, request.targetPackage)
        val ok = try {
            AuthorizationGeneration.withSnapshot { generation ->
                generation == request.authorizationGeneration && store.insertAttempt(
                    attemptId = attemptId,
                    request = request,
                    dispatchedAt = now,
                    sessionId = sessionId,
                    provider = provider
                )
            }
        } catch (error: Exception) {
            Log.e(TAG, "ATTEMPT_INSERT_FAILED", error)
            false
        }
        if (!ok) return null
        return LiveAttempt(
            attemptId = attemptId,
            operationId = request.operationId,
            taskId = request.taskId,
            stepId = request.stepId,
            action = request.action,
            target = request.target,
            dispatchedAt = now,
            targetPackage = request.targetPackage,
            grantId = request.grantId,
            authorizationGeneration = request.authorizationGeneration
        )
    }

    /**
     * Issues an attestation for a verified goal.
     *
     * Refused when: the verdict is not GOAL_VERIFIED, the attempt is unknown, closed,
     * cancelled or revoked, a proof is required by the goal but missing, the proof names
     * another attempt/action/target, the proof is older than [MAX_PROOF_AGE_MS] or
     * predates the dispatch, or the operation was already attested.
     */
    internal fun issue(
        context: Context,
        attempt: LiveAttempt,
        proof: SingleActionProof,
        goal: String
    ): GoalAttestation? {
        if (attempt.operationId.isBlank() ||
            attempt.operationId in unconfirmedCancelledOperations
        ) return null
        val store = ledgerOrNull(context) ?: return null
        val now = clock()
        val row = try {
            store.attemptRow(attempt.attemptId)
        } catch (error: Exception) {
            Log.e(TAG, "ATTEMPT_READ_FAILED", error)
            null
        } ?: return null
        if (row.sessionId != sessionId) {
            store.revokeOperation(row.operationId, "attempt process session changed before issue", now)
            return null
        }
        if (row.status != AttestationLedger.ATTEMPT_LIVE) return null
        if (row.operationId != attempt.operationId) return null
        if (row.operationId in unconfirmedCancelledOperations ||
            store.operationStatus(row.operationId) in setOf(
                AttestationLedger.ATTEMPT_CANCELLED, AttestationLedger.ATTEMPT_REVOKED
            )
        ) return null
        if (row.action != attempt.action || row.target != attempt.target) return null
        if (row.targetPackage != attempt.targetPackage ||
            row.grantId != attempt.grantId ||
            row.authorizationGeneration != attempt.authorizationGeneration
        ) {
            store.revokeOperation(row.operationId, "attempt authorization binding changed", now)
            return null
        }
        if (!proofMatches(row, proof, now)) return null
        val expiresAt = now + DEFAULT_TTL_MS
        val handle = newHandle()
        val issued = try {
            AuthorizationGeneration.withSnapshot { generation ->
                if (generation != row.authorizationGeneration) {
                    store.revokeOperation(row.operationId, "authorization generation changed before issue", now)
                    false
                } else {
                    store.insertAttestation(
                        handle = handle,
                        row = row,
                        goal = goal,
                        proof = proof,
                        verifiedAt = proof.verifiedAt,
                        issuedAt = now,
                        expiresAt = expiresAt,
                        outcome = OUTCOME_VERIFIED
                    )
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "ATTESTATION_INSERT_FAILED", error)
            false
        }
        if (!issued) return null
        return GoalAttestation(handle, expiresAt)
    }

    /** Rehydrates an unspent attempt only in the process session that created it. */
    internal fun resumeAttempt(context: Context, attemptId: String, expected: AttemptRequest): LiveAttempt? {
        if (attemptId.isBlank() || expected.authorizationGeneration != AuthorizationGeneration.snapshot()) return null
        val store = ledgerOrNull(context) ?: return null
        val row = try { store.attemptRow(attemptId) } catch (error: Exception) {
            Log.e(TAG, "ATTEMPT_RESUME_READ_FAILED", error); null
        } ?: return null
        val provider = providerIdentity(context, expected.targetPackage)
        if (row.sessionId != sessionId || row.status != AttestationLedger.ATTEMPT_LIVE ||
            row.operationId != expected.operationId || row.taskId != expected.taskId ||
            row.stepId != expected.stepId || row.action != expected.action || row.target != expected.target ||
            row.targetPackage != expected.targetPackage || row.grantId != expected.grantId ||
            row.authorizationGeneration != expected.authorizationGeneration ||
            row.profileId != expected.profileId || row.profileSessionId != expected.profileSessionId ||
            row.profileGeneration != expected.profileGeneration ||
            row.requiresPlayback != expected.requiresPlayback || row.requiresCamera != expected.requiresCamera ||
            row.providerPackage != provider.packageName || row.providerInstallTime != provider.installTime ||
            row.providerVersion != provider.version
        ) return null
        return LiveAttempt(row.attemptId, row.operationId, row.taskId, row.stepId, row.action, row.target,
            row.dispatchedAt, row.targetPackage, row.grantId, row.authorizationGeneration)
    }

    internal fun abandonAttempt(context: Context, attemptId: String): Boolean =
        if (attemptId.isBlank()) false else try { ledgerOrNull(context)?.abandonAttempt(attemptId) == true }
        catch (error: Exception) { Log.e(TAG, "ATTEMPT_ABANDON_FAILED", error); false }

    /**
     * Spends an attestation exactly once. Returns null for an unknown, expired,
     * revoked, cancelled or already consumed handle. The status flip and the claim read
     * happen in one transaction, so two consumers cannot both win.
     */
    fun consume(context: Context, handle: String, consumerId: String): ConsumedAttestation? {
        if (handle.isBlank() || consumerId.isBlank()) return null
        val store = ledgerOrNull(context) ?: return null
        val now = clock()
        return try {
            AuthorizationGeneration.withSnapshot { generation ->
                store.consume(handle, consumerId, now, generation, sessionId)
            }
        } catch (error: Exception) {
            Log.e(TAG, "ATTESTATION_CONSUME_FAILED", error)
            null
        }
    }

    /**
     * Authoritative D operation identity set for [taskId], read from D's own tables.
     * Returns null when the ledger cannot be read, so callers stay fail-closed instead
     * of treating an unreadable ledger as "no operations to revoke".
     */
    internal fun operationIdsForTask(context: Context, taskId: String): Set<String>? {
        if (taskId.isBlank()) return emptySet()
        val store = ledgerOrNull(context) ?: return null
        return try {
            store.operationIdsForTask(taskId)
        } catch (error: Exception) {
            Log.e(TAG, "OPERATION_IDS_FOR_TASK_FAILED", error)
            null
        }
    }

    /**
     * Proof that an operation can no longer produce or spend a proof: every attempt, every
     * attestation and every claim row for it must be terminal. A single live row means the
     * operation is still open, so remediation must not treat it as revoked.
     */
    internal fun operationClosure(context: Context, operationId: String): OperationClosure? {
        if (operationId.isBlank()) return OperationClosure.UNPROVEN
        val store = ledgerOrNull(context) ?: return null
        return try {
            store.operationClosure(operationId)
        } catch (error: Exception) {
            Log.e(TAG, "OPERATION_CLOSURE_READ_FAILED", error)
            null
        }
    }

    /** Closure state of several operations in one ledger read. Null when the ledger is unreadable. */
    internal fun operationClosures(context: Context, operationIds: Set<String>): Map<String, OperationClosure>? {
        val store = ledgerOrNull(context) ?: return null
        return try {
            store.operationClosures(operationIds)
        } catch (error: Exception) {
            Log.e(TAG, "OPERATION_CLOSURES_READ_FAILED", error)
            null
        }
    }

    /** True only when the ledger confirms this operation can no longer be attested. */
    internal fun isOperationClosed(context: Context, operationId: String): Boolean? =
        operationClosure(context, operationId)?.closed

    /** Revokes every unconsumed attestation of an operation and closes its attempts. */
    fun revoke(context: Context, operationId: String, reason: String): Int {
        val store = ledgerOrNull(context) ?: return 0
        return try {
            store.revokeOperation(operationId, reason, clock())
        } catch (error: Exception) {
            Log.e(TAG, "ATTESTATION_REVOKE_FAILED", error)
            0
        }
    }

    /** Cancellation is revocation: a cancelled operation can never be attested or spent. */
    fun cancel(context: Context, operationId: String, reason: String): Int =
        revoke(context, operationId, "cancelled: $reason")

    /**
     * Linearizes operation cancellation with E1 projection. If projection owns the gate,
     * its Room write and D acknowledgement complete first; otherwise cancellation marks
     * the pending D projection DISCARDED before any stale claim can write to Room.
     */
    internal suspend fun cancelWithProjectionBarrier(
        context: Context, operationId: String, reason: String,
        expectedTaskId: String? = null,
        stillAuthorized: () -> Boolean = { true }
    ): Boolean {
        if (operationId.isBlank()) return false
        unconfirmedCancelledOperations.add(operationId)
        experienceProjectionMutex.lock()
        try {
            val store = ledgerOrNull(context) ?: return false
            return try {
                store.revokeOperation(operationId, "cancelled: $reason", clock(), expectedTaskId, stillAuthorized)
                unconfirmedCancelledOperations.remove(operationId)
                true
            } catch (error: Exception) {
                Log.e(TAG, "ATTESTATION_CANCEL_BARRIER_FAILED", error)
                false
            }
        } finally {
            experienceProjectionMutex.unlock()
        }
    }

    /** Execute the Room projection and D PERSISTED acknowledgement under the same gate as cancellation. */
    internal suspend fun <T> withPendingExperienceProjection(
        context: Context, handle: String, operationId: String, block: suspend () -> T
    ): T? {
        experienceProjectionMutex.lock()
        try {
            if (handle.isBlank() || operationId.isBlank() ||
                operationId in unconfirmedCancelledOperations
            ) return null
            val store = ledgerOrNull(context) ?: return null
            val pending = try {
                store.isExperienceProjectionPending(handle)
            } catch (error: Exception) {
                Log.e(TAG, "EXPERIENCE_PROJECTION_STATE_READ_FAILED", error)
                false
            }
            if (!pending) return null
            return block()
        } finally {
            experienceProjectionMutex.unlock()
        }
    }

    internal suspend fun discardPendingExperienceProjection(
        context: Context, handle: String, operationId: String
    ): Boolean = withPendingExperienceProjection(context, handle, operationId) {
            acknowledgeExperienceProjection(context, handle, "DISCARDED")
        } ?: false

    /**
     * Fail-closed D operation cancellation state used by outcome reporters.
     * A failed revoke remains fenced in-process; a committed revoke is recovered from
     * the same durable attempts ledger after process restart.
     */
    internal fun isOperationCancelled(context: Context, operationId: String): Boolean {
        if (operationId.isBlank() || operationId in unconfirmedCancelledOperations) return true
        val store = ledgerOrNull(context) ?: return true
        return try {
            store.operationStatus(operationId) in setOf(
                AttestationLedger.ATTEMPT_CANCELLED,
                AttestationLedger.ATTEMPT_REVOKED
            )
        } catch (error: Exception) {
            Log.e(TAG, "OPERATION_CANCELLATION_STATE_UNAVAILABLE", error)
            true
        }
    }

    /** Ledger status for diagnostics: ISSUED, CONSUMED, REVOKED or null. */
    fun statusOf(context: Context, handle: String): String? =
        ledgerOrNull(context)?.attestationStatus(handle)


    internal fun pendingExperienceClaims(context: Context, limit: Int = 128): List<ConsumedAttestation> =
        try { ledgerOrNull(context)?.pendingExperienceClaims(limit) ?: emptyList() }
        catch (error: Exception) {
            Log.e(TAG, "EXPERIENCE_OUTBOX_READ_FAILED", error)
            emptyList()
        }

    internal fun acknowledgeExperienceProjection(context: Context, handle: String, outcome: String): Boolean {
        if (handle.isBlank() || outcome !in setOf("PERSISTED", "DISCARDED")) return false
        return try {
            ledgerOrNull(context)?.acknowledgeExperienceProjection(handle, outcome) == true
        } catch (error: Exception) {
            Log.e(TAG, "EXPERIENCE_OUTBOX_ACK_FAILED", error)
            false
        }
    }

    internal fun currentSessionId(): String = sessionId

    private fun proofMatches(
        row: AttestationLedger.AttemptRow,
        proof: SingleActionProof,
        now: Long
    ): Boolean {
        if (row.requiresPlayback && proof.kind != ProofKind.PLAYBACK) return false
        if (row.requiresCamera && proof.kind != ProofKind.CAMERA) return false
        if (proof.attemptId != row.attemptId) return false
        if (proof.operationId != row.operationId) return false
        if (!proof.action.equals(row.action, ignoreCase = true)) return false
        if (!proof.target.equals(row.target, ignoreCase = true)) return false
        if (proof.verifiedAt < row.dispatchedAt) return false
        if (now - proof.verifiedAt > MAX_PROOF_AGE_MS) return false
        if (proof.targetPackage != row.targetPackage) return false
        return true
    }

    internal fun providerIdentityFor(context: Context, packageName: String?): ProviderIdentity =
        providerIdentity(context, packageName)

    private fun providerIdentity(context: Context, packageName: String?): ProviderIdentity {
        if (packageName.isNullOrBlank()) return ProviderIdentity(null, null, null)
        return try {
            val info = context.packageManager.getPackageInfo(packageName, 0)
            ProviderIdentity(
                packageName = packageName,
                installTime = info.firstInstallTime,
                version = info.versionName
            )
        } catch (_: PackageManager.NameNotFoundException) {
            ProviderIdentity(packageName, null, null)
        } catch (_: Exception) {
            ProviderIdentity(packageName, null, null)
        }
    }

    /**
     * Bounded retention for the ledger. Settled rows (consumed or revoked) older than
     * [RETENTION_MS] are dropped and the attestation table is capped, so a long-lived
     * install cannot grow the ledger without limit. Runs at most once per
     * [PRUNE_INTERVAL_MS] and never touches live rows.
     */
    private fun prune(store: AttestationLedger) {
        val now = clock()
        if (now - lastPruneAt < PRUNE_INTERVAL_MS) return
        lastPruneAt = now
        try {
            store.prune(olderThan = now - RETENTION_MS, cap = MAX_ROWS)
        } catch (error: Exception) {
            Log.e(TAG, "LEDGER_PRUNE_FAILED", error)
        }
    }

    private fun newHandle(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    internal data class ProviderIdentity(
        val packageName: String?,
        val installTime: Long?,
        val version: String?
    )

    /** Called only for newly inserted plans. Never backfill from the profile viewing Settings. */
    internal fun bindNewTask(context: Context, row: com.example.asu.planner.PlannerEntity,
        profile: String, chain: String) = runCatching {
        require(profile.isNotBlank() && chain.isNotBlank())
        ledgerOrNull(context)!!.writableDatabase.execSQL(
            "INSERT OR IGNORE INTO recovery_binding(taskId,created,profile,chainId) VALUES(?,?,?,?)",
            arrayOf(row.taskId, row.createdAt, profile, chain))
        check(binding(context, row) == Binding(profile, chain, ""))
    }.isSuccess

    // A reservation fences even a recreated Room row with a different timestamp.
    internal fun unreserved(context: Context, taskId: String): Boolean = runCatching {
        ledgerOrNull(context)!!.readableDatabase.rawQuery(
            "SELECT 1 FROM recovery_binding WHERE taskId=?", arrayOf(taskId)
        ).use { !it.moveToFirst() }
    }.getOrDefault(false)

    internal data class Binding(val profile: String, val chain: String, val seal: String)

    internal fun binding(context: Context, row: com.example.asu.planner.PlannerEntity): Binding? = runCatching {
        ledgerOrNull(context)!!.readableDatabase.rawQuery(
            "SELECT profile,chainId,seal FROM recovery_binding WHERE taskId=? AND created=?",
            arrayOf(row.taskId, row.createdAt.toString())
        ).use { if (it.moveToFirst()) Binding(it.getString(0), it.getString(1), it.getString(2)) else null }
    }.getOrNull()

    // Lock admission in D while checking the entire inventory. A Room rollback leaves
    // this digest sealed, so a retry can finish but a late dispatch cannot start.
    internal fun sealTask(context: Context, row: com.example.asu.planner.PlannerEntity,
        digest: String, ids: Set<String>, profile: String): Boolean = SearchPublication.changing {
        val store = ledgerOrNull(context) ?: return false
        val db = store.writableDatabase
        db.beginTransaction()
        try {
            val owner = binding(context, row) ?: return false
            if (owner.profile != profile || (owner.seal.isNotEmpty() && owner.seal != digest) ||
                store.operationIdsForTask(row.taskId) != ids || ids.any { !store.operationClosure(it).closed }) return false
            db.execSQL("UPDATE recovery_binding SET seal=? WHERE taskId=?", arrayOf(digest, row.taskId))
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    /** Tests only: drop the cached handle so a fresh ledger file is opened. */
    internal fun resetForTest(context: Context) {
        synchronized(this) {
            ledger?.close()
            ledger = null
            context.applicationContext.deleteDatabase(DB_NAME)
        }
    }
}

/**
 * Durable ledger for attempts and attestations. Deliberately a separate database from
 * the app's Room store: attestation durability must not depend on a schema migration of
 * unrelated user data.
 */
internal class AttestationLedger(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {
    private val application = context.applicationContext as? android.app.Application

    private fun createRecoveryBindings(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS recovery_binding(
            taskId TEXT PRIMARY KEY NOT NULL, created INTEGER NOT NULL, profile TEXT NOT NULL,
            chainId TEXT NOT NULL, seal TEXT NOT NULL DEFAULT '')""")
        for (table in listOf("attempts", "attestations", "operation_claims")) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_${table}_task_op ON $table(taskId, operationId)")
        }
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) db.execSQL("CREATE INDEX IF NOT EXISTS idx_projection_lookup ON attestations(evidenceDigest, verifiedAt)")
    }

    // Consumed is historical. Only an acknowledged projection backed by a still
    // attested attempt may participate in a new decision.
    internal fun liveProvider(app: Context, pkg: String, installedAt: Long?, version: String?,
                              requireShell: Boolean): Boolean = try {
        val current = app.packageManager.getPackageInfo(pkg,0)
        installedAt != null && installedAt == current.firstInstallTime && version == current.versionName &&
            current.applicationInfo?.enabled == true &&
            (!requireShell || app.checkSelfPermission("com.termux.permission.RUN_COMMAND") ==
                PackageManager.PERMISSION_GRANTED)
    } catch (_: PackageManager.NameNotFoundException) { false }
      catch (_: SecurityException) { false }

    fun liveProjection(profile: String, digest: String, at: Long, key: String): ConsumedAttestation? {
        val db = readableDatabase
        db.rawQuery("""SELECT a.handle FROM attestations a JOIN attempts t
            ON a.attemptId=t.attemptId AND a.operationId=t.operationId
            WHERE a.evidenceDigest=? AND a.verifiedAt=? AND a.profileId=? AND a.status=?
            AND a.projectionStatus='PERSISTED' AND t.status=? AND a.consumerId=?""",
            arrayOf(digest, at.toString(), profile, STATUS_CONSUMED, ATTEMPT_ATTESTED,
                AttestationAuthority.EXPERIENCE_MEMORY_CONSUMER_ID)).use { cursor ->
            while (cursor.moveToNext()) {
                val claim = readClaims(db, cursor.getString(0)) ?: continue
                // Revalidate installed providers on every read. A package becoming
                // invisible must not hide independent experiences in this query.
                val pkg = claim.providerPackage
                val file = pkg == "com.termux" && claim.target.startsWith("file-")
                if (file || claim.providerInstallTime != null) {
                    val app = application ?: continue
                    if (pkg.isNullOrBlank() || !liveProvider(app,pkg,claim.providerInstallTime,
                            claim.providerVersion,file)) continue
                }
                fun hash(value: String) = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
                val scope = hash("$profile:${claim.profileSessionId}:${claim.profileGeneration}").take(24)
                if (key == "verified_action_${scope}_" + hash("${claim.operationId}:${claim.attemptId}") &&
                    operationStatus(db, claim.operationId) !in setOf(ATTEMPT_CANCELLED, ATTEMPT_REVOKED)) return claim
            }
        }
        return null
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE attempts (
                attemptId TEXT PRIMARY KEY,
                operationId TEXT NOT NULL,
                taskId TEXT NOT NULL,
                stepId TEXT NOT NULL,
                action TEXT NOT NULL,
                target TEXT NOT NULL,
                targetPackage TEXT,
                grantId TEXT,
                authorizationGeneration INTEGER NOT NULL,
                profileId TEXT,
                profileSessionId TEXT,
                profileGeneration INTEGER NOT NULL DEFAULT 0,
                sessionId TEXT NOT NULL,
                providerPackage TEXT,
                providerInstallTime INTEGER,
                providerVersion TEXT,
                dispatchedAt INTEGER NOT NULL,
                requiresPlayback INTEGER NOT NULL DEFAULT 0,
                requiresCamera INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_attempt_operation ON attempts(operationId)")
        db.execSQL(
            """
            CREATE TABLE attestations (
                handle TEXT PRIMARY KEY,
                operationId TEXT NOT NULL,
                attemptId TEXT NOT NULL,
                taskId TEXT NOT NULL,
                stepId TEXT NOT NULL,
                action TEXT NOT NULL,
                target TEXT NOT NULL,
                targetPackage TEXT,
                profileId TEXT,
                profileSessionId TEXT,
                profileGeneration INTEGER NOT NULL DEFAULT 0,
                sessionId TEXT NOT NULL,
                providerPackage TEXT,
                providerInstallTime INTEGER,
                providerVersion TEXT,
                authorizationGeneration INTEGER NOT NULL,
                grantId TEXT,
                outcome TEXT NOT NULL,
                evidenceDigest TEXT NOT NULL,
                verifiedAt INTEGER NOT NULL,
                issuedAt INTEGER NOT NULL,
                expiresAt INTEGER NOT NULL,
                status TEXT NOT NULL,
                consumedAt INTEGER,
                consumerId TEXT,
                revocationReason TEXT,
                projectionStatus TEXT NOT NULL DEFAULT 'NONE'
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_attest_operation ON attestations(operationId)")
        db.execSQL("CREATE UNIQUE INDEX idx_attest_attempt ON attestations(attemptId)")

        db.execSQL(
            """
            CREATE TABLE operation_claims (
                operationId TEXT PRIMARY KEY,
                proposalDigest TEXT NOT NULL,
                taskId TEXT NOT NULL,
                stepId TEXT NOT NULL,
                action TEXT NOT NULL,
                targetPackage TEXT,
                grantId TEXT,
                authorizationGeneration INTEGER NOT NULL,
                profileId TEXT,
                sessionId TEXT NOT NULL,
                status TEXT NOT NULL,
                outcome TEXT,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_operation_claim_status ON operation_claims(status)")
        createRecoveryBindings(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Additive only: preserve pre-existing attempts, attestations and operation claims.
        if (oldVersion < 3) {
            error("Unsupported legacy ledger: preserve for recovery")
        }
        if (oldVersion < 4) createOperationClaimsTable(db)
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE attempts ADD COLUMN profileSessionId TEXT")
            db.execSQL("ALTER TABLE attempts ADD COLUMN profileGeneration INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE attestations ADD COLUMN profileSessionId TEXT")
            db.execSQL("ALTER TABLE attestations ADD COLUMN profileGeneration INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE attestations ADD COLUMN projectionStatus TEXT NOT NULL DEFAULT 'NONE'")
        }
        if (oldVersion < 7) createRecoveryBindings(db)
    }

    private fun createOperationClaimsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS operation_claims (
                operationId TEXT PRIMARY KEY,
                proposalDigest TEXT NOT NULL,
                taskId TEXT NOT NULL,
                stepId TEXT NOT NULL,
                action TEXT NOT NULL,
                targetPackage TEXT,
                grantId TEXT,
                authorizationGeneration INTEGER NOT NULL,
                profileId TEXT,
                sessionId TEXT NOT NULL,
                status TEXT NOT NULL,
                outcome TEXT,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_operation_claim_status ON operation_claims(status)")
    }

    internal data class AttemptRow(
        val attemptId: String,
        val operationId: String,
        val taskId: String,
        val stepId: String,
        val action: String,
        val target: String,
        val targetPackage: String?,
        val grantId: String?,
        val authorizationGeneration: Long,
        val profileId: String?,
        val profileSessionId: String?,
        val profileGeneration: Long,
        val sessionId: String,
        val providerPackage: String?,
        val providerInstallTime: Long?,
        val providerVersion: String?,
        val dispatchedAt: Long,
        val requiresPlayback: Boolean,
        val requiresCamera: Boolean,
        val status: String
    )

    private fun barred(db: SQLiteDatabase, task: String, profile: String?): Boolean =
        db.rawQuery("SELECT seal,profile FROM recovery_binding WHERE taskId=?", arrayOf(task)).use {
            it.moveToFirst() && (it.getString(0).isNotEmpty() || (profile != null && profile != it.getString(1)))
        }

    fun insertAttempt(
        attemptId: String,
        request: AttemptRequest,
        dispatchedAt: Long,
        sessionId: String,
        provider: AttestationAuthority.ProviderIdentity
    ): Boolean {
        val values = android.content.ContentValues().apply {
            put("attemptId", attemptId)
            put("operationId", request.operationId)
            put("taskId", request.taskId)
            put("stepId", request.stepId)
            put("action", request.action)
            put("target", request.target)
            put("targetPackage", request.targetPackage)
            put("grantId", request.grantId)
            put("authorizationGeneration", request.authorizationGeneration)
            put("profileId", request.profileId)
            put("profileSessionId", request.profileSessionId)
            put("profileGeneration", request.profileGeneration)
            put("sessionId", sessionId)
            put("providerPackage", provider.packageName)
            put("providerInstallTime", provider.installTime)
            put("providerVersion", provider.version)
            put("dispatchedAt", dispatchedAt)
            put("requiresPlayback", if (request.requiresPlayback) 1 else 0)
            put("requiresCamera", if (request.requiresCamera) 1 else 0)
            put("status", ATTEMPT_LIVE)
        }
        val db = writableDatabase
        db.beginTransaction()
        return try {
            if (barred(db, request.taskId, request.profileId)) return false
            // This status check and insert share the cancellation transaction boundary.
            if (operationStatus(db, request.operationId) in setOf(ATTEMPT_CANCELLED, ATTEMPT_REVOKED)) {
                return false
            }
            val inserted = db.insert("attempts", null, values) >= 0
            if (inserted) db.setTransactionSuccessful()
            inserted
        } finally {
            db.endTransaction()
        }
    }

    fun attemptRow(attemptId: String): AttemptRow? {
        readableDatabase.query(
            "attempts", null, "attemptId = ?", arrayOf(attemptId), null, null, null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            fun text(name: String): String? = if (cursor.isNull(cursor.getColumnIndexOrThrow(name))) null
            else cursor.getString(cursor.getColumnIndexOrThrow(name))
            return AttemptRow(
                attemptId = cursor.getString(cursor.getColumnIndexOrThrow("attemptId")),
                operationId = cursor.getString(cursor.getColumnIndexOrThrow("operationId")),
                taskId = cursor.getString(cursor.getColumnIndexOrThrow("taskId")),
                stepId = cursor.getString(cursor.getColumnIndexOrThrow("stepId")),
                action = cursor.getString(cursor.getColumnIndexOrThrow("action")),
                target = cursor.getString(cursor.getColumnIndexOrThrow("target")),
                targetPackage = text("targetPackage"),
                grantId = text("grantId"),
                authorizationGeneration = cursor.getLong(cursor.getColumnIndexOrThrow("authorizationGeneration")),
                profileId = text("profileId"),
                profileSessionId = text("profileSessionId"),
                profileGeneration = cursor.getLong(cursor.getColumnIndexOrThrow("profileGeneration")),
                sessionId = cursor.getString(cursor.getColumnIndexOrThrow("sessionId")),
                providerPackage = text("providerPackage"),
                providerInstallTime = if (cursor.isNull(cursor.getColumnIndexOrThrow("providerInstallTime"))) null
                else cursor.getLong(cursor.getColumnIndexOrThrow("providerInstallTime")),
                providerVersion = text("providerVersion"),
                dispatchedAt = cursor.getLong(cursor.getColumnIndexOrThrow("dispatchedAt")),
                requiresPlayback = cursor.getInt(cursor.getColumnIndexOrThrow("requiresPlayback")) != 0,
                requiresCamera = cursor.getInt(cursor.getColumnIndexOrThrow("requiresCamera")) != 0,
                status = cursor.getString(cursor.getColumnIndexOrThrow("status"))
            )
        }
    }

    fun abandonAttempt(attemptId: String): Boolean {
        val values = android.content.ContentValues().apply { put("status", ATTEMPT_ABANDONED) }
        return writableDatabase.update("attempts", values,
            "attemptId = ? AND status = ?", arrayOf(attemptId, ATTEMPT_LIVE)) == 1
    }

    fun insertAttestation(
        handle: String,
        row: AttemptRow,
        goal: String,
        proof: SingleActionProof?,
        verifiedAt: Long,
        issuedAt: Long,
        expiresAt: Long,
        outcome: String
    ): Boolean {
        val digest = proof?.digest ?: canonicalGoalDigest(goal, row, verifiedAt)
        val values = android.content.ContentValues().apply {
            put("handle", handle)
            put("operationId", row.operationId)
            put("attemptId", row.attemptId)
            put("taskId", row.taskId)
            put("stepId", row.stepId)
            put("action", row.action)
            put("target", row.target)
            put("targetPackage", row.targetPackage)
            put("profileId", row.profileId)
            put("profileSessionId", row.profileSessionId)
            put("profileGeneration", row.profileGeneration)
            put("sessionId", row.sessionId)
            put("providerPackage", row.providerPackage)
            put("providerInstallTime", row.providerInstallTime)
            put("providerVersion", row.providerVersion)
            put("authorizationGeneration", row.authorizationGeneration)
            put("grantId", row.grantId)
            put("outcome", outcome)
            put("evidenceDigest", digest)
            put("verifiedAt", verifiedAt)
            put("issuedAt", issuedAt)
            put("expiresAt", expiresAt)
            put("status", STATUS_ISSUED)
        }
        writableDatabase.beginTransaction()
        return try {
            val inserted = writableDatabase.insert("attestations", null, values) >= 0
            // The attempt is closed by issuance: one attempt can back at most one
            // attestation, which is what rejects re-issue of an old operation.
            val closed = if (inserted) {
                val values2 = android.content.ContentValues().apply { put("status", ATTEMPT_ATTESTED) }
                writableDatabase.update(
                    "attempts", values2, "attemptId = ? AND status = ?",
                    arrayOf(row.attemptId, ATTEMPT_LIVE)
                ) == 1
            } else false
            if (inserted && closed) {
                writableDatabase.setTransactionSuccessful()
                true
            } else false
        } finally {
            writableDatabase.endTransaction()
        }
    }

    fun consume(
        handle: String,
        consumerId: String,
        now: Long,
        currentAuthorizationGeneration: Long,
        currentSessionId: String
    ): ConsumedAttestation? {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val existing = readClaims(db, handle) ?: return null
            val invalidationReason = when {
                existing.sessionId != currentSessionId -> "process session changed before consume"
                existing.authorizationGeneration != currentAuthorizationGeneration ->
                    "authorization generation changed before consume"
                else -> null
            }
            if (invalidationReason != null) {
                val revoked = android.content.ContentValues().apply {
                    put("status", STATUS_REVOKED)
                    put("revocationReason", invalidationReason)
                    put("consumedAt", now)
                }
                val changed = db.update(
                    "attestations", revoked,
                    "handle = ? AND status = ?", arrayOf(handle, STATUS_ISSUED)
                )
                if (changed == 1) {
                    val closed = android.content.ContentValues().apply { put("status", ATTEMPT_REVOKED) }
                    db.update(
                        "attempts", closed,
                        "attemptId = ? AND status IN (?, ?)",
                        arrayOf(existing.attemptId, ATTEMPT_LIVE, ATTEMPT_ATTESTED)
                    )
                    db.setTransactionSuccessful()
                }
                return null
            }
            val values = android.content.ContentValues().apply {
                put("status", STATUS_CONSUMED)
                put("consumedAt", now)
                put("consumerId", consumerId)
                put("projectionStatus", if (consumerId == AttestationAuthority.EXPERIENCE_MEMORY_CONSUMER_ID) "PENDING" else "NONE")
            }
            val updated = db.update(
                "attestations", values,
                "handle = ? AND status = ? AND expiresAt > ?",
                arrayOf(handle, STATUS_ISSUED, now.toString())
            )
            if (updated != 1) return null
            val claims = readClaims(db, handle) ?: return null
            // A cancelled or revoked operation must not yield a usable attestation even
            // when the row was still ISSUED at the moment of the flip.
            val operationStatus = operationStatus(db, claims.operationId)
            if (operationStatus == ATTEMPT_CANCELLED || operationStatus == ATTEMPT_REVOKED) {
                return null
            }
            db.setTransactionSuccessful()
            claims
        } finally {
            db.endTransaction()
        }
    }



    fun pendingExperienceClaims(limit: Int): List<ConsumedAttestation> {
        val db = readableDatabase
        val handles = mutableListOf<String>()
        db.query(
            "attestations", arrayOf("handle"),
            "status = ? AND consumerId = ? AND projectionStatus = ?",
            arrayOf(STATUS_CONSUMED, AttestationAuthority.EXPERIENCE_MEMORY_CONSUMER_ID, "PENDING"),
            null, null, "issuedAt ASC", limit.coerceIn(1, 512).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) handles += cursor.getString(0)
        }
        return handles.mapNotNull { readClaims(db, it) }
    }

    fun isExperienceProjectionPending(handle: String): Boolean {
        readableDatabase.query(
            "attestations", arrayOf("handle"),
            "handle = ? AND status = ? AND consumerId = ? AND projectionStatus = ?",
            arrayOf(handle, STATUS_CONSUMED, AttestationAuthority.EXPERIENCE_MEMORY_CONSUMER_ID, "PENDING"),
            null, null, null
        ).use { cursor -> return cursor.moveToFirst() }
    }

    fun acknowledgeExperienceProjection(handle: String, outcome: String): Boolean {
        if (outcome !in setOf("PERSISTED", "DISCARDED")) return false
        val values = android.content.ContentValues().apply { put("projectionStatus", outcome) }
        return writableDatabase.update(
            "attestations", values,
            "handle = ? AND status = ? AND consumerId = ? AND projectionStatus = ?",
            arrayOf(handle, STATUS_CONSUMED, AttestationAuthority.EXPERIENCE_MEMORY_CONSUMER_ID, "PENDING")
        ) == 1
    }

    fun claimSpecialistOperation(
        operationId: String,
        proposalDigest: String,
        binding: SpecialistOperationClaimBinding,
        sessionId: String,
        now: Long
    ): String {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            db.query("operation_claims", null, "operationId = ?", arrayOf(operationId), null, null, null).use { cursor ->
                if (cursor.moveToFirst()) {
                    val same = cursor.getString(cursor.getColumnIndexOrThrow("proposalDigest")) == proposalDigest &&
                        cursor.getString(cursor.getColumnIndexOrThrow("taskId")) == binding.taskId &&
                        cursor.getString(cursor.getColumnIndexOrThrow("stepId")) == binding.stepId &&
                        cursor.getString(cursor.getColumnIndexOrThrow("action")) == binding.action &&
                        nullableText(cursor, "targetPackage") == binding.targetPackage &&
                        nullableText(cursor, "grantId") == binding.grantId &&
                        // An existing operation ID + proposal digest is a replay tombstone
                        // across authorization epochs; a new epoch must not rebind or redispatch it.
                        nullableText(cursor, "profileId") == binding.profileId &&
                        cursor.getString(cursor.getColumnIndexOrThrow("sessionId")) == sessionId
                    return if (same) "DUPLICATE" else "DENIED"
                }
            }
            if (barred(db, binding.taskId, binding.profileId) || operationStatus(db, operationId) != null) return "DENIED"
            val count = db.rawQuery("SELECT COUNT(*) FROM operation_claims", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else OPERATION_CLAIM_CAPACITY
            }
            if (count >= OPERATION_CLAIM_CAPACITY) return "UNAVAILABLE"
            val values = android.content.ContentValues().apply {
                put("operationId", operationId)
                put("proposalDigest", proposalDigest)
                put("taskId", binding.taskId)
                put("stepId", binding.stepId)
                put("action", binding.action)
                put("targetPackage", binding.targetPackage)
                put("grantId", binding.grantId)
                put("authorizationGeneration", binding.authorizationGeneration)
                put("profileId", binding.profileId)
                put("sessionId", sessionId)
                put("status", "CLAIMED")
                put("createdAt", now)
                put("updatedAt", now)
            }
            if (db.insert("operation_claims", null, values) < 0) return "UNAVAILABLE"
            db.setTransactionSuccessful()
            "CLAIMED"
        } finally {
            db.endTransaction()
        }
    }

    private fun nullableText(cursor: android.database.Cursor, name: String): String? =
        if (cursor.isNull(cursor.getColumnIndexOrThrow(name))) null
        else cursor.getString(cursor.getColumnIndexOrThrow(name))

    fun completeSpecialistOperation(
        operationId: String,
        proposalDigest: String,
        binding: SpecialistOperationClaimBinding,
        outcome: String,
        currentSessionId: String,
        now: Long
    ): Boolean {
        if (outcome !in setOf("DENIED", "DUPLICATE", "UNKNOWN", "FAILED", "UNAVAILABLE")) return false
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val matches = db.query("operation_claims", null,
                "operationId = ? AND proposalDigest = ? AND status = ?",
                arrayOf(operationId, proposalDigest, "CLAIMED"), null, null, null).use { cursor ->
                cursor.moveToFirst() &&
                    cursor.getString(cursor.getColumnIndexOrThrow("taskId")) == binding.taskId &&
                    cursor.getString(cursor.getColumnIndexOrThrow("stepId")) == binding.stepId &&
                    cursor.getString(cursor.getColumnIndexOrThrow("action")) == binding.action &&
                    nullableText(cursor, "targetPackage") == binding.targetPackage &&
                    nullableText(cursor, "grantId") == binding.grantId &&
                    cursor.getLong(cursor.getColumnIndexOrThrow("authorizationGeneration")) == binding.authorizationGeneration &&
                    nullableText(cursor, "profileId") == binding.profileId &&
                    cursor.getString(cursor.getColumnIndexOrThrow("sessionId")) == currentSessionId
            }
            if (!matches) return false
            val values = android.content.ContentValues().apply {
                put("status", outcome)
                put("outcome", outcome)
                put("updatedAt", now)
            }
            val changed = db.update("operation_claims", values,
                "operationId = ? AND proposalDigest = ? AND status = ? AND sessionId = ?",
                arrayOf(operationId, proposalDigest, "CLAIMED", currentSessionId)) == 1
            if (changed) db.setTransactionSuccessful()
            changed
        } finally {
            db.endTransaction()
        }
    }

    fun revokeOperation(
        operationId: String, reason: String, now: Long,
        expectedTaskId: String? = null,
        stillAuthorized: () -> Boolean = { true }
    ): Int {
        if (operationId.isBlank()) return 0
        val db = writableDatabase
        db.beginTransaction()
        return try {
            if (expectedTaskId != null) {
                check(operationId in operationIdsForTask(expectedTaskId)) { "D operation ownership changed" }
                check(stillAuthorized()) { "Remediation approval expired" }
            }
            val revoked = android.content.ContentValues().apply {
                put("status", STATUS_REVOKED)
                put("revocationReason", reason)
                put("consumedAt", now)
            }
            val rows = db.update(
                "attestations", revoked,
                "operationId = ? AND status = ?", arrayOf(operationId, STATUS_ISSUED)
            )
            val claimRevoked = android.content.ContentValues().apply {
                put("status", "REVOKED")
                put("outcome", "REVOKED")
                put("updatedAt", now)
            }
            db.update("operation_claims", claimRevoked,
                "operationId = ? AND status = ?", arrayOf(operationId, "CLAIMED"))
            val discardProjection = android.content.ContentValues().apply { put("projectionStatus", "DISCARDED") }
            db.update("attestations", discardProjection,
                "operationId = ? AND status = ? AND consumerId = ? AND projectionStatus = ?",
                arrayOf(operationId, STATUS_CONSUMED, AttestationAuthority.EXPERIENCE_MEMORY_CONSUMER_ID, "PENDING"))
            val closed = android.content.ContentValues().apply { put("status", ATTEMPT_REVOKED) }
            db.update(
                "attempts", closed,
                "operationId = ? AND status NOT IN (?, ?)",
                arrayOf(operationId, ATTEMPT_REVOKED, ATTEMPT_CANCELLED)
            )
            // Stop can win before the first beginAttempt. Persist a terminal marker in
            // the same attempts table (not a second journal); insertAttempt checks it transactionally.
            if (operationStatus(db, operationId) == null) {
                val tombstone = android.content.ContentValues().apply {
                    put("attemptId", "revoked-${java.util.UUID.randomUUID()}")
                    put("operationId", operationId)
                    put("taskId", operationId)
                    put("stepId", "__operation_revoked__")
                    put("action", "__operation_revoked__")
                    put("target", "")
                    put("authorizationGeneration", 0L)
                    put("sessionId", "")
                    put("dispatchedAt", now)
                    put("requiresPlayback", 0)
                    put("requiresCamera", 0)
                    put("status", ATTEMPT_REVOKED)
                }
                check(db.insert("attempts", null, tombstone) >= 0L) {
                    "Could not persist D operation cancellation tombstone"
                }
            }
            db.setTransactionSuccessful()
            rows
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Drops settled attestations older than [olderThan] and keeps the table under [cap]
     * rows by removing the oldest settled entries. Issued rows are never removed: a
     * pending attestation stays consumable until it expires.
     */
    fun prune(olderThan: Long, cap: Int) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(
                "attestations",
                "status IN (?, ?) AND issuedAt < ?",
                arrayOf(STATUS_CONSUMED, STATUS_REVOKED, olderThan.toString())
            )
            db.execSQL(
                """
                DELETE FROM attestations WHERE handle IN (
                    SELECT handle FROM attestations WHERE status IN ('$STATUS_CONSUMED', '$STATUS_REVOKED')
                    ORDER BY issuedAt ASC LIMIT MAX(0, (SELECT COUNT(*) FROM attestations) - $cap)
                )
                """.trimIndent()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun attestationStatus(handle: String): String? {
        readableDatabase.query(
            "attestations", arrayOf("status"), "handle = ?", arrayOf(handle), null, null, null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return cursor.getString(0)
        }
    }

    /**
     * Every operation identity the ledger holds for one task. This is the authoritative
     * source for remediation: it comes from D's own tables and never from checkpoint JSON.
     */
    fun operationIdsForTask(taskId: String): Set<String> {
        if (taskId.isBlank()) return emptySet()
        val ids = sortedSetOf<String>()
        // Read a single SQLite snapshot. A cancellation tombstone is keyed by operation,
        // not by its original task, and must not confer ownership on a different task.
        val sql = """
            WITH target AS (
                SELECT operationId FROM attempts WHERE taskId=?1 AND NOT (stepId='__operation_revoked__' AND action='__operation_revoked__' AND sessionId='')
                UNION SELECT operationId FROM attestations WHERE taskId=?1
                UNION SELECT operationId FROM operation_claims WHERE taskId=?1
            )
            SELECT t.operationId, CASE WHEN
                EXISTS(SELECT 1 FROM attempts a WHERE a.operationId=t.operationId AND a.taskId<>?1
                  AND NOT (a.stepId='__operation_revoked__' AND a.action='__operation_revoked__' AND a.sessionId=''))
                OR EXISTS(SELECT 1 FROM attestations a WHERE a.operationId=t.operationId AND a.taskId<>?1)
                OR EXISTS(SELECT 1 FROM operation_claims a WHERE a.operationId=t.operationId AND a.taskId<>?1)
                THEN 2 ELSE 1 END FROM target t
        """.trimIndent()
        readableDatabase.rawQuery(sql, arrayOf(taskId)).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                check(!id.isNullOrBlank() && cursor.getInt(1) == 1) { "Ambiguous D operation" }
                ids += id
            }
        }
        return ids
    }

    /**
     * Closure proof for one operation across attempts, attestations and claims.
     *
     * An attempt is live while it is LIVE or ATTESTED; an attestation is live while ISSUED
     * (still spendable); a claim is live while CLAIMED (still may be completed).
     */
    fun operationClosures(ids: Set<String>): Map<String, OperationClosure> {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            ids.associateWith { operationClosure(it) }.also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    fun operationClosure(operationId: String): OperationClosure {
        if (operationId.isBlank()) return OperationClosure.UNPROVEN
        val db = writableDatabase
        fun count(table: String, selection: String, args: Array<String>): Int =
            db.query(table, arrayOf("COUNT(*)"), selection, args, null, null, null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
        val liveAttempts = count(
            "attempts", "operationId = ? AND status IN (?, ?)",
            arrayOf(operationId, ATTEMPT_LIVE, ATTEMPT_ATTESTED)
        )
        val liveAttestations = count(
            "attestations", "operationId = ? AND status = ?",
            arrayOf(operationId, STATUS_ISSUED)
        )
        val liveClaims = count(
            "operation_claims", "operationId = ? AND status = ?",
            arrayOf(operationId, "CLAIMED")
        )
        return OperationClosure(operationId, liveAttempts, liveAttestations, liveClaims, operationStatus(db, operationId) != null)
    }

    /** Confirmed revocation state of an operation, read back from the ledger. */
    fun operationIsClosed(operationId: String): Boolean = operationClosure(operationId).closed

    fun operationStatus(operationId: String): String? = operationStatus(writableDatabase, operationId)

    private fun operationStatus(db: SQLiteDatabase, operationId: String): String? {
        db.query(
            "attempts", arrayOf("status"), "operationId = ?", arrayOf(operationId), null, null, null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val status = cursor.getString(0)
                if (status == ATTEMPT_CANCELLED || status == ATTEMPT_REVOKED) return status
            }
        }
        return null
    }

    private fun readClaims(db: SQLiteDatabase, handle: String): ConsumedAttestation? {
        db.query("attestations", null, "handle = ?", arrayOf(handle), null, null, null).use { cursor ->
            if (!cursor.moveToFirst()) return null
            fun text(name: String): String? = if (cursor.isNull(cursor.getColumnIndexOrThrow(name))) null
            else cursor.getString(cursor.getColumnIndexOrThrow(name))
            fun long(name: String): Long? = if (cursor.isNull(cursor.getColumnIndexOrThrow(name))) null
            else cursor.getLong(cursor.getColumnIndexOrThrow(name))
            return ConsumedAttestation(
                handle = cursor.getString(cursor.getColumnIndexOrThrow("handle")),
                operationId = cursor.getString(cursor.getColumnIndexOrThrow("operationId")),
                attemptId = cursor.getString(cursor.getColumnIndexOrThrow("attemptId")),
                taskId = cursor.getString(cursor.getColumnIndexOrThrow("taskId")),
                stepId = cursor.getString(cursor.getColumnIndexOrThrow("stepId")),
                action = cursor.getString(cursor.getColumnIndexOrThrow("action")),
                target = cursor.getString(cursor.getColumnIndexOrThrow("target")),
                targetPackage = text("targetPackage"),
                profileId = text("profileId"),
                profileSessionId = text("profileSessionId"),
                profileGeneration = cursor.getLong(cursor.getColumnIndexOrThrow("profileGeneration")),
                sessionId = cursor.getString(cursor.getColumnIndexOrThrow("sessionId")),
                providerPackage = text("providerPackage"),
                providerInstallTime = long("providerInstallTime"),
                providerVersion = text("providerVersion"),
                authorizationGeneration = cursor.getLong(cursor.getColumnIndexOrThrow("authorizationGeneration")),
                grantId = text("grantId"),
                outcome = cursor.getString(cursor.getColumnIndexOrThrow("outcome")),
                evidenceDigest = cursor.getString(cursor.getColumnIndexOrThrow("evidenceDigest")),
                verifiedAt = cursor.getLong(cursor.getColumnIndexOrThrow("verifiedAt")),
                issuedAt = cursor.getLong(cursor.getColumnIndexOrThrow("issuedAt")),
                expiresAt = cursor.getLong(cursor.getColumnIndexOrThrow("expiresAt")),
                consumerId = text("consumerId").orEmpty()
            )
        }
    }

    private fun canonicalGoalDigest(goal: String, row: AttemptRow, verifiedAt: Long): String {
        val canonical = listOf(
            "GOAL", row.operationId, row.attemptId, row.action,
            row.target.lowercase(Locale.ROOT), goal.trim().lowercase(Locale.ROOT), verifiedAt.toString()
        ).joinToString("\u001f")
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val DB_NAME = "asu-attestation.db"
        private const val DB_VERSION = 7
        private const val OPERATION_CLAIM_CAPACITY = 16384

        internal const val ATTEMPT_LIVE = "LIVE"
        internal const val ATTEMPT_ATTESTED = "ATTESTED"
        internal const val ATTEMPT_CANCELLED = "CANCELLED"
        internal const val ATTEMPT_REVOKED = "REVOKED"
        internal const val ATTEMPT_ABANDONED = "ABANDONED"

        internal const val STATUS_ISSUED = "ISSUED"
        internal const val STATUS_CONSUMED = "CONSUMED"
        internal const val STATUS_REVOKED = "REVOKED"
    }
}
