package com.example.asu.observe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Teks pratinjau/review/foto terakhir HANYA boleh memicu observasi lanjutan,
 * tidak pernah dianggap bukti foto baru. Tes ini memastikan bahwa sinyal tersebut
 * tetap terdeteksi (untuk menjadwalkan pemeriksaan MediaStore) sekaligus tidak
 * pernah menjadi klaim sukses tersendiri.
 */
class CameraCaptureEvidencePolicyTest {
    private val camera = "com.sec.android.app.camera"

    @Test
    fun newPhotoSavedMessageSchedulesFollowUpObservation() {
        assertTrue(
            CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(
                camera,
                listOf("[$camera] Tombol rana"),
                camera,
                listOf("[$camera] Tombol rana", "[$camera] Foto berhasil disimpan")
            )
        )
    }

    @Test
    fun newPhotoPreviewMessageSchedulesFollowUpObservation() {
        assertTrue(
            CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(
                camera,
                listOf("[$camera] Kamera"),
                camera,
                listOf("[$camera] Pratinjau foto")
            )
        )
    }

    @Test
    fun unchangedPreviewTextIsNotANewSignal() {
        // "Foto terakhir" sudah terlihat sebelum rana: bukan sinyal baru.
        assertFalse(
            CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(
                camera,
                listOf("[$camera] Foto terakhir"),
                camera,
                listOf("[$camera] Foto terakhir")
            )
        )
    }

    @Test
    fun genericUiChangesAndGestureCompletionAreNotCaptureEvidence() {
        assertFalse(
            CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(
                camera,
                listOf("[$camera] Tombol rana"),
                camera,
                listOf("[$camera] Tombol rana", "[$camera] Album art")
            )
        )
    }

    @Test
    fun missingOrUnchangedSnapshotRemainsUnverified() {
        assertFalse(
            CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(
                camera,
                listOf("[$camera] Kamera"),
                camera,
                listOf("[$camera] Kamera")
            )
        )
        assertFalse(
            CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(null, emptyList(), null, emptyList())
        )
    }

    @Test
    fun unknownCameraPackageIsNeverEvidence() {
        assertFalse(
            CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(
                "com.example.notacamera",
                emptyList(),
                "com.example.notacamera",
                listOf("[com.example.notacamera] Foto berhasil disimpan")
            )
        )
    }
}
