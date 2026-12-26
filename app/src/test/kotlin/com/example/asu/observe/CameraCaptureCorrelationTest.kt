package com.example.asu.observe

import com.example.asu.core.ActionEvidence
import com.example.asu.observe.CameraMediaStoreEvidence.CaptureCorrelation
import com.example.asu.observe.CameraMediaStoreEvidence.ImageBaseline
import com.example.asu.observe.CameraMediaStoreEvidence.ImageCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TASK 2 + FINDING 1: korelasi bukti kamera dengan aksi yang sebenarnya.
 *
 * "_ID lebih besar" saja tidak cukup, dan metadata yang hilang TIDAK PERNAH menjadi
 * bukti positif. Atribusi hanya sah bila ada baris output yang diketahui, atau bila
 * waktu aksi DAN kepemilikan dapat dipercaya. Kamera eksternal boleh memiliki baris
 * hasil rana (aSu menap rana di aplikasi kamera), tetapi aplikasi lain yang tidak
 * dikenal tidak dapat dibedakan dari penulis baris acak, sehingga tidak dipercaya.
 */
class CameraCaptureCorrelationTest {

    private val actionTime = 1_700_000_000_000L
    private val cameraPkg = "com.sec.android.app.camera"

    private fun candidate(
        id: Long,
        dateAddedMs: Long? = actionTime,
        dateTakenMs: Long? = null,
        ownerPackage: String? = cameraPkg,
        metadataUnreadable: Boolean = false
    ) = ImageCandidate(
        id = id,
        dateAddedMs = dateAddedMs,
        dateTakenMs = dateTakenMs,
        ownerPackage = ownerPackage,
        metadataUnreadable = metadataUnreadable
    )

    // --- Positif: bukti yang benar-benar dapat dikorelasikan ---

    @Test
    fun singleFreshCandidateFromCameraIsCorrelated() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 42L, dateAddedMs = actionTime + 1_200L)),
            actionTime
        )
        assertTrue(correlation is CaptureCorrelation.Correlated)
        assertEquals(42L, (correlation as CaptureCorrelation.Correlated).candidate.id)
    }

    @Test
    fun externalCameraOwnershipIsLegitimate() {
        // aSu menap rana di aplikasi kamera eksternal; baris dimiliki paket kamera itu.
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 43L, dateAddedMs = actionTime + 400L, ownerPackage = "com.sec.android.app.camera")),
            actionTime
        )
        assertTrue(correlation is CaptureCorrelation.Correlated)
    }

    @Test
    fun aSuOwnedRowIsTrusted() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 44L, dateAddedMs = actionTime + 100L, ownerPackage = "com.example.asu.qxpdjj")),
            actionTime
        )
        assertTrue(correlation is CaptureCorrelation.Correlated)
    }

    @Test
    fun knownOutputUriIdIsCorrelatedEvenWithoutTrustedOwner() {
        // Jalur terkuat: baris output yang aSu sediakan via EXTRA_OUTPUT.
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            candidates = listOf(candidate(id = 77L, dateAddedMs = null, dateTakenMs = null, ownerPackage = null)),
            actionEpochMs = actionTime,
            expectedOutputId = 77L
        )
        assertTrue(correlation is CaptureCorrelation.Correlated)
        assertEquals(77L, (correlation as CaptureCorrelation.Correlated).candidate.id)
    }

    @Test
    fun expectedOutputIdAbsentMeansNotCorrelated() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            candidates = listOf(candidate(id = 78L)),
            actionEpochMs = actionTime,
            expectedOutputId = 77L
        )
        assertEquals(CaptureCorrelation.NotCorrelated, correlation)
    }

    @Test
    fun smallClockSkewIsTolerated() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 9L, dateAddedMs = actionTime - 1_000L)),
            actionTime
        )
        assertTrue(correlation is CaptureCorrelation.Correlated)
    }

    // --- Negatif: bukan bukti / tidak dapat diatribusikan ---

    @Test
    fun preExistingPhotoIsRejected() {
        // Foto lama yang baru terindeks (atau tertinggal) tidak boleh dianggap baru.
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 7L, dateAddedMs = actionTime - 60_000L)),
            actionTime
        )
        assertEquals(CaptureCorrelation.NotCorrelated, correlation)
    }

    @Test
    fun unrelatedApplicationPhotoIsNotAttributed() {
        // Pemilik tidak dikenal dan waktunya dalam jendela: tidak dapat dibedakan dari
        // penulis baris acak → atribusi tidak dapat ditegakkan (bukan NotCorrelated,
        // karena sebuah kandidat memang ada; hasilnya Unavailable → RESULT_UNKNOWN).
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 8L, dateAddedMs = actionTime, ownerPackage = "com.example.notes")),
            actionTime
        )
        assertEquals(CaptureCorrelation.Unavailable, correlation)
    }

    @Test
    fun missingTimestampMetadataIsNeverPositiveEvidence() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 10L, dateAddedMs = null, dateTakenMs = null, ownerPackage = cameraPkg)),
            actionTime
        )
        assertEquals(CaptureCorrelation.Unavailable, correlation)
    }

    @Test
    fun missingOwnershipMetadataIsNeverPositiveEvidence() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 11L, dateAddedMs = actionTime + 300L, ownerPackage = null)),
            actionTime
        )
        assertEquals(CaptureCorrelation.Unavailable, correlation)
    }

    @Test
    fun unreadableCandidateMetadataIsNeverPositiveEvidence() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 12L, dateAddedMs = actionTime, metadataUnreadable = true)),
            actionTime
        )
        assertEquals(CaptureCorrelation.Unavailable, correlation)
    }

    @Test
    fun candidateCreatedWellAfterActionIsNotAttributed() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(candidate(id = 13L, dateAddedMs = actionTime + 120_000L)),
            actionTime
        )
        assertEquals(CaptureCorrelation.Unavailable, correlation)
    }

    @Test
    fun multipleTrustworthyCandidatesAreAmbiguous() {
        val correlation = CameraMediaStoreEvidence.correlateCandidates(
            listOf(
                candidate(id = 14L, dateAddedMs = actionTime + 100L),
                candidate(id = 15L, dateAddedMs = actionTime + 200L)
            ),
            actionTime
        )
        assertEquals(CaptureCorrelation.Ambiguous, correlation)
    }

    @Test
    fun noCandidatesIsNotCorrelated() {
        assertEquals(CaptureCorrelation.NotCorrelated, CameraMediaStoreEvidence.correlateCandidates(emptyList(), actionTime))
    }

    // --- Polling ---

    @Test
    fun pollReturnsCorrelatedCandidateWhenItAppearsLate() {
        var call = 0
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            probe = { _, _, _ ->
                call += 1
                if (call < 2) emptyList()
                else listOf(candidate(id = 41L, dateAddedMs = actionTime + 500L))
            },
            maxAttempts = 3,
            sleeper = { }
        )
        assertTrue(correlation is CaptureCorrelation.Correlated)
    }

    @Test
    fun pollMapsProviderFailureToUnavailableNotNotCorrelated() {
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            probe = { _, _, _ -> throw IllegalStateException("provider gagal") },
            maxAttempts = 3,
            sleeper = { }
        )
        assertEquals(CaptureCorrelation.Unavailable, correlation)
    }

    @Test
    fun pollWithUnavailableBaselineNeverCorrelates() {
        var calls = 0
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.Unavailable,
            actionEpochMs = actionTime,
            probe = { _, _, _ -> calls += 1; listOf(candidate(id = 99L)) },
            maxAttempts = 4,
            sleeper = { }
        )
        assertEquals(CaptureCorrelation.Unavailable, correlation)
        assertEquals(0, calls)
    }

    @Test
    fun pollSleepsAtMostNMinusOneTimesForCorrelation() {
        val sleeps = mutableListOf<Long>()
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            probe = { _, _, _ -> emptyList() },
            maxAttempts = 3,
            attemptIntervalMs = 600L,
            sleeper = { sleeps.add(it) }
        )
        assertEquals(CaptureCorrelation.NotCorrelated, correlation)
        assertEquals(2, sleeps.size)
    }

    @Test
    fun oldPhotoInMediaStoreIsNeverCorrelatedAfterShutter() {
        // Celah "foto lama dianggap baru": id lebih besar tetapi dibuat jauh sebelum aksi.
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            probe = { _, _, _ -> listOf(candidate(id = 41L, dateAddedMs = actionTime - 120_000L)) },
            maxAttempts = 2,
            sleeper = { }
        )
        assertFalse(correlation is CaptureCorrelation.Correlated)
        assertEquals(CaptureCorrelation.NotCorrelated, correlation)
    }

    @Test
    fun pollUsesExpectedOutputIdWhenProvided() {
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            expectedOutputId = 55L,
            probe = { _, _, expectedId ->
                assertEquals(55L, expectedId)
                listOf(candidate(id = 55L, dateAddedMs = null, dateTakenMs = null, ownerPackage = null))
            },
            maxAttempts = 2,
            sleeper = { }
        )
        assertTrue(correlation is CaptureCorrelation.Correlated)
    }

    // --- (M-3) Jendela polling harus menutupi jendela korelasi yang dideklarasikan ---

    @Test
    fun defaultPollingCoversTheWholeDeclaredCaptureWindow() {
        val sleeps = mutableListOf<Long>()
        var calls = 0
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            probe = { _, _, _ -> calls += 1; emptyList() },
            sleeper = { sleeps.add(it) }
        )
        assertEquals(CaptureCorrelation.NotCorrelated, correlation)
        assertEquals(CameraMediaStoreEvidence.DEFAULT_MAX_ATTEMPTS, calls)
        assertEquals(
            "Total tidur polling harus sama dengan jendela korelasi yang dideklarasikan",
            CameraMediaStoreEvidence.MAX_CAPTURE_WINDOW_MS,
            sleeps.sum()
        )
    }

    @Test
    fun delayedCaptureInsideWindowIsStillCorrelated() {
        var calls = 0
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            probe = { _, _, _ ->
                calls += 1
                if (calls < 10) emptyList()
                else listOf(candidate(id = 57L, dateAddedMs = actionTime + 5_400L))
            },
            sleeper = { }
        )
        assertTrue("Bidikan lambat di dalam jendela harus tetap terkorelasi", correlation is CaptureCorrelation.Correlated)
        assertEquals(57L, (correlation as CaptureCorrelation.Correlated).candidate.id)
    }

    @Test
    fun candidateCreatedBeyondWindowIsNeverTreatedAsSuccess() {
        val correlation = CameraMediaStoreEvidence.pollForCapture(
            baseline = ImageBaseline.ValidImage(40L),
            actionEpochMs = actionTime,
            probe = { _, _, _ ->
                listOf(candidate(id = 58L, dateAddedMs = actionTime + CameraMediaStoreEvidence.MAX_CAPTURE_WINDOW_MS + 60_000L))
            },
            maxAttempts = 3,
            sleeper = { }
        )
        assertFalse("Baris di luar jendela bukan bukti", correlation is CaptureCorrelation.Correlated)
    }

    @Test
    fun onlyCorrelatedCandidateCreatesTypedActionEvidence() {
        val correlated = CameraMediaStoreEvidence.toActionEvidence(
            taskId = "task",
            stepId = "shutter",
            actionAt = actionTime,
            observedAt = actionTime + 1_000L,
            correlation = CaptureCorrelation.Correlated(candidate(42L))
        )
        assertTrue(correlated is ActionEvidence.CameraCapture)
        assertEquals(42L, (correlated as ActionEvidence.CameraCapture).mediaStoreRowId)

        assertNull(
            CameraMediaStoreEvidence.toActionEvidence(
                "task", "shutter", actionTime, actionTime + 1_000L, CaptureCorrelation.NotCorrelated
            )
        )
        assertNull(
            CameraMediaStoreEvidence.toActionEvidence(
                "task", "shutter", actionTime, actionTime + 1_000L, CaptureCorrelation.Unavailable
            )
        )
        assertNull(
            CameraMediaStoreEvidence.toActionEvidence(
                "task", "shutter", actionTime, actionTime + 1_000L, CaptureCorrelation.Ambiguous
            )
        )
    }
}
