package com.example.asu.policy

import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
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
        check(value < Long.MAX_VALUE) { "Authorization generation exhausted" }
        value += 1L
        return value
    }
    @Synchronized fun <T> change(block: () -> T): T = try {
        block()
    } finally {
        check(value < Long.MAX_VALUE) { "Authorization generation exhausted" }
        value += 1L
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
    /**
     * Proof requirement fixed at dispatch time from the goal classifiers
     * (`MediaPlaybackVerificationPolicy` / `GoalCoveragePolicy`). Recorded here so the
     * ledger stays self-contained and a later caller cannot weaken the requirement.
     */
    val requiresPlayback: Boolean = false,
    val requiresCamera: Boolean = false
)

/** Claims handed to a consumer that successfully spent an attestation. */
data class ConsumedAttestation(
    val operationId: String,
    val attemptId: String,
    val taskId: String,
    val stepId: String,
    val action: String,
    val target: String,
    val targetPackage: String?,
    val profileId: String?,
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

    /** Injected clock, tests only. */
    internal var clock: () -> Long = System::currentTimeMillis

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
            request.grantId?.isBlank() == true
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
        goalVerified: Boolean,
        proof: SingleActionProof?,
        goal: String
    ): GoalAttestation? {
        val store = ledgerOrNull(context) ?: return null
        if (!goalVerified) return null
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
                        verifiedAt = proof?.verifiedAt ?: now,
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

    /** Ledger status for diagnostics: ISSUED, CONSUMED, REVOKED or null. */
    fun statusOf(context: Context, handle: String): String? =
        ledgerOrNull(context)?.attestationStatus(handle)

    internal fun currentSessionId(): String = sessionId

    private fun proofMatches(
        row: AttestationLedger.AttemptRow,
        proof: SingleActionProof?,
        now: Long
    ): Boolean {
        if (row.requiresPlayback && proof?.kind != ProofKind.PLAYBACK) return false
        if (row.requiresCamera && proof?.kind != ProofKind.CAMERA) return false
        if (proof == null) return true
        if (proof.attemptId != row.attemptId) return false
        if (proof.operationId != row.operationId) return false
        if (!proof.action.equals(row.action, ignoreCase = true)) return false
        if (!proof.target.equals(row.target, ignoreCase = true)) return false
        if (proof.verifiedAt < row.dispatchedAt) return false
        if (now - proof.verifiedAt > MAX_PROOF_AGE_MS) return false
        if (proof.targetPackage != null && row.targetPackage != null &&
            !proof.targetPackage.equals(row.targetPackage, ignoreCase = true)
        ) return false
        return true
    }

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
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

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
                revocationReason TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_attest_operation ON attestations(operationId)")
        db.execSQL("CREATE UNIQUE INDEX idx_attest_attempt ON attestations(attemptId)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Ledger data is derived from live evidence; a schema change drops and rebuilds.
        db.execSQL("DROP TABLE IF EXISTS attestations")
        db.execSQL("DROP TABLE IF EXISTS attempts")
        onCreate(db)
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
        val sessionId: String,
        val providerPackage: String?,
        val providerInstallTime: Long?,
        val providerVersion: String?,
        val dispatchedAt: Long,
        val requiresPlayback: Boolean,
        val requiresCamera: Boolean,
        val status: String
    )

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
            put("sessionId", sessionId)
            put("providerPackage", provider.packageName)
            put("providerInstallTime", provider.installTime)
            put("providerVersion", provider.version)
            put("dispatchedAt", dispatchedAt)
            put("requiresPlayback", if (request.requiresPlayback) 1 else 0)
            put("requiresCamera", if (request.requiresCamera) 1 else 0)
            put("status", ATTEMPT_LIVE)
        }
        return writableDatabase.insert("attempts", null, values) >= 0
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

    fun revokeOperation(operationId: String, reason: String, now: Long): Int {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val revoked = android.content.ContentValues().apply {
                put("status", STATUS_REVOKED)
                put("revocationReason", reason)
                put("consumedAt", now)
            }
            val rows = db.update(
                "attestations", revoked,
                "operationId = ? AND status = ?", arrayOf(operationId, STATUS_ISSUED)
            )
            val closed = android.content.ContentValues().apply { put("status", ATTEMPT_REVOKED) }
            db.update(
                "attempts", closed,
                "operationId = ? AND status IN (?, ?)",
                arrayOf(operationId, ATTEMPT_LIVE, ATTEMPT_ATTESTED)
            )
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
                operationId = cursor.getString(cursor.getColumnIndexOrThrow("operationId")),
                attemptId = cursor.getString(cursor.getColumnIndexOrThrow("attemptId")),
                taskId = cursor.getString(cursor.getColumnIndexOrThrow("taskId")),
                stepId = cursor.getString(cursor.getColumnIndexOrThrow("stepId")),
                action = cursor.getString(cursor.getColumnIndexOrThrow("action")),
                target = cursor.getString(cursor.getColumnIndexOrThrow("target")),
                targetPackage = text("targetPackage"),
                profileId = text("profileId"),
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
        private const val DB_VERSION = 3

        internal const val ATTEMPT_LIVE = "LIVE"
        internal const val ATTEMPT_ATTESTED = "ATTESTED"
        internal const val ATTEMPT_CANCELLED = "CANCELLED"
        internal const val ATTEMPT_REVOKED = "REVOKED"

        internal const val STATUS_ISSUED = "ISSUED"
        internal const val STATUS_CONSUMED = "CONSUMED"
        internal const val STATUS_REVOKED = "REVOKED"
    }
}
