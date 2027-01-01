package com.example.asu.policy

import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.discovery.sameInstallation
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class ApprovalRequestStatus {
    PENDING,
    APPROVED,
    REJECTED,
    EXPIRED,
    CONSUMED
}

/**
 * A request either belongs to a durable planner task/step or is an explicit
 * standalone action. A partial planner association is still PLANNER so it can
 * be rejected instead of silently becoming standalone authorization.
 */
enum class ApprovalOrigin {
    PLANNER,
    STANDALONE;

    companion object {
        fun from(taskId: String, stepId: String): ApprovalOrigin =
            if (taskId.isNotBlank() || stepId.isNotBlank()) PLANNER else STANDALONE
    }
}

/**
 * Permintaan persetujuan yang terikat ketat pada konteks aksi:
 * - action: jenis aksi (clickText, typeText, openApp, runTermux, dll.)
 * - target: elemen atau sasaran spesifik (nama tombol, input, nama aplikasi)
 * - packageName: nama paket aplikasi tujuan
 * - details: parameter penting seperti nominal, penerima, atau keterangan
 * - expiresAtMs: masa berlaku singkat (default 5 menit)
 * - status: PENDING, APPROVED, REJECTED, EXPIRED, CONSUMED (single-use)
 */
data class ActionApprovalRequest(
    val requestId: String = UUID.randomUUID().toString(),
    val action: String,
    val target: String,
    val packageName: String,
    val reason: String,
    val details: String = "",
    val taskId: String = "",
    val stepId: String = "",
    val origin: ApprovalOrigin = ApprovalOrigin.from(taskId, stepId),
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + DEFAULT_TTL_MS,
    val openMode: com.example.asu.core.AsuMode? = null,
    val installation: com.example.asu.discovery.Handler? = null,
    /** Set on first admission for legacy package-scoped OPEN approvals. */
    @Volatile var admissionInstallation: com.example.asu.discovery.Handler? = null,
    /** True while this approval is reserved for one in-flight OPEN attempt. */
    @Volatile var claimTaken: Boolean = false,
    @Volatile var status: ApprovalRequestStatus = ApprovalRequestStatus.PENDING
) {
    val isExpired: Boolean get() = System.currentTimeMillis() > expiresAtMs
    val isValid: Boolean get() = status == ApprovalRequestStatus.APPROVED && !isExpired

    companion object {
        const val DEFAULT_TTL_MS = 5 * 60 * 1000L // 5 menit masa berlaku
    }
}

/**
 * Manajer persetujuan aksi tingkat tindakan yang spesifik, aman, dan single-use:
 * - Menolak keras segala upaya persetujuan untuk paket HardBlock (fail-closed).
 * - Persetujuan hanya berlaku untuk pasangan (action, target, packageName) yang identik.
 * - Terikat secara eksplisit pada taskId dan stepId bila berasal dari Multi-Step Planner.
 * - Setelah dieksekusi, persetujuan langsung ditandai CONSUMED sehingga tidak dapat digunakan kembali.
 */
object ActionApprovalManager {
    private const val TAG = "ActionApprovalManager"
    private val requests = ConcurrentHashMap<String, ActionApprovalRequest>()
    private val consumptionLock = Any()

    @Synchronized
    fun createRequest(
        action: String,
        target: String,
        packageName: String,
        reason: String,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        origin: ApprovalOrigin = ApprovalOrigin.from(taskId, stepId),
        openMode: com.example.asu.core.AsuMode? = null,
        installation: com.example.asu.discovery.Handler? = null
    ): ActionApprovalRequest {
        // Bersihkan request terminal/kedaluwarsa sebelum menambah request baru.
        // Request aktif yang belum expired tetap dipertahankan untuk validasi.
        pruneInactiveRequests()
        val req = ActionApprovalRequest(
            action = action,
            target = target,
            packageName = packageName,
            reason = reason,
            details = details,
            taskId = taskId,
            stepId = stepId,
            origin = origin, installation = installation, openMode = openMode
        )
        // HardBlock tidak boleh pernah disetujui (fail-closed)
        if (Policy.isCoreHardBlocked(packageName) || !Policy.isValidPackageName(packageName)) {
            req.status = ApprovalRequestStatus.REJECTED
            return req
        }

        // Reopening one planner step must not mint another single-use approval.
        if (taskId.isNotBlank() && stepId.isNotBlank()) {
            requests.values.firstOrNull {
                it.taskId == taskId && it.stepId == stepId && it.origin == origin &&
                    it.action == action && it.target == target && it.details == details &&
                    it.packageName.equals(packageName, true) && !it.isExpired &&
                    it.status in setOf(ApprovalRequestStatus.PENDING, ApprovalRequestStatus.APPROVED)
            }?.let { return it }
        }

        // Jika ada permintaan sebelumnya untuk target dan paket yang sama tetapi berbeda parameter/detail,
        // atau untuk tugas planner yang sama dengan parameter berbeda, batalkan permintaan lama.
        requests.values.forEach { existing ->
            if (existing.status == ApprovalRequestStatus.PENDING || existing.status == ApprovalRequestStatus.APPROVED) {
                val samePkg = existing.packageName.equals(packageName, ignoreCase = true)
                val sameTask = taskId.isNotBlank() && existing.taskId == taskId
                if ((existing.action == action && samePkg && (existing.target != target || existing.details != details)) ||
                    (sameTask && (existing.stepId != stepId || existing.action != action || existing.target != target ||
                        existing.details != details || !samePkg))) {
                    AuthorizationGeneration.advance()
                    existing.status = ApprovalRequestStatus.REJECTED
                    Log.w(TAG, "Membatalkan permintaan persetujuan lama ${existing.requestId} karena parameter aksi berubah.")
                }
            }
        }

        requests[req.requestId] = req
        return req
    }


    /** Mark an expired authorization terminal and invalidate every older attestation. */
    private fun expireIfNeeded(req: ActionApprovalRequest, now: Long = System.currentTimeMillis()): Boolean {
        if (req.expiresAtMs > now ||
            req.status !in setOf(ApprovalRequestStatus.PENDING, ApprovalRequestStatus.APPROVED)
        ) return req.status == ApprovalRequestStatus.EXPIRED
        if (req.status == ApprovalRequestStatus.APPROVED) AuthorizationGeneration.advance()
        req.status = ApprovalRequestStatus.EXPIRED
        return true
    }

    private fun pruneInactiveRequests() {
        val now = System.currentTimeMillis()
        requests.entries.removeIf { entry ->
            val req = entry.value
            synchronized(req) {
                when {
                    expireIfNeeded(req, now) -> true
                    req.status == ApprovalRequestStatus.REJECTED ||
                        req.status == ApprovalRequestStatus.CONSUMED -> true
                    else -> false
                }
            }
        }
    }

    /** Exact opaque identity of an approved request backing this action dispatch. */
    internal fun authorizationGrantId(
        action: String,
        target: String,
        packageName: String,
        details: String = "",
        taskId: String = "",
        stepId: String = ""
    ): String? {
        val now = System.currentTimeMillis()
        val matches = requests.values.filter { req ->
            req.action == action && req.target.trim() == target.trim() &&
                req.packageName.equals(packageName, ignoreCase = true) &&
                req.details == details && req.taskId == taskId && req.stepId == stepId &&
                req.status == ApprovalRequestStatus.APPROVED && req.expiresAtMs > now
        }
        return matches.singleOrNull()?.requestId
    }

    fun findActivePendingRequest(
        action: String,
        target: String,
        packageName: String,
        details: String = "",
        taskId: String = "",
        stepId: String = ""
    ): ActionApprovalRequest? {
        val now = System.currentTimeMillis()
        for (req in requests.values) {
            if (req.status == ApprovalRequestStatus.PENDING) {
                if (synchronized(req) { expireIfNeeded(req, now) }) continue
                val detailsMatch = if (req.details.isNotBlank() && details.isNotBlank()) {
                    req.details == details
                } else req.details.isBlank() && details.isBlank()

                val taskMatch = (req.taskId.isBlank() && taskId.isBlank()) || (req.taskId == taskId)
                val stepMatch = (req.stepId.isBlank() && stepId.isBlank()) || (req.stepId == stepId)

                if (req.action == action &&
                    (req.target == target || req.target.trim() == target.trim()) &&
                    req.packageName.equals(packageName, ignoreCase = true) &&
                    detailsMatch &&
                    taskMatch &&
                    stepMatch
                ) {
                    return req
                }
            }
        }
        return null
    }

    fun getRequest(requestId: String): ActionApprovalRequest? {
        val req = requests[requestId] ?: return null
        synchronized(req) { expireIfNeeded(req) }
        return req
    }

    /**
     * Used by entrypoints that paused before dispatch (for example, mode changed to
     * OFF). It never writes PENDING over a newer terminal/approved state; it only
     * reports whether the original pending authorization is still current.
     */
    fun keepPendingIfUnchanged(requestId: String): Boolean {
        val req = getRequest(requestId) ?: return false
        synchronized(req) {
            if (expireIfNeeded(req)) return false
            return req.status == ApprovalRequestStatus.PENDING
        }
    }

    fun approve(requestId: String): Boolean {
        val req = getRequest(requestId) ?: return false
        synchronized(req) {
            if (req.isExpired) {
                req.status = ApprovalRequestStatus.EXPIRED
                return false
            }
            if (req.status != ApprovalRequestStatus.PENDING) return false
            if (Policy.isCoreHardBlocked(req.packageName) || !Policy.isValidPackageName(req.packageName)) {
                req.status = ApprovalRequestStatus.REJECTED
                return false
            }
            AuthorizationGeneration.advance()
            req.status = ApprovalRequestStatus.APPROVED
            Log.i(TAG, "Persetujuan disetujui: $requestId untuk ${req.action} (${req.target})")
            return true
        }
    }

    fun reject(requestId: String): Boolean {
        val req = getRequest(requestId) ?: return false
        synchronized(req) {
            if (req.status == ApprovalRequestStatus.CONSUMED) return false
            AuthorizationGeneration.advance()
            req.status = ApprovalRequestStatus.REJECTED
            Log.i(TAG, "Persetujuan ditolak pengguna: $requestId")
            return true
        }
    }

    /** Finalize a dispatched approval by ID and remove it atomically from the in-memory registry. */
    fun markConsumed(requestId: String): Boolean {
        synchronized(consumptionLock) {
            val req = requests[requestId] ?: return false
            synchronized(req) {
                if (expireIfNeeded(req) || req.status != ApprovalRequestStatus.APPROVED) {
                    if (req.status == ApprovalRequestStatus.REJECTED ||
                        req.status == ApprovalRequestStatus.EXPIRED ||
                        req.status == ApprovalRequestStatus.CONSUMED
                    ) requests.remove(requestId, req)
                    return false
                }
                req.status = ApprovalRequestStatus.CONSUMED
                requests.remove(requestId, req)
                Log.i(TAG, "Persetujuan difinalisasi sebagai CONSUMED: $requestId")
                return true
            }
        }
    }

    /** Finalize a failed/rejected execution by ID and remove its stale RAM entry atomically. */
    fun markRejected(requestId: String): Boolean {
        synchronized(consumptionLock) {
            val req = requests[requestId] ?: return false
            synchronized(req) {
                if (req.status != ApprovalRequestStatus.APPROVED) {
                    if (req.status == ApprovalRequestStatus.REJECTED ||
                        req.status == ApprovalRequestStatus.EXPIRED ||
                        req.status == ApprovalRequestStatus.CONSUMED
                    ) requests.remove(requestId, req)
                    return false
                }
                AuthorizationGeneration.advance()
                req.status = ApprovalRequestStatus.REJECTED
                requests.remove(requestId, req)
                Log.i(TAG, "Persetujuan difinalisasi sebagai REJECTED: $requestId")
                return true
            }
        }
    }

    /**
     * Memeriksa dan mengonsumsi persetujuan yang cocok secara persis (Single-Use).
     * Jika aksi, target, package, detail, taskId, atau stepId berubah, persetujuan ditolak.
     * Dilindungi oleh consumptionLock agar dua eksekusi bersamaan tidak dapat menggunakan persetujuan yang sama.
     */
    internal fun approvedOpen(target: String, pkg: String, details: String, task: String, step: String) =
        requests.values.singleOrNull {
            it.action == "openApp" && it.target.trim() == target.trim() && it.packageName == pkg &&
                it.details == details && it.taskId == task && it.stepId == step && it.isValid
        }

    /** Bind a legacy package-only OPEN approval to the first installation it admits. */
    internal fun bindOpenInstallation(req: ActionApprovalRequest, handler: com.example.asu.discovery.Handler): Boolean =
        synchronized(req) {
            val bound = req.installation ?: req.admissionInstallation
            if (bound == null) {
                req.admissionInstallation = handler
                true
            } else {
                bound.sameInstallation(handler)
            }
        }

    @Synchronized internal fun claimOpen(
        req: ActionApprovalRequest,
        installation: com.example.asu.discovery.Handler? = null
    ): Boolean = synchronized(req) {
        val identity = req.installation ?: req.admissionInstallation
        if (requests[req.requestId] !== req || req.claimTaken || !req.isValid ||
            req.expiresAtMs <= System.currentTimeMillis() ||
            (identity != null && installation?.sameInstallation(identity) != true)) false
        else {
            req.claimTaken = true
            true
        }
    }

    /** Revalidate a reserved approval at the last possible pre-dispatch boundary. */
    internal fun claimStillValid(
        req: ActionApprovalRequest,
        installation: com.example.asu.discovery.Handler? = null
    ): Boolean = synchronized(req) {
        val identity = req.installation ?: req.admissionInstallation
        requests[req.requestId] === req && req.claimTaken &&
            req.status == ApprovalRequestStatus.APPROVED &&
            req.expiresAtMs > System.currentTimeMillis() &&
            (identity == null || installation?.sameInstallation(identity) == true)
    }

    fun consumeApproval(
        action: String,
        target: String,
        packageName: String,
        details: String = "",
        taskId: String = "",
        stepId: String = ""
    ): Boolean {
        if (Policy.isCoreHardBlocked(packageName) || !Policy.isValidPackageName(packageName)) return false
        val now = System.currentTimeMillis()

        synchronized(consumptionLock) {
            for (req in requests.values) {
                synchronized(req) {
                    if (expireIfNeeded(req, now)) return@synchronized
                    val detailsMatch = if (req.details.isNotBlank() && details.isNotBlank()) {
                        req.details == details
                    } else if (req.details.isBlank() && details.isBlank()) {
                        true
                    } else {
                        false
                    }

                    val taskMatch = (req.taskId.isBlank() && taskId.isBlank()) || (req.taskId == taskId)
                    val stepMatch = (req.stepId.isBlank() && stepId.isBlank()) || (req.stepId == stepId)

                    if (req.action == action &&
                        (req.target == target || req.target.trim() == target.trim()) &&
                        req.packageName.equals(packageName, ignoreCase = true) &&
                        detailsMatch &&
                        taskMatch &&
                        stepMatch &&
                        !req.claimTaken &&
                        req.status == ApprovalRequestStatus.APPROVED &&
                        req.expiresAtMs > now
                    ) {
                        req.status = ApprovalRequestStatus.CONSUMED
                        requests.remove(req.requestId)
                        Log.i(TAG, "Persetujuan berhasil dikonsumsi (single-use): ${req.requestId}")
                        return true
                    }
                }
            }
        }
        return false
    }

    fun getPendingRequests(): List<ActionApprovalRequest> {
        val now = System.currentTimeMillis()
        return requests.values.filter { req ->
            if (synchronized(req) { expireIfNeeded(req, now) }) {
                false
            } else {
                req.status == ApprovalRequestStatus.PENDING
            }
        }
    }

    fun getPendingRequestById(requestId: String): ActionApprovalRequest? {
        val req = getRequest(requestId) ?: return null
        return if (req.status == ApprovalRequestStatus.PENDING && !req.isExpired) req else null
    }

    @Synchronized fun clearAll() {
        if (requests.isNotEmpty()) AuthorizationGeneration.advance()
        requests.values.forEach { req ->
            synchronized(req) {
                if (req.status == ApprovalRequestStatus.PENDING || req.status == ApprovalRequestStatus.APPROVED)
                    req.status = ApprovalRequestStatus.REJECTED
            }
        }
        requests.clear()
    }
}
