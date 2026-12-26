package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TASK 3: niat pemutaran harus dipahami secara semantik, bukan dengan mencocokkan
 * satu pasang kata kunci. Parafrasa yang sah harus dikenali; tugas yang jelas bukan
 * pemutaran audio ("putar video", "cari lirik lagu", "buka aplikasi musik") tidak
 * boleh dipaksa menjadi tujuan pemutaran hanya karena menyebut kata "putar"/"musik".
 */
class MusicPlaybackIntentTest {

    private fun step(description: String, action: String = ToolRegistry.CLICK_TEXT, target: String = "") =
        PlanStep("s", description, action, target)

    @Test
    fun explicitPlaybackRequestsAreRecognized() {
        val goals = listOf(
            "Putar lagu Bunga",
            "Putarkan musiknya",
            "Mainkan lagu favoritku",
            "Setel lagu ini",
            "Dengarkan podcast",
            "Aku ingin mendengar Bunga",
            "Bunyikan audio itu",
            "Play some music",
            "Listen to this song"
        )
        goals.forEach { goal ->
            assertEquals("harus REQUESTED: $goal", MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify(goal))
        }
    }

    @Test
    fun nonPlaybackTasksAreNotPlaybackRequests() {
        val goals = listOf(
            "Putar video ini",
            "Cari lirik lagu Bunga",
            "Buka aplikasi musik",
            "Rekam lagu ini",
            "Tulis judul lagu",
            "Kirim tautan lagu ke Budi"
        )
        goals.forEach { goal ->
            assertFalse("harus bukan pemutaran: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun bareObjectMentionWithoutVerbIsUncertain() {
        assertEquals(MusicPlaybackIntent.Classification.UNCERTAIN, MusicPlaybackIntent.classify("lagu Bunga"))
        // Tanpa sinyal rencana, tugas yang tidak pasti tidak dipaksa perlu-verifikasi.
        assertFalse(MusicPlaybackIntent.requiresProof("lagu Bunga"))
    }

    @Test
    fun planSignalPromotesUncertainRequestToProofRequired() {
        val plan = listOf(step("Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga"))
        assertTrue(MusicPlaybackIntent.requiresProof("lagu Bunga", plan))
    }

    @Test
    fun planWithoutPlaybackActionDoesNotPromote() {
        val plan = listOf(step("Buka daftar putar", ToolRegistry.CLICK_TEXT, "Daftar"))
        assertFalse(MusicPlaybackIntent.requiresProof("lagu Bunga", plan))
    }

    @Test
    fun explicitRequestNeedsProofRegardlessOfPlan() {
        assertTrue(MusicPlaybackIntent.requiresProof("Putar lagu Bunga"))
        assertTrue(MusicPlaybackIntent.requiresProof("Dengarkan podcast"))
    }

    // --- P1: "play" adalah kata yang ambigu; nama diri dan objek non-audio menang ---

    @Test
    fun playStoreIsNotAMusicRequest() {
        // "play" di "Play Store" adalah bagian nama diri, bukan kata kerja memutar.
        assertEquals(MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify("Buka Play Store dan install WhatsApp"))
        assertFalse(MusicPlaybackIntent.requiresProof("Buka Play Store dan install WhatsApp"))
        assertFalse(MusicPlaybackIntent.requiresProof("Open the Google Play Store"))
        assertFalse(MusicPlaybackIntent.requiresProof("Install Play Store"))
    }

    @Test
    fun voiceMessageIsNotMusicPlayback() {
        assertEquals(MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify("Tolong dengar pesan suara dari Ali"))
        assertFalse(MusicPlaybackIntent.requiresProof("Tolong dengar pesan suara dari Ali"))
        assertFalse(MusicPlaybackIntent.requiresProof("Dengarkan voice note ini"))
    }

    @Test
    fun volumeControlIsNotMusicPlayback() {
        assertEquals(MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify("Setel volume suara"))
        assertFalse(MusicPlaybackIntent.requiresProof("Setel volume suara"))
        assertFalse(MusicPlaybackIntent.requiresProof("Naikkan volume"))
    }

    @Test
    fun videoPlaybackIsNotMusicPlayback() {
        assertEquals(MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify("Putar video lagu di YouTube"))
        assertFalse(MusicPlaybackIntent.requiresProof("Putar video lagu di YouTube"))
        assertFalse(MusicPlaybackIntent.requiresProof("Play a video"))
        assertFalse(MusicPlaybackIntent.requiresProof("Putar video ini"))
    }

    @Test
    fun explicitMusicRequestsStillRecognized() {
        assertTrue(MusicPlaybackIntent.requiresProof("Putar lagu Bunga di Musicolet"))
        assertTrue(MusicPlaybackIntent.requiresProof("Mainkan musik"))
        assertEquals(MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify("Mainkan musik"))
    }

    @Test
    fun musicSubgoalFollowedByNonAudioActionIsStillMusic() {
        // "foto" bukan objek langsung dari "putar", jadi tujuan tetap pemutaran musik.
        assertTrue(MusicPlaybackIntent.requiresProof("Putar lagu Bunga lalu ambil foto"))
        assertTrue(MusicPlaybackIntent.requiresProof("Putar lagu lalu buka WhatsApp"))
    }

    // --- P1-2: parafrasa tidak pasti tidak boleh lolos verifikasi saat rencana memutar ---

    @Test
    fun uncertainParaphraseRequiresProofWhenPlanPlaysInKnownPlayer() {
        // "Mainkan Bunga": tanpa kata "lagu"/"musik" -> UNCERTAIN. Namun rencana
        // membuka pemutar audio lalu mengetuk lagu, jadi bukti pemutaran wajib ada.
        assertEquals(MusicPlaybackIntent.Classification.UNCERTAIN, MusicPlaybackIntent.classify("Mainkan Bunga"))
        val plan = listOf(
            step("Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            step("Pilih Bunga", ToolRegistry.CLICK_TEXT, "Bunga")
        )
        assertTrue(MusicPlaybackIntent.requiresProof("Mainkan Bunga", plan))
        assertTrue(MusicPlaybackIntent.requiresProof("Putar Bunga", plan))
    }

    @Test
    fun uncertainParaphraseWithoutPlaybackPlanDoesNotForceProof() {
        // Tanpa pemutar audio dan tanpa interaksi pemutaran, perintah tak pasti tidak
        // dipaksa perlu-verifikasi (tidak memblokir tugas sah hanya karena satu kata).
        val plan = listOf(step("Buka catatan", ToolRegistry.OPEN_APP, "Notes"))
        assertFalse(MusicPlaybackIntent.requiresProof("Mainkan Bunga", plan))
    }

    @Test
    fun openingPlayerAloneWithoutPlaybackInteractionStillRequiresProof() {
        // Rencana membuka Musicolet tetapi belum memutar apa pun: perintah tak pasti
        // TIDAK boleh otomatis diklaim berhasil hanya karena aplikasi terbuka.
        val plan = listOf(step("Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"))
        assertTrue(MusicPlaybackIntent.requiresProof("Mainkan Bunga", plan))
        assertFalse(MusicPlaybackIntent.hasAudioPlayerPlaybackStructure(plan))
    }

    // --- P1 SAFETY: anchor pemutaran harus menghormati batas aplikasi ---

    private fun anchorIdOf(plan: List<PlanStep>, goal: String): String? =
        MusicPlaybackIntent.resolvePlaybackAnchorIndex(plan, goal)?.let { plan[it].stepId }

    private fun open(id: String, target: String) = PlanStep(id, "Buka $target", ToolRegistry.OPEN_APP, target)

    @Test
    fun anchorStaysInsidePlayerSegmentAcrossWhatsAppBoundary() {
        // Musicolet → pilih Bunga → WhatsApp → kirim (deskripsi memuat "lagu").
        // Anchor WAJIB tetap aksi pemutaran di Musicolet, bukan aksi pesan.
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("play", "Pilih Bunga", ToolRegistry.CLICK_TEXT, "Bunga"),
            open("wa", "WhatsApp"),
            PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Send")
        )
        assertEquals("play", anchorIdOf(plan, "Putar lagu Bunga"))
    }

    @Test
    fun anchorIgnoresCameraInteractionAfterPlayerBoundary() {
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("play", "Pilih Bunga", ToolRegistry.CLICK_TEXT, "Bunga"),
            open("cam", "Kamera"),
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter")
        )
        assertEquals("play", anchorIdOf(plan, "Putar lagu Bunga"))
    }

    @Test
    fun anchorIgnoresGenericContinueInAnotherApp() {
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("play", "Pilih Bunga", ToolRegistry.CLICK_TEXT, "Bunga"),
            open("other", "SomeApp"),
            PlanStep("cont", "Ketuk Lanjut", ToolRegistry.CLICK_TEXT, "Lanjut")
        )
        assertEquals("play", anchorIdOf(plan, "Putar lagu Bunga"))
    }

    @Test
    fun anchorIgnoresGenericTypeTextInsidePlayerSegment() {
        // typeText bukan interaksi pemutaran; anchor tetap klik judul.
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("play", "Pilih Bunga", ToolRegistry.CLICK_TEXT, "Bunga"),
            PlanStep("type", "Ketik pencarian", ToolRegistry.TYPE_TEXT, "Bunga")
        )
        assertEquals("play", anchorIdOf(plan, "Putar lagu Bunga"))
    }

    @Test
    fun anchorIsNullWhenNoReliablePlaybackInteraction() {
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("settings", "Buka pengaturan", ToolRegistry.CLICK_TEXT, "Pengaturan")
        )
        assertEquals(null, anchorIdOf(plan, "Putar lagu Bunga"))
    }

    @Test
    fun anchorIsNullWithMultiplePlayerSegments() {
        // Dua aplikasi pemutar dibuka: pemutar mana yang dimaksud tidak pasti -> null.
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("play", "Pilih Bunga", ToolRegistry.CLICK_TEXT, "Bunga"),
            open("spotify", "Spotify"),
            PlanStep("play2", "Pilih Lagu Lain", ToolRegistry.CLICK_TEXT, "Lagu Lain")
        )
        assertEquals(null, anchorIdOf(plan, "Putar lagu Bunga"))
    }

    @Test
    fun anchorIsNullWhenPlayerOpenedWithoutPlaybackInteraction() {
        val plan = listOf(open("open", "Musicolet"))
        assertEquals(null, anchorIdOf(plan, "Putar lagu Bunga"))
    }

    @Test
    fun anchorRejectsInteractionsOutsidePlayerSegmentEvenWithSongWords() {
        // Tidak ada segmen pemutar: interaksi yang menyebut "lagu" di aplikasi lain
        // tidak boleh menjadi anchor.
        val plan = listOf(
            open("wa", "WhatsApp"),
            PlanStep("send", "Kirim lagu Bunga", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertEquals(null, anchorIdOf(plan, "Putar lagu Bunga"))
    }

    // --- CRITICAL REMEDIATION: segmentasi aplikasi (M4/M5) ---

    @Test
    fun appIdentityNotDescriptionDecidesPlayerOwnership() {
        // Deskripsi menyebut "audio" tetapi aplikasinya WhatsApp: bukan segmen pemutar.
        val whatsapp = PlanStep("o", "Buka WhatsApp untuk kirim audio", ToolRegistry.OPEN_APP, "WhatsApp")
        assertFalse(MusicPlaybackIntent.isAudioPlayerOpen(whatsapp))
        // Pemutar nyata tetap dikenali dari identitas aplikasi.
        assertTrue(MusicPlaybackIntent.isAudioPlayerOpen(open("m", "Musicolet")))
        assertTrue(MusicPlaybackIntent.isAudioPlayerOpen(open("s", "Spotify")))
    }

    @Test
    fun audioOnlyGoalWithoutRealPlayerHasNoAnchor() {
        // Tidak ada pemutar musik: tujuan kirim audio tidak boleh mendapat anchor
        // pemutaran dari segmen WhatsApp.
        val plan = listOf(
            PlanStep("o", "Buka WhatsApp untuk kirim audio", ToolRegistry.OPEN_APP, "WhatsApp"),
            PlanStep("c", "Kirim", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertEquals(null, anchorIdOf(plan, "Kirim audio ke Ali"))
    }

    @Test
    fun systemBackAndWebActionsAreAppContextBoundaries() {
        assertTrue(MusicPlaybackIntent.isAppContextBoundary(PlanStep("b", "Kembali", ToolRegistry.GLOBAL_BACK, "")))
        assertTrue(MusicPlaybackIntent.isAppContextBoundary(PlanStep("w", "Buka halaman", ToolRegistry.WEB_OPEN, "https://x")))
        assertTrue(MusicPlaybackIntent.isAppContextBoundary(PlanStep("s", "Cari", ToolRegistry.WEB_SEARCH, "x")))
        assertFalse(MusicPlaybackIntent.isAppContextBoundary(PlanStep("c", "Klik", ToolRegistry.CLICK_TEXT, "x")))
    }

    @Test
    fun playbackAfterSystemBackIsNotInPlayerSegment() {
        // Buka Musicolet -> putar Bunga -> Back (keluar konteks) -> interaksi.
        // Interaksi setelah Back tidak boleh dianggap masih di segmen Musicolet.
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("play", "Pilih Bunga", ToolRegistry.CLICK_TEXT, "Bunga"),
            PlanStep("back", "Kembali", ToolRegistry.GLOBAL_BACK, ""),
            PlanStep("after", "Pilih Lagu Lain", ToolRegistry.CLICK_TEXT, "Lagu Lain")
        )
        // Anchor tetap interaksi pemutaran di dalam segmen pemutar (sebelum Back).
        assertEquals("play", anchorIdOf(plan, "Putar lagu Bunga"))
    }

    // ================================================================
    // FOLLOW-UP (H2): "kirim pesan" tidak boleh menetralkan permintaan
    // pemutaran majemuk; "voice note"/"file audio" tetap bukan pemutaran.
    // ================================================================

    private fun playbackPlan(): List<PlanStep> = listOf(
        PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
        PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
        PlanStep("send", "Kirim pesan ke Ali", ToolRegistry.CLICK_TEXT, "Opsi", dependencies = listOf("play"))
    )

    @Test
    fun compoundPlaybackWithMessageIsNotNeutralizedByWordPesan() {
        // Kata "pesan" di klausa kedua BUKAN pesan suara. Tujuan majemuk yang
        // memutar musik harus tetap menuntut bukti pemutaran.
        val goals = listOf(
            "Mainkan Bunga lalu kirim pesan ke Ali.",
            "Setel Bunga lalu kirim pesan ke Ali.",
            "Putar lagu Bunga lalu kirim pesan ke Ali."
        )
        goals.forEach { goal ->
            assertNotEquals(
                "Tidak boleh NOT_REQUESTED: $goal",
                MusicPlaybackIntent.Classification.NOT_REQUESTED,
                MusicPlaybackIntent.classify(goal)
            )
            assertTrue("Wajib menuntut bukti dengan rencana nyata: $goal", MusicPlaybackIntent.requiresProof(goal, playbackPlan()))
        }
    }

    @Test
    fun compoundPlaybackWithMessageIsRequestedWhenObjectIsExplicit() {
        // "Putar lagu ..." memuat objek audio tegas -> REQUESTED meski ada klausa pesan.
        assertEquals(MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify("Putar lagu Bunga lalu kirim pesan ke Ali."))
        assertEquals(MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify("Mainkan musik lalu kirim pesan ke Ali."))
    }

    @Test
    fun voiceNoteAndAudioFileAreNotMusicPlayback() {
        // Mendengarkan voice note atau mengirim file audio bukan memutar musik.
        assertFalse("Voice note bukan pemutaran musik", MusicPlaybackIntent.requiresProof("Putar voice note dari Ali."))
        assertEquals(MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify("Putar voice note dari Ali."))
        assertFalse("Kirim file audio bukan pemutaran musik", MusicPlaybackIntent.requiresProof("Kirim file audio ke Ali."))
        assertFalse(MusicPlaybackIntent.requiresProof("Dengarkan pesan suara dari Ali"))
        assertFalse(MusicPlaybackIntent.requiresProof("Putar rekaman suara itu"))
    }

    @Test
    fun sendingMessageTaskIsNotMusicPlayback() {
        // Tugas perpesanan murni tidak boleh dipaksa menuntut bukti pemutaran.
        assertFalse(MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali"))
        assertFalse(MusicPlaybackIntent.requiresProof("Balas pesan dari Budi"))
        assertEquals(MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify("Kirim pesan ke Ali"))
    }

    // ================================================================
    // F5 (audit lanjutan): teks pesan yang MENYEBUT musik bukan aksi pemutaran.
    // Konten `typeText` tidak boleh membuat anchor verifikasi atau memaksa
    // bukti pemutaran untuk tugas perpesanan.
    // ================================================================

    @Test
    fun messagingAboutMusicIsNotPlaybackRequest() {
        assertFalse(
            "Tugas perpesanan yang menyebut lagu bukan permintaan pemutaran",
            MusicPlaybackIntent.requiresProof("Buka WhatsApp lalu kirim pesan tentang lagu Bunga.")
        )
    }

    @Test
    fun typedMessageContentMentioningMusicIsNotPlaybackAction() {
        val plan = listOf(
            open("wa", "WhatsApp"),
            PlanStep("type", "Ketik pesan", ToolRegistry.TYPE_TEXT, "Dengarkan lagu Bunga!")
        )
        assertFalse(
            "Konten typeText yang menyebut lagu bukan aksi pemutaran",
            MusicPlaybackIntent.planHasPlaybackAction(plan)
        )
    }

    @Test
    fun genuineMusicPlanStillHasPlaybackAction() {
        val plan = listOf(
            open("open", "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga")
        )
        assertTrue(
            "Rencana pemutaran musik asli tetap terdeteksi",
            MusicPlaybackIntent.planHasPlaybackAction(plan)
        )
    }

    // ================================================================
    // P2 (audit GPT-6): isi pesan yang DIKUTIP bukan instruksi pengguna.
    // Payload pesan tidak boleh dipromosikan menjadi subgoal pemutaran.
    // ================================================================

    @Test
    fun quotedPlaybackTextInMessageIsNotPlaybackRequest() {
        assertEquals(
            "Isi pesan berkutip bukan permintaan pemutaran",
            MusicPlaybackIntent.Classification.NOT_REQUESTED,
            MusicPlaybackIntent.classify("Kirim pesan ke Ali: \"Tolong putar lagu Bunga nanti malam\".")
        )
        assertFalse(
            MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali: \"Tolong putar lagu Bunga nanti malam\".")
        )
    }

    @Test
    fun quotedPodcastTextInMessageIsNotPlaybackSubgoal() {
        assertEquals(
            MusicPlaybackIntent.Classification.NOT_REQUESTED,
            MusicPlaybackIntent.classify("Kirim pesan ke Budi: 'Dengarkan podcast ini besok'.")
        )
    }

    @Test
    fun genuineQuotedTitleRequestIsStillPlayback() {
        // Kata kerja "Putar" berada DI LUAR kutipan -> permintaan nyata.
        assertEquals(
            MusicPlaybackIntent.Classification.REQUESTED,
            MusicPlaybackIntent.classify("Putar lagu \"Bunga\"")
        )
    }

    @Test
    fun compoundPlayThenMessageStillRequiresProof() {
        assertEquals(
            MusicPlaybackIntent.Classification.REQUESTED,
            MusicPlaybackIntent.classify("Putar lagu Bunga lalu kirim pesan ke Ali")
        )
        assertTrue(MusicPlaybackIntent.requiresProof("Putar lagu Bunga lalu kirim pesan ke Ali"))
    }

    @Test
    fun plainMessageWithoutAudioQuoteIsNotPlayback() {
        assertFalse(MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali: \"Sampai jumpa besok\"."))
    }

    @Test
    fun pureWhatsAppPlanIsNotForcedIntoMusicVerification() {
        // Rencana WhatsApp murni: tidak ada aksi pemutaran, tidak boleh dipaksa
        // memiliki langkah verifikasi musik, dan tidak boleh diblokir.
        val plan = listOf(
            open("wa", "WhatsApp"),
            PlanStep("send", "Kirim pesan ke Ali", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertFalse(
            "Rencana perpesanan murni tidak boleh menuntut bukti pemutaran",
            MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali: \"Tolong putar lagu Bunga nanti malam\".", plan)
        )
        assertFalse(MusicPlaybackIntent.planHasPlaybackAction(plan))
    }

    // ================================================================
    // N4 (audit): payload pesan TANPA kutipan tidak boleh menjadi permintaan
    // pemutaran. Instruksi pengguna berhenti di pengantar pesan ("bilang",
    // "bahwa", koma sebelum kata kerja pemutaran).
    // ================================================================

    @Test
    fun unquotedIndonesianMessagingPayloadIsNotPlaybackRequest() {
        val payloads = listOf(
            "Kirim pesan ke Ali bilang putar lagu Bunga nanti malam",
            "Kirim WhatsApp ke Ali, tolong nyalakan musik sekarang",
            "Sampaikan ke Ali bahwa aku ingin mendengarkan lagu Bunga",
            "Beritahu Budi bahwa aku sedang memutar musik",
            "Balas pesan Ali bilang setel lagu favoritnya"
        )
        payloads.forEach { goal ->
            assertEquals("harus NOT_REQUESTED: $goal", MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify(goal))
            assertFalse("payload pesan tidak boleh menuntut bukti: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun messagingPayloadPodcastIntentIsNotPlaybackSubgoal() {
        assertEquals(
            MusicPlaybackIntent.Classification.NOT_REQUESTED,
            MusicPlaybackIntent.classify("Sampaikan ke Ali bahwa aku ingin mendengarkan podcast ini nanti")
        )
        assertFalse(MusicPlaybackIntent.requiresProof("Sampaikan ke Ali bahwa aku ingin mendengarkan podcast ini nanti"))
    }

    @Test
    fun genuineStandalonePlaybackIsStillRequested() {
        val goals = listOf(
            "Putar lagu Bunga",
            "Putar lagu Bunga di Spotify",
            "Buka Spotify lalu putar lagu Bunga"
        )
        goals.forEach { goal ->
            assertEquals("harus REQUESTED: $goal", MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify(goal))
            assertTrue("harus menuntut bukti: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun explicitMixedPlaybackThenMessagingStaysRequested() {
        // Permintaan pemutaran yang jelas datang SEBELUM aksi perpesanan: tetap wajib
        // diverifikasi, dan tidak boleh dinetralkan oleh klausa pesan.
        assertEquals(
            MusicPlaybackIntent.Classification.REQUESTED,
            MusicPlaybackIntent.classify("Putar lagu Bunga lalu kirim pesan ke Ali")
        )
        assertTrue(MusicPlaybackIntent.requiresProof("Putar lagu Bunga lalu kirim pesan ke Ali"))
    }

    @Test
    fun pureMessagingWithMusicWordsInPayloadDoesNotRequireProof() {
        // Bahkan dengan rencana yang membuka pemutar, tugas perpesanan murni yang isi
        // pesannya menyebut musik TIDAK boleh dipaksa diverifikasi.
        val plan = listOf(
            open("wa", "WhatsApp"),
            PlanStep("send", "Kirim pesan ke Ali", ToolRegistry.CLICK_TEXT, "Kirim")
        )
        assertFalse(
            MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali bilang putar lagu Bunga nanti malam", plan)
        )
        assertFalse(MusicPlaybackIntent.planHasPlaybackAction(plan))
    }

    // ================================================================
    // N4 (final audit): klasifikasi sadar-klausa. Klausa pemutaran mandiri —
    // termasuk setelah "lalu"/"kemudian"/"dan" — TIDAK boleh dibuang hanya
    // karena ada aksi perpesanan lebih dulu.
    // ================================================================

    @Test
    fun independentPlaybackClausesArePreserved() {
        val goals = listOf(
            "Putar lagu Bunga.",
            "Putar lagu Bunga di Spotify.",
            "Buka Spotify lalu putar lagu Bunga.",
            "Kirim pesan ke Ali, lalu putar lagu Bunga.",
            "Buka WhatsApp, lalu putar lagu Bunga.",
            "Ambil foto, kirim ke Ali, lalu putar lagu Bunga.",
            "Kirim pesan ke Ali kemudian putar lagu Bunga.",
            "Kirim pesan ke Ali dan putar lagu Bunga."
        )
        goals.forEach { goal ->
            assertEquals("harus REQUESTED: $goal", MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify(goal))
            assertTrue("harus menuntut bukti: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun messagePayloadIsNeverAPlaybackCommand() {
        val payloads = listOf(
            "Kirim pesan ke Ali bilang putar lagu Bunga nanti malam.",
            "Kirim pesan ke Ali tolong putar lagu Bunga nanti malam.",
            "Kirim WhatsApp ke Ali, tolong nyalakan musik sekarang.",
            "Sampaikan ke Ali bahwa aku ingin mendengarkan lagu Bunga.",
            "Kirim pesan ke Ali: Putar lagu Bunga nanti malam.",
            "Kirim pesan ke Ali: 'Tolong putar lagu Bunga nanti malam'.",
            "Kirim pesan ke Ali tentang lagu yang sedang diputar.",
            "Kirim pesan ke Ali bahwa podcast itu bagus."
        )
        payloads.forEach { goal ->
            assertEquals("harus NOT_REQUESTED: $goal", MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify(goal))
            assertFalse("payload tidak boleh menuntut bukti: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun genuineMixedIntentionsRetainPlayback() {
        val goals = listOf(
            "Kirim pesan ke Ali: aku akan datang. Setelah itu putar lagu Bunga.",
            "Putar lagu Bunga, lalu kirim pesan ke Ali.",
            "Kirim pesan ke Ali, lalu putar lagu Bunga di Spotify."
        )
        goals.forEach { goal ->
            assertEquals("harus REQUESTED: $goal", MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify(goal))
            assertTrue("harus menuntut bukti: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun commaSeparatedPlaybackClauseDiffersFromInlinePayload() {
        // Perbedaan kunci: klausa pemutaran mandiri (setelah "lalu") berbeda dari
        // payload pesan sebaris ("tolong ...").
        assertTrue(MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali, lalu putar lagu Bunga."))
        assertFalse(MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali tolong putar lagu Bunga."))
    }

    // ================================================================
    // N4: integrasi rencana. Rencana perpesanan murni tidak diberi gerbang
    // verifikasi musik; subgoal pemutaran asli selalu mempertahankan gerbang.
    // ================================================================

    @Test
    fun messagingFollowedByPlaybackPlanRequiresMusicProof() {
        val plan = listOf(
            open("wa", "WhatsApp"),
            PlanStep("send", "Kirim pesan ke Ali", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("wa")),
            open("sp", "Spotify"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("sp"))
        )
        assertTrue(
            "Subgoal pemutaran asli harus tetap menuntut bukti walau ada perpesanan lebih dulu",
            MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali, lalu putar lagu Bunga.", plan)
        )
    }

    @Test
    fun messagingThenCameraPlanIsNotMusicTask() {
        val plan = listOf(
            open("wa", "WhatsApp"),
            PlanStep("send", "Kirim pesan ke Ali", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("wa")),
            open("cam", "Kamera"),
            PlanStep("snap", "Ambil foto", ToolRegistry.CLICK_TEXT, "Shutter", dependencies = listOf("cam"))
        )
        assertFalse(
            "Rencana perpesanan + kamera bukan tugas musik",
            MusicPlaybackIntent.requiresProof("Kirim pesan ke Ali, lalu ambil foto.", plan)
        )
        assertFalse(MusicPlaybackIntent.planHasPlaybackAction(plan))
    }

    // ================================================================
    // N4 (audit lanjutan): batas klausa bahasa Inggris. Kata penyambung urutan
    // "then"/"and then" yang DIIKUTI kata kerja aksi harus memisahkan klausa,
    // sehingga subgoal pemutaran mandiri setelahnya tetap dikenali. Sebelum
    // perbaikan, actionStartVerb tidak memuat "play"/"listen" sehingga
    // "Send a message to Ali, then play song Bunga" salah menjadi NOT_REQUESTED.
    // ================================================================

    @Test
    fun englishThenPlaybackClauseIsPreserved() {
        val goals = listOf(
            "Send a message to Ali, then play song Bunga",
            "Open WhatsApp, then play song Bunga",
            "Send a message to Ali, then play music",
            "Play song Bunga, then send a message to Ali",
            "Take a photo, send it to Ali, then play song Bunga",
            "Send a message to Ali. Then play song Bunga",
            "Open WhatsApp and then play music"
        )
        goals.forEach { goal ->
            assertEquals("harus REQUESTED: $goal", MusicPlaybackIntent.Classification.REQUESTED, MusicPlaybackIntent.classify(goal))
            assertTrue("harus menuntut bukti: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun englishMessagingPayloadIsNotPlaybackRequest() {
        val payloads = listOf(
            "Send a message to Ali saying play song Bunga tonight",
            "Send a message to Ali: please play music later",
            "Tell Ali that I want to listen to song Bunga",
            "Send Ali a message mentioning Spotify and podcasts"
        )
        payloads.forEach { goal ->
            assertEquals("harus NOT_REQUESTED: $goal", MusicPlaybackIntent.Classification.NOT_REQUESTED, MusicPlaybackIntent.classify(goal))
            assertFalse("payload tidak boleh menuntut bukti: $goal", MusicPlaybackIntent.requiresProof(goal))
        }
    }

    @Test
    fun englishPlayWithoutAudioObjectIsNotPlaybackRequest() {
        // "play" tetap ambigu (Play Store, game, video): tanpa objek audio tidak menjadi
        // permintaan pemutaran musik.
        assertFalse(MusicPlaybackIntent.requiresProof("Buka Play Store"))
        assertFalse(MusicPlaybackIntent.requiresProof("Play video ini"))
        assertFalse(MusicPlaybackIntent.requiresProof("Play a game"))
        assertFalse(MusicPlaybackIntent.requiresProof("Tell me a joke"))
    }

    @Test
    fun englishClauseBoundaryDoesNotStripGenuinePlaybackWithRelativeClause() {
        // "that" di dalam klausa pemutaran mandiri bukan pengantar payload pesan.
        assertTrue(MusicPlaybackIntent.requiresProof("Play the song that you sent me"))
        assertTrue(MusicPlaybackIntent.requiresProof("Listen to the song that Ali sent"))
    }

    // ------------------------------------------------------------------
    // Workstream E: karakterisasi deteksi penanda pemutar (P2).
    //
    // Penanda pemutar bersifat generik (substring). Tes ini MEREKAM perilaku
    // apa adanya, termasuk batasnya, TANPA melonggarkan keselamatan. Batas ini
    // didokumentasikan di PLAYER-MARKER-LIMITATIONS.md; kegagalan-tertutup tetap
    // berlaku untuk kasus tak dikenal.
    // ------------------------------------------------------------------

    @Test
    fun knownPlayerBrandsAreRecognizedAsAudioPlayers() {
        listOf(
            "Musicolet", "Spotify", "Deezer", "SoundCloud", "VLC",
            "YouTube Music", "Poweramp", "Pulsar", "BlackPlayer", "AIMP"
        ).forEach { brand ->
            assertTrue("Pemutar dikenal harus dikenali: $brand", MusicPlaybackIntent.isLikelyAudioPlayer(brand))
        }
    }

    @Test
    fun genericAudioWordsAreRecognizedButPackageNamesAreCheckedLiterally() {
        // Penanda generik sengaja luas agar parafrasa pemutar tak dikenal tetap dikenali.
        listOf("music", "musik", "audio", "player", "media", "podcast", "radio").forEach { marker ->
            assertTrue("Penanda generik harus dikenali: $marker", MusicPlaybackIntent.isLikelyAudioPlayer(marker))
        }
        // Batas yang didokumentasikan: package pemutar yang TIDAK memuat penanda apa pun
        // (mis. merek asing) TIDAK dikenali -> pemanggil gagal-tertutup (bukan ditebak).
        assertFalse(MusicPlaybackIntent.isLikelyAudioPlayer("com.acme.tunes"))
        assertFalse(MusicPlaybackIntent.isLikelyAudioPlayer(""))
    }

    @Test
    fun playerMarkerFalsePositivesAreCharacterizedNotTrusted() {
        // Batas yang diketahui: nama non-pemutar yang kebetulan memuat penanda generik
        // juga cocok. Ini karakterisasi, BUKAN izin mempercayai bukti: verifikasi tetap
        // menuntut package target yang pasti dan bukti MediaSession STATE_PLAYING.
        assertTrue("'media' adalah penanda generik yang sengaja luas", MusicPlaybackIntent.isLikelyAudioPlayer("Social Media"))
        assertTrue("'radio' adalah penanda generik", MusicPlaybackIntent.isLikelyAudioPlayer("Radio Taxi"))
    }

    @Test
    fun unknownPlayerWithNoRecognizedMarkerFailsClosedAsNoAnchor() {
        // Rencana yang membuka aplikasi tanpa penanda pemutar tidak boleh menghasilkan
        // anchor -> null (gagal-tertutup), bukan menebak interaksi apa pun.
        val steps = listOf(
            PlanStep("open", "Buka Acme Tunes", ToolRegistry.OPEN_APP, "Acme Tunes"),
            PlanStep("play", "Pilih lagu", ToolRegistry.CLICK_TEXT, "Bunga")
        )
        assertNull("Tanpa penanda pemutar, anchor harus null", MusicPlaybackIntent.resolvePlaybackAnchorIndex(steps, "Putar lagu Bunga"))
        assertNull("Target pemutar harus null", MusicPlaybackIntent.resolveUniquePlayerTarget(steps))
    }
}
