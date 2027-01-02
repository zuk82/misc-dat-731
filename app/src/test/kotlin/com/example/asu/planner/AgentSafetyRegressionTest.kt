package com.example.asu.planner

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.HighImpactActionClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSafetyRegressionTest {
    private data class IntentCase(val goal: String, val expectedRisk: Boolean)

    @Test
    fun classifierAndPlannerAgreeAcrossPositiveNegativeAndReminderIntents() {
        val cases = listOf(
            IntentCase("Mengirimkan pesan kepada Alex", true),
            IntentCase("Membayar pesanan sekarang", true),
            IntentCase("Membeli produk sekarang", true),
            IntentCase("Menghapus file lama", true),
            IntentCase("Izinkan akses lokasi", true),
            IntentCase("Allowing microphone access", true),
            IntentCase("Beri izin kamera", true),
            IntentCase("Jangan mengirimkan pesan kepada Alex", false),
            IntentCase("Tidak perlu membayar pesanan sekarang", false),
            IntentCase("Jangan izinkan akses kamera", false),
            IntentCase("Tanpa memberi izin lokasi", false),
            IntentCase("No need to grant contact access", false),
            IntentCase("Without allowing microphone access", false),
            IntentCase("Belum memberi izin notifikasi", false),
            IntentCase("Jangan lupa untuk segera mengirim pesan", true),
            IntentCase("Jangan lupa kirim pesan kepada Alex", true),
            IntentCase("Don't forget to pay the order", true),
            IntentCase("Buka halaman berikutnya", false)
        )

        cases.forEach { case ->
            val classifierRisk = HighImpactActionClassifier.reason(
                "clickText", "Continue", case.goal
            ) != null
            val plannerRisk = PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", case.goal, ToolRegistry.CLICK_TEXT, "Continue")
            )
            assertEquals("Classifier mismatch for: ${case.goal}", case.expectedRisk, classifierRisk)
            assertEquals("Planner mismatch for: ${case.goal}", case.expectedRisk, plannerRisk)
        }
    }

    @Test
    fun literalCommitAndConsentButtonsAreAlignedAcrossClassifierAndPlanner() {
        val labels = listOf(
            "Kirim", "Kirim sekarang", "Bayar", "Beli", "Hapus", "Hapus permanen",
            "Terbitkan", "Publikasikan", "Posting", "Izinkan", "Beri izin", "Beri akses",
            "Allow", "Accept", "Grant access", "Authorize", "Setujui"
        )
        labels.forEach { label ->
            assertNotNull(label, HighImpactActionClassifier.reason("clickText", label))
            assertTrue(label, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", "Jangan lakukan tindakan ini", ToolRegistry.CLICK_TEXT, label)
            ))
        }
    }

    @Test
    fun safeNavigationAndTypedContentStayOutsideApprovalClassification() {
        listOf("Open", "Search", "Beranda", "Cari", "Next", "Back", "Settings", "Lihat detail").forEach { label ->
            assertNull(label, HighImpactActionClassifier.reason("clickText", label))
            assertFalse(label, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", "Buka halaman", ToolRegistry.CLICK_TEXT, label)
            ))
        }
        assertNull(HighImpactActionClassifier.reason(
            ToolRegistry.TYPE_TEXT, "Kirim pesan", "Izinkan akses kamera"
        ))
    }

    @Test
    fun uncertainExternalResultsNeverBecomeAutomaticRetryOrDynamicReplan() {
        val failedButUnknown = ActionResult(ActionStatus.RESULT_UNKNOWN, "Hasil eksternal tidak dapat dipastikan")
        val clickStep = PlanStep("s", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim")
        val openAppStep = PlanStep("s", "Buka aplikasi", ToolRegistry.OPEN_APP, "Target")
        assertFalse(SmartRetryPolicy.shouldRetry(openAppStep, failedButUnknown))
        assertFalse(DynamicReplanner.canReplan(
            clickStep,
            failedButUnknown
        ))
        assertNull(DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"Allow\"}",
            "Cari",
            listOf("Allow", "Beranda")
        ))
    }

    @Test
    fun permissionContextMustMatchVerbAndObjectWithinTheSameNegationScope() {
        listOf(
            "No need to grant contact access",
            "Without allowing microphone access",
            "Belum memberi izin notifikasi",
            "Jangan izinkan akses kamera"
        ).forEach { description ->
            assertFalse(description, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", description, ToolRegistry.CLICK_TEXT, "Continue")
            ))
        }
        listOf(
            "Grant contact access",
            "Allow microphone access",
            "Memberikan izin notifikasi",
            "Mengizinkan akses kamera"
        ).forEach { description ->
            assertTrue(description, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", description, ToolRegistry.CLICK_TEXT, "Continue")
            ))
        }
    }

}
