package com.example.asu.monitor

import android.content.Context
import com.example.asu.ExecutionControl
import android.os.SystemClock
import java.security.MessageDigest
import java.util.UUID
import com.example.asu.policy.AuthorizationGeneration

internal data class OneShotGrantState(
    val grantId: String,
    val action: String,
    val inputFingerprint: String,
    val issuedAtElapsedMs: Long,
    val expiresAtElapsedMs: Long
) {
    fun matches(
        expectedGrantId: String,
        expectedAction: String,
        expectedFingerprint: String,
        nowElapsedMs: Long
    ): Boolean = grantId == expectedGrantId &&
        action == expectedAction &&
        inputFingerprint == expectedFingerprint &&
        nowElapsedMs >= issuedAtElapsedMs &&
        nowElapsedMs < expiresAtElapsedMs &&
        expiresAtElapsedMs - issuedAtElapsedMs == OneShotGrantStore.TTL_MS
}

/** Grant OFF -> satu aksi: terikat pada parameter persis, sekali pakai, TTL 10 detik. */
class OneShotGrantStore(
    context: Context,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(ModeStore.PREFS_NAME, Context.MODE_PRIVATE)

    fun issue(
        action: String,
        target: String,
        details: String = "",
        taskId: String = "",
        stepId: String = ""
    ): String? = synchronized(ModeStore.LOCK) {
        val mode = try { ModeStore(appContext).get() } catch (_: Exception) {
            invalidateUnlocked()
            return@synchronized null
        }
        val ticket = ExecutionControl.ticket(appContext)
        if (!ExecutionControl.valid(appContext, ticket) ||
            (taskId.isNotEmpty() && !ExecutionControl.allowedTask(appContext, taskId)) ||
            mode != AsuMode.OFF || ModeGate.forTool(action) == ModeAction.UNKNOWN) {
            invalidateUnlocked()
            return@synchronized null
        }
        val now = safeNow() ?: run { invalidateUnlocked(); return@synchronized null }
        if (now > Long.MAX_VALUE - TTL_MS) {
            invalidateUnlocked()
            return@synchronized null
        }

        val id = UUID.randomUUID().toString()
        val inputHash = fingerprint(action, target, details, taskId, stepId)
        val saved = try {
            prefs.edit()
                .putString(KEY_ID, id)
                .putString(KEY_ACTION, action)
                .putString(KEY_FINGERPRINT, inputHash)
                .putLong(KEY_ISSUED_AT, now)
                .putLong(KEY_EXPIRES_AT, now + TTL_MS)
                .commit()
        } catch (_: Exception) { false }
        if (saved && ExecutionControl.valid(appContext, ticket)) {
            live = id to ticket
            AuthorizationGeneration.advance()
            id
        } else {
            invalidateUnlocked()
            null
        }
    }

    fun consume(
        grantId: String,
        action: String,
        target: String,
        details: String = "",
        taskId: String = "",
        stepId: String = ""
    ): Boolean = synchronized(ModeStore.LOCK) {
        val mode = try { ModeStore(appContext).get() } catch (_: Exception) {
            invalidateUnlocked()
            return@synchronized false
        }
        val binding = live
        if (binding == null || binding.first != grantId || binding.second != ExecutionControl.ticket(appContext) ||
            !ExecutionControl.valid(appContext, binding.second) || mode != AsuMode.OFF) {
            invalidateUnlocked()
            return@synchronized false
        }
        val state = readStateUnlocked() ?: return@synchronized false
        val now = safeNow() ?: run { invalidateUnlocked(); return@synchronized false }
        val expected = fingerprint(action, target, details, taskId, stepId)
        if (!state.matches(grantId, action, expected, now)) {
            invalidateUnlocked()
            return@synchronized false
        }
        // Penghapusan harus tersimpan sebelum aksi eksternal dimulai.
        clearUnlocked()
    }

    fun clear(): Boolean = synchronized(ModeStore.LOCK) { invalidateUnlocked() }

    private fun readStateUnlocked(): OneShotGrantState? {
        return try {
            val id = prefs.getString(KEY_ID, null) ?: return null
            val action = prefs.getString(KEY_ACTION, null) ?: return null
            val hash = prefs.getString(KEY_FINGERPRINT, null) ?: return null
            OneShotGrantState(
                grantId = id,
                action = action,
                inputFingerprint = hash,
                issuedAtElapsedMs = prefs.getLong(KEY_ISSUED_AT, -1L),
                expiresAtElapsedMs = prefs.getLong(KEY_EXPIRES_AT, -1L)
            )
        } catch (_: Exception) {
            invalidateUnlocked()
            null
        }
    }

    private fun invalidateUnlocked(): Boolean {
        val hadGrant = try { prefs.getString(KEY_ID, null) != null } catch (_: Exception) { false }
        val cleared = clearUnlocked()
        if (hadGrant) AuthorizationGeneration.advance()
        return cleared
    }

    private fun safeNow(): Long? = try {
        clock().takeIf { it >= 0L }
    } catch (_: Exception) { null }

    private fun clearUnlocked(): Boolean = try {
        live = null
        prefs.edit()
            .remove(KEY_ID)
            .remove(KEY_ACTION)
            .remove(KEY_FINGERPRINT)
            .remove(KEY_ISSUED_AT)
            .remove(KEY_EXPIRES_AT)
            .commit()
    } catch (_: Exception) { false }

    private fun fingerprint(action: String, target: String, details: String, taskId: String, stepId: String): String {
        val payload = listOf(action, target, details, taskId, stepId)
            .joinToString(separator = "") { "${it.length}:$it" }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        // The 10s approval is for one live call chain. A restored preference
        // record alone can never confer authority after process loss or failed I/O.
        // All access under ModeStore.LOCK.
        private var live: Pair<String, ExecutionControl.Ticket>? = null
        internal fun revokeLiveLocked() { live = null }

        const val TTL_MS = 10_000L
        const val KEY_ID = "one_shot_grant_id"
        const val KEY_ACTION = "one_shot_grant_action"
        const val KEY_FINGERPRINT = "one_shot_grant_fingerprint"
        const val KEY_ISSUED_AT = "one_shot_grant_issued_elapsed"
        const val KEY_EXPIRES_AT = "one_shot_grant_expires_elapsed"
    }
}
