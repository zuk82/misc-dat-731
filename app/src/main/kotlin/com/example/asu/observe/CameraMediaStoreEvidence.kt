package com.example.asu.observe

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.core.ActionEvidence
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Bukti pengambilan foto berbasis MediaStore untuk tap rana kamera.
 *
 * Gesture Accessibility yang selesai tidak membuktikan apa pun tentang foto, dan
 * preview kamera yang opaque (mis. com.sec.android.app.camera) jarang mengekspos
 * node teks baru setelah bidikan. Bukti yang menentukan dan tidak bergantung OEM
 * adalah baris baru pada MediaStore.Images setelah tombol rana ditekan.
 *
 * Fail-closed: tanpa izin baca galeri, tanpa provider yang dapat dibaca, atau tanpa
 * baris gambar baru yang benar-benar dapat dikorelasikan dengan aksi, tidak ada klaim
 * sukses yang boleh dibuat.
 *
 * Korelasi aksi (TASK 2): "_ID" yang lebih besar saja tidak cukup — foto yang dibuat
 * aplikasi lain setelah baseline tidak boleh diatribusikan ke aksi aSu. Setiap
 * kandidat diperiksa terhadap waktu aksi (DATE_ADDED/DATE_TAKEN), paket pemilik
 * (OWNER_PACKAGE_NAME bila tersedia), dan metadata terkait. Kandidat yang jelas
 * dibuat sebelum aksi ditolak. Bila metadata tidak dapat diandalkan atau ada lebih
 * dari satu kandidat yang masuk akal, hasilnya tidak pasti (fail-closed).
 */
internal object CameraMediaStoreEvidence {

    /** Aplikasi kamera yang dikenal; dipakai untuk memvalidasi OWNER_PACKAGE_NAME. */
    private val knownCameraPackages = setOf(
        "com.sec.android.app.camera", "com.samsung.android.camera", "com.samsung.android.app.camera",
        "com.android.camera2", "com.android.camera",
        "com.google.android.GoogleCamera", "org.codeaurora.snapcam", "com.miui.camera",
        "com.oneplus.camera"
    )

    /** Paket milik aSu sendiri; baris MediaStore yang dibuat aSu tetap dapat dipercaya. */
    private val aSuOwnedPackages = setOf("com.example.asu", "com.example.asu.qxpdjj")

    /**
     * Paket yang boleh memiliki baris MediaStore hasil rana. aSu dapat membuka
     * aplikasi kamera eksternal, jadi kepemilikan oleh aplikasi kamera yang dikenal
     * (atau aSu sendiri) sah. Paket lain tidak dapat dibedakan dari aplikasi acak
     * yang kebetulan menulis baris, sehingga TIDAK pernah dianggap atribusi.
     */
    private val trustedCaptureOwners = knownCameraPackages + aSuOwnedPackages

    /** Galat absolut bila jam perangkat tidak sinkron dengan provider (ms). */
    private const val CLOCK_SKEW_TOLERANCE_MS = 5_000L

    /**
     * Jendela waktu maksimum antara aksi rana dan baris MediaStore. Baris yang
     * dibuat jauh setelah aksi bukan hasil aksi ini.
     */
    internal const val MAX_CAPTURE_WINDOW_MS = 30_000L

    /** Interval antar-polling MediaStore. */
    private const val ATTEMPT_INTERVAL_MS = 600L

    /**
     * Percobaan default diturunkan dari [MAX_CAPTURE_WINDOW_MS] agar polling benar-benar
     * menutupi jendela yang dipakai untuk menerima kandidat. Polling yang lebih pendek
     * daripada jendela akan melaporkan "tidak ada foto" untuk bidikan yang lambat.
     */
    internal val DEFAULT_MAX_ATTEMPTS = ((MAX_CAPTURE_WINDOW_MS / ATTEMPT_INTERVAL_MS) + 1).toInt()

    /**
     * Baseline eksplisit sebelum rana ditekan. Nilai `Unavailable` sengaja
     * dipisahkan dari galeri kosong: provider yang gagal atau izin yang ditolak
     * tidak boleh pernah dianggap sebagai "galeri kosong" (yang akan membuat
     * foto apa pun tampak seperti bukti baru).
     */
    sealed interface ImageBaseline {
        /** Provider dapat dibaca dan belum ada baris gambar sama sekali. */
        data object ValidEmpty : ImageBaseline

        /** Provider dapat dibaca; id baris gambar terbaru sebelum rana ditekan. */
        data class ValidImage(val latestId: Long) : ImageBaseline

        /** Provider gagal, izin baca hilang, atau kursor tidak dapat dibaca. */
        data object Unavailable : ImageBaseline
    }

    /**
     * Hasil kueri MediaStore. Dipisahkan agar kegagalan kueri/provider/kursor
     * TIDAK PERNAH dipetakan menjadi "galeri kosong" ([Empty]) — kegagalan selalu
     * [Unavailable].
     */
    sealed interface LatestImage {
        /** Kueri berhasil dan ada baris; [id] adalah _ID terbaru. */
        data class Found(val id: Long) : LatestImage

        /** Kueri berhasil dan kursor valid tetapi tidak memiliki baris. */
        data object Empty : LatestImage

        /** Kursor null, provider gagal, izin ditolak, atau kueri melempar. */
        data object Unavailable : LatestImage
    }

    /** Kandidat foto baru beserta metadata yang tersedia untuk korelasi waktu-aksi. */
    data class ImageCandidate(
        val id: Long,
        /** DATE_ADDED dalam milidetik; null bila kolom tidak ada/tidak terbaca. */
        val dateAddedMs: Long? = null,
        /** DATE_TAKEN dalam milidetik; null bila kolom tidak ada/tidak terbaca. */
        val dateTakenMs: Long? = null,
        /** OWNER_PACKAGE_NAME (API 29+); null bila tidak tersedia. */
        val ownerPackage: String? = null,
        val displayName: String? = null,
        val relativePath: String? = null,
        val mimeType: String? = null,
        val sizeBytes: Long? = null,
        /** true bila kursor kandidat gagal dibaca (metadata tidak dapat diandalkan). */
        val metadataUnreadable: Boolean = false
    ) {
        /** Waktu paling awal yang diketahui untuk kandidat ini. */
        val bestEffortTimeMs: Long?
            get() = listOfNotNull(dateAddedMs, dateTakenMs).minOrNull()
    }

    /** Hasil korelasi: hanya `Correlated` yang boleh dianggap bukti sukses. */
    sealed interface CaptureCorrelation {
        /** Satu kandidat baru yang benar-benar dapat dikorelasikan dengan aksi. */
        data class Correlated(val candidate: ImageCandidate) : CaptureCorrelation

        /** Tidak ada kandidat baru, atau kandidat ada tetapi tidak dapat dikorelasikan. */
        data object NotCorrelated : CaptureCorrelation

        /** Provider gagal atau kueri tidak dapat dibaca. */
        data object Unavailable : CaptureCorrelation

        /** Lebih dari satu kandidat masuk akal; atribusi ambigu. */
        data object Ambiguous : CaptureCorrelation
    }

    /** Probe pembaca keadaan gambar terbaru; disuntikkan agar polling dapat diuji unit. */
    fun interface LatestImageProbe {
        fun query(): LatestImage
    }

    /** Probe pembaca kandidat baru; disuntikkan agar korelasi dapat diuji unit. */
    fun interface CandidateProbe {
        fun query(baseline: ImageBaseline, actionEpochMs: Long, expectedOutputId: Long?): List<ImageCandidate>
    }

    private const val TAG = "aSuMediaEvidence"

    /** READ_MEDIA_IMAGES pada Android 13+; READ_EXTERNAL_STORAGE untuk API 29-32. */
    val requiredPermission: String
        get() = if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES"
        else "android.permission.READ_EXTERNAL_STORAGE"

    fun hasReadImagesPermission(context: Context): Boolean = try {
        context.checkSelfPermission(requiredPermission) == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    /**
     * Keadaan gambar terbaru di MediaStore.
     * Kursor null (provider gagal), izin ditolak, atau kueri melempar → [LatestImage.Unavailable].
     * [LatestImage.Empty] hanya bila kueri benar-benar berhasil dan kursor valid tanpa baris.
     */
    fun queryLatestImage(context: Context): LatestImage {
        return try {
            val cursor = context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                null,
                null,
                MediaStore.Images.Media._ID + " DESC"
            ) ?: return LatestImage.Unavailable
            cursor.use {
                if (it.moveToFirst()) LatestImage.Found(it.getLong(0)) else LatestImage.Empty
            }
        } catch (error: Exception) {
            Log.w(TAG, "MEDIA_EVIDENCE_QUERY_FAILED", error)
            LatestImage.Unavailable
        }
    }

    /**
     * Kandidat gambar yang _ID-nya lebih besar dari baseline, beserta metadatanya.
     * Kolom yang tidak tersedia pada perangkat (mis. OWNER_PACKAGE_NAME pada API lama)
     * cukup diabaikan. Provider yang gagal (kursor null) dilempar sebagai exception
     * agar pemanggil memetakannya ke "Unavailable", bukan ke galeri kosong.
     */
    fun queryCandidates(context: Context, baseline: ImageBaseline): List<ImageCandidate> {
        val minId = (baseline as? ImageBaseline.ValidImage)?.latestId
        val projection = candidateProjection()
        val cursor = context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            MediaStore.Images.Media._ID + " DESC"
        ) ?: throw IllegalStateException("MediaStore provider tidak dapat dibaca (kursor null)")

        val result = mutableListOf<ImageCandidate>()
        cursor.use {
            while (it.moveToNext()) {
                val id = columnLong(it, MediaStore.Images.Media._ID) ?: continue
                if (minId != null && id <= minId) break // urut DESC: sisanya lebih lama
                result.add(
                    ImageCandidate(
                        id = id,
                        dateAddedMs = columnLong(it, MediaStore.Images.Media.DATE_ADDED)?.let(::toEpochMillis),
                        dateTakenMs = columnLong(it, MediaStore.Images.Media.DATE_TAKEN),
                        ownerPackage = columnString(it, "owner_package_name"),
                        displayName = columnString(it, MediaStore.Images.Media.DISPLAY_NAME),
                        relativePath = columnString(it, MediaStore.Images.Media.RELATIVE_PATH),
                        mimeType = columnString(it, MediaStore.Images.Media.MIME_TYPE),
                        sizeBytes = columnLong(it, MediaStore.Images.Media.SIZE)
                    )
                )
            }
        }
        return result
    }

    private fun candidateProjection(): Array<String> {
        val columns = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE
        )
        // RELATIVE_PATH tersedia sejak API 29 (minSdk kita 29), jadi selalu aman.
        columns.add(MediaStore.Images.Media.RELATIVE_PATH)
        // OWNER_PACKAGE_NAME hanya sejak API 29 dan hanya untuk aplikasi yang meng-own file.
        columns.add("owner_package_name")
        return columns.toTypedArray()
    }

    private fun columnString(cursor: android.database.Cursor, name: String): String? {
        val index = try { cursor.getColumnIndex(name) } catch (_: Exception) { -1 }
        if (index < 0) return null
        return try {
            if (cursor.isNull(index)) null else cursor.getString(index)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun columnLong(cursor: android.database.Cursor, name: String): Long? {
        val index = try { cursor.getColumnIndex(name) } catch (_: Exception) { -1 }
        if (index < 0) return null
        return try {
            if (cursor.isNull(index)) null else cursor.getLong(index)
        } catch (_: Exception) {
            null
        }
    }

    private fun toEpochMillis(dateAddedSeconds: Long): Long = dateAddedSeconds * 1000L

    /**
     * Baseline sebelum rana ditekan.
     * Izin hilang atau provider gagal menghasilkan [ImageBaseline.Unavailable],
     * bukan galeri kosong.
     */
    fun captureBaseline(context: Context): ImageBaseline {
        if (!hasReadImagesPermission(context)) {
            Log.i(TAG, "MEDIA_EVIDENCE_UNAVAILABLE_WITHOUT_READ_IMAGES_PERMISSION")
            return ImageBaseline.Unavailable
        }
        return when (val latest = queryLatestImage(context)) {
            is LatestImage.Found -> ImageBaseline.ValidImage(latest.id)
            is LatestImage.Empty -> ImageBaseline.ValidEmpty
            is LatestImage.Unavailable -> ImageBaseline.Unavailable
        }
    }

    /**
     * Id gambar baru sejak baseline; null bila tidak ada bukti baru.
     * [ImageBaseline.Unavailable] dan [LatestImage.Unavailable] tidak pernah menjadi
     * bukti: galeri yang tidak terbaca tidak boleh disamakan dengan galeri kosong.
     * [ImageBaseline.ValidEmpty] menerima gambar pertama yang muncul.
     */
    fun newImageIdSince(baseline: ImageBaseline, latest: LatestImage): Long? {
        val id = when (latest) {
            is LatestImage.Found -> latest.id
            is LatestImage.Empty -> return null
            is LatestImage.Unavailable -> return null
        }
        return when (baseline) {
            is ImageBaseline.Unavailable -> null
            is ImageBaseline.ValidEmpty -> id
            is ImageBaseline.ValidImage -> id.takeIf { it > baseline.latestId }
        }
    }

    /**
     * Korelasi kandidat baru dengan aksi rana. Atribusi hanya sah bila:
     * 1) kandidat adalah baris output yang diketahui ([expectedOutputId], dari URI
     *    EXTRA_OUTPUT) — bukti paling kuat; atau
     * 2) metadata waktunya dapat dipercaya (ada DATE_ADDED/DATE_TAKEN) dan berada
     *    dalam jendela aksi, DAN kepemilikannya dapat dipercaya (aplikasi kamera yang
     *    dikenal, atau aSu sendiri — kamera eksternal boleh memiliki barisnya).
     *
     * Metadata yang hilang TIDAK PERNAH dianggap bukti positif: tanpa waktu atau
     * kepemilikan yang dapat dipercaya, sebuah baris tidak dapat dibedakan dari foto
     * lama atau foto aplikasi lain, sehingga hasilnya [CaptureCorrelation.Unavailable]
     * (atribusi tidak dapat ditegakkan → pemanggil melaporkan RESULT_UNKNOWN).
     *
     * Lebih dari satu kandidat yang dapat dipercaya → [CaptureCorrelation.Ambiguous].
     * Tidak ada kandidat → [CaptureCorrelation.NotCorrelated].
     */
    fun correlateCandidates(
        candidates: List<ImageCandidate>,
        actionEpochMs: Long,
        expectedOutputId: Long? = null
    ): CaptureCorrelation {
        if (candidates.isEmpty()) return CaptureCorrelation.NotCorrelated

        // Jalur terkuat: baris output yang aSu sendiri sediakan untuk intent kamera.
        if (expectedOutputId != null) {
            val exact = candidates.filter { it.id == expectedOutputId }
            return when (exact.size) {
                0 -> CaptureCorrelation.NotCorrelated
                1 -> CaptureCorrelation.Correlated(exact.first())
                else -> CaptureCorrelation.Ambiguous
            }
        }

        val withinWindow = candidates.filter { it.withinCaptureWindow(actionEpochMs) }
        val beforeOrAtAction = candidates.count { candidate ->
            val created = candidate.bestEffortTimeMs
            created != null && created < actionEpochMs - CLOCK_SKEW_TOLERANCE_MS
        }

        val trustworthy = withinWindow.filter { it.ownerTrusted() }
        return when {
            trustworthy.size == 1 -> CaptureCorrelation.Correlated(trustworthy.first())
            trustworthy.size > 1 -> CaptureCorrelation.Ambiguous
            // Ada kandidat dalam jendela tetapi metadata kunci tidak dapat dipercaya:
            // jangan menebak atribusi.
            withinWindow.isNotEmpty() -> CaptureCorrelation.Unavailable
            // Hanya kandidat yang jelas dibuat sebelum aksi: bukan bukti, bukan error.
            beforeOrAtAction > 0 -> CaptureCorrelation.NotCorrelated
            // Kandidat ada tetapi tanpa metadata waktu yang dapat dipercaya.
            else -> CaptureCorrelation.Unavailable
        }
    }

    /**
     * Converts only a successful correlation into typed provenance. Every other
     * correlation result intentionally yields null, so callers cannot turn
     * NotCorrelated/Unavailable/Ambiguous into evidence by formatting a message.
     */
    fun toActionEvidence(
        taskId: String,
        stepId: String,
        actionAt: Long,
        observedAt: Long,
        correlation: CaptureCorrelation
    ): ActionEvidence.CameraCapture? {
        if (correlation !is CaptureCorrelation.Correlated) return null
        if (taskId.isBlank() || stepId.isBlank() || actionAt <= 0L || observedAt < actionAt) return null
        val candidate = correlation.candidate
        if (candidate.id <= 0L) return null
        return ActionEvidence.CameraCapture(
            taskId = taskId,
            stepId = stepId,
            mediaStoreRowId = candidate.id,
            actionAt = actionAt,
            observedAt = observedAt,
            ownerPackage = candidate.ownerPackage,
            displayName = candidate.displayName
        )
    }

    /** Waktu kandidat dapat dipercaya dan berada dalam jendela aksi. */
    private fun ImageCandidate.withinCaptureWindow(actionEpochMs: Long): Boolean {
        if (metadataUnreadable) return false
        val created = bestEffortTimeMs ?: return false
        return created >= actionEpochMs - CLOCK_SKEW_TOLERANCE_MS &&
            created <= actionEpochMs + MAX_CAPTURE_WINDOW_MS
    }

    /** Kepemilikan dapat dipercaya: kamera yang dikenal atau aSu sendiri. */
    private fun ImageCandidate.ownerTrusted(): Boolean =
        ownerPackage != null && ownerPackage in trustedCaptureOwners

    /** URI konten untuk kandidat; berguna untuk audit/penelusuran lanjutan. */
    fun candidateUri(candidate: ImageCandidate): Uri =
        ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, candidate.id)

    /**
     * Polling MediaStore setelah tap rana; penulisan baris bisa tertunda 1-3 detik.
     * Selalu dipanggil dari thread latar (bukan thread utama) melalui evidenceExecutor.
     * Baseline yang tidak tersedia langsung mengembalikan [CaptureCorrelation.Unavailable].
     * [expectedOutputId] (dari EXTRA_OUTPUT) adalah bukti terkuat bila tersedia.
     * Tidur maksimal N-1 kali untuk N percobaan; default menutupi seluruh
     * [MAX_CAPTURE_WINDOW_MS] sehingga bidikan lambat tidak berubah menjadi kegagalan.
     */
    fun pollForCapture(
        baseline: ImageBaseline,
        actionEpochMs: Long,
        probe: CandidateProbe,
        expectedOutputId: Long? = null,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        attemptIntervalMs: Long = ATTEMPT_INTERVAL_MS,
        sleeper: (Long) -> Unit = { Thread.sleep(it) }
    ): CaptureCorrelation {
        require(maxAttempts >= 1) { "maxAttempts harus >= 1" }
        if (baseline is ImageBaseline.Unavailable) return CaptureCorrelation.Unavailable
        var lastCorrelation: CaptureCorrelation = CaptureCorrelation.NotCorrelated
        for (attempt in 1..maxAttempts) {
            val correlation = try {
                correlateCandidates(
                    probe.query(baseline, actionEpochMs, expectedOutputId),
                    actionEpochMs,
                    expectedOutputId
                )
            } catch (_: Exception) {
                CaptureCorrelation.Unavailable
            }
            if (correlation is CaptureCorrelation.Correlated) return correlation
            // Ambiguous sengaja tidak berhenti: kandidat lain bisa muncul; hasil akhir
            // tetap Ambiguous bila tidak pernah menjadi satu kandidat yang jelas.
            lastCorrelation = correlation
            if (attempt < maxAttempts) sleeper(attemptIntervalMs)
        }
        return lastCorrelation
    }

    /**
     * Polling berbasis id saja (kompatibilitas): tetap fail-closed. Dipertahankan
     * untuk jalur yang hanya memiliki [LatestImageProbe].
     */
    fun pollForNewImage(
        baseline: ImageBaseline,
        probe: LatestImageProbe,
        maxAttempts: Int = 5,
        attemptIntervalMs: Long = 600L,
        sleeper: (Long) -> Unit = { Thread.sleep(it) }
    ): Long? {
        require(maxAttempts >= 1) { "maxAttempts harus >= 1" }
        if (baseline is ImageBaseline.Unavailable) return null
        for (attempt in 1..maxAttempts) {
            val current = try {
                probe.query()
            } catch (_: Exception) {
                LatestImage.Unavailable
            }
            val found = newImageIdSince(baseline, current)
            if (found != null) return found
            if (attempt < maxAttempts) sleeper(attemptIntervalMs)
        }
        return null
    }

    /** Executor satu thread untuk kueri MediaStore; tidak pernah di thread utama. */
    val evidenceExecutor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "aSu-media-evidence").apply { isDaemon = true }
        }
    }
}
