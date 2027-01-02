package com.example.asu.chat

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import java.lang.ref.WeakReference
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.monitor.ModeGate
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.prefs.UserPrefs
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Runtime owner authority for checkpoint remediation.
 *
 * The app has no separate owner credential, so this reuses the two authorities it already
 * trusts and adds nothing invented:
 *
 * - **Runtime presence**: the request comes from an Activity that is currently RESUMED, and the
 *   device is unlocked ([ModeGate.isScreenInteractive]). A caller-supplied boolean is never the
 *   proof; the ticket carries what was observed when the owner confirmed.
 * - **Active profile/session**: [UserPrefs.currentChatHistoryScope], the same scope the memory
 *   engine uses. If the profile, session or generation changes, the approval is void.
 *
 * The owner must also type the exact task ID. The confirmation is turned into a single-use,
 * short-lived, HMAC-signed [OwnerApprovalTicket] bound to the task, the evidence digest and the
 * scope it was issued under. The repository only accepts such a ticket, verifies it again when
 * the destructive step starts, and cannot be steered by a caller-provided flag.
 */
internal data class OwnerApprovalTicket(
    val taskId: String,
    val evidenceSha256: String,
    val scope: ChatHistoryScope?,
    val issuedAt: Long,
    val expiresAt: Long,
    internal val nonce: String,
    internal val activity: WeakReference<ComponentActivity>,
    internal val signature: String
)

internal object OwnerRemediationApproval {

    /** Long enough for a human to read the dialog, short enough that a stale view cannot act. */
    const val TTL_MS = 120_000L
    const val ACTOR = "device-owner(foreground-unlocked-ui)"

    private const val TAG = "aSuRemediationAuth"

    private val key: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val issuedNonces = java.util.concurrent.ConcurrentHashMap<String, OwnerApprovalTicket>()
    private val random = SecureRandom()

    sealed interface Issue {
        data class Issued(val ticket: OwnerApprovalTicket) : Issue
        data class Rejected(val reason: String) : Issue
    }

    sealed interface Verdict {
        data object Valid : Verdict
        data class Invalid(val reason: String) : Verdict
    }

    /**
     * Turns an owner confirmation into a ticket, or refuses. Every rejection happens before any
     * write, so a refused request leaves planner, ledger and audit records untouched.
     */
    fun request(
        context: Context,
        taskId: String,
        evidenceSha256: String,
        typedConfirmation: String,
        activity: ComponentActivity,
        scope: ChatHistoryScope?
    ): Issue {
        val now = System.currentTimeMillis()
        if (taskId.isBlank()) return Issue.Rejected("ID tugas kosong")
        if (evidenceSha256.isBlank()) return Issue.Rejected("Bukti checkpoint tidak dikenal")
        if (activity.lifecycle.currentState != Lifecycle.State.RESUMED) {
            return Issue.Rejected("Pemulihan hanya boleh dimulai dari layar aplikasi yang sedang aktif")
        }
        if (!ModeGate.isScreenInteractive(context)) {
            return Issue.Rejected("Buka kunci perangkat sebelum memulai pemulihan")
        }
        if (!isCurrentScope(context, scope)) {
            return Issue.Rejected("Profil atau sesi berubah; buka ulang layar pemulihan")
        }
        if (typedConfirmation.trim() != taskId.trim()) {
            return Issue.Rejected("Konfirmasi tidak cocok dengan ID tugas")
        }
        purgeExpired(now)
        val nonce = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val expiresAt = now + TTL_MS
        val signature = sign(taskId, evidenceSha256, scope, now, expiresAt, nonce)
        val ticket = OwnerApprovalTicket(
            taskId, evidenceSha256, scope, now, expiresAt, nonce, WeakReference(activity), signature
        )
        issuedNonces[nonce] = ticket
        return Issue.Issued(ticket)
    }

    /**
     * Re-validates a ticket at the point of use and spends it. A ticket is single-use: a second
     * attempt with the same ticket is rejected, so a replayed Intent or a double tap cannot
     * drive a second remediation.
     */
    fun verify(
        context: Context,
        ticket: OwnerApprovalTicket?,
        taskId: String,
        evidenceSha256: String,
        now: Long = System.currentTimeMillis()
    ): Verdict {
        val t = ticket ?: return Verdict.Invalid("Pemulihan membutuhkan persetujuan pemilik perangkat")
        purgeExpired(now)
        if (t.taskId != taskId || t.evidenceSha256 != evidenceSha256) {
            return Verdict.Invalid("Persetujuan tidak cocok dengan tugas atau bukti yang ditampilkan")
        }
        if (now < t.issuedAt || now >= t.expiresAt) return Verdict.Invalid("Persetujuan kedaluwarsa; ulangi konfirmasi")
        if (!issuedNonces.remove(t.nonce, t)) {
            return Verdict.Invalid("Persetujuan sudah dipakai; ulangi konfirmasi")
        }
        val expected = sign(t.taskId, t.evidenceSha256, t.scope, t.issuedAt, t.expiresAt, t.nonce)
        if (!MessageDigest.isEqual(expected.toByteArray(), t.signature.toByteArray())) {
            return Verdict.Invalid("Persetujuan tidak sah")
        }
        if (t.activity.get()?.lifecycle?.currentState != Lifecycle.State.RESUMED) {
            return Verdict.Invalid("Layar pemulihan tidak aktif")
        }
        if (!isCurrentScope(context, t.scope)) {
            return Verdict.Invalid("Profil atau sesi berubah sejak persetujuan; ulangi konfirmasi")
        }
        if (!ModeGate.isScreenInteractive(context)) {
            return Verdict.Invalid("Perangkat terkunci; ulangi konfirmasi")
        }
        return Verdict.Valid
    }

    /** Only for continuing an already verified request, never for ticket admission. */
    fun stillActive(context: Context, ticket: OwnerApprovalTicket?): Boolean =
        ticket != null && System.currentTimeMillis() in ticket.issuedAt until ticket.expiresAt &&
            ticket.activity.get()?.lifecycle?.currentState == Lifecycle.State.RESUMED &&
            isCurrentScope(context, ticket.scope) && ModeGate.isScreenInteractive(context)

    /** Pseudonymous actor label: a stable digest, never the raw profile or session identity. */
    fun actorFor(scope: ChatHistoryScope?): String {
        val profile = scope?.profileId ?: return ACTOR
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(profile.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(12)
        return "$ACTOR profile:$digest"
    }

    private fun isCurrentScope(context: Context, scope: ChatHistoryScope?): Boolean = try {
        // A null scope can also mean unreadable preferences. Never authorize on absence.
        scope != null && UserPrefs(context.applicationContext).recoveryScope() == scope
    } catch (error: Exception) {
        Log.e(TAG, "REMEDIATION_SCOPE_READ_FAILED", error)
        false
    }

    private fun purgeExpired(now: Long) {
        issuedNonces.entries.removeIf { it.value.expiresAt <= now }
    }

    private fun sign(
        taskId: String,
        digest: String,
        scope: ChatHistoryScope?,
        issuedAt: Long,
        expiresAt: Long,
        nonce: String
    ): String {
        val payload = listOf(
            taskId, digest, scope?.profileId ?: "-", scope?.sessionId ?: "-",
            scope?.generation?.toString() ?: "-", issuedAt.toString(), expiresAt.toString(), nonce
        ).joinToString("|")
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        return mac.doFinal(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
