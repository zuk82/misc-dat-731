package com.example.asu.observe

import com.example.asu.observe.CameraMediaStoreEvidence.ImageBaseline
import com.example.asu.observe.CameraMediaStoreEvidence.LatestImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bukti pengambilan foto harus fail-closed: hanya id gambar baru setelah baseline
 * yang boleh dianggap bukti. Provider gagal atau izin ditolak adalah `Unavailable`
 * dan TIDAK PERNAH disamakan dengan galeri kosong — inilah celah "foto lama
 * dianggap baru" yang ditutup di sini.
 *
 * Kegagalan kueri/provider/kursor juga TIDAK PERNAH dipetakan menjadi `ValidEmpty`:
 * `Empty` hanya untuk kueri yang benar-benar berhasil dengan kursor valid tanpa baris.
 *
 * Peta kasus uji terhadap Issue #2:
 * - sukses: newImageIdAfterBaselineIsCaptureEvidence, pollFindsImageWrittenAfterADelay
 * - foto lama dianggap baru: sameOrOlderImageIsNeverEvidence,
 *   unavailableBaselineNeverTreatsExistingPhotoAsNew
 * - tidak ada bukti: pollSleepsAtMostNMinusOneTimes
 * - kegagalan provider: providerFailureUntilTimeoutIsNeverEvidence
 * - error bukan galeri kosong: unreadableQueryIsNeverEvidence, emptyCursorIsTheOnlyEmptySignal,
 *   unreadableProviderNeverBecomesEvidenceDuringPolling
 */
class CameraMediaStoreEvidenceTest {

    @Test
    fun newImageIdAfterBaselineIsCaptureEvidence() {
        val found = CameraMediaStoreEvidence.newImageIdSince(
            baseline = ImageBaseline.ValidImage(41L),
            latest = LatestImage.Found(42L)
        )
        assertTrue(found == 42L)
    }

    @Test
    fun sameOrOlderImageIsNeverEvidence() {
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.ValidImage(41L), LatestImage.Found(41L)))
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.ValidImage(41L), LatestImage.Found(40L)))
    }

    @Test
    fun firstPhotoInEmptyGalleryIsEvidence() {
        assertTrue(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.ValidEmpty, LatestImage.Found(7L)) == 7L)
    }

    @Test
    fun unavailableBaselineNeverTreatsExistingPhotoAsNew() {
        // Provider gagal saat baseline: foto yang sudah ada (id 5) TIDAK boleh
        // dianggap sebagai foto baru hasil rana.
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.Unavailable, LatestImage.Found(5L)))
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.Unavailable, LatestImage.Found(999L)))
    }

    @Test
    fun unreadableQueryIsNeverEvidence() {
        // Kursor null / provider gagal (Unavailable) BUKAN galeri kosong, jadi tidak
        // pernah menjadi bukti foto baru — bahkan untuk baseline galeri kosong.
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.ValidImage(5L), LatestImage.Unavailable))
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.ValidEmpty, LatestImage.Unavailable))
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.Unavailable, LatestImage.Unavailable))
    }

    @Test
    fun emptyCursorIsTheOnlyEmptySignal() {
        // Kursor valid tanpa baris: bukan bukti foto baru, tetapi bukan pula kegagalan.
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.ValidImage(5L), LatestImage.Empty))
        assertNull(CameraMediaStoreEvidence.newImageIdSince(ImageBaseline.ValidEmpty, LatestImage.Empty))
    }

    @Test
    fun pollFindsImageWrittenAfterADelay() {
        val sleeps = mutableListOf<Long>()
        val probeValues = mutableListOf<LatestImage>(
            LatestImage.Found(10L), LatestImage.Found(10L), LatestImage.Found(12L)
        )
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.ValidImage(10L),
            probe = { probeValues.removeAt(0) },
            maxAttempts = 5,
            attemptIntervalMs = 600L,
            sleeper = { sleeps.add(it) }
        )
        assertTrue(found == 12L)
        assertEquals(2, sleeps.size)
    }

    @Test
    fun pollSleepsAtMostNMinusOneTimes() {
        val sleeps = mutableListOf<Long>()
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.ValidImage(10L),
            probe = { LatestImage.Found(10L) },
            maxAttempts = 3,
            attemptIntervalMs = 600L,
            sleeper = { sleeps.add(it) }
        )
        assertNull(found)
        // N=3 percobaan -> maksimal 2 tidur; tidak pernah tidur setelah percobaan terakhir.
        assertEquals(2, sleeps.size)
    }

    @Test
    fun pollWithSingleAttemptNeverSleeps() {
        val sleeps = mutableListOf<Long>()
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.ValidImage(10L),
            probe = { LatestImage.Found(10L) },
            maxAttempts = 1,
            attemptIntervalMs = 600L,
            sleeper = { sleeps.add(it) }
        )
        assertNull(found)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun unavailableBaselineShortCircuitsWithoutPolling() {
        var calls = 0
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.Unavailable,
            probe = { calls += 1; LatestImage.Found(99L) },
            maxAttempts = 5,
            attemptIntervalMs = 600L,
            sleeper = { }
        )
        assertNull(found)
        assertEquals(0, calls)
    }

    @Test
    fun probeFailureIsTreatedAsNoEvidenceAndPollingContinues() {
        var calls = 0
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.ValidImage(10L),
            probe = {
                calls += 1
                if (calls == 1) throw SecurityException("izin galeri tidak ada") else LatestImage.Found(13L)
            },
            maxAttempts = 3,
            attemptIntervalMs = 600L,
            sleeper = { }
        )
        assertTrue(found == 13L)
    }

    @Test
    fun providerFailureUntilTimeoutIsNeverEvidence() {
        var calls = 0
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.ValidImage(10L),
            probe = {
                calls += 1
                throw SecurityException("provider MediaStore gagal terus-menerus")
            },
            maxAttempts = 4,
            attemptIntervalMs = 600L,
            sleeper = { }
        )
        assertNull(found)
        assertEquals(4, calls)
    }

    @Test
    fun unreadableProviderNeverBecomesEvidenceDuringPolling() {
        // Kursor null (Unavailable) selama polling tidak boleh dipetakan ke galeri kosong
        // yang akan membuat gambar apa pun tampak seperti bukti baru.
        var calls = 0
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.ValidEmpty,
            probe = { calls += 1; LatestImage.Unavailable },
            maxAttempts = 3,
            attemptIntervalMs = 600L,
            sleeper = { }
        )
        assertNull(found)
        assertEquals(3, calls)
    }

    @Test
    fun emptyGalleryBaselineAcceptsFirstObservedImage() {
        var calls = 0
        val found = CameraMediaStoreEvidence.pollForNewImage(
            baseline = ImageBaseline.ValidEmpty,
            probe = {
                calls += 1
                if (calls < 2) LatestImage.Empty else LatestImage.Found(9L)
            },
            maxAttempts = 3,
            attemptIntervalMs = 600L,
            sleeper = { }
        )
        assertTrue(found == 9L)
    }

    @Test
    fun pollRequiresAtLeastOneAttempt() {
        var error: IllegalArgumentException? = null
        try {
            CameraMediaStoreEvidence.pollForNewImage(
                baseline = ImageBaseline.ValidImage(10L),
                probe = { LatestImage.Found(10L) },
                maxAttempts = 0,
                sleeper = { }
            )
        } catch (expected: IllegalArgumentException) {
            error = expected
        }
        assertTrue(error != null)
    }
}
