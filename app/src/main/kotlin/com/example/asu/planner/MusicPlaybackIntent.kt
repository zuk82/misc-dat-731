package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import com.example.asu.observe.MusicPlaybackEvidence

/**
 * Klasifikasi niat pemutaran audio dari bahasa alami, ditambah sinyal rencana.
 *
 * aSu harus memahami maksud, bukan sekadar mencocokkan satu pasang kata kunci.
 * Objek audio yang sempit ("lagu"/"musik") melewatkan permintaan yang sah seperti
 * "Dengarkan podcast", "Putarkan audio ini", atau "Aku ingin mendengar Bunga".
 * Karena itu niat ditentukan dalam tiga kelas:
 *
 * - [Classification.REQUESTED]: jelas meminta pemutaran audio.
 * - [Classification.NOT_REQUESTED]: jelas bukan pemutaran (mis. "putar video",
 *   "cari lirik lagu", "buka aplikasi musik", "buka Play Store", "dengarkan pesan suara",
 *   "setel volume suara").
 * - [Classification.UNCERTAIN]: menyebut audio tetapi tanpa kata kerja yang jelas;
 *   keputusan diambil dari sinyal rencana, dan bila tetap ragu hasilnya bukan sukses.
 *
 * Dua jebakan penting ditangani secara struktural, bukan lewat daftar pengecualian regex:
 * 1. Kata kerja bahasa Inggris "play" juga merupakan bagian nama diri ("Play Store",
 *    "Google Play"). Nama diri itu dinetralkan lebih dulu sehingga "buka Play Store"
 *    tidak pernah dibaca sebagai perintah memutar.
 * 2. Objek non-audio yang tegas (video, film, game, rekam, foto) dan kontrol perangkat
 *    (volume, nada dering) atau pesan suara menang atas kata "putar": memutarnya bukan
 *    pemutaran musik, jadi tidak boleh dipaksa diverifikasi sebagai musik.
 *
 * Tidak memakai dependensi NLP berat; tetap kompatibel dengan mode offline/lokal.
 */
internal object MusicPlaybackIntent {

    enum class Classification { REQUESTED, NOT_REQUESTED, UNCERTAIN }

    /** Aksi yang benar-benar berinteraksi dengan UI (sama dengan kebijakan kelengkapan). */
    private val UI_INTERACTION_ACTIONS = setOf(
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TAP_AT,
        ToolRegistry.TYPE_TEXT,
        ToolRegistry.SCROLL,
        ToolRegistry.SWIPE
    )

    /**
     * Kata kerja yang secara inheren berarti mendengarkan/memutar audio. Sengaja
     * tidak memuat kata Inggris "play"/"playing" karena kata itu ambigu (Play Store,
     * play video, play a game); kata itu hanya dihitung bila ada objek audio.
     */
    private val strongAudioVerb = Regex(
        """(?iu)\b(dengarkan|mendengarkan|mendengar|dengar|bunyikan|membunyikan|listen|listening)\b"""
    )

    /** Semua kata kerja pemutaran; butuh objek audio agar jelas. */
    private val anyPlayVerb = Regex(
        """(?iu)\b(dengarkan|mendengarkan|mendengar|dengar|bunyikan|membunyikan|listen|listening|play|playing|putar|putarkan|memutar|mainkan|memainkan|setel|setelkan|menyetel|nyalakan|menyalakan)\b"""
    )

    /** Objek audio tegas: kehadirannya (dengan kata kerja) berarti permintaan pemutaran. */
    private val audioObject = Regex(
        """(?iu)\b(lagu|musik|music|song|track|playlist|album|audio|podcast|mp3)(?:nya|ku|mu)?\b"""
    )

    /**
     * Objek audio lemah ("suara"/"bunyi"/"sound"). Kata ini sering berarti pesan suara
     * atau kontrol volume, jadi hanya menaikkan ke UNCERTAIN, bukan REQUESTED.
     */
    private val weakAudioObject = Regex("""(?iu)\b(suara|bunyi|sound)\b""")

    /**
     * Objek non-audio. Dipakai bersama [playVerbDirectNonAudioObject] sehingga hanya
     * menang bila benar-benar menjadi objek langsung kata kerja "putar" (mis. "putar
     * video", "putar video lagu di YouTube"). "Putar lagu Bunga lalu ambil foto" tetap
     * permintaan musik karena "foto" bukan objek langsung dari "putar".
     */
    private val nonAudioObject = Regex(
        """(?iu)\b(video|film|movie|game|permainan|foto|photo|gambar|image|klip|clip)\b"""
    )

    /** Kata kerja non-pemutaran (merekam): "rekam lagu" bukan memutar lagu. */
    private val nonAudioVerb = Regex("""(?iu)\b(rekam|merekam|direkam|record|recording)\b""")

    /** Kata kerja "putar" yang objek langsungnya non-audio: jelas bukan pemutaran musik. */
    private val playVerbDirectNonAudioObject = Regex(
        """(?iu)\b(?:play|playing|putar|putarkan|memutar|mainkan|memainkan|setel|setelkan|menyetel|nyalakan|menyalakan)\b""" +
            """(?:\s+\S+){0,1}\s+(?:video|film|movie|game|permainan|foto|photo|gambar|image|klip|clip)\b"""
    )

    /**
     * Pesan suara / voice note: mendengarkan pesan suara BUKAN memutar musik.
     *
     * Sengaja TIDAK memuat kata telanjang "pesan". "Kirim pesan", "balas pesan", atau
     * "pesan ke Ali" adalah tugas perpesanan biasa, bukan pesan suara. Memasukkan
     * "pesan" di sini membuat tujuan majemuk seperti "Mainkan Bunga lalu kirim pesan
     * ke Ali" diklasifikasikan NOT_REQUESTED, sehingga kata kerja pemutaran yang sah
     * ("Mainkan"/"Setel") kehilangan gerbang verifikasi pemutaran. Frasa pesan suara
     * yang sebenarnya tetap dikenali lewat gabungan kata yang eksplisit.
     */
    private val voiceMessageObject = Regex(
        """(?iu)\b(pesan suara|pesan voice|voice note|voice mail|voicemail|pesan audio|rekaman suara|rekaman audio|voice message)\b"""
    )

    /** Kontrol perangkat (volume, dering, kunci): bukan pemutaran musik. */
    private val deviceControlObject = Regex(
        """(?iu)\b(volume|kecerahan|brightness|nada dering|ringtone|dering|getar|vibrate|silent|hening|mode senyap|kunci|lock)\b"""
    )

    /**
     * Objek "aplikasi musik" itu sendiri. "Buka aplikasi musik" berarti membuka
     * aplikasi, bukan memutar apa pun; jadi ini BUKAN permintaan pemutaran kecuali
     * ada kata kerja pemutaran lain (mis. "buka aplikasi musik lalu putar lagu").
     */
    private val musicAppObject = Regex(
        """(?iu)\b(aplikasi|app|player|pemutar)\s+(musik|music)\b|\b(musik|music)\s+(app|player|aplikasi)\b"""
    )

    /**
     * Nama diri yang memuat kata "play" tetapi bukan perintah memutar. Dinetralkan
     * sebelum pencocokan kata kerja sehingga "buka Play Store" tidak salah dibaca.
     */
    private val playStoreName = Regex("""(?iu)\b(google\s+play|play\s*store|playstore)\b""")

    /**
     * Isi pesan yang DIKUTIP adalah data yang dikirim, bukan instruksi pengguna. Segmen
     * berkutip dibuang sebelum klasifikasi sehingga "Kirim pesan ke Ali: 'Tolong putar
     * lagu Bunga nanti malam'" tidak dibaca sebagai perintah memutar. Permintaan nyata
     * seperti Putar lagu "Bunga" tetap dikenali karena kata kerjanya berada DI LUAR
     * kutipan.
     */
    private val quotedPayload = Regex("""'[^']*'|"[^"]*"|“[^”]*”|‘[^’]*’""")

    /**
     * Kata kerja perpesanan. Kehadirannya menandai bahwa klausa berisi aksi mengirim,
     * sehingga isi pesan di dalam klausa itu adalah data yang dikirim, bukan instruksi.
     * Mencakup bentuk Indonesia/Inggris yang lazim.
     */
    private val messagingVerb = Regex(
        """(?iu)\b(kirim|kirimkan|mengirim|mengirimkan|send|balas|reply|bagikan|berbagi|""" +
            """share|whatsapp|telegram|sampaikan|menyampaikan|beritahu|beri\s+tahu|kasih\s+ta(?:h|u)u|""" +
            """katakan|bilang|bilangin|tell)\b"""
    )

    /**
     * Penanda awal payload pesan DI DALAM klausa perpesanan: titik dua atau pengantar
     * bahasa alami ("bilang ...", "bahwa ...", "that ...", "tolong ...", "tentang ...").
     * Teks setelah penanda ini adalah isi pesan, bukan instruksi pengguna.
     */
    private val payloadMarker = Regex(
        """(?iu)(?::|：|\b(?:bilang|bilangin|bahwa|beritahu|katakan|sampaikan|tolong|tentang|that|""" +
            """berisi|berbunyi|isinya|menyatakan|agar|supaya)\b)"""
    )

    /**
     * Kata kerja yang lazim mengawali sebuah aksi/klausa baru. Memuat kata kerja
     * pemutaran bahasa Inggris ("play", "listen") sehingga batas urutan bahasa Inggris
     * ("then play ...") dikenali — tetapi HANYA sebagai batas klausa; klasifikasi akhir
     * tetap menuntut objek audio, jadi kata "play" di dalam isi pesan tidak otomatis
     * menjadi permintaan pemutaran.
     */
    private val actionStartVerb =
        """play|playing|listen|listening|putar|putarkan|memutar|mainkan|memainkan|setel|setelkan|menyetel|dengarkan|mendengarkan|""" +
            """bunyikan|nyalakan|menyalakan|kirim|kirimkan|mengirim|mengirimkan|send|balas|reply|""" +
            """bagikan|berbagi|share|sampaikan|beritahu|beri\s+tahu|kasih\s+ta(?:h|u)u|kabari|lapor|laporkan|inform|informasikan|report|""" +
            """katakan|bilang|bilangin|tell|buka|open|ambil|take|rekam|""" +
            """record|telepon|call|hubungi|cari|search|tulis|buat|jalankan|matikan|hentikan|pasang"""

    /**
     * Batas klausa/instruksi baru: kata penyambung urutan ("lalu", "kemudian", "setelah
     * itu", "dan", ...) yang DIIKUTI kata kerja aksi. Syarat "diikuti kata kerja" penting
     * agar kata seperti "dan" di dalam isi pesan ("aku dan kamu") tidak salah dipotong.
     */
    private val sequencingBoundary = Regex(
        """(?iu)\b(?:lalu|kemudian|setelah\s+itu|setelahnya|selanjutnya|dan|then|after\s+that)\b""" +
            """(?=\s+(?:\S+\s+){0,1}(?:$actionStartVerb)\b)"""
    )

    /**
     * Memisahkan instruksi pengguna dari isi pesan secara sadar-klausa.
     *
     * 1. Segmen berkutip dibuang (payload).
     * 2. Tujuan dipecah menjadi klausa pada batas kalimat dan kata penyambung urutan
     *    ("lalu", "kemudian", "setelah itu", "dan", ...). Koma BIASA tidak memecah klausa
     *    sehingga "Kirim WhatsApp ke Ali, tolong nyalakan musik" tetap satu klausa pesan.
     * 3. Hanya klausa perpesanan yang isinya dipotong (pada penanda payload atau kata
     *    kerja pemutaran pertama). Klausa mandiri lain — termasuk pemutaran setelah
     *    "lalu"/"kemudian"/"dan" — TETAP dipertahankan.
     *
     * Dengan begitu "Kirim pesan ke Ali, lalu putar lagu Bunga" tetap REQUESTED, sementara
     * "Kirim pesan ke Ali tolong putar lagu Bunga" (payload) menjadi NOT_REQUESTED.
     */
    private fun instructionText(goal: String): String {
        val withoutQuotes = quotedPayload.replace(goal, " ")
        val withBoundaries = sequencingBoundary.replace(withoutQuotes, " \u0001 ")
        val clauses = withBoundaries.split(Regex("[\\u0001.;!?\\n]+"))
        val kept = ArrayList<String>(clauses.size)
        for (clause in clauses) {
            val trimmed = clause.trim()
            if (trimmed.isEmpty()) continue
            if (!messagingVerb.containsMatchIn(trimmed)) {
                kept.add(trimmed)
                continue
            }
            // Klausa perpesanan: buang isi pesan (penanda payload atau kata kerja pemutaran).
            val marker = payloadMarker.find(trimmed)?.range?.first ?: -1
            val verb = anyPlayVerb.find(trimmed)?.range?.first ?: -1
            val cut = listOf(marker, verb).filter { it >= 0 }.minOrNull()
            kept.add(if (cut == null) trimmed else trimmed.substring(0, cut).trim())
        }
        return kept.joinToString(" ")
    }

    private fun normalize(goal: String): String = playStoreName.replace(goal, " ")

    fun classify(goal: String): Classification {
        val text = normalize(instructionText(goal))
        val hasVerb = anyPlayVerb.containsMatchIn(text)
        val hasStrongVerb = strongAudioVerb.containsMatchIn(text)
        val hasAudio = audioObject.containsMatchIn(text)
        val hasWeakAudio = weakAudioObject.containsMatchIn(text)
        val hasNonAudio = nonAudioObject.containsMatchIn(text)
        val hasNonAudioVerb = nonAudioVerb.containsMatchIn(text)
        val hasVoiceMessage = voiceMessageObject.containsMatchIn(text)
        val hasDeviceControl = deviceControlObject.containsMatchIn(text)
        val hasMusicAppObject = musicAppObject.containsMatchIn(text)

        // Objek/kontrol yang menang atas kata "putar": bukan pemutaran musik.
        // 1) "rekam"/"record" adalah aksi non-pemutaran.
        if (hasNonAudioVerb) return Classification.NOT_REQUESTED
        // 2) "putar video/foto/game/..." — objek langsungnya non-audio.
        if (playVerbDirectNonAudioObject.containsMatchIn(text)) return Classification.NOT_REQUESTED
        // 3) Kontrol perangkat (volume, dering) tanpa objek audio.
        if (hasDeviceControl && !hasAudio) return Classification.NOT_REQUESTED
        // 4) Pesan suara tanpa objek audio (mis. "dengarkan pesan suara dari Ali").
        if (hasVoiceMessage && !hasAudio) return Classification.NOT_REQUESTED
        // 5) "Buka aplikasi musik" tanpa kata kerja pemutaran = membuka aplikasi, bukan
        //    memutar. Bila ada kata kerja pemutaran ("...lalu putar lagu"), tetap diproses.
        if (hasMusicAppObject && !hasVerb) return Classification.NOT_REQUESTED

        return when {
            hasVerb && hasAudio -> Classification.REQUESTED
            hasStrongVerb && !hasDeviceControl && !hasVoiceMessage -> Classification.REQUESTED
            hasAudio && !hasNonAudio -> Classification.UNCERTAIN
            hasWeakAudio && hasVerb -> Classification.UNCERTAIN
            hasVerb && !hasDeviceControl && !hasVoiceMessage -> Classification.UNCERTAIN
            else -> Classification.NOT_REQUESTED
        }
    }

    /**
     * Sinyal terstruktur dari rencana: ada langkah yang jelas memutar audio.
     *
     * Hanya aksi yang benar-benar dapat memutar audio yang dihitung: membuka aplikasi
     * (pemutar), atau klik/ketuk interaksi pemutaran. `typeText` (isi pesan), `scroll`,
     * dan `swipe` (navigasi) TIDAK dihitung — teks pesan yang menyebut "lagu"/"dengarkan"
     * bukan aksi pemutaran, jadi tidak boleh membuat anchor verifikasi atau memaksa bukti
     * pemutaran untuk tugas perpesanan.
     */
    fun planHasPlaybackAction(steps: List<PlanStep>): Boolean =
        steps.any { step ->
            if (step.action !in PLAYBACK_CAPABLE_ACTIONS) return@any false
            val text = normalize(step.description + " " + step.target)
            anyPlayVerb.containsMatchIn(text) && audioObject.containsMatchIn(text)
        } || hasAudioPlayerPlaybackStructure(steps)

    /** Aksi yang benar-benar dapat merupakan aksi pemutaran audio. */
    private val PLAYBACK_CAPABLE_ACTIONS = setOf(
        ToolRegistry.OPEN_APP,
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TAP_AT
    )

    /**
     * Bukti struktural: rencana membuka aplikasi pemutar audio yang dikenal, lalu
     * melakukan interaksi pemutaran (klik/ketuk) di dalamnya. Dipakai agar parafrasa
     * seperti "Mainkan Bunga" (yang tidak menyebut kata "lagu"/"musik") tetap
     * diverifikasi ketika rencana nyatanya benar-benar memutar lagu — tanpa
     * mengandalkan kata kunci judul semata.
     */
    fun hasAudioPlayerPlaybackStructure(steps: List<PlanStep>): Boolean {
        val playerIndex = steps.indexOfFirst { step ->
            step.action == ToolRegistry.OPEN_APP && isLikelyAudioPlayer(step.target)
        }
        if (playerIndex < 0) return false
        return steps.drop(playerIndex + 1).any { step ->
            step.action in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT) &&
                !isNonPlaybackInteractionText(step.description + " " + step.target)
        }
    }

    /**
     * Paket/label aplikasi yang dikenal sebagai pemutar audio. Dipakai untuk mengenali
     * peluncuran pemutar dan interaksi pemutaran berikutnya di dalamnya.
     */
    private val knownPlayerMarkers = listOf(
        "musicolet", "spotify", "deezer", "soundcloud", "jetaudio", "poweramp", "vlc",
        "pulsar", "blackplayer", "shuttle", "aimp", "foobar", "gonemad", "n7player",
        "podcast", "audiobook", "radio", "music", "musik", "audio", "player", "media"
    )

    fun isLikelyAudioPlayer(packageOrLabel: String): Boolean {
        val text = packageOrLabel.lowercase(java.util.Locale.ROOT)
        if (text.isBlank()) return false
        return knownPlayerMarkers.any { text.contains(it) }
    }

    /**
     * Kata kerja pemutaran audio (tanpa kata "play" yang ambigu). Dipakai untuk
     * memutuskan apakah sebuah langkah adalah interaksi pemutaran.
     */
    private val playbackVerbSignal = Regex(
        """(?iu)\b(putar|putarkan|memutar|mainkan|memainkan|setel|setelkan|menyetel|dengarkan|mendengarkan|bunyikan)\b"""
    )

    fun hasPlaybackVerbSignal(text: String): Boolean = playbackVerbSignal.containsMatchIn(normalize(text))

    /**
     * Sinyal aksi yang JELAS bukan pemutaran musik: mengirim/membagikan pesan, menelepon,
     * kamera, kalender, peta/navigasi, pengingat, pengaturan, atau kontrol volume.
     * Langkah seperti ini tidak boleh menjadi anchor verifikasi pemutaran, dan
     * openApp-nya tidak boleh dialihkan ke subgoal musik.
     */
    private val nonPlaybackActionSignal = Regex(
        """(?iu)\b(kirim|kirimkan|mengirim|mengirimkan|send|share|bagikan|berbagi|balas|reply|""" +
            """whatsapp|telegram|sms|pesan|message|email|""" +
            """telepon|menelepon|telpon|hubungi|panggil|call|dial|phone|""" +
            """foto|photo|kamera|camera|shutter|rana|jepret|capture|rekam|record|""" +
            """kalender|calendar|jadwal|schedule|agenda|""" +
            """peta|maps|navigasi|navigate|rute|route|arah|directions|""" +
            """alarm|pengingat|reminder|catatan|note|""" +
            """pengaturan|settings|opsi|option|menu|preferensi|preferences|""" +
            """volume|kecerahan|brightness|nada dering|ringtone|dering)\b"""
    )

    fun isNonPlaybackInteractionText(text: String): Boolean =
        nonPlaybackActionSignal.containsMatchIn(normalize(text))

    /**
     * True bila langkah ini adalah interaksi yang masuk akal sebagai aksi pemutaran:
     * klik/ketuk yang bukan aksi mengirim/membagikan, kamera, pengaturan, atau volume.
     */
    fun isPlaybackInteractionStep(step: PlanStep): Boolean =
        step.action in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT) &&
            !isNonPlaybackInteractionText(step.description + " " + step.target)

    /**
     * True bila langkah ini adalah interaksi pemutaran yang MEMBAWA sinyal pemutaran
     * eksplisit: kata kerja pemutaran atau judul yang diminta pengguna. Berbeda dari
     * [isPlaybackInteractionStep] yang juga menerima klik generik tanpa sinyal apa pun
     * (mis. menekan tombol Wi-Fi di Pengaturan). Dipakai untuk membedakan aksi pemutaran
     * yang benar-benar diminta dari interaksi generik di segmen aplikasi lain.
     */
    fun isExplicitPlaybackInteractionStep(step: PlanStep, goal: String): Boolean {
        if (step.action !in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT)) return false
        if (isNonPlaybackInteractionText(step.description + " " + step.target)) return false
        return hasExplicitPlaybackSignal(step, MusicPlaybackEvidence.extractExpectedTitle(goal))
    }

    /**
     * True bila rencana membuka aplikasi pemutar audio yang dikenal. Dipakai untuk
     * menaikkan perintah yang tidak pasti ("Mainkan Bunga") menjadi perlu-verifikasi
     * bahkan ketika rencana belum memuat interaksi pemutaran: membuka pemutar untuk
     * perintah seperti itu TIDAK boleh otomatis diklaim berhasil tanpa bukti.
     */
    fun planOpensAudioPlayer(steps: List<PlanStep>): Boolean =
        steps.any { it.action == ToolRegistry.OPEN_APP && isLikelyAudioPlayer(it.target) }

    /**
     * Apakah tugas ini menuntut bukti pemutaran MediaSession.
     * Permintaan yang jelas -> ya. Permintaan yang jelas bukan pemutaran -> tidak.
     * Yang tidak pasti -> bila rencana menunjukkan aksi pemutaran ATAU membuka pemutar
     * audio yang dikenal; selain itu tidak (tidak boleh memblokir tugas sah hanya
     * karena satu kata).
     */
    fun requiresProof(goal: String, steps: List<PlanStep>? = null): Boolean =
        when (classify(goal)) {
            Classification.REQUESTED -> true
            Classification.NOT_REQUESTED -> false
            Classification.UNCERTAIN ->
                steps != null && (planHasPlaybackAction(steps) || planOpensAudioPlayer(steps))
        }

    // ================================================================
    // P1 SAFETY: anchor pemutaran harus menghormati batas aplikasi
    // ================================================================

    /**
     * Sinyal teks yang menandakan langkah ini benar-benar memutar audio (kata kerja
     * pemutaran atau kata objek audio). Dipakai untuk memilih anchor yang tepercaya;
     * tidak dipakai untuk menebak kepemilikan aplikasi (itu murni struktural).
     */
    private val explicitPlaybackTextSignal = Regex(
        """(?iu)\b(putar|putarkan|memutar|mainkan|memainkan|setel|setelkan|menyetel|dengarkan|mendengarkan|bunyikan|play|playing|lagu|lagunya|musik|music|song|songs|track|playlist|album|audio|podcast)\b"""
    )

    /**
     * True bila langkah membuka aplikasi pemutar audio yang dikenal.
     *
     * Kepemilikan pemutar ditentukan dari IDENTITAS APLIKASI ([PlanStep.target]), bukan
     * dari deskripsi aksi. Deskripsi generik dapat memuat kata audio ("kirim audio",
     * "media", "player") tanpa aplikasi itu pemutar musik; memakai deskripsi akan
     * salah menandai segmen pesan/browser sebagai segmen pemutar dan mengizinkan
     * anchor pemutaran palsu.
     */
    fun isAudioPlayerOpen(step: PlanStep): Boolean =
        step.action == ToolRegistry.OPEN_APP && isLikelyAudioPlayer(step.target)

    /**
     * True bila langkah membuka aplikasi atau konteks lain, sehingga menandai batas
     * segmen aplikasi. Interaksi setelah langkah ini dianggap milik aplikasi berbeda
     * sampai ada batas berikutnya.
     *
     * Selain `openApp`/`openUri`, navigasi keluar konteks (Back sistem) dan aktivitas
     * web (webSearch/webOpen) juga memindahkan konteks aplikasi. Tanpa ini, interaksi
     * setelahnya akan keliru dianggap masih milik segmen sebelumnya.
     */
    fun isAppContextBoundary(step: PlanStep): Boolean = step.action in setOf(
        ToolRegistry.OPEN_APP,
        ToolRegistry.OPEN_URI,
        ToolRegistry.GLOBAL_BACK,
        ToolRegistry.WEB_OPEN,
        ToolRegistry.WEB_SEARCH
    )

    /**
     * Interaksi pemutaran yang benar-benar berada di dalam segmen aplikasi pemutar
     * audio. Inilah satu-satunya anchor yang sah untuk verifikasi musik.
     *
     * Algoritma (struktural, bukan pencocokan kata generik):
     * 1. Pecah rencana menjadi segmen aplikasi. Segmen dimulai pada indeks 0 dan pada
     *    setiap langkah pembuka aplikasi/URI; segmen berakhir tepat sebelum pembuka
     *    berikutnya. Jadi "buka Musicolet → pilih lagu → buka WhatsApp → kirim"
     *    menempatkan pemilihan lagu di segmen Musicolet dan pengiriman di segmen
     *    WhatsApp.
     * 2. Bila ada LEBIH dari satu segmen pemutar audio: ambigu -> null (gagal-tertutup).
     * 3. Bila tepat satu segmen pemutar: kandidat anchor HANYA interaksi pemutaran di
     *    dalamnya. Bila ada kandidat dengan sinyal pemutaran eksplisit (kata pemutaran
     *    atau judul yang diminta), pilih yang terakhir; selain itu kandidat terakhir di
     *    segmen itu.
     * 4. Bila tidak ada segmen pemutar: hanya aman untuk rencana minimal yang tidak
     *    membuka aplikasi apa pun dan memuat tepat satu interaksi UI (yang itu sendiri
     *    kandidat pemutaran, mis. ketukan judul lagu yang sudah terlihat).
     * 5. Selain itu null: pemanggil WAJIB gagal-tertutup, bukan menebak.
     */
    fun resolvePlaybackAnchorIndex(steps: List<PlanStep>, goal: String): Int? {
        if (steps.isEmpty()) return null
        val expectedTitle = MusicPlaybackEvidence.extractExpectedTitle(goal)
        val segments = buildAppSegments(steps)
        val playerSegments = segments.filter { it.playerOwned }
        if (playerSegments.isEmpty()) {
            // Tidak ada segmen pemutar: hanya aman untuk rencana minimal yang benar-benar
            // tidak membuka aplikasi apa pun DAN memuat tepat satu interaksi UI, yang itu
            // sendiri adalah kandidat pemutaran (mis. ketukan judul lagu yang sudah terlihat).
            // Lebih dari itu ambigu -> gagal-tertutup, jangan menebak.
            val opensAnyApp = steps.any { isAppContextBoundary(it) }
            if (opensAnyApp) return null
            val uiInteractionCount = steps.count { it.action in UI_INTERACTION_ACTIONS }
            if (uiInteractionCount != 1) return null
            val candidates = steps.indices.filter { isPlaybackInteractionStep(steps[it]) }
            return if (candidates.size == 1) candidates.first() else null
        }
        if (playerSegments.size > 1) {
            // Lebih dari satu segmen pemutar: tidak dapat dipastikan pemutar mana yang
            // dimaksud pengguna -> gagal-tertutup, jangan menebak.
            return null
        }
        // Tepat satu segmen pemutar: kandidat anchor HANYA interaksi di dalamnya.
        val segment = playerSegments.first()
        val candidates = (segment.start + 1..segment.end).filter { index ->
            index in steps.indices && isPlaybackInteractionStep(steps[index])
        }
        candidates.lastOrNull { hasExplicitPlaybackSignal(steps[it], expectedTitle) }
            ?.let { return it }
        return candidates.lastOrNull()
    }

    private data class AppSegment(val start: Int, val end: Int, val playerOwned: Boolean)

    /**
     * Label/target aplikasi pemutar audio TUNGGAL yang dimaksud rencana (langkah
     * pembuka segmen pemutar), atau null bila tidak ada atau ambigu (lebih dari satu
     * segmen pemutar). Dipakai untuk menentukan package verifikasi MediaSession dari
     * target yang benar-benar di-resolve planner, bukan dari aplikasi yang di-hardcode.
     */
    fun resolveUniquePlayerTarget(steps: List<PlanStep>): String? {
        val playerSegments = buildAppSegments(steps).filter { it.playerOwned }
        if (playerSegments.size != 1) return null
        return steps.getOrNull(playerSegments.first().start)?.target?.takeIf { it.isNotBlank() }
    }

    /** True bila langkah pada [index] berada di dalam segmen aplikasi pemutar audio. */
    fun isInsidePlayerSegment(steps: List<PlanStep>, index: Int): Boolean {
        if (index !in steps.indices) return false
        val segment = buildAppSegments(steps).firstOrNull { index in it.start..it.end } ?: return false
        return segment.playerOwned
    }

    private fun buildAppSegments(steps: List<PlanStep>): List<AppSegment> {
        val boundaries = steps.indices.filter { isAppContextBoundary(steps[it]) }
        if (boundaries.isEmpty()) {
            return listOf(AppSegment(0, steps.lastIndex, playerOwned = false))
        }
        val segments = mutableListOf<AppSegment>()
        val firstBoundary = boundaries.first()
        if (firstBoundary > 0) {
            segments.add(AppSegment(0, firstBoundary - 1, playerOwned = false))
        }
        boundaries.forEachIndexed { position, start ->
            val end = if (position + 1 < boundaries.size) boundaries[position + 1] - 1 else steps.lastIndex
            segments.add(AppSegment(start, end, playerOwned = isAudioPlayerOpen(steps[start])))
        }
        return segments
    }

    private fun hasExplicitPlaybackSignal(step: PlanStep, expectedTitle: String?): Boolean {
        val text = normalize(step.description + " " + step.target)
        if (explicitPlaybackTextSignal.containsMatchIn(text)) return true
        return !expectedTitle.isNullOrBlank() && text.contains(expectedTitle, ignoreCase = true)
    }
}
