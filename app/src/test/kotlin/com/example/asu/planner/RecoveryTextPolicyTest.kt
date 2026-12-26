package com.example.asu.planner

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * K16: a resumed step may only be reconciled by a real post-condition label.
 * The pressed control, the request text and generic chrome must never qualify.
 */
class RecoveryTextPolicyTest {

    private fun step(action: String = "clickText", target: String = "Kirim", verifyText: String = "Terkirim") =
        PlanStep(
            stepId = "s1",
            description = "Kirim pesan",
            action = action,
            target = target,
            verifyText = verifyText
        )

    @Test
    fun distinctivePostConditionIsAdmitted() {
        assertTrue(RecoveryTextPolicy.admits(step(), goal = "kirim pesan halo ke Ari"))
    }

    @Test
    fun pressedControlIsNotItsOwnConfirmation() {
        assertFalse(RecoveryTextPolicy.admits(step(target = "Kirim", verifyText = "Kirim")))
        assertFalse(RecoveryTextPolicy.admits(step(target = "Kirim", verifyText = "  kirim  ")))
    }

    @Test
    fun genericChromeIsRejected() {
        listOf("OK", "Batal", "Beranda", "Selesai", "Kembali", "Loading").forEach {
            assertFalse("generic label $it must be rejected", RecoveryTextPolicy.admits(step(verifyText = it)))
        }
    }

    @Test
    fun shortOrRequestEchoedTextIsRejected() {
        assertFalse(RecoveryTextPolicy.admits(step(verifyText = "ab")))
        assertFalse(RecoveryTextPolicy.admits(step(verifyText = "kirim pesan halo ke ari"),
            goal = "kirim pesan halo ke Ari"))
    }

    @Test
    fun recoveredWordingDoesNotClaimTransitionProof() {
        val message = RecoveryTextPolicy.recoveredMessage()
        assertTrue(message.contains("bukan bukti transisi"))
        assertFalse(message.contains("terverifikasi tanpa mengulang", ignoreCase = true))
    }
}
