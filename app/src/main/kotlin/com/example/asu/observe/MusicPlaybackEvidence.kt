package com.example.asu.observe

import java.util.Locale

/**
 * Bukti pemutaran musik berbasis MediaSession, tanpa dependensi Android.
 *
 * `AudioManager.isMusicActive()` tidak cukup: sinyal itu bernilai true untuk audio
 * apa pun (termasuk aplikasi lain) dan tidak membedakan lagu. Bukti yang dipakai
 * adalah sesi MediaSession milik paket pemutar target yang berstatus
 * `PlaybackState.STATE_PLAYING`, dibandingkan sebelum dan sesudah aksi.
 *
 * Fail-closed: sesi tidak tersedia (mis. SecurityException karena izin Notification
 * Access belum diberikan) tidak pernah dianggap bukti pemutaran.
 */
internal object MusicPlaybackEvidence {

    /** Paket pemutar musik yang dipakai pengguna (Musicolet). */
    const val MUSICOLET_PACKAGE = "in.krosbits.musicolet"

    /** Keadaan MediaSession target pada satu titik waktu. */
    sealed interface PlaybackState {
        /** Sesi tidak dapat dibaca (izin ditolak, SecurityException, atau manager null). */
        data object Unavailable : PlaybackState

        /**
         * Sesi target tidak sedang memutar apa pun, tetapi identitas package target
         * TIDAK diketahui pada titik ini. Baseline berstatus ini tanpa identitas tidak
         * pernah cukup untuk memverifikasi (lihat [evaluate]).
         */
        data object NotPlaying : PlaybackState

        /**
         * Sesi target tidak sedang memutar apa pun, dan identitas package target
         * diketahui. Identitas ini WAJIB sama dengan package target verifikasi akhir
         * agar baseline sah (integritas identitas baseline).
         */
        data class NotPlayingPackage(val packageName: String) : PlaybackState

        /** Sesi target sedang memutar; [packageName] dan [title] adalah identitasnya. */
        data class Playing(val packageName: String, val title: String) : PlaybackState
    }

    /** Probe keadaan pemutaran; disuntikkan agar logika keputusan dapat diuji unit. */
    fun interface PlaybackProbe {
        fun current(): PlaybackState
    }

    /** Hasil keputusan verifikasi pemutaran. */
    enum class Verdict {
        /** Lagu target benar-benar mulai diputar oleh aksi ini. */
        VERIFIED,

        /** Lagu sudah diputar sebelum aksi; aksi baru tidak terbukti. */
        ALREADY_PLAYING,

        /** Sesi MediaSession tidak dapat dibaca (sebelum atau sesudah aksi). */
        UNAVAILABLE,

        /** Tidak ada pemutaran aktif pada paket target. */
        NOT_PLAYING,

        /** Yang memutar adalah aplikasi lain, bukan paket target. */
        WRONG_APP,

        /** Paket pemutar target tidak dapat dipastikan; tidak boleh dianggap sukses. */
        TARGET_UNRESOLVED,

        /** Paket target memutar lagu yang berbeda dari judul yang diminta. */
        TITLE_MISMATCH,

        /** Pengguna meminta judul spesifik, tetapi judul itu tidak dapat dipastikan. */
        TITLE_UNRESOLVED,

        /**
         * Baseline tidak memuat identitas package yang pasti, sehingga tidak dapat
         * dipastikan terikat pada target yang sama. Tidak boleh dianggap sukses.
         */
        BASELINE_UNVERIFIED,

        /**
         * Identitas package baseline berbeda dari package target observasi akhir
         * (mis. baseline Spotify dipakai untuk memverifikasi target Musicolet).
         * Baseline dari target lain tidak pernah membuktikan apa pun.
         */
        BASELINE_TARGET_MISMATCH
    }

    /**
     * Harapan judul lagu dari tujuan pengguna. Dipisahkan agar "tidak ada judul
     * yang diminta" (generik) tidak pernah disamakan dengan "ada judul diminta
     * tetapi gagal diekstrak". Yang kedua harus gagal-tertutup, bukan dilonggarkan
     * secara diam-diam.
     */
    sealed interface TitleExpectation {
        /** Perintah generik: tidak ada judul spesifik yang diminta. */
        data object Generic : TitleExpectation

        /**
         * Judul spesifik berhasil diekstrak dan wajib cocok persis (setelah
         * normalisasi). [aliases] hanya berisi alias eksplisit yang dipercaya;
         * kecocokan parsial/substring tidak pernah cukup.
         */
        data class Specific(val title: String, val aliases: List<String> = emptyList()) : TitleExpectation

        /** Judul spesifik tampak diminta, tetapi tidak berhasil diekstrak. */
        data object Unresolved : TitleExpectation
    }

    /** Kata kunci yang menandakan pengguna menyebut judul lagu spesifik. */
    private val specificTitleCue = Regex(
        """(?iu)\b(?:lagu|lagunya|song|track|judul)\b|["“”']"""
    )

    /** Judul setelah kata kunci lagu/song/track, tanpa kata konektor trailing. */
    private val titleAfterKeyword = Regex(
        """(?iu)\b(?:lagu|lagunya|song|track)\s+([^\p{Punct}]{1,60})"""
    )

    private val quotedTitle = Regex("""["“”']([^"“”']{1,60})["“”']""")

    /** Kata yang menempel pada kata kunci lagu tetapi bukan judul (mis. "lagu itu"). */
    private val nonTitleTokens = setOf(
        "itu", "ini", "tersebut", "tadi", "yang", "nya", "saja", "aja",
        "sekarang", "sama", "dan", "atau"
    )

    /**
     * Konektor klausa majemuk yang diikuti kata kerja aksi lain. Judul lagu harus
     * berhenti di sini: pada "Putar lagu Bunga lalu kirim pesan", judulnya "Bunga",
     * bukan "Bunga lalu kirim pesan". Menuntut kata kerja aksi setelah konektor
     * menghindari pemotongan keliru pada judul yang memuat "dan"/"and" (mis.
     * "Rock and Roll"), sementara tetap memotong pada klausa majemuk nyata.
     */
    private val titleClauseConnector = Regex(
        """(?iu)\s+(?:lalu|kemudian|terus|habis\s+itu|setelah\s+itu|selanjutnya|sambil|sekaligus|dan|serta|then|and|after(?:\s+that)?|also|while)\s+""" +
            """(?:kirim|kirimkan|mengirim|mengirimkan|balas|bagikan|berbagi|beritahu|beri\s+tahu|kabari|lapor|laporkan|inform|informasikan|report|buka|jalankan|ambil|tulis|putar|mainkan|dengarkan|cari|""" +
            """pasang|instal|install|beli|pesan|telepon|hubungi|rekam|foto|scan|pindai|baca|lihat|cek|periksa|setel|nyalakan|lanjut|lanjutkan|""" +
            """send|open|run|take|write|play|search|call|reply|share|record|scan|read|check|set|turn|launch|start|tell|inform|report)\b"""
    )

    /**
     * Menentukan harapan judul dari tujuan pengguna.
     * - Kutipan atau kata setelah "lagu/song/track" → [TitleExpectation.Specific].
     * - Ada kata kunci judul tetapi ekstraksi gagal (termasuk kata tunjuk seperti
     *   "lagu itu") → [TitleExpectation.Unresolved] (pemanggil harus gagal-tertutup).
     * - Tanpa kata kunci judul sama sekali → [TitleExpectation.Generic].
     */
    fun titleExpectation(goal: String): TitleExpectation {
        extractTitle(goal)?.let { return TitleExpectation.Specific(it) }
        return if (specificTitleCue.containsMatchIn(goal)) TitleExpectation.Unresolved
        else TitleExpectation.Generic
    }

    /**
     * Keputusan murni: hanya pemutaran baru oleh paket target dengan judul yang
     * cocok yang dianggap VERIFIED. Baseline [before] dan observasi [after] WAJIB
     * terikat pada identitas package target yang sama.
     *
     * [expectedPackage] adalah package pemutar yang benar-benar di-resolve planner.
     * Bila null/kosong (target tidak dapat dipastikan), hasilnya
     * [Verdict.TARGET_UNRESOLVED]: tidak ada pemutaran yang boleh dianggap bukti
     * sukses hanya karena kita tidak tahu aplikasi mana yang seharusnya memutar.
     * Tidak ada default ke satu aplikasi.
     *
     * Fail-closed:
     * - Baseline [before] yang tidak dapat dibaca ([PlaybackState.Unavailable])
     *   tidak pernah cukup untuk memverifikasi pemutaran baru: tanpa kondisi awal
     *   yang terbukti, perubahan tidak dapat dibuktikan. Hasilnya UNAVAILABLE.
     * - Baseline tanpa identitas package ([PlaybackState.NotPlaying]) tidak sah:
     *   tidak dapat dipastikan terikat pada target yang sama (BASELINE_UNVERIFIED).
     * - Identitas package baseline yang berbeda dari [expectedPackage] ditolak
     *   (BASELINE_TARGET_MISMATCH): baseline dari pemutar lain tidak membuktikan apa pun.
     * - [baselineExpectedPackage] (metadata package yang disimpan bersama baseline) bila
     *   ada WAJIB sama dengan [expectedPackage]. Ini menjaga invariant keseluruhan
     *   `baseline.expectedPackage == identityPackage(baseline.state) == expectedFinalPackage`
     *   sehingga metadata baseline yang berbeda tidak pernah diabaikan hanya karena
     *   pemanggil meneruskan package final yang lain.
     * - Judul spesifik yang diminta tetapi tidak dapat dipastikan membuat hasil
     *   tidak pernah dianggap berhasil (TITLE_UNRESOLVED / TITLE_MISMATCH).
     */
    fun evaluate(
        before: PlaybackState,
        after: PlaybackState,
        expectedTitle: String?,
        expectedPackage: String?,
        baselineExpectedPackage: String? = null,
        titleExpectation: TitleExpectation = titleExpectationFrom(expectedTitle)
    ): Verdict {
        if (expectedPackage.isNullOrBlank()) return Verdict.TARGET_UNRESOLVED
        if (after is PlaybackState.Unavailable) return Verdict.UNAVAILABLE
        // Baseline yang tidak terbaca tidak membuktikan apa pun tentang kondisi awal,
        // sehingga pemutaran baru tidak dapat diverifikasi.
        if (before is PlaybackState.Unavailable) return Verdict.UNAVAILABLE
        if (after !is PlaybackState.Playing) return Verdict.NOT_PLAYING
        if (!after.packageName.equals(expectedPackage, ignoreCase = true)) return Verdict.WRONG_APP
        // Integritas identitas baseline: baseline harus memuat identitas package dan
        // identitas itu harus sama dengan target observasi akhir.
        val baselinePackage = identityPackage(before) ?: return Verdict.BASELINE_UNVERIFIED
        if (!baselinePackage.equals(expectedPackage, ignoreCase = true)) {
            return Verdict.BASELINE_TARGET_MISMATCH
        }
        // Metadata baseline (bila ada) tidak boleh berbeda dari package final: baseline
        // dengan metadata pemutar lain tidak boleh diverifikasi walau pemanggil
        // meneruskan package final yang berbeda dari metadata itu.
        if (baselineExpectedPackage != null) {
            if (baselineExpectedPackage.isBlank()) return Verdict.BASELINE_UNVERIFIED
            if (!baselineExpectedPackage.equals(expectedPackage, ignoreCase = true)) {
                return Verdict.BASELINE_TARGET_MISMATCH
            }
        }
        if (before is PlaybackState.Playing && sameTrack(before, after)) return Verdict.ALREADY_PLAYING
        when (titleExpectation) {
            is TitleExpectation.Unresolved -> return Verdict.TITLE_UNRESOLVED
            is TitleExpectation.Specific ->
                if (!titleMatches(titleExpectation, after.title)) return Verdict.TITLE_MISMATCH
            is TitleExpectation.Generic -> Unit
        }
        return Verdict.VERIFIED
    }

    /**
     * Identitas package sumber evidence dari sebuah keadaan, atau null bila keadaan
     * itu tidak memuat identitas package (mis. [PlaybackState.NotPlaying] atau
     * [PlaybackState.Unavailable]). Dipakai untuk memvalidasi integritas baseline.
     */
    fun identityPackage(state: PlaybackState): String? = when (state) {
        is PlaybackState.Playing -> state.packageName.takeIf { it.isNotBlank() }
        is PlaybackState.NotPlayingPackage -> state.packageName.takeIf { it.isNotBlank() }
        is PlaybackState.NotPlaying -> null
        is PlaybackState.Unavailable -> null
    }

    /**
     * Validasi bukti tersimpan terhadap KONTEKS saat ini (Workstream B/C): bukti
     * pemutaran lama hanya sah bila masih terikat pada pemutar target dan judul yang
     * diminta. Dipakai jalur pemulihan/terminal agar bukti basi, paket salah, atau
     * judul berbeda TIDAK memuaskan kontrak verifikasi saat ini.
     */
    fun playbackEvidenceSatisfiesContext(
        state: PlaybackState,
        expectedPackage: String?,
        titleExpectation: TitleExpectation
    ): Boolean {
        if (state !is PlaybackState.Playing) return false
        if (expectedPackage.isNullOrBlank()) return false
        if (!state.packageName.equals(expectedPackage, ignoreCase = true)) return false
        return when (titleExpectation) {
            is TitleExpectation.Specific -> titleMatches(titleExpectation, state.title)
            is TitleExpectation.Unresolved -> false
            is TitleExpectation.Generic -> true
        }
    }

    /** Harapan judul dari tujuan pengguna untuk validasi konteks bukti tersimpan. */
    fun contextTitleExpectation(goal: String, fallbackTitle: String?): TitleExpectation {
        val fromGoal = titleExpectation(goal)
        if (fromGoal is TitleExpectation.Generic && !fallbackTitle.isNullOrBlank()) {
            return TitleExpectation.Specific(fallbackTitle)
        }
        return fromGoal
    }

    /** Konversi judul mentah (mis. dari baseline store) menjadi harapan judul. */
    private fun titleExpectationFrom(expectedTitle: String?): TitleExpectation =
        if (expectedTitle.isNullOrBlank()) TitleExpectation.Generic else TitleExpectation.Specific(expectedTitle)

    private fun sameTrack(first: PlaybackState.Playing, second: PlaybackState.Playing): Boolean =
        first.packageName.equals(second.packageName, ignoreCase = true) &&
            normalizeTitle(first.title) == normalizeTitle(second.title)

    /**
     * Judul harus cocok persis setelah normalisasi (huruf kecil, tanpa diakritik,
     * tanda baca jadi spasi, spasi dirapikan). Kecocokan substring dua arah dilarang:
     * judul pendek "Bunga" tidak boleh membuktikan permintaan "Bunga Terakhir".
     * Alias eksplisit yang dipercaya diperbolehkan sebagai alternatif yang setara.
     */
    private fun titleMatches(expectation: TitleExpectation.Specific, actual: String): Boolean {
        val seen = normalizeTitle(actual)
        if (seen.isEmpty()) return false
        val candidates = buildList {
            add(expectation.title)
            addAll(expectation.aliases)
        }
        return candidates.any { normalizeTitle(it) == seen }
    }

    /**
     * Normalisasi judul: huruf kecil, tanda baca menjadi spasi, diakritik dilepas
     * (mis. "Café" -> "cafe"), lalu spasi dirapikan.
     */
    private fun normalizeTitle(value: String): String {
        val decomposed = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
        val withoutDiacritics = decomposed.replace(Regex("\\p{Mn}+"), "")
        return withoutDiacritics
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{Alnum}]+"), " ")
            .trim()
    }

    /** Token bukti MediaSession yang disisipkan ke hasil observeScreen. */
    const val STATE_UNAVAILABLE = "UNAVAILABLE"
    const val STATE_NONE = "STATE_NONE"
    const val STATE_PLAYING = "STATE_PLAYING"

    /** Bukti MediaSession mentah untuk dilampirkan ke hasil observasi. */
    fun renderEvidence(state: PlaybackState): String = buildString {
        append("MUSIC_SESSION_CHECK=MediaSessionManager.getActiveSessions()\n")
        when (state) {
            is PlaybackState.Unavailable -> append("MUSIC_SESSION_STATE=$STATE_UNAVAILABLE")
            is PlaybackState.NotPlaying -> append("MUSIC_SESSION_STATE=$STATE_NONE")
            is PlaybackState.NotPlayingPackage -> {
                append("MUSIC_SESSION_STATE=$STATE_NONE\n")
                append("MUSIC_SESSION_PACKAGE=").append(state.packageName)
            }
            is PlaybackState.Playing -> {
                append("MUSIC_SESSION_STATE=$STATE_PLAYING\n")
                append("MUSIC_SESSION_PACKAGE=").append(state.packageName).append('\n')
                append("MUSIC_SESSION_TITLE=").append(state.title)
            }
        }
    }

    /**
     * Header blok bukti kanonik. Hanya blok ini yang dipercaya; token yang muncul di
     * luar blok (mis. dari teks layar yang terlihat) diabaikan total.
     */
    const val EVIDENCE_CHECK_HEADER = "MUSIC_SESSION_CHECK=MediaSessionManager.getActiveSessions()"

    /**
     * Blok bukti kanonik: header pemeriksa diikuti TEPAT satu baris state pada baris
     * berikutnya, dipisahkan newline nyata (`\n`).
     *
     * Keamanan: teks layar disanitasi sehingga tidak dapat memuat `\n` (setiap karakter
     * kontrol, termasuk newline, diganti spasi) dan tidak dapat membentuk header ini.
     * Pemisah baris Unicode eksotis (U+2028/U+2029/U+0085) juga tidak cocok dengan `\n`.
     * Karena itu satu-satunya sumber blok ini adalah probe MediaSession internal, dan
     * token palsu dari teks layar tidak pernah dapat mendahului bukti asli.
     */
    private val trustedEvidenceHeader = Regex(
        """(?m)^MUSIC_SESSION_CHECK=MediaSessionManager\.getActiveSessions\(\)\n""" +
            """MUSIC_SESSION_STATE=(STATE_PLAYING|STATE_NONE|UNAVAILABLE)$"""
    )

    /** Nilai paket/judul hanya dibaca dari baris nyata, bukan dari separator Unicode eksotis. */
    private val trustedPackageToken = Regex("""(?m)^MUSIC_SESSION_PACKAGE=([^\r\n\u0085\u2028\u2029]*)$""")
    private val trustedTitleToken = Regex("""(?m)^MUSIC_SESSION_TITLE=([^\r\n\u0085\u2028\u2029]*)$""")

    /**
     * Rekonstruksi keadaan MediaSession HANYA dari blok bukti kanonik. Bila blok tidak
     * ada atau rusak, hasilnya [PlaybackState.Unavailable] (gagal-tertutup). Token yang
     * tidak berada di dalam blok kanonik tidak pernah dianggap bukti.
     */
    fun parseEvidence(message: String): PlaybackState {
        val header = trustedEvidenceHeader.find(message) ?: return PlaybackState.Unavailable
        return when (header.groupValues[1]) {
            STATE_PLAYING -> {
                val searchFrom = (header.range.last + 1).coerceIn(0, message.length)
                PlaybackState.Playing(
                    packageName = trustedPackageToken.find(message, searchFrom)?.groupValues?.get(1)?.trim().orEmpty(),
                    title = trustedTitleToken.find(message, searchFrom)?.groupValues?.get(1)?.trim().orEmpty()
                )
            }
            STATE_NONE -> {
                // Identitas package hanya dibaca dari baris LANGSUNG setelah baris state
                // kanonik. Token paket yang muncul di blok/teks lain tidak pernah
                // dianggap identitas baseline (mencegah token palsu menyusup).
                val next = header.range.last + 1
                if (next < message.length && message[next] == '\n') {
                    val lineEnd = message.indexOf('\n', next + 1).let { if (it < 0) message.length else it }
                    val line = message.substring(next + 1, lineEnd)
                    val pkg = Regex("^MUSIC_SESSION_PACKAGE=(.*)$").find(line)?.groupValues?.get(1)?.trim().orEmpty()
                    if (pkg.isNotEmpty()) return PlaybackState.NotPlayingPackage(pkg)
                }
                PlaybackState.NotPlaying
            }
            else -> PlaybackState.Unavailable
        }
    }

    /**
     * Judul lagu yang diminta dari tujuan pengguna, bila dapat dipastikan.
     * Kutipan eksplisit lebih diutamakan; selain itu kata setelah "lagu/song/track".
     * Mengembalikan null bila tidak dapat dipastikan. Gunakan [titleExpectation]
     * untuk membedakan "tidak ada judul diminta" (generik) dari "ada judul diminta
     * tetapi gagal diekstrak" (yang harus gagal-tertutup).
     */
    fun extractExpectedTitle(goal: String): String? = extractTitle(goal)

    private fun extractTitle(goal: String): String? {
        quotedTitle.find(goal)?.groupValues?.get(1)
            ?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val match = titleAfterKeyword.find(goal) ?: return null
        val candidate = match.groupValues[1].trim()
            .substringBefore(" di ").substringBefore(" ke ").substringBefore(" dari ")
            .let { titleClauseConnector.split(it).first() }
            .trim()
        if (candidate.isBlank()) return null
        if (candidate.lowercase() in nonTitleTokens) return null
        return candidate
    }
}
