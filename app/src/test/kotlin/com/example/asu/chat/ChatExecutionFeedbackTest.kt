package com.example.asu.chat

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.planner.PlannerStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatExecutionFeedbackTest {
    private fun result(
        status: ActionStatus,
        action: String = "openApp",
        message: String = "hasil",
        exitCode: Int? = null
    ) = ActionResult(status, message, action = action, target = "target", exitCode = exitCode)

    @Test
    fun asyncFailureIncludesExitCodeOnlyForPlannerCallback() {
        val failure = result(ActionStatus.FAILED, message = "command failed", exitCode = 7)

        assertEquals(
            "Hasil openApp (Gagal, Kode 7):\ncommand failed",
            ChatExecutionFeedback.asyncResult(failure, includeExitCodeOnFailure = true)
        )
        assertEquals(
            "Hasil openApp (Gagal):\ncommand failed",
            ChatExecutionFeedback.asyncResult(failure, includeExitCodeOnFailure = false)
        )
    }

    @Test
    fun asyncUnknownAndTimeoutNeverClaimSuccess() {
        assertEquals(
            "Status openApp tidak dapat dipastikan:\nhasil",
            ChatExecutionFeedback.asyncResult(result(ActionStatus.RESULT_UNKNOWN), true)
        )
        assertEquals(
            "timeout",
            ChatExecutionFeedback.asyncResult(result(ActionStatus.TIMED_OUT, message = "timeout"), true)
        )
    }

    @Test
    fun singleActionFeedbackPreservesDispatchAndFailureDistinctions() {
        assertEquals(
            "Pekerjaan runTermux berhasil dikirim ke Termux (menunggu hasil)...",
            ChatExecutionFeedback.singleAction("runTermux", "target", result(ActionStatus.DISPATCHED, action = "runTermux"))
        )
        assertEquals(
            "Aksi ditolak: hasil",
            ChatExecutionFeedback.singleAction("openApp", "target", result(ActionStatus.REJECTED))
        )
        assertEquals(
            "Status aksi tidak dapat dipastikan: hasil",
            ChatExecutionFeedback.singleAction("openApp", "target", result(ActionStatus.RESULT_UNKNOWN))
        )
    }

    @Test
    fun successfulSearchAndOrdinaryActionKeepDistinctFeedback() {
        val success = result(ActionStatus.SUCCEEDED, message = "hasil")
        assertEquals("🔎 hasil", ChatExecutionFeedback.singleAction(ToolRegistry.WEB_SEARCH, "query", success))
        assertEquals("Aksi berhasil: openApp (WhatsApp)", ChatExecutionFeedback.singleAction("openApp", "WhatsApp", success))
    }

    @Test
    fun oneShotFeedbackKeepsGlobalModeOffAndPendingApprovalExplicit() {
        assertEquals(
            "⏳ Aksi satu-kali runTermux sudah dikirim ke Termux; hasilnya masih diproses. Mode global tetap OFF.",
            ChatExecutionFeedback.oneShot("runTermux", "target", result(ActionStatus.DISPATCHED, action = "runTermux"))
        )
        assertEquals(
            "Aksi satu-kali ditolak: hasil",
            ChatExecutionFeedback.oneShot("openApp", "target", result(ActionStatus.REJECTED))
        )
        assertEquals(
            "⏸️ Izin satu-kali sudah dipakai, tetapi kebijakan aSu masih memerlukan persetujuan tambahan: hasil Aktifkan MONITOR/ON untuk meninjau persetujuan itu.",
            ChatExecutionFeedback.oneShot("openApp", "target", result(ActionStatus.NEED_APPROVAL))
        )
    }

    @Test
    fun plannerFeedbackPreservesWaitingAndUncertainStates() {
        assertEquals(
            "⏸️ Rencana dijeda: butuh izin\nKetik 'setuju' untuk melanjutkan langkah.",
            ChatExecutionFeedback.planResult(PlannerStatus.WAITING_APPROVAL, "butuh izin")
        )
        assertEquals(
            "⚠️ Status langkah tidak dapat dipastikan: hasil belum jelas",
            ChatExecutionFeedback.planResult(PlannerStatus.RESULT_UNKNOWN, "hasil belum jelas")
        )
        assertEquals(
            "✅ Rencana selesai dengan sukses: selesai",
            ChatExecutionFeedback.planResult(PlannerStatus.SUCCEEDED, "selesai")
        )
    }

    @Test
    fun provisionalStageUsesProgressWordingAndVerifiedGoalUsesSuccessWording() {
        assertEquals(
            "⏳ Tahap selesai; tujuan belum terbukti: persiapan selesai",
            ChatExecutionFeedback.planStageCompleted("persiapan selesai")
        )
        assertEquals(
            "✅ Tujuan selesai dan bukti hasil terverifikasi: pesan terkirim",
            ChatExecutionFeedback.goalVerified("pesan terkirim")
        )
    }
}
