package com.example.asu.chat

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.planner.PlannerStatus
import com.example.asu.policy.Redactor

/**
 * Formats execution outcomes for chat without controlling dispatch, approval, or persistence.
 * Keeping this pure makes status wording independently testable and prevents false success claims.
 */
internal enum class ApprovalResultDisposition {
    VERIFIED,
    DISPATCHED,
    FAILED
}

internal object ChatExecutionFeedback {
    private fun process(action: String, result: ActionResult): String? {
        if (action != ToolRegistry.RUN_TERMUX && action != ToolRegistry.RUN_TERMUX_SCRIPT) return null
        return when {
            result.exitCode != 0 -> "Hasil proses Termux belum dapat dipastikan."
            "ASU_CLEANUP_FAILED" in result.stderr -> "Proses keluar 0. Pembersihan gagal. Periksa berkas sementara di Termux."
            else -> "✅ Proses Termux keluar dengan kode 0. Periksa hasil pada target secara terpisah."
        }
    }
    fun asyncResult(
        result: ActionResult,
        includeExitCodeOnFailure: Boolean
    ): String = when (result.status) {
        ActionStatus.SUCCEEDED -> process(result.action, result) ?: "Hasil ${result.action} (Sukses):\n${result.message}"
        ActionStatus.FAILED -> {
            val failure = if (includeExitCodeOnFailure) {
                "(Gagal, Kode ${result.exitCode ?: -1})"
            } else {
                "(Gagal)"
            }
            "Hasil ${result.action} $failure:\n${result.message}"
        }
        ActionStatus.TIMED_OUT -> result.message
        ActionStatus.RESULT_UNKNOWN -> "Status ${result.action} tidak dapat dipastikan:\n${result.message}"
        else -> "Hasil ${result.action} (${result.status}):\n${result.message}"
    }

    fun singleAction(action: String, target: String, result: ActionResult): String {
        val safeTarget = Redactor.redact(target)
        return when (result.status) {
            ActionStatus.SUCCEEDED ->
                process(action, result) ?: if (action == ToolRegistry.WEB_SEARCH) "🔎 ${result.message}" else "Aksi berhasil: $action ($safeTarget)"
            ActionStatus.DISPATCHED -> "Pekerjaan $action berhasil dikirim ke Termux (menunggu hasil)..."
            ActionStatus.NEED_APPROVAL -> result.message
            ActionStatus.REJECTED -> "Aksi ditolak: ${result.message}"
            ActionStatus.DISPATCH_FAILED -> "Gagal mengirim aksi: ${result.message}"
            ActionStatus.FAILED -> "Aksi gagal: ${result.message}"
            ActionStatus.RESULT_UNKNOWN -> "Status aksi tidak dapat dipastikan: ${result.message}"
            else -> "Status aksi (${result.status}): ${result.message}"
        }
    }

    /**
     * Only a status that says the external operation may have started consumes the
     * single-use authorization. Evidence objects carry task/step context and cannot
     * by themselves prove dispatch for the action being finalized. None of these is
     * a verified completion; only SUCCEEDED may use success wording.
     */
    fun approvalDisposition(result: ActionResult): ApprovalResultDisposition = when (result.status) {
        ActionStatus.SUCCEEDED -> ApprovalResultDisposition.VERIFIED
        ActionStatus.DISPATCHED,
        ActionStatus.RESULT_UNKNOWN,
        ActionStatus.TIMED_OUT -> ApprovalResultDisposition.DISPATCHED
        else -> ApprovalResultDisposition.FAILED
    }

    fun approvalResult(action: String, target: String, result: ActionResult): String {
        val safeTarget = Redactor.redact(target)
        return when (result.status) {
            ActionStatus.SUCCEEDED -> process(action, result) ?: "✅ Aksi selesai: $action ($safeTarget)"
            ActionStatus.DISPATCHED ->
                "⏳ Aksi $action ($safeTarget) sudah dikirim; hasil belum terverifikasi."
            ActionStatus.RESULT_UNKNOWN ->
                "⚠️ Status aksi $action ($safeTarget) tidak dapat dipastikan; aksi tidak diulang otomatis."
            ActionStatus.NEED_APPROVAL -> "⏸️ Aksi $action ($safeTarget) masih memerlukan persetujuan: ${result.message}"
            ActionStatus.REJECTED -> "⚠️ Aksi $action ($safeTarget) ditolak: ${result.message}"
            ActionStatus.DISPATCH_FAILED -> "⚠️ Aksi $action ($safeTarget) gagal dikirim: ${result.message}"
            ActionStatus.FAILED -> "⚠️ Aksi $action ($safeTarget) gagal: ${result.message}"
            ActionStatus.TIMED_OUT -> "⚠️ Aksi $action ($safeTarget) melewati batas waktu: ${result.message}"
        }
    }

    fun oneShot(action: String, target: String, result: ActionResult): String =
        when (result.status) {
            ActionStatus.SUCCEEDED -> process(action, result)?.plus(" Mode global tetap OFF.") ?: "✅ Izin satu-kali berhasil dijalankan: $action (${Redactor.redact(target)}). Mode global tetap OFF."
            ActionStatus.DISPATCHED -> "⏳ Aksi satu-kali $action sudah dikirim ke Termux; hasilnya masih diproses. Mode global tetap OFF."
            ActionStatus.NEED_APPROVAL -> "⏸️ Izin satu-kali sudah dipakai, tetapi kebijakan aSu masih memerlukan persetujuan tambahan: ${result.message} Aktifkan MONITOR/ON untuk meninjau persetujuan itu."
            ActionStatus.REJECTED -> "Aksi satu-kali ditolak: ${result.message}"
            ActionStatus.DISPATCH_FAILED -> "Aksi satu-kali gagal dikirim: ${result.message}"
            ActionStatus.FAILED -> "Aksi satu-kali gagal: ${result.message}"
            ActionStatus.TIMED_OUT -> "Aksi satu-kali melewati batas waktu: ${result.message}"
            ActionStatus.RESULT_UNKNOWN -> "Status aksi satu-kali tidak dapat dipastikan: ${result.message}"
        }

    fun planAwaitingVerification(message: String): String =
        "⏳ Rencana selesai; menunggu verifikasi: $message"

    fun planStageCompleted(message: String): String =
        "⏳ Tahap selesai; tujuan belum terbukti: $message"

    fun goalVerified(message: String): String =
        "✅ Tujuan selesai dan bukti hasil terverifikasi: $message"

    fun planResult(status: String, message: String): String = when (status) {
        PlannerStatus.SUCCEEDED -> "✅ Rencana selesai dengan sukses: $message"
        PlannerStatus.WAITING_APPROVAL -> "⏸️ Rencana dijeda: $message\nKetik 'setuju' untuk melanjutkan langkah."
        PlannerStatus.WAITING_RESULT -> "⏳ Rencana sedang menunggu hasil asinkron di latar belakang..."
        PlannerStatus.BLOCKED -> "🛑 Rencana diblokir oleh kebijakan keamanan: $message"
        PlannerStatus.RESULT_UNKNOWN -> "⚠️ Status langkah tidak dapat dipastikan: $message"
        else -> "❌ Rencana gagal: $message"
    }
}
