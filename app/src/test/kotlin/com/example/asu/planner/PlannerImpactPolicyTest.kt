package com.example.asu.planner

import com.example.asu.core.ActionEvidence
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerImpactPolicyTest {
    @Test
    fun flagsImpactfulClickWithoutVerificationText() {
        val cases = listOf(
            PlanStep("s", "Kirim pesan", "clickText", "Kirim"),
            PlanStep("s", "Save draft", "clickText", "Save"),
            PlanStep("s", "Konfirmasi transfer", "clickText", "Lanjutkan"),
            PlanStep("s", "Checkout", "clickText", "Bayar sekarang")
        )
        cases.forEach { assertTrue(PlannerImpactPolicy.isImpactfulUnverified(it)) }
    }

    @Test
    fun matchesImpactKeywordsWithoutCaseSensitivity() {
        val step = PlanStep("s", "SEND confirmation", "clickText", "Continue")
        assertTrue(PlannerImpactPolicy.isImpactfulUnverified(step))
    }

    @Test
    fun detectsInflectedIndonesianImpactIntent() {
        listOf(
            PlanStep("s", "Membayar pesanan sekarang", "clickText", "Lanjutkan"),
            PlanStep("s", "Membeli produk sekarang", "clickText", "Lanjutkan"),
            PlanStep("s", "Menghapus file lama", "clickText", "Lanjutkan"),
            PlanStep("s", "Mengirimkan pesan kepada Alex", "clickText", "Lanjutkan")
        ).forEach { assertTrue(it.description, PlannerImpactPolicy.isImpactfulUnverified(it)) }
    }

    @Test
    fun negatedContextDoesNotCreateUnverifiedImpactByItself() {
        listOf(
            "Jangan kirim pesan kepada Alex",
            "Tidak perlu membayar pesanan sekarang",
            "Do not send a message to Alex",
            "Never delete the old files"
        ).forEach { description ->
            assertFalse(description, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", description, "clickText", "Lanjutkan")
            ))
        }
    }

    @Test
    fun explicitImpactfulButtonRemainsUnverifiedEvenWhenDescriptionIsNegated() {
        val step = PlanStep("s", "Jangan kirim pesan", "clickText", "Kirim")
        assertTrue(PlannerImpactPolicy.isImpactfulUnverified(step))
    }

    @Test
    fun doesNotFlagWhenPostConditionIsProvided() {
        val step = PlanStep("s", "Kirim pesan", "clickText", "Kirim", verifyText = "Terkirim")
        assertFalse(PlannerImpactPolicy.isImpactfulUnverified(step))
    }

    @Test
    fun doesNotFlagNonClickActionsOrUnrelatedClicks() {
        assertFalse(PlannerImpactPolicy.isImpactfulUnverified(PlanStep("s", "Kirim pesan", "runTermux", "send")))
        assertFalse(PlannerImpactPolicy.isImpactfulUnverified(PlanStep("s", "Buka menu", "clickText", "Menu")))
    }

    @Test
    fun onlyDowngradesSuccessfulImpactfulUnverifiedClicks() {
        val step = PlanStep("s", "Kirim pesan", "clickText", "Kirim")
        val success = ActionResult(ActionStatus.SUCCEEDED, "Aksi berhasil", action = "clickText", target = "Kirim")
        val downgraded = PlannerImpactPolicy.unverifiedImpactResult(step, success)

        assertNotNull(downgraded)
        assertEquals(ActionStatus.RESULT_UNKNOWN, downgraded!!.status)
        assertTrue(downgraded.message.contains("BELUM TERVERIFIKASI"))
        assertNull(PlannerImpactPolicy.unverifiedImpactResult(step, success.copy(status = ActionStatus.FAILED)))
        assertNull(PlannerImpactPolicy.unverifiedImpactResult(step.copy(verifyText = "Terkirim"), success))
    }
    @Test
    fun detectsPermissionIntentAndRespectsNegationConsistently() {
        listOf(
            "Izinkan akses lokasi",
            "Beri izin kamera",
            "Allow camera access",
            "Grant microphone permission"
        ).forEach { description ->
            assertTrue(description, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", description, "clickText", "Continue")
            ))
        }
        listOf(
            "Jangan izinkan akses kamera",
            "Tanpa memberi izin lokasi",
            "No need to grant access",
            "Do not allow camera access"
        ).forEach { description ->
            assertFalse(description, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", description, "clickText", "Continue")
            ))
        }
        assertTrue(PlannerImpactPolicy.isImpactfulUnverified(
            PlanStep("s", "Jangan lupa kirim pesan", "clickText", "Continue")
        ))
    }

    @Test
    fun literalIndonesianConsentButtonsRemainImpactfulWhenDescriptionIsNegated() {
        listOf("Kirim", "Bayar", "Beli", "Hapus", "Izinkan", "Beri izin", "Allow", "Accept", "Setujui").forEach { target ->
            assertTrue(target, PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("s", "Jangan lakukan tindakan ini", "clickText", target)
            ))
        }
    }


    @Test
    fun treatsCoordinateTapAsImpactfulWhenTheStepDescriptionSaysSend() {
        assertTrue(
            PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("tap", "Kirim pesan kepada Alex", "tapAt", "300,700")
            )
        )
        assertFalse(
            PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("tap", "Buka menu navigasi", "tapAt", "300,700")
            )
        )
        assertFalse(
            PlannerImpactPolicy.isImpactfulUnverified(
                PlanStep("tap", "Kirim pesan kepada Alex", "tapAt", "300,700", verifyText = "Terkirim")
            )
        )
    }

    @Test
    fun downgradesSuccessfulCoordinateTapUntilPostConditionIsVerified() {
        val step = PlanStep("tap", "Kirim pesan", "tapAt", "300,700")
        val completedGesture = ActionResult(
            ActionStatus.SUCCEEDED,
            "Android Accessibility melaporkan gesture tap selesai",
            action = "tapAt",
            target = "300,700"
        )
        val result = PlannerImpactPolicy.unverifiedImpactResult(step, completedGesture)
        assertNotNull(result)
        assertEquals(ActionStatus.RESULT_UNKNOWN, result!!.status)
        assertTrue(result.message.contains("BELUM TERVERIFIKASI"))
    }


    @Test
    fun cameraShutterTapIsImpactfulUntilExplicitCaptureEvidenceExists() {
        val step = PlanStep("camera", "Tekan tombol rana untuk mengambil foto", "tapAt", "cameraShutter")
        assertTrue(PlannerImpactPolicy.isImpactfulUnverified(step))

        val gestureOnly = ActionResult(
            ActionStatus.SUCCEEDED,
            "Android Accessibility melaporkan gesture tap selesai",
            action = "tapAt",
            target = "cameraShutter"
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN,
            PlannerImpactPolicy.unverifiedImpactResult(step, gestureOnly)!!.status)

        val previewOnly = gestureOnly.copy(
            message = "UI kamera menampilkan bukti baru hasil foto/pratinjau setelah tombol rana."
        )
        assertEquals(
            ActionStatus.RESULT_UNKNOWN,
            PlannerImpactPolicy.unverifiedImpactResult(step, previewOnly)!!.status
        )

        val fakeMediaStoreText = gestureOnly.copy(
            message = "MediaStore mencatat gambar baru (id 42) yang dikorelasikan dengan waktu rana; foto terbukti tersimpan di galeri."
        )
        assertEquals(
            ActionStatus.RESULT_UNKNOWN,
            PlannerImpactPolicy.unverifiedImpactResult(step, fakeMediaStoreText)!!.status
        )

        val independentlyVerified = gestureOnly.copy(
            evidence = ActionEvidence.CameraCapture(
                taskId = "task",
                stepId = "camera",
                mediaStoreRowId = 42L,
                actionAt = 1_000L,
                observedAt = 2_000L
            )
        )
        assertNull(PlannerImpactPolicy.unverifiedImpactResult(step, independentlyVerified))
    }

    @Test
    fun keepsMessageDeepLinksUnverifiedUntilTheirExternalOutcomeIsObserved() {
        val step = PlanStep(
            "link",
            "Kirim pesan WhatsApp kepada Alex",
            "openUri",
            "https://wa.me/628123456789"
        )
        assertTrue(PlannerImpactPolicy.isImpactfulUnverified(step))

        val opened = ActionResult(
            ActionStatus.SUCCEEDED,
            "URI diserahkan ke aplikasi tujuan",
            action = "openUri",
            target = step.target
        )
        val result = PlannerImpactPolicy.unverifiedImpactResult(step, opened)
        assertNotNull(result)
        assertEquals(ActionStatus.RESULT_UNKNOWN, result!!.status)
        assertTrue(result.message.contains("BELUM TERVERIFIKASI"))

        assertFalse(
            PlannerImpactPolicy.isImpactfulUnverified(
                step.copy(description = "Buka percakapan WhatsApp", details = "")
            )
        )
        assertFalse(
            PlannerImpactPolicy.isImpactfulUnverified(
                step.copy(verifyText = "Terkirim")
            )
        )
    }

}
