package com.example.asu.chat

import android.content.Context
import android.os.SystemClock
import com.example.asu.ExecutionControl
import com.example.asu.monitor.ModeStore
import com.example.asu.core.AsuMode
import com.example.asu.executor.*
import com.example.asu.policy.*
import java.util.UUID

/** A short-lived user-authored itinerary. Screen content can prove arrival,
 * never supply a subsequent URL. A process restart discards all future legs. */
internal class LinkSequence {
    private class Trip(val owner: ExecutionControl.Ticket, var plans: List<LaunchPlan>) {
        val expires = SystemClock.elapsedRealtime() + 600_000L
        val verified = mutableListOf<String>()
        val providers = mutableListOf<AttestationAuthority.ProviderIdentity>()
        val attempted = mutableSetOf<String>()
        var pending: ActionApprovalRequest? = null
        var sending = false
        var held = false
        fun current(ctx: Context) = SystemClock.elapsedRealtime() < expires &&
            ExecutionControl.valid(ctx, owner) && providers.all {
                it == AttestationAuthority.providerIdentityFor(ctx, it.packageName)
            } && verified.none { AttestationAuthority.isOperationCancelled(ctx, it) }
    }
    private var active: Trip? = null

    companion object {
        const val TAG = ";linkSequence="
        private val separator = Regex("""(?i),?\s+(?:lalu|kemudian|setelah itu)\s+""")
        fun parse(line: String): List<LaunchPlan>? {
            if (fallback.containsMatchIn(line)) return null
            return resolve(line) { false }
        }
        private val fallback = Regex("(?i),? (?:jika|kalau|bila) (?:aplikasi )?(?:tidak tersedia|tidak ada|belum terpasang) (?:pakai|gunakan) ")
        // Only an explicitly supplied fallback. Never substitute a handler after dispatch.
        internal fun resolve(line: String, available: (LaunchPlan) -> Boolean): List<LaunchPlan>? {
            if (line.length > 1536) return null
            val parts = line.split(separator)
            if (parts.size !in 2..3) return null
            val urls = mutableSetOf<String>()
            return parts.map { leg ->
                val named = LaunchPlan.alternatives(leg)
                if (named != null) {
                    if (named.any { it.action != ToolRegistry.OPEN_URI || it.pkg.length > 80 ||
                        Policy.isCoreHardBlocked(it.pkg) } || !urls.add(named.first().target)) return null
                    return@map named.firstOrNull(available) ?: return null
                }
                val pair = leg.split(fallback)
                if (pair.size !in 1..2) return null
                val options = pair.mapIndexed { n, raw ->
                    val plan = LaunchPlan.parse(if (n == 0) raw else "buka " + raw) ?: return null
                    if (plan.action != ToolRegistry.OPEN_URI || plan.pkg.length > 80 ||
                        Policy.isCoreHardBlocked(plan.pkg) || plan.target.split('/').any { it == "." || it == ".." } ||
                        !urls.add(plan.target)) return null
                    plan
                }
                if (pair.size == 1) options.first() else options.firstOrNull(available) ?: return null
            }
        }
        private fun compatible(ctx: Context, p: LaunchPlan) =
            LaunchPlan.available(ctx, listOf(p)) == p
        private const val CHANGE = "ganti tautan berikutnya "
        private const val STATUS = "status rangkaian tautan"
        fun matches(line: String) = line.equals(STATUS, true) || line.startsWith(CHANGE, true) || line.equals("lanjutkan tautan", true) ||
            line.equals("batalkan rangkaian tautan", true) ||
            (line.contains("https://", true) && separator.containsMatchIn(line))
    }

    @Synchronized fun turn(ctx: Context, line: String): String {
        val prior = active
        if (prior != null && (!prior.current(ctx) ||
                (!prior.sending && prior.pending?.let { it.isExpired || it.status == ApprovalRequestStatus.REJECTED } == true))) {
            prior.pending?.let { ActionApprovalManager.reject(it.requestId) }
            active = null
        }
        if (line.equals("batalkan rangkaian tautan", true)) {
            val trip = active ?: return "Tidak ada rangkaian tautan aktif."
            active = null
            trip.pending?.let { ActionApprovalManager.reject(it.requestId) }
            return "Sisa rangkaian dibatalkan. Tautan yang telah dikirim mungkin tetap terbuka."
        }
        if (ModeStore(ctx).get() == AsuMode.OFF) return "Mode OFF. Tidak ada tautan yang dibuka."
        if (line.equals(STATUS, true)) {
            val trip = active ?: return "Tidak ada rangkaian tautan aktif."
            val next = when {
                trip.sending -> "Pemeriksaan sedang berlangsung."
                trip.held -> "Periksa tujuan terakhir. Ganti tautan berikutnya dengan tujuan berbeda atau batalkan rangkaian tautan."
                trip.pending != null -> "Persetujuan langkah berikutnya diperlukan."
                else -> "Ketik lanjutkan tautan untuk meninjau langkah berikutnya."
            }
            return "${trip.verified.size} dari ${trip.plans.size} tujuan terverifikasi. $next"
        }
        if (line.startsWith(CHANGE, true)) {
            val trip = active ?: return "Tidak ada rangkaian tautan aktif."
            if (trip.sending) return "Tunggu hasil pemeriksaan dahulu."
            val replacement = LaunchPlan.parse("buka " + line.drop(CHANGE.length))
            if (replacement == null || replacement.action != ToolRegistry.OPEN_URI ||
                replacement.pkg.length > 80 || Policy.isCoreHardBlocked(replacement.pkg) ||
                replacement.target.split('/').any { it == "." || it == ".." } ||
                replacement.target in trip.attempted || trip.plans.any { it.target == replacement.target })
                return "Gunakan tujuan HTTPS baru yang berbeda dan sebutkan aplikasinya."
            trip.pending?.let { ActionApprovalManager.reject(it.requestId) }
            trip.pending = null
            trip.plans = trip.plans.toMutableList().also { it[trip.verified.size] = replacement }
            trip.held = false
        } else if (!line.equals("lanjutkan tautan", true)) {
            val plans = runCatching { resolve(line) { compatible(ctx, it) } }.getOrNull() ?: return "Sebutkan dua atau tiga tautan HTTPS berbeda dan aplikasi masing-masing. Tidak ada tindakan."
            if (active != null) return "Masih ada rangkaian aktif. Lanjutkan atau batalkan rangkaian tautan dahulu."
            val ticket = ExecutionControl.ticket(ctx)
            if (ticket.owner == null || !ExecutionControl.valid(ctx, ticket)) return "Periksa kontrol dan sesi dahulu."
            active = Trip(ticket, plans)
        }
        val trip = active ?: return "Tidak ada rangkaian tautan aktif. Tidak ada tautan yang diulang."
        if (trip.sending) return "Sedang memeriksa tujuan. Tunggu hasilnya."
        if (trip.held) return turn(ctx, STATUS)
        val index = trip.verified.size
        val plan = trip.plans[index]
        val request = trip.pending ?: synchronized(ActionApprovalManager) {
            if (ActionApprovalManager.getPendingRequests().any {
                    it.action == plan.action && it.packageName.equals(plan.pkg, true)
                }) return "Ada persetujuan lain untuk aplikasi ini. Selesaikan dahulu, lalu lanjutkan tautan."
            ActionApprovalManager.createRequest(
                plan.action, plan.target, plan.pkg, "Rangkaian tautan",
                plan.details + TAG + UUID.randomUUID()
            ).also { trip.pending = it }
        }
        if (!trip.current(ctx) || request.status != ApprovalRequestStatus.PENDING) {
            ActionApprovalManager.reject(request.requestId)
            active = null
            return "Izin berubah. Rangkaian dihentikan."
        }
        return "Langkah ${index + 1}/${trip.plans.size} • ${plan.target} melalui ${plan.pkg}\n" +
            "Ketik setuju ${request.requestId} atau batalkan rangkaian tautan. Setelah tujuan terverifikasi, ketik lanjutkan tautan."
    }

    suspend fun approve(ctx: Context, req: ActionApprovalRequest,
        send: suspend (LaunchPlan, (String) -> Unit) -> ActionResult): ActionResult {
        fun blocked() = ActionResult(ActionStatus.REJECTED, "Rangkaian atau bukti sebelumnya tidak lagi berlaku.")
        val trip = synchronized(this) {
            val t = active ?: return blocked()
            if (t.pending !== req || t.sending || !req.isValid || !t.current(ctx)) return blocked()
            if (!t.attempted.add(t.plans[t.verified.size].target)) return blocked()
            t.sending = true
            t
        }
        var proof: String? = null
        try {
            val provider = AttestationAuthority.providerIdentityFor(ctx, req.packageName)
            val result = send(trip.plans[trip.verified.size].copy(details = req.details)) { proof = it }
            synchronized(this) {
                if (active === trip && result.isSuccess && proof != null && trip.current(ctx) &&
                    provider == AttestationAuthority.providerIdentityFor(ctx, req.packageName)) {
                    trip.providers.add(provider)
                    trip.verified.add(requireNotNull(proof))
                    trip.pending = null
                    if (trip.verified.size == trip.plans.size) active = null
                }
            }
            return result
        } finally {
            synchronized(this) {
                trip.sending = false
                if (active === trip && trip.pending != null) {
                    if (trip.verified.isEmpty() || !trip.current(ctx)) active = null
                    else {
                        // No replay of a failed or uncertain leg. Keep the attested prefix
                        // and accept only a different, explicitly approved destination.
                        trip.held = true
                        trip.pending = null
                    }
                }
            }
        }
    }
}
