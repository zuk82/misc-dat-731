package com.example.asu.planner

import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.observe.MusicPlaybackEvidence
import com.example.asu.observe.MusicPlaybackEvidence.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gerbang verifikasi pemutaran musik berbasis MediaSession. Status SUCCEEDED hanya
 * sah bila langkah observasi akhir membawa bukti MediaSession pemutar target
 * (Musicolet) berstatus STATE_PLAYING dengan judul yang cocok, DAN pemutaran itu
 * baru (belum berjalan sebelum aksi). `AudioManager.isMusicActive()`, aplikasi
 * terbuka, atau judul terlihat bukan bukti.
 */
class MediaPlaybackVerificationPolicyTest {
    private fun task(goal: String) = PlannerEntity(
        taskId = "plan_media_123",
        userGoal = goal,
        status = PlannerStatus.PLANNED,
        stepsJson = PlannerEntity.serializeSteps(
            listOf(
                PlanStep(
                    stepId = "open",
                    description = "Buka pemutar musik",
                    action = ToolRegistry.OPEN_APP,
                    target = "music"
                ),
                PlanStep(
                    stepId = "play",
                    description = "Pilih lagu",
                    action = ToolRegistry.CLICK_TEXT,
                    target = "Bunga",
                    dependencies = listOf("open")
                )
            )
        )
    )

    private fun evidence(state: PlaybackState): ActionResult {
        val message = "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(state)
        return ActionResult(ActionStatus.SUCCEEDED, message)
    }

    /** Baseline valid harus membawa identitas package target (N1). */
    private fun idle(pkg: String) = PlaybackState.NotPlayingPackage(pkg)

    private val musicolet = MusicPlaybackEvidence.MUSICOLET_PACKAGE
    private val spotify = "com.spotify.music"

    @Test
    fun musicGoalGetsMandatoryFinalSessionObservation() {
        val parsed = MediaPlaybackVerificationPolicy.ensureFinalObservation(task("Putar lagu Bunga"))

        val steps = parsed.parseSteps()
        assertEquals(3, steps.size)
        assertEquals(ToolRegistry.OBSERVE_SCREEN, steps.last().action)
        assertEquals("musicPlayback", steps.last().target)
        assertEquals(listOf("play"), steps.last().dependencies)
        assertTrue(steps.last().details.contains("STATE_PLAYING"))
    }

    @Test
    fun musicGoalRewritesExistingFinalObservationIntoSessionProof() {
        val withObserve = PlannerEntity(
            taskId = "plan_media_456",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka pemutar musik", ToolRegistry.OPEN_APP, "music"),
                    PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "")
                )
            )
        )
        val parsed = MediaPlaybackVerificationPolicy.ensureFinalObservation(withObserve)

        val steps = parsed.parseSteps()
        assertEquals(2, steps.size)
        assertEquals("musicPlayback", steps.last().target)
        assertTrue(steps.last().details.contains("MediaSession"))
    }

    @Test
    fun nonMusicGoalIsUnchanged() {
        val original = task("Buka Musicolet")
        val parsed = MediaPlaybackVerificationPolicy.ensureFinalObservation(original)

        assertEquals(2, parsed.parseSteps().size)
    }

    @Test
    fun freshTargetPlaybackWithMatchingTitleVerifies() {
        val result = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = idle(musicolet),
            expectedTitle = "Bunga",
            expectedPackage = musicolet
        )

        assertEquals(ActionStatus.SUCCEEDED, result.status)
    }

    @Test
    fun songAlreadyPlayingBeforeActionIsNeverProof() {
        // Celah "lagu sudah diputar sebelumnya": state sebelum == sesudah.
        val already = PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(already),
            before = already,
            expectedTitle = "Bunga",
            expectedPackage = musicolet
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("sudah diputar"))
    }

    @Test
    fun audioFromAnotherAppIsNotPlaybackProof() {
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing("com.other.player", "Podcast")),
            before = idle(musicolet),
            expectedTitle = "Bunga",
            expectedPackage = musicolet
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("aplikasi lain"))
    }

    @Test
    fun securityExceptionUnavailableStateIsNotProof() {
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Unavailable),
            before = PlaybackState.Unavailable,
            expectedTitle = "Bunga"
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("MediaSession"))
    }

    @Test
    fun wrongTitleOnTargetPlayerIsNotProof() {
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Lagu Lain")),
            before = idle(musicolet),
            expectedTitle = "Bunga",
            expectedPackage = musicolet
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("judul"))
    }

    @Test
    fun notPlayingStateIsNotProof() {
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.NotPlaying),
            before = PlaybackState.NotPlaying
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
    }

    @Test
    fun legacyAudioManagerTokenIsNotProof() {
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            ActionResult(ActionStatus.SUCCEEDED, "MUSIC_AUDIO_ACTIVE=true"),
            before = PlaybackState.NotPlaying
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
    }

    @Test
    fun timedOutObservationStaysTimedOutAndIsNeverProof() {
        val timedOut = ActionResult(ActionStatus.TIMED_OUT, "observeScreen melebihi batas waktu")
        val result = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            timedOut,
            before = PlaybackState.NotPlaying
        )

        assertEquals(ActionStatus.TIMED_OUT, result.status)
        assertFalse(MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStep(
            listOf(PlanStep("v", "Verifikasi", ToolRegistry.OBSERVE_SCREEN, "musicPlayback",
                status = PlannerStatus.RESULT_UNKNOWN, result = timedOut.message))
        ))
    }

    @Test
    fun clickedSongOrOpenedAppCannotCountAsPlaybackProof() {
        val result = ActionResult(ActionStatus.SUCCEEDED, "Aplikasi musik terbuka; lagu Bunga terlihat")
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            result,
            before = PlaybackState.NotPlaying
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertFalse(MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStep(
            listOf(PlanStep("s", "Observe", ToolRegistry.OBSERVE_SCREEN, "musicPlayback",
                status = PlannerStatus.SUCCEEDED, result = "Bunga terlihat"))
        ))
    }

    @Test
    fun verifiedPlaybackStepRecognizesMediaSessionProof() {
        val playing = MusicPlaybackEvidence.renderEvidence(
            PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")
        )
        assertTrue(MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStep(
            listOf(PlanStep("v", "Verifikasi", ToolRegistry.OBSERVE_SCREEN, "musicPlayback",
                status = PlannerStatus.SUCCEEDED, result = "Peta UI\n$playing"))
        ))
    }

    @Test
    fun singleActionCannotClaimMusicPlaybackWithoutSessionProof() {
        val opened = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OPEN_APP,
            ActionResult(ActionStatus.SUCCEEDED, "Aplikasi musik terbuka")
        )
        val observed = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = idle(musicolet),
            expectedTitle = "Bunga",
            expectedPackage = MusicPlaybackEvidence.MUSICOLET_PACKAGE
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, opened.status)
        assertEquals(ActionStatus.SUCCEEDED, observed.status)
    }

    // ================================================================
    // Single-action target consistency: verifikasi aksi tunggal memakai
    // package pemutar yang benar-benar di-resolve, bukan Musicolet hardcoded.
    // ================================================================

    @Test
    fun singleActionSpotifyPlaybackVerifiesAgainstSpotifyPackage() {
        val opened = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Spotify",
            ToolRegistry.OPEN_APP,
            ActionResult(
                ActionStatus.SUCCEEDED,
                "Aksi berhasil: openApp (Spotify)",
                action = ToolRegistry.OPEN_APP,
                target = "Spotify",
                packageName = "com.spotify.music"
            )
        )
        val observed = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Spotify",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing("com.spotify.music", "Bunga")),
            before = idle(spotify),
            expectedTitle = "Bunga"
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, opened.status)
        assertEquals(ActionStatus.SUCCEEDED, observed.status)
    }

    @Test
    fun singleActionMusicoletPlaybackStillVerifiesAgainstMusicoletPackage() {
        val observed = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Musicolet",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = idle(musicolet),
            expectedTitle = "Bunga"
        )

        assertEquals(ActionStatus.SUCCEEDED, observed.status)
    }

    @Test
    fun singleActionForeignPlayerSessionIsRejected() {
        val rejected = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Spotify",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = PlaybackState.NotPlaying,
            expectedTitle = "Bunga"
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, rejected.status)
        assertTrue(rejected.message.contains("aplikasi lain"))
    }

    @Test
    fun singleActionUnresolvedTargetIsResultUnknownNotMusicolet() {
        // Tujuan musik generik tanpa pemutar yang pasti dan tanpa package hasil eksekusi:
        // tidak boleh diam-diam mengasumsikan Musicolet.
        val guarded = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = PlaybackState.NotPlaying,
            expectedTitle = "Bunga"
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("tidak dapat dipastikan"))
    }

    @Test
    fun singleActionBlankTargetIsResultUnknown() {
        val guarded = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = PlaybackState.NotPlaying,
            expectedTitle = "Bunga",
            expectedPackage = "   "
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
    }

    @Test
    fun resolveSingleActionTargetPackageUsesExecutedPlayerPackage() {
        val opened = ActionResult(
            ActionStatus.SUCCEEDED,
            "Aksi berhasil: openApp (Spotify)",
            action = ToolRegistry.OPEN_APP,
            target = "Spotify",
            packageName = "com.spotify.music"
        )
        assertEquals(
            "com.spotify.music",
            MediaPlaybackVerificationPolicy.resolveSingleActionTargetPackage("Putar lagu", ToolRegistry.OPEN_APP, opened)
        )
    }

    @Test
    fun resolveSingleActionTargetPackageNeverAssumesMusicolet() {
        val opened = ActionResult(
            ActionStatus.SUCCEEDED,
            "Aplikasi terbuka",
            action = ToolRegistry.OPEN_APP,
            target = "musik",
            packageName = null
        )
        assertNull(
            MediaPlaybackVerificationPolicy.resolveSingleActionTargetPackage("Putar lagu", ToolRegistry.OPEN_APP, opened)
        )
    }

    @Test
    fun resolveSingleActionTargetPackageRejectsNonPlayerLaunch() {
        // N2: aplikasi non-pemutar yang berhasil dibuka (mis. WhatsApp) TIDAK BOLEH
        // menjadi target verifikasi musik.
        val opened = ActionResult(
            ActionStatus.SUCCEEDED,
            "Aplikasi terbuka",
            action = ToolRegistry.OPEN_APP,
            target = "WhatsApp",
            packageName = "com.whatsapp"
        )
        assertNull(
            MediaPlaybackVerificationPolicy.resolveSingleActionTargetPackage("Putar lagu Bunga", ToolRegistry.OPEN_APP, opened)
        )
    }

    @Test
    fun singleActionWithoutResolvedTargetNeverClaimsSuccess() {
        // N2: tanpa target pemutar yang dapat dipastikan, verifikasi TIDAK BOLEH sukses
        // walau ada bukti sesi yang memutar — target tak pasti berarti gagal-tertutup.
        val guarded = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(spotify, "Bunga")),
            before = idle(spotify),
            expectedTitle = "Bunga",
            expectedPackage = null
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
    }

    // ================================================================
    // N2 (final audit): pemutar eksplisit vs pemutar yang benar-benar diluncurkan.
    // ================================================================

    @Test
    fun explicitSpotifyWithMusicoletLaunchIsRejectedAsWrongApp() {
        val rejected = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Spotify",
            ToolRegistry.OPEN_APP,
            ActionResult(
                ActionStatus.SUCCEEDED,
                "Aksi berhasil: openApp (Musicolet)",
                action = ToolRegistry.OPEN_APP,
                target = "Musicolet",
                packageName = MusicPlaybackEvidence.MUSICOLET_PACKAGE
            )
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, rejected.status)
        assertTrue(rejected.message.contains("tidak sesuai"))
    }

    @Test
    fun explicitMusicoletWithSpotifyLaunchIsRejectedAsWrongApp() {
        val rejected = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Musicolet",
            ToolRegistry.OPEN_APP,
            ActionResult(
                ActionStatus.SUCCEEDED,
                "Aksi berhasil: openApp (Spotify)",
                action = ToolRegistry.OPEN_APP,
                target = "Spotify",
                packageName = "com.spotify.music"
            )
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, rejected.status)
    }

    @Test
    fun explicitSpotifyWithWhatsAppLaunchIsNotDowngradedToWhatsApp() {
        // WhatsApp (non-pemutar) terbuka untuk permintaan Spotify: bukti WhatsApp tidak
        // boleh memverifikasi, dan target tidak boleh turun menjadi WhatsApp.
        val observed = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Spotify",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing("com.whatsapp", "Bunga")),
            before = PlaybackState.NotPlaying,
            expectedTitle = "Bunga",
            expectedPackage = "com.spotify.music"
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, observed.status)
    }

    @Test
    fun wrongPlayerMediaSessionEvidenceCannotVerifyExplicitRequest() {
        // Bukti MediaSession dari Musicolet tidak boleh memverifikasi permintaan Spotify,
        // walaupun package yang diluncurkan memang Musicolet.
        val observed = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga di Spotify",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = idle(MusicPlaybackEvidence.MUSICOLET_PACKAGE),
            expectedTitle = "Bunga",
            expectedPackage = "com.spotify.music"
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, observed.status)
    }

    @Test
    fun requestedPlayerConflictDetectionIsPackageSpecific() {
        assertTrue(
            MediaPlaybackVerificationPolicy.requestedPlayerConflictsWithLaunch(
                "Putar lagu Bunga di Spotify", MusicPlaybackEvidence.MUSICOLET_PACKAGE
            )
        )
        assertFalse(
            MediaPlaybackVerificationPolicy.requestedPlayerConflictsWithLaunch(
                "Putar lagu Bunga di Spotify", "com.spotify.music"
            )
        )
        assertFalse(
            MediaPlaybackVerificationPolicy.requestedPlayerConflictsWithLaunch(
                "Putar lagu Bunga", MusicPlaybackEvidence.MUSICOLET_PACKAGE
            )
        )
        assertFalse(
            MediaPlaybackVerificationPolicy.requestedPlayerConflictsWithLaunch(
                "Putar lagu Bunga di Spotify", "com.whatsapp"
            )
        )
    }

    // ================================================================
    // N2: target aksi tunggal harus cocok dengan package yang benar-benar
    // diluncurkan; baseline lama tidak boleh dipakai bila target berbeda.
    // ================================================================

    @Test
    fun singleActionBaselineForOtherPackageCannotVerifyLaunchedPackage() {
        // Baseline diambil untuk Musicolet, tetapi yang benar-benar diluncurkan adalah
        // Spotify. Verifikasi terhadap Spotify dengan metadata baseline Musicolet harus
        // gagal-tertutup (bukan sukses palsu dari sesi aplikasi yang salah).
        val verified = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing("com.spotify.music", "Bunga")),
            before = idle(musicolet),
            expectedTitle = "Bunga",
            expectedPackage = "com.spotify.music",
            baselineExpectedPackage = musicolet
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, verified.status)
    }

    @Test
    fun singleActionMatchingLaunchedPackageAndBaselineVerifies() {
        // Baseline dan target final sama-sama Spotify, bukti Spotify baru -> sukses.
        val verified = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing("com.spotify.music", "Bunga")),
            before = idle("com.spotify.music"),
            expectedTitle = "Bunga",
            expectedPackage = "com.spotify.music",
            baselineExpectedPackage = "com.spotify.music"
        )

        assertEquals(ActionStatus.SUCCEEDED, verified.status)
    }

    @Test
    fun singleActionTimeoutIsNotConvertedToSuccess() {
        val timedOut = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.CLICK_TEXT,
            ActionResult(ActionStatus.TIMED_OUT, "Klik tidak terkonfirmasi")
        )

        assertEquals(ActionStatus.TIMED_OUT, timedOut.status)
    }

    @Test
    fun unrelatedObserveScreenDoesNotDowngradeOtherGoals() {
        val result = ActionResult(ActionStatus.SUCCEEDED, "Snapshot layar")
        val unchanged = MediaPlaybackVerificationPolicy.verifyObservation(
            "Buka aplikasi Pengaturan",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            result
        )

        assertTrue(unchanged.isSuccess)
    }

    @Test
    fun unreadableBaselineCanNeverVerifyFreshPlayback() {
        // Baseline MediaSession tidak terbaca (mis. izin Notification Access belum ada):
        // tanpa kondisi awal yang terbukti, pemutaran aktif tidak boleh diverifikasi.
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = PlaybackState.Unavailable,
            expectedTitle = "Bunga"
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("MediaSession"))
    }

    @Test
    fun singleActionWithUnreadableBaselineIsNotVerified() {
        val guarded = MediaPlaybackVerificationPolicy.verifySingleAction(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = PlaybackState.Unavailable,
            expectedTitle = "Bunga"
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
    }

    @Test
    fun requestedButUnresolvedTitleIsNeverPlaybackProof() {
        // Judul spesifik diminta tetapi tidak dapat dipastikan: lagu apa pun yang
        // sedang diputar TIDAK boleh dianggap keberhasilan (tanpa melonggarkan diam-diam).
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu itu",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Apa Saja")),
            before = idle(musicolet),
            expectedPackage = musicolet
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("judul"))
    }

    @Test
    fun genericMusicRequestWithoutTitleStillVerifies() {
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar musik",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Apa Saja")),
            before = idle(musicolet),
            expectedPackage = musicolet
        )

        assertEquals(ActionStatus.SUCCEEDED, guarded.status)
    }

    @Test
    fun compoundGoalVerifiesMusicBeforeDependentSteps() {
        // Perintah gabungan: putar lagu, lalu lanjut ke langkah berikutnya yang
        // bergantung pada subgoal musik. Verifikasi MediaSession harus disisipkan
        // tepat setelah interaksi pemutaran, dan langkah berikutnya harus menunggu
        // bukti itu (bukan hanya verifikasi akhir seluruh rencana).
        val compound = PlannerEntity(
            taskId = "plan_compound_789",
            userGoal = "Putar lagu Bunga lalu buka WhatsApp",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka pemutar musik", ToolRegistry.OPEN_APP, "music"),
                    PlanStep("play", "Pilih lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    PlanStep("after", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp", dependencies = listOf("play"))
                )
            )
        )

        val parsed = MediaPlaybackVerificationPolicy.ensureFinalObservation(compound)
        val steps = parsed.parseSteps()

        val verifyIndex = steps.indexOfFirst {
            it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", ignoreCase = true)
        }
        val playIndex = steps.indexOfFirst { it.stepId == "play" }
        val afterIndex = steps.indexOfFirst { it.stepId == "after" }

        assertTrue("Verifikasi harus disisipkan setelah interaksi pemutaran", verifyIndex > playIndex)
        assertTrue("Verifikasi harus sebelum langkah yang bergantung padanya", verifyIndex < afterIndex)
        assertTrue(
            "Langkah lanjutan harus bergantung pada bukti pemutaran",
            steps[verifyIndex].stepId in steps[afterIndex].dependencies
        )
        assertEquals("Verifikasi tetap bergantung pada interaksi pemutaran", listOf("play"), steps[verifyIndex].dependencies)
    }

    @Test
    fun verificationStepIsInsertedRightAfterMusicInteractionNotAtPlanEnd() {
        // Rencana dengan langkah non-UI setelah interaksi musik: verifikasi MediaSession
        // tidak boleh menunggu sampai akhir; ia harus tepat setelah interaksi pemutaran
        // dan langkah lanjutan harus menunggu bukti itu.
        val plan = PlannerEntity(
            taskId = "plan_mid_321",
            userGoal = "Putar lagu Bunga lalu kirim tautannya",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka pemutar musik", ToolRegistry.OPEN_APP, "music"),
                    PlanStep("play", "Pilih lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    PlanStep("share", "Kirim tautan", ToolRegistry.OPEN_URI, "https://example.com", dependencies = listOf("play"))
                )
            )
        )

        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val playIndex = steps.indexOfFirst { it.stepId == "play" }
        val verifyIndex = steps.indexOfFirst {
            it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", ignoreCase = true)
        }
        val shareIndex = steps.indexOfFirst { it.stepId == "share" }

        assertEquals("Verifikasi tepat setelah interaksi pemutaran", playIndex + 1, verifyIndex)
        assertTrue("Verifikasi tidak menunggu sampai akhir rencana", verifyIndex < shareIndex)
        assertTrue(steps[verifyIndex].stepId in steps[shareIndex].dependencies)
    }

    @Test
    fun verificationFollowsPlaybackInteractionNotLastUiInteraction() {
        // Celah TASK 1: verifikasi dulu disisipkan setelah interaksi UI TERAKHIR.
        // Bila langkah UI terakhir bukan aksi pemutaran (mis. menyetel volume), bukti
        // MediaSession bisa diperiksa sebelum lagu benar-benar diputar. Verifikasi harus
        // mengikuti langkah yang benar-benar memutar lagu.
        val plan = PlannerEntity(
            taskId = "plan_anchor_900",
            userGoal = "Putar lagu Bunga lalu atur volume",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka pemutar musik", ToolRegistry.OPEN_APP, "music"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    PlanStep("volume", "Atur volume", ToolRegistry.SWIPE, "volume", dependencies = listOf("open")),
                    PlanStep("after", "Lanjutkan", ToolRegistry.OPEN_URI, "https://example.com", dependencies = listOf("play"))
                )
            )
        )

        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val playIndex = steps.indexOfFirst { it.stepId == "play" }
        val verifyIndex = steps.indexOfFirst {
            it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", ignoreCase = true)
        }
        val volumeIndex = steps.indexOfFirst { it.stepId == "volume" }
        val afterIndex = steps.indexOfFirst { it.stepId == "after" }

        assertEquals("Verifikasi harus tepat setelah langkah pemutaran", playIndex + 1, verifyIndex)
        assertTrue("Verifikasi tidak boleh menunggu langkah volume", verifyIndex < volumeIndex)
        assertTrue("Langkah lanjutan harus menunggu bukti pemutaran", steps[verifyIndex].stepId in steps[afterIndex].dependencies)
    }

    @Test
    fun gatingPreservesIndependentStepsNotDependingOnMusic() {
        // Langkah mandiri yang tidak bergantung pada subgoal musik tidak boleh
        // dipaksa menunggu bukti pemutaran.
        val plan = PlannerEntity(
            taskId = "plan_independent_901",
            userGoal = "Putar lagu Bunga lalu buka WhatsApp",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka pemutar musik", ToolRegistry.OPEN_APP, "music"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    PlanStep("independent", "Buka Pengaturan", ToolRegistry.OPEN_APP, "Settings")
                )
            )
        )

        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = steps.first {
            it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", ignoreCase = true)
        }.stepId
        val independent = steps.first { it.stepId == "independent" }

        assertTrue("Langkah mandiri tidak boleh bergantung pada verifikasi musik", verifyId !in independent.dependencies)
    }

    @Test
    fun ensureFinalObservationIsIdempotentAcrossResume() {
        // Replan/resume tidak boleh menggandakan langkah verifikasi.
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(task("Putar lagu Bunga"))
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(once)

        assertEquals(3, once.parseSteps().size)
        assertEquals(3, twice.parseSteps().size)
        assertEquals(
            1,
            twice.parseSteps().count {
                it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", ignoreCase = true)
            }
        )
    }

    @Test
    fun paraphrasedPlaybackRequestStillGetsMandatoryVerification() {
        // TASK 3: parafrasa seperti "Dengarkan podcast" harus tetap mendapat gerbang.
        val plan = PlannerEntity(
            taskId = "plan_paraphrase_902",
            userGoal = "Dengarkan podcast terbaru",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka pemutar", ToolRegistry.OPEN_APP, "podcast"),
                    PlanStep("play", "Pilih episode", ToolRegistry.CLICK_TEXT, "Episode 1", dependencies = listOf("open"))
                )
            )
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertTrue(
            steps.any { it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", ignoreCase = true) }
        )
    }

    @Test
    fun nonPlaybackTaskIsNeverGated() {
        val plan = PlannerEntity(
            taskId = "plan_nomusic_903",
            userGoal = "Putar video ini",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka YouTube", ToolRegistry.OPEN_APP, "YouTube"),
                    PlanStep("play", "Putar video", ToolRegistry.CLICK_TEXT, "Video", dependencies = listOf("open"))
                )
            )
        )
        assertEquals(2, MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps().size)
    }

    // --- FINDING 4: anchor pemutaran tidak boleh jatuh ke interaksi UI generik ---

    private fun musicThen(vararg trailing: PlanStep): PlannerEntity = PlannerEntity(
        taskId = "plan_anchor",
        userGoal = "Putar lagu Bunga",
        status = PlannerStatus.PLANNED,
        stepsJson = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
            ) + trailing.toList()
        )
    )

    private fun verifyIndexAfterGate(steps: List<PlanStep>) = steps.indexOfFirst {
        it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", ignoreCase = true)
    }

    @Test
    fun verificationFollowsPlaybackNotTrailingCameraShutter() {
        // putar musik -> ambil foto. Verifikasi harus setelah "play", bukan setelah rana.
        val plan = musicThen(
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val playIndex = steps.indexOfFirst { it.stepId == "play" }
        val verifyIndex = verifyIndexAfterGate(steps)
        val shutterIndex = steps.indexOfFirst { it.stepId == "shutter" }

        assertEquals(playIndex + 1, verifyIndex)
        assertTrue(verifyIndex < shutterIndex)
    }

    @Test
    fun verificationFollowsPlaybackNotTrailingWhatsAppOpen() {
        val plan = musicThen(
            PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertEquals(steps.indexOfFirst { it.stepId == "play" } + 1, verifyIndexAfterGate(steps))
    }

    @Test
    fun verificationFollowsPlaybackNotTrailingMessageSend() {
        val plan = musicThen(
            PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp", dependencies = listOf("play")),
            PlanStep("send", "Kirim pesan", ToolRegistry.TYPE_TEXT, "halo", dependencies = listOf("wa"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyIndex = verifyIndexAfterGate(steps)
        val playIndex = steps.indexOfFirst { it.stepId == "play" }
        val sendIndex = steps.indexOfFirst { it.stepId == "send" }

        assertEquals(playIndex + 1, verifyIndex)
        assertTrue(verifyIndex < sendIndex)
    }

    @Test
    fun verificationFollowsPlaybackNotVolumeOrCamera() {
        // putar musik -> atur volume -> ambil foto.
        val plan = musicThen(
            PlanStep("volume", "Atur volume", ToolRegistry.SWIPE, "volume", dependencies = listOf("play")),
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("volume"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyIndex = verifyIndexAfterGate(steps)
        val playIndex = steps.indexOfFirst { it.stepId == "play" }
        val volumeIndex = steps.indexOfFirst { it.stepId == "volume" }
        val shutterIndex = steps.indexOfFirst { it.stepId == "shutter" }

        assertEquals(playIndex + 1, verifyIndex)
        assertTrue(verifyIndex < volumeIndex)
        assertTrue(verifyIndex < shutterIndex)
    }

    @Test
    fun verificationFollowsPlaybackNotUnrelatedNavigation() {
        val plan = musicThen(
            PlanStep("nav", "Buka layar lain", ToolRegistry.OPEN_URI, "https://example.com", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertEquals(steps.indexOfFirst { it.stepId == "play" } + 1, verifyIndexAfterGate(steps))
    }

    @Test
    fun dependentStepsAreGatedUntilVerificationSucceeds() {
        val plan = musicThen(
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = steps[verifyIndexAfterGate(steps)].stepId
        val shutter = steps.first { it.stepId == "shutter" }

        assertTrue("Langkah dependen harus menunggu verifikasi", verifyId in shutter.dependencies)
    }

    @Test
    fun unrelatedTrailingStepIsNotGated() {
        val plan = musicThen(
            PlanStep("unrelated", "Buka Pengaturan", ToolRegistry.OPEN_APP, "Settings")
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = steps[verifyIndexAfterGate(steps)].stepId
        val unrelated = steps.first { it.stepId == "unrelated" }

        assertFalse("Langkah mandiri tidak boleh digerbang", verifyId in unrelated.dependencies)
    }

    @Test
    fun missingPlaybackMarkerWithMultipleUiStepsDoesNotGuessLastInteraction() {
        // Tidak ada penanda pemutaran dan ada lebih dari satu interaksi UI:
        // jangan menebak. Tidak ada langkah verifikasi yang disisipkan; planner akan
        // memblokir karena verifikasi tidak dapat dijamin.
        val plan = PlannerEntity(
            taskId = "plan_nomarker_910",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("a", "Buka sesuatu", ToolRegistry.CLICK_TEXT, "X"),
                    PlanStep("b", "Ketuk sesuatu", ToolRegistry.TAP_AT, "Y")
                )
            )
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
    }

    @Test
    fun singleUiStepWithoutMarkerIsUsedAsPlaybackAnchor() {
        val plan = PlannerEntity(
            taskId = "plan_single_911",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(PlanStep("only", "Ketuk", ToolRegistry.CLICK_TEXT, "Bunga"))
            )
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertTrue(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
        assertEquals(1, verifyIndexAfterGate(steps))
    }

    @Test
    fun resumeWithExistingPlaybackMarkerKeepsVerificationRightAfterIt() {
        val plan = PlannerEntity(
            taskId = "plan_resume_912",
            userGoal = "Putar lagu Bunga lalu ambil foto",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("play"))
                )
            )
        )
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(once)
        val steps = twice.parseSteps()
        val playIndex = steps.indexOfFirst { it.stepId == "play" }
        assertEquals(playIndex + 1, verifyIndexAfterGate(steps))
        assertEquals(
            1,
            steps.count { it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", true) }
        )
    }

    // --- FINDING 3: MAX_PLAN_STEPS tidak boleh melewati verifikasi ---

    private fun fillerStep(index: Int, dependency: String? = null) = PlanStep(
        stepId = "filler$index",
        description = "Langkah $index",
        action = ToolRegistry.OPEN_URI,
        target = "https://example.com/$index",
        dependencies = if (dependency == null) emptyList() else listOf(dependency)
    )

    @Test
    fun planAtMaxStepsWithTrailingObservationStillGetsVerification() {
        val steps = mutableListOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        )
        // Isi sampai tepat MAX_PLAN_STEPS dengan observasi murni di akhir.
        while (steps.size < PlannerPlanParser.MAX_PLAN_STEPS - 1) steps.add(fillerStep(steps.size))
        steps.add(PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "", dependencies = listOf(steps.last().stepId)))

        val plan = PlannerEntity(
            taskId = "plan_max_920",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(steps)
        )
        val gated = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()

        assertTrue(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(gated))
        assertEquals(PlannerPlanParser.MAX_PLAN_STEPS, gated.size)
    }

    @Test
    fun planAtMaxStepsDisplacesNonCriticalStepToReserveVerification() {
        val steps = mutableListOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        )
        while (steps.size < PlannerPlanParser.MAX_PLAN_STEPS - 1) steps.add(fillerStep(steps.size))
        // Observasi non-kritis (tanpa dependen) di akhir: aman untuk digusur.
        steps.add(PlanStep("peek", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, ""))

        val plan = PlannerEntity(
            taskId = "plan_max_921",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(steps)
        )
        val gated = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()

        assertTrue(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(gated))
        assertEquals(PlannerPlanParser.MAX_PLAN_STEPS, gated.size)
        assertEquals(steps.indexOfFirst { it.stepId == "play" } + 1, verifyIndexAfterGate(gated))
    }

    @Test
    fun planAtMaxStepsWithNoDisplaceableStepReturnsUngatedForPlannerToBlock() {
        // Semua langkah setelah anchor adalah interaksi UI non-observasi yang tidak
        // dapat digusur. Tidak ada verifikasi yang dapat disisipkan → kembalikan apa
        // adanya agar planner memblokir (bukan menjalankan tanpa verifikasi).
        val steps = mutableListOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        )
        while (steps.size < PlannerPlanParser.MAX_PLAN_STEPS) {
            steps.add(
                PlanStep(
                    stepId = "ui${steps.size}",
                    description = "Ketuk ${steps.size}",
                    action = ToolRegistry.CLICK_TEXT,
                    target = "target${steps.size}"
                )
            )
        }
        val plan = PlannerEntity(
            taskId = "plan_max_922",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(steps)
        )
        val gated = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(gated))
    }

    @Test
    fun repeatedEnsureFinalObservationStaysIdempotentAtMaxLength() {
        val steps = mutableListOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        )
        while (steps.size < PlannerPlanParser.MAX_PLAN_STEPS - 1) steps.add(fillerStep(steps.size))
        steps.add(PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "", dependencies = listOf(steps.last().stepId)))
        val plan = PlannerEntity(
            taskId = "plan_max_923",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(steps)
        )
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(
            MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        ).parseSteps()
        assertEquals(once.size, twice.size)
        assertEquals(
            1,
            twice.count { it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", true) }
        )
    }

    // === P0 FINAL REMEDIATION: gerbang dependensi pada SETIAP cabang ===
    //
    // Celah yang diperbaiki: cabang "observasi akhir ditulis ulang" dan cabang
    // MAX_PLAN_STEPS dulu mengembalikan rencana lewat jalur serialisasi langsung,
    // melewati gateDependents(). Akibatnya langkah dependen (mis. kirim WhatsApp)
    // bisa berjalan sebelum verifikasi musik. Semua jalur kini lewat
    // finalizeVerification() yang memasang gerbang dependensi.

    private fun verifyStepOf(steps: List<PlanStep>): PlanStep =
        steps.first { it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", true) }

    private fun playStepOf(steps: List<PlanStep>): PlanStep =
        steps.first { it.stepId == "play" }

    /** Membangun rencana "buka -> putar lagu" + langkah lanjutan, dengan id unik. */
    private fun musicPlan(vararg trailing: PlanStep): PlannerEntity = PlannerEntity(
        taskId = "plan_p0",
        userGoal = "Putar lagu Bunga",
        status = PlannerStatus.PLANNED,
        stepsJson = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
            ) + trailing.toList()
        )
    )

    // (6) Langkah dependen menerima dependensi verifikasi (tidak hanya ada di rencana).
    @Test
    fun dependentActionReceivesVerificationDependency() {
        val plan = musicPlan(
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = verifyStepOf(steps).stepId
        val wa = steps.first { it.stepId == "wa" }

        assertTrue("Langkah dependen wajib menunggu verifikasi", verifyId in wa.dependencies)
        assertTrue(playStepOf(steps).stepId in verifyStepOf(steps).dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (7) Langkah mandiri tidak menerima dependensi berlebih.
    @Test
    fun independentActionDoesNotReceiveVerificationDependency() {
        val plan = musicPlan(
            PlanStep("photo", "Ambil foto", ToolRegistry.OPEN_APP, "Kamera")
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = verifyStepOf(steps).stepId
        val photo = steps.first { it.stepId == "photo" }

        assertFalse("Langkah mandiri tidak boleh digerbang", verifyId in photo.dependencies)
        assertTrue(photo.dependencies.isEmpty())
    }

    // (1) Tepat MAX_PLAN_STEPS dengan observasi akhir non-kritis: slot verifikasi
    // direservasi (observasi digusur) dan langkah dependen di depannya WAJIB digerbang.
    @Test
    fun maxStepsRewrittenFinalObservationGatesPrecedingDependentAction() {
        val steps = mutableListOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play"))
        )
        while (steps.size < PlannerPlanParser.MAX_PLAN_STEPS - 1) {
            steps.add(PlanStep("f${steps.size}", "Langkah ${steps.size}", ToolRegistry.OPEN_APP, "app${steps.size}"))
        }
        steps.add(PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "", dependencies = listOf("play")))

        val plan = PlannerEntity(
            taskId = "plan_p0_max_rewrite",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(steps)
        )
        val gated = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()

        assertEquals("Batas langkah tetap terjaga", PlannerPlanParser.MAX_PLAN_STEPS, gated.size)
        val verify = verifyStepOf(gated)
        val wa = gated.first { it.stepId == "wa" }
        assertEquals("Verifikasi disisipkan tepat setelah aksi pemutaran", 2, gated.indexOf(verify))
        assertTrue("Verifikasi bergantung pada aksi pemutaran", playStepOf(gated).stepId in verify.dependencies)
        assertTrue("Langkah dependen wajib digerbang", verify.stepId in wa.dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(gated))
    }

    // (2) Langkah dependen yang terletak sebelum observasi akhir.
    @Test
    fun dependentActionLocatedBeforeFinalObservationIsGated() {
        val plan = musicPlan(
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "", dependencies = listOf("wa"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = verifyStepOf(steps).stepId
        val wa = steps.first { it.stepId == "wa" }

        // Observasi akhir (yang bergantung pada aksi dependen) ditulis ulang menjadi
        // verifikasi; karena "wa" transitif bergantung pada "play", ia harus digerbang.
        assertTrue(verifyId in wa.dependencies)
    }

    // (3) putar musik -> kirim WhatsApp -> observasi akhir.
    @Test
    fun playMusicThenWhatsAppThenObservationGatesWhatsApp() {
        val plan = musicPlan(
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "", dependencies = listOf("wa"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertTrue(verifyStepOf(steps).stepId in steps.first { it.stepId == "wa" }.dependencies)
    }

    // (4) putar musik -> ambil foto -> observasi akhir.
    @Test
    fun playMusicThenTakePhotoThenObservationGatesPhoto() {
        val plan = musicPlan(
            PlanStep("photo", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("play")),
            PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "", dependencies = listOf("photo"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = verifyStepOf(steps).stepId
        val photo = steps.first { it.stepId == "photo" }

        assertTrue(verifyId in photo.dependencies)
        // Verifikasi disisipkan tepat setelah aksi pemutaran, sebelum foto.
        assertTrue(steps.indexOfFirst { it.stepId == "play" } + 1 == steps.indexOf(verifyStepOf(steps)))
    }

    // (5) putar musik -> aksi mandiri -> observasi akhir: aksi mandiri tidak digerbang.
    @Test
    fun playMusicThenIndependentActionThenObservationKeepsIndependentFree() {
        val plan = musicPlan(
            PlanStep("notes", "Buka catatan", ToolRegistry.OPEN_APP, "Notes"),
            PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, "")
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = verifyStepOf(steps).stepId
        val notes = steps.first { it.stepId == "notes" }

        assertFalse(verifyId in notes.dependencies)
    }

    // (8) Langkah verifikasi lama tanpa gerbang dependensi: gerbang harus dipulihkan.
    @Test
    fun preExistingVerificationStepWithoutGateRecoversDependencyGating() {
        val plan = PlannerEntity(
            taskId = "plan_p0_legacy",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    // Verifikasi lama tanpa dependensi (dibuat versi kebijakan sebelumnya).
                    PlanStep("mv", "Verifikasi MediaSession memutar lagu target", ToolRegistry.OBSERVE_SCREEN, "musicPlayback"),
                    PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play"))
                )
            )
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        val wa = steps.first { it.stepId == "wa" }

        assertTrue("Anchor pemutaran harus dipulihkan", playStepOf(steps).stepId in verify.dependencies)
        assertTrue("Langkah dependen harus digerbang walau verifikasi sudah ada", verify.stepId in wa.dependencies)
    }

    // (9) Idempotensi pada panjang maksimum.
    @Test
    fun repeatedEnsureFinalObservationAtMaxLengthIsIdempotent() {
        val steps = mutableListOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        )
        while (steps.size < PlannerPlanParser.MAX_PLAN_STEPS - 1) {
            steps.add(PlanStep("f${steps.size}", "Langkah ${steps.size}", ToolRegistry.OPEN_APP, "app${steps.size}"))
        }
        steps.add(PlanStep("look", "Lihat layar", ToolRegistry.OBSERVE_SCREEN, ""))
        val plan = PlannerEntity(
            taskId = "plan_p0_idem",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(steps)
        )
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(once)

        assertEquals(PlannerPlanParser.MAX_PLAN_STEPS, once.parseSteps().size)
        assertEquals(once.parseSteps().size, twice.parseSteps().size)
        assertEquals(PlannerEntity.serializeSteps(once.parseSteps()), PlannerEntity.serializeSteps(twice.parseSteps()))
        assertEquals(
            1,
            twice.parseSteps().count { it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", true) }
        )
    }

    // (12) Tidak ada slot verifikasi yang aman: rencana dikembalikan tanpa verifikasi
    // agar planner memblokir sebelum langkah dependen berjalan.
    @Test
    fun maxStepsWithoutSafeSlotLeavesPlanForPlannerToBlock() {
        val steps = mutableListOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        )
        while (steps.size < PlannerPlanParser.MAX_PLAN_STEPS) {
            steps.add(
                PlanStep(
                    stepId = "ui${steps.size}",
                    description = "Kirim pesan ${steps.size}",
                    action = ToolRegistry.CLICK_TEXT,
                    target = "target${steps.size}"
                )
            )
        }
        val plan = PlannerEntity(
            taskId = "plan_p0_noslot",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(steps)
        )
        val gated = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(gated))
    }

    // (13) Dependency graph tidak valid: parser menolak dengan aman.
    @Test
    fun invalidDependencyGraphIsRejectedSafely() {
        val dangling = listOf(
            PlanStep("a", "Putar lagu", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("missing"))
        )
        assertFalse(PlannerPlanParser.hasValidStepGraph(dangling))

        val cyclic = listOf(
            PlanStep("a", "Putar lagu", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("b")),
            PlanStep("b", "Lain", ToolRegistry.CLICK_TEXT, "X", dependencies = listOf("a"))
        )
        assertFalse(PlannerPlanParser.hasValidStepGraph(cyclic))
    }

    // ================================================================
    // REMEDIATION FINAL (PR #4): verifikasi lama + pemilihan anchor
    // ================================================================

    private fun legacyVerifyStep(dependencies: List<String> = emptyList()) = PlanStep(
        stepId = "mv",
        description = "Verifikasi MediaSession memutar lagu target",
        action = ToolRegistry.OBSERVE_SCREEN,
        target = "musicPlayback",
        dependencies = dependencies
    )

    private fun legacyPlan(vararg steps: PlanStep) = PlannerEntity(
        taskId = "plan_legacy_final",
        userGoal = "Putar lagu Bunga",
        status = PlannerStatus.PLANNED,
        stepsJson = PlannerEntity.serializeSteps(steps.toList())
    )

    private fun indexOfId(steps: List<PlanStep>, id: String) = steps.indexOfFirst { it.stepId == id }

    // (P0-1) Verifikasi lama SEBELUM aksi dependen: dependen wajib menunggu bukti.
    @Test
    fun legacyVerificationBeforeDependentGatesIt() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep(),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        val wa = steps.first { it.stepId == "wa" }

        assertTrue("Verifikasi harus bergantung pada aksi pemutaran", playStepOf(steps).stepId in verify.dependencies)
        assertTrue("Aksi dependen wajib menunggu verifikasi", verify.stepId in wa.dependencies)
        assertTrue("Verifikasi harus berjalan sebelum aksi dependen", indexOfId(steps, "mv") < indexOfId(steps, "wa"))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P0-2) Verifikasi lama SETELAH aksi dependen: harus dipindah ke depan dependen.
    @Test
    fun legacyVerificationAfterDependentIsRelocatedBeforeIt() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        val wa = steps.first { it.stepId == "wa" }

        assertEquals("Verifikasi dipindah tepat setelah aksi pemutaran", indexOfId(steps, "play") + 1, indexOfId(steps, "mv"))
        assertTrue("Verifikasi berjalan sebelum aksi dependen", indexOfId(steps, "mv") < indexOfId(steps, "wa"))
        assertTrue("Verifikasi bergantung pada aksi pemutaran", playStepOf(steps).stepId in verify.dependencies)
        assertTrue("Aksi dependen digerbang", verify.stepId in wa.dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P0-3) Verifikasi lama setelah BEBERAPA aksi dependen.
    @Test
    fun legacyVerificationAfterMultipleDependentsRelocatesAndGatesAll() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa1", "Kirim pesan 1", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            PlanStep("wa2", "Kirim pesan 2", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("wa1")),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals(indexOfId(steps, "play") + 1, indexOfId(steps, "mv"))
        assertTrue("Dependen langsung digerbang", verify.stepId in steps.first { it.stepId == "wa1" }.dependencies)
        assertTrue("Dependen transitif digerbang", verify.stepId in steps.first { it.stepId == "wa2" }.dependencies)
        assertTrue(indexOfId(steps, "mv") < indexOfId(steps, "wa1"))
        assertTrue(indexOfId(steps, "mv") < indexOfId(steps, "wa2"))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P0-4) Resume/replan dengan urutan lama yang sama tetap idempoten dan benar.
    @Test
    fun resumeWithSameLegacyOrderingIsIdempotent() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            legacyVerifyStep()
        )
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(once)

        assertEquals(
            "Replan/resume tidak mengubah hasil",
            PlannerEntity.serializeSteps(once.parseSteps()),
            PlannerEntity.serializeSteps(twice.parseSteps())
        )
        assertEquals(
            1,
            twice.parseSteps().count { it.action == ToolRegistry.OBSERVE_SCREEN && it.target.equals("musicPlayback", true) }
        )
        val steps = twice.parseSteps()
        val verify = verifyStepOf(steps)
        assertTrue(verify.stepId in steps.first { it.stepId == "wa" }.dependencies)
    }

    // (P0-5) Aksi mandiri tetap bebas walau verifikasi lama dipindah.
    @Test
    fun legacyRecoveryKeepsIndependentActionUngated() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("notes", "Buka catatan", ToolRegistry.OPEN_APP, "Notes"),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        val notes = steps.first { it.stepId == "notes" }

        assertFalse("Aksi mandiri tidak boleh digerbang", verify.stepId in notes.dependencies)
        assertTrue("Aksi dependen tetap digerbang", verify.stepId in steps.first { it.stepId == "wa" }.dependencies)
    }

    // (P0-6) Verifikasi yang GAGAL/TIDAK PASTI tidak pernah berstatus SUCCEEDED,
    // sehingga langkah dependen tidak dapat dilepas.
    @Test
    fun unprovenVerificationNeverSucceedsSoDependentsStayBlocked() {
        val failed = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.NotPlaying),
            before = PlaybackState.NotPlaying,
            expectedTitle = "Bunga"
        )
        val unavailable = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Unavailable),
            before = PlaybackState.NotPlaying,
            expectedTitle = "Bunga"
        )
        val alreadyPlaying = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga")),
            before = PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga"),
            expectedTitle = "Bunga"
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, failed.status)
        assertEquals(ActionStatus.RESULT_UNKNOWN, unavailable.status)
        assertEquals(ActionStatus.RESULT_UNKNOWN, alreadyPlaying.status)
    }

    // (P0-7) Pemulihan berulang tetap idempoten (tidak menggandakan atau menggeser lagi).
    @Test
    fun repeatedLegacyRecoveryIsIdempotent() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            legacyVerifyStep()
        )
        var current = plan
        repeat(3) { current = MediaPlaybackVerificationPolicy.ensureFinalObservation(current) }
        val steps = current.parseSteps()

        assertEquals(indexOfId(steps, "play") + 1, indexOfId(steps, "mv"))
        assertEquals(1, steps.count { isVerify(it) })
        assertTrue(verifyStepOf(steps).stepId in steps.first { it.stepId == "wa" }.dependencies)
    }

    // (P0-8) Verifikasi lama tanpa aksi pemutaran yang andal: jangan dilekatkan ke
    // aksi tak berkaitan; buang agar planner memblokir.
    @Test
    fun legacyVerificationWithoutReliableAnchorIsRemovedForPlannerToBlock() {
        val plan = legacyPlan(
            PlanStep("a", "Ketuk sesuatu", ToolRegistry.CLICK_TEXT, "X"),
            PlanStep("b", "Ketuk lain", ToolRegistry.TAP_AT, "Y"),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()

        assertFalse("Tidak boleh menyisakan verifikasi tanpa anchor andal", MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P1-9) Tidak ada aksi pemutaran dan tidak ada observasi akhir: tidak ada anchor
    // yang dapat diandalkan, jadi fail closed (planner memblokir).
    @Test
    fun noPlaybackActionFailsClosedWithoutVerification() {
        val plan = legacyPlan(
            PlanStep("a", "Buka aplikasi", ToolRegistry.OPEN_APP, "SomeApp"),
            PlanStep("b", "Buka tautan", ToolRegistry.OPEN_URI, "https://example.com")
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
    }

    // (P1-10) Hanya interaksi UI generik (tanpa penanda pemutaran): fail closed.
    @Test
    fun onlyGenericUiInteractionsFailClosed() {
        val plan = legacyPlan(
            PlanStep("a", "Ketuk tombol", ToolRegistry.CLICK_TEXT, "Lanjut"),
            PlanStep("b", "Geser daftar", ToolRegistry.SWIPE, "atas"),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
    }

    // (P1-11) Aksi kamera mengikuti aksi musik: anchor tetap aksi musik.
    @Test
    fun cameraActionAfterMusicKeepsMusicAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals("Verifikasi mengikuti aksi musik, bukan rana kamera", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertFalse(steps.first { it.stepId == "shutter" }.stepId in verify.dependencies)
    }

    // (P1-12) Banyak aksi UI tak berkaitan setelah musik: anchor tetap aksi musik.
    @Test
    fun multipleUnrelatedUiAfterMusicKeepMusicAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("nav1", "Buka pengaturan", ToolRegistry.CLICK_TEXT, "Pengaturan"),
            PlanStep("nav2", "Ketuk opsi", ToolRegistry.TAP_AT, "Opsi"),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals(indexOfId(steps, "play") + 1, indexOfId(steps, "mv"))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
    }

    // (P1-13) Anchor pemutaran yang valid dipertahankan saat pemulihan.
    @Test
    fun validPlaybackAnchorIsPreservedThroughRecovery() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep(dependencies = listOf("play")),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals(indexOfId(steps, "play") + 1, indexOfId(steps, "mv"))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertTrue(verify.stepId in steps.first { it.stepId == "wa" }.dependencies)
    }

    private fun isVerify(step: PlanStep) =
        step.action == ToolRegistry.OBSERVE_SCREEN && step.target.equals("musicPlayback", ignoreCase = true)

    // ================================================================
    // P1 REMEDIATION: anchor tidak boleh memilih aksi pesan/kamera/setelan
    // ================================================================

    // (P1-3a) Deskripsi aksi WhatsApp memuat kata "lagu": jangan jadikan anchor.
    @Test
    fun messageSendDescribingSongIsNotPlaybackAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Send", dependencies = listOf("wa"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals("Anchor tetap aksi pemutaran, bukan pengiriman pesan", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertFalse("Verifikasi tidak boleh bergantung pada aksi pesan", "send" in verify.dependencies)
    }

    // (P1-3b) typeText berisi "dengarkan lagu ini" di aksi pesan: bukan anchor.
    @Test
    fun typeTextMessageContainingSongWordsIsNotAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            PlanStep("type", "Ketik pesan", ToolRegistry.TYPE_TEXT, "dengarkan lagu ini", dependencies = listOf("wa"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
    }

    // (P1-3c) Aksi kamera setelah musik: anchor tetap aksi musik (tidak boleh kamera).
    @Test
    fun cameraActionIsNeverPlaybackAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("cam", "Buka kamera", ToolRegistry.OPEN_APP, "Kamera"),
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("cam"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertFalse("Anchor bukan rana kamera", "shutter" in verify.dependencies)
    }

    // (P1-3d) Verifikasi lama yang salah tempat SETELAH aksi pesan harus dipulihkan
    // ke aksi pemutaran, bukan tetap menempel pada pesan.
    @Test
    fun legacyVerifyAfterMessageSendRelocatesToPlaybackNotMessage() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Send"),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals("Verifikasi dipindah ke setelah aksi pemutaran", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertFalse("Verifikasi tidak boleh bergantung pada aksi pesan", "send" in verify.dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P1-4a) Rencana legacy kosong: tidak boleh crash.
    @Test
    fun emptyLegacyPlanDoesNotCrash() {
        val plan = PlannerEntity(
            taskId = "plan_empty_legacy",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = "[]"
        )
        val result = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        assertTrue(result.parseSteps().isEmpty())
    }

    // (P1-4b) Verifikasi lama TANPA aksi pemutaran yang andal: dibuang, bukan crash
    // dan bukan dilekatkan ke aksi tak berkaitan.
    @Test
    fun legacyVerificationWithoutAnchorIsRemovedNotCrashed() {
        val plan = legacyPlan(
            PlanStep("a", "Ketuk X", ToolRegistry.CLICK_TEXT, "X"),
            PlanStep("b", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim"),
            legacyVerifyStep()
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P1-4b2) Rencana legacy yang HANYA berisi langkah verifikasi: tidak boleh crash
    // dan langkah verifikasi dibuang (tidak ada anchor).
    @Test
    fun legacyPlanWithOnlyVerificationStepDoesNotCrash() {
        val plan = legacyPlan(legacyVerifyStep())
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
    }

    // (P1-4b3) Pemulihan dobel (resume lalu replan): tetap idempoten, satu verifikasi.
    @Test
    fun duplicateRecoveryCallsRemainIdempotent() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep()
        )
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(once)
        val steps = twice.parseSteps()
        assertEquals("Pemulihan berulang tidak menggandakan verifikasi", 1, steps.count { isVerify(it) })
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verifyStepOf(steps)))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P1-4c) Relokasi dengan indeks yang benar saat verifikasi berada SEBELUM anchor:
    // tidak ada IndexOutOfBounds dan verifikasi berakhir tepat setelah anchor.
    @Test
    fun legacyVerificationBeforeAnchorRelocatesWithoutStaleIndex() {
        val plan = legacyPlan(
            legacyVerifyStep(), // verifikasi paling depan, sebelum aksi pemutaran
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals("Verifikasi harus tepat setelah aksi pemutaran", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertTrue("Aksi dependen wajib menunggu verifikasi", verify.stepId in steps.first { it.stepId == "wa" }.dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P1-4d) Verifikasi di TENGAH antara anchor dan aksi dependen: tetap tepat setelah anchor.
    @Test
    fun legacyVerificationBetweenAnchorAndDependentStaysAfterAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep(),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verifyStepOf(steps)))
        assertTrue(verifyStepOf(steps).stepId in steps.first { it.stepId == "wa" }.dependencies)
    }

    // ================================================================
    // P1 SAFETY: anchor lama yang dideklarasikan harus DIVALIDASI
    // ================================================================

    // (P1-2a) Verifikasi lama dengan dependencies=[sendStepId]: anchor pesan ditolak,
    // verifikasi dipulihkan ke aksi pemutaran.
    @Test
    fun legacyDeclaredAnchorPointingToSendIsRejectedAndRecovered() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
            PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Send", dependencies = listOf("wa")),
            legacyVerifyStep(dependencies = listOf("send"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals("Anchor harus aksi pemutaran, bukan pengiriman pesan", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertFalse("Verifikasi tidak boleh bergantung pada aksi pesan", "send" in verify.dependencies)
    }

    // (P1-2b) dependencies=[typeTextStepId]: anchor typeText ditolak.
    @Test
    fun legacyDeclaredAnchorPointingToTypeTextIsRejected() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("type", "Ketik sesuatu", ToolRegistry.TYPE_TEXT, "halo"),
            legacyVerifyStep(dependencies = listOf("type"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertFalse("Anchor typeText ditolak", "type" in verify.dependencies)
    }

    // (P1-2c) dependencies=[scrollStepId]: anchor scroll ditolak.
    @Test
    fun legacyDeclaredAnchorPointingToScrollIsRejected() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("scroll", "Geser daftar", ToolRegistry.SCROLL, "down"),
            legacyVerifyStep(dependencies = listOf("scroll"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertFalse("Anchor scroll ditolak", "scroll" in verify.dependencies)
    }

    // (P1-2d) Anchor pemutaran yang sah dipertahankan.
    @Test
    fun legacyValidPlaybackDependencyIsAccepted() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep(dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verifyStepOf(steps)))
    }

    // (P1-2e) Anchor lama tidak valid setelah perpindahan aplikasi: dependensi lama
    // yang menunjuk aksi di aplikasi lain ditolak dan dipulihkan ke pemutaran.
    @Test
    fun legacyDeclaredAnchorInvalidAfterApplicationSwitchIsRejected() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("cam", "Buka Kamera", ToolRegistry.OPEN_APP, "Kamera"),
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("cam")),
            legacyVerifyStep(dependencies = listOf("shutter"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals("Anchor tetap aksi pemutaran", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertFalse("Anchor kamera ditolak", "shutter" in verify.dependencies)
    }

    // (P1-2f) Resume/replan berulang tidak mempertahankan anchor lama yang tidak valid.
    @Test
    fun repeatedResumeDoesNotPreserveInvalidAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("wa", "Kirim pesan WhatsApp", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("play")),
            legacyVerifyStep(dependencies = listOf("wa"))
        )
        var current = plan
        repeat(3) { current = MediaPlaybackVerificationPolicy.ensureFinalObservation(current) }
        val steps = current.parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertFalse("Anchor lama yang tidak valid tidak boleh dipertahankan", "wa" in verify.dependencies)
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
        assertEquals(1, steps.count { isVerify(it) })
    }

    // (P1-2g) Verifikasi lama ganda: tetap satu verifikasi dan satu anchor yang benar.
    @Test
    fun duplicateLegacyVerificationMarkersCollapseToSingleAnchor() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep(),
            legacyVerifyStep(dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertEquals("Hanya boleh ada satu verifikasi", 1, steps.count { isVerify(it) })
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verifyStepOf(steps)))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P1-2h) Anchor lama menunjuk langkah yang tidak ada (id hilang): ditolak dan
    // dipulihkan ke aksi pemutaran yang sah; dependensi hantu dibuang.
    @Test
    fun legacyDeclaredAnchorWithMissingIdIsRejectedAndRecovered() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep(dependencies = listOf("does_not_exist"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertFalse("Dependensi hantu dibuang", "does_not_exist" in verify.dependencies)
        assertTrue(playStepOf(steps).stepId in verify.dependencies)
    }

    // (P1-2i) Anchor lama tidak valid DAN tidak ada aksi pemutaran yang andal:
    // verifikasi dibuang (fail closed) dan graf tetap valid.
    @Test
    fun legacyDeclaredAnchorWithNoReliableAnchorFailsClosed() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Notes", ToolRegistry.OPEN_APP, "Notes"),
            PlanStep("type", "Ketik catatan", ToolRegistry.TYPE_TEXT, "halo"),
            legacyVerifyStep(dependencies = listOf("does_not_exist"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // ================================================================
    // P1 A1-1 (level kebijakan): anchor tidak boleh menyeberang batas aplikasi
    // ================================================================

    // Rencana: Musicolet → pilih Bunga → WhatsApp (deskripsi memuat "lagu").
    // Anchor WAJIB aksi pemutaran di Musicolet, bukan aksi pesan di WhatsApp.
    private fun planAcrossWhatsAppBoundary(verifyDeps: List<String> = listOf("play")) = legacyPlan(
        PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
        PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
        PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
        PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("wa", "play")),
        legacyVerifyStep(dependencies = verifyDeps)
    )

    @Test
    fun anchorNeverCrossesIntoMessagingSegment() {
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(planAcrossWhatsAppBoundary()).parseSteps()
        val verify = verifyStepOf(steps)
        assertEquals("Anchor tetap aksi pemutaran", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue("Anchor pemutaran terpasang", "play" in verify.dependencies)
        assertFalse("Aksi pesan tidak boleh menjadi anchor", "send" in verify.dependencies)
        assertTrue("Pesan bergantung pada verifikasi", verify.stepId in steps.first { it.stepId == "send" }.dependencies)
    }

    @Test
    fun anchorNeverCrossesIntoCameraSegment() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("cam", "Buka Kamera", ToolRegistry.OPEN_APP, "Kamera"),
            PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("cam"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verifyStepOf(steps)))
    }

    @Test
    fun anchorNeverCrossesIntoGenericContinueInAnotherApp() {
        // Parafrasa tanpa kata "putar/lagu" dan tanpa kecocokan judul: satu-satunya
        // cara memilih anchor dengan benar adalah menghormati batas segmen aplikasi.
        // Fallback lama (interaksi terakhir setelah membuka pemutar) akan salah
        // memilih "Lanjut" di aplikasi lain.
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Ketuk item pertama", ToolRegistry.CLICK_TEXT, "Item", dependencies = listOf("open")),
            PlanStep("other", "Buka SomeApp", ToolRegistry.OPEN_APP, "SomeApp"),
            PlanStep("cont", "Ketuk Lanjut", ToolRegistry.CLICK_TEXT, "Lanjut", dependencies = listOf("other"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertEquals("Anchor harus interaksi di dalam pemutar", indexOfId(steps, "play") + 1, steps.indexOf(verifyStepOf(steps)))
    }

    @Test
    fun multiplePlayerSegmentsFailClosed() {
        // Dua aplikasi pemutar dibuka: pemutar mana yang dimaksud tidak pasti ->
        // tidak ada verifikasi yang dapat dijamin (fail closed), bukan menebak.
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("spotify", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
            PlanStep("play2", "Putar lagu lain", ToolRegistry.CLICK_TEXT, "Lagu Lain", dependencies = listOf("spotify"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        assertFalse(MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
    }

    // ================================================================
    // FOCUSED REMEDIATION (PR #4): validasi anchor lama harus memakai
    // aturan pemilihan yang SAMA KETAT dengan resolusi anchor baru
    // ================================================================

    // (R-1) Dua segmen pemutar + verifikasi lama yang mendeklarasikan anchor "play":
    // resolver ketat mengembalikan null (ambigu), sehingga anchor lama harus DITOLAK
    // dan verifikasi dibuang (fail closed) — bukan dipercaya hanya karena "play"
    // adalah interaksi pemutaran di dalam segmen pemutar.
    @Test
    fun legacyDeclaredAnchorWithTwoPlayerSegmentsIsRejected() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("spotify", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
            PlanStep("play2", "Putar lagu lain", ToolRegistry.CLICK_TEXT, "Lagu Lain", dependencies = listOf("spotify")),
            legacyVerifyStep(dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()

        assertFalse(
            "Anchor lama tidak boleh lolos saat ada dua segmen pemutar (ambigu)",
            MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps)
        )
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (R-2) Satu segmen pemutar, tetapi verifikasi lama menunjuk klik generik yang
    // BUKAN anchor terpilih resolver (resolver memilih "play"). Anchor salah itu
    // harus ditolak dan dihitung ulang ke anchor unik yang benar.
    @Test
    fun legacyWrongClickInsideSinglePlayerSegmentIsRejectedAndRecomputed() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("search", "Cari lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("search")),
            legacyVerifyStep(dependencies = listOf("search"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals("Verifikasi harus mengikuti anchor unik yang dipilih resolver", indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertTrue("Anchor dihitung ulang ke aksi pemutaran unik", "play" in verify.dependencies)
        assertFalse("Klik generik yang bukan anchor terpilih ditolak", "search" in verify.dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (R-3) Verifikasi lama yang mendeklarasikan anchor unik yang benar tetap sah
    // dan tidak diubah.
    @Test
    fun legacyDeclaredAnchorMatchingUniqueResolverAnchorIsAccepted() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            legacyVerifyStep(dependencies = listOf("play"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertEquals(indexOfId(steps, "play") + 1, steps.indexOf(verify))
        assertEquals("Anchor unik yang benar dipertahankan", listOf("play"), verify.dependencies)
    }

    // (R-4) Resume/replan berulang tidak pernah memulihkan anchor lama yang tidak valid
    // pada rencana ambigu: verifikasi tetap tidak ada di setiap iterasi.
    @Test
    fun legacyTwoPlayerSegmentPlanStaysFailClosedAcrossRepeatedRecovery() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("spotify", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
            PlanStep("play2", "Putar lagu lain", ToolRegistry.CLICK_TEXT, "Lagu Lain", dependencies = listOf("spotify")),
            legacyVerifyStep(dependencies = listOf("play"))
        )
        var current = plan
        repeat(3) {
            current = MediaPlaybackVerificationPolicy.ensureFinalObservation(current)
            assertFalse(
                "Iterasi ke-${it + 1}: anchor lama yang ambigu tidak boleh dipulihkan",
                MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(current.parseSteps())
            )
        }
    }

    // (R-5) Aksi mandiri tetap bebas ketika anchor lama yang salah ditolak dan
    // dihitung ulang.
    @Test
    fun legacyWrongClickRecomputationKeepsIndependentActionUngated() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("search", "Cari lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("search")),
            PlanStep("independent", "Buka Pengaturan", ToolRegistry.OPEN_APP, "Settings"),
            legacyVerifyStep(dependencies = listOf("search"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        val independent = steps.first { it.stepId == "independent" }

        assertFalse("Aksi mandiri tidak boleh digerbang", verify.stepId in independent.dependencies)
    }

    // ================================================================
    // P1-1 (audit Mistral): package verifikasi berasal dari target pemutar
    // yang benar-benar di-resolve, bukan Musicolet yang di-hardcode.
    // ================================================================

    private fun sessionEvidence(pkg: String, title: String) = ActionResult(
        ActionStatus.SUCCEEDED,
        "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(
            MusicPlaybackEvidence.PlaybackState.Playing(pkg, title)
        )
    )

    @Test
    fun resolvedSpotifyTargetVerifiesSpotifySession() {
        val verified = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            sessionEvidence("com.spotify.music", "Bunga"),
            before = idle(spotify),
            expectedTitle = "Bunga",
            expectedPackage = "com.spotify.music"
        )
        assertEquals(ActionStatus.SUCCEEDED, verified.status)
    }

    @Test
    fun sessionFromAnotherAppIsRejectedForResolvedTarget() {
        val rejected = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            sessionEvidence(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga"),
            before = MusicPlaybackEvidence.PlaybackState.NotPlaying,
            expectedTitle = "Bunga",
            expectedPackage = "com.spotify.music"
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, rejected.status)
        assertTrue(rejected.message.contains("aplikasi lain"))
    }

    @Test
    fun unresolvedPlayerTargetFailsClosedInsteadOfFalseSuccess() {
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            sessionEvidence(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga"),
            before = MusicPlaybackEvidence.PlaybackState.NotPlaying,
            expectedTitle = "Bunga",
            expectedPackage = null
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("tidak dapat dipastikan"))
    }

    @Test
    fun musicoletTargetStillVerifiesAfterRemovingHardcode() {
        val verified = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            sessionEvidence(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga"),
            before = idle(musicolet),
            expectedTitle = "Bunga",
            expectedPackage = MusicPlaybackEvidence.MUSICOLET_PACKAGE
        )
        assertEquals(ActionStatus.SUCCEEDED, verified.status)
    }

    // Unique player target resolution drives the expected package for a plan.
    @Test
    fun uniquePlayerTargetResolvesFromPlanOpenStep() {
        val steps = legacyPlan(
            PlanStep("open", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        ).parseSteps()
        assertEquals("Spotify", MusicPlaybackIntent.resolveUniquePlayerTarget(steps))
    }

    @Test
    fun ambiguousPlayerTargetsResolveToNullForFailClosed() {
        val steps = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("spotify", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
            PlanStep("play2", "Putar lagu lain", ToolRegistry.CLICK_TEXT, "Lagu Lain", dependencies = listOf("spotify"))
        ).parseSteps()
        assertNull(MusicPlaybackIntent.resolveUniquePlayerTarget(steps))
    }

    // ================================================================
    // N1 (audit): integritas identitas baseline. Baseline dari pemutar lain
    // (atau tanpa identitas) TIDAK boleh memverifikasi target.
    // ================================================================

    @Test
    fun baselineWithoutPackageIdentityIsNotPlaybackProof() {
        // Baseline tanpa identitas (NotPlaying polos) tidak dapat dipastikan terikat
        // pada target yang sama -> tidak boleh menjadi bukti sukses.
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(musicolet, "Bunga")),
            before = PlaybackState.NotPlaying,
            expectedTitle = "Bunga",
            expectedPackage = musicolet
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("Baseline"))
    }

    @Test
    fun baselineFromAnotherPlayerIsNotPlaybackProof() {
        // Baseline milik Spotify dipakai untuk memverifikasi target Musicolet:
        // baseline dari aplikasi lain tidak membuktikan apa pun.
        val guarded = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(musicolet, "Bunga")),
            before = PlaybackState.Playing(spotify, "Lagu Lain"),
            expectedTitle = "Bunga",
            expectedPackage = musicolet
        )
        assertEquals(ActionStatus.RESULT_UNKNOWN, guarded.status)
        assertTrue(guarded.message.contains("Baseline"))
    }

    @Test
    fun baselineMatchingTargetIdentityVerifies() {
        val verified = MediaPlaybackVerificationPolicy.verifyObservation(
            "Putar lagu Bunga",
            ToolRegistry.OBSERVE_SCREEN,
            "musicPlayback",
            evidence(PlaybackState.Playing(musicolet, "Bunga")),
            before = idle(musicolet),
            expectedTitle = "Bunga",
            expectedPackage = musicolet
        )
        assertEquals(ActionStatus.SUCCEEDED, verified.status)
    }

    // ================================================================
    // N4 ORDERING-GATE REMEDIATION: gerbang TIDAK boleh bergantung pada
    // posisi array. Konsumen pemutaran yang semula berada SEBELUM anchor
    // harus tetap digerbang dan diurutkan ulang setelah verifikasi.
    // ================================================================

    private fun planWithConsumerBeforeAnchor(goal: String, consumerDesc: String) = PlannerEntity(
        taskId = "plan_order_gap",
        userGoal = goal,
        status = PlannerStatus.PLANNED,
        stepsJson = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
                PlanStep("send", consumerDesc, ToolRegistry.CLICK_TEXT, "Opsi", dependencies = listOf("wa")),
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
            )
        )
    )

    // Bentuk kontrol: payload dikirim setelah anchor, sehingga verifier disisipkan
    // sebelum langkah kirim. Posisi setelah verifier tidak boleh otomatis berarti dependen.
    private fun planWithConsumerAfterAnchor(goal: String, consumerDesc: String) = PlannerEntity(
        taskId = "plan_after_verify",
        userGoal = goal,
        status = PlannerStatus.PLANNED,
        stepsJson = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
                PlanStep("send", consumerDesc, ToolRegistry.CLICK_TEXT, "Opsi", dependencies = listOf("wa"))
            )
        )
    )

    @Test
    fun playbackConsumerOrderedBeforeAnchorIsStillGatedAndReordered() {
        val plan = planWithConsumerBeforeAnchor("Play song Bunga, then send it to Ali", "Kirim lagu Bunga ke Ali")
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        val send = steps.first { it.stepId == "send" }

        assertTrue("Konsumen sebelum anchor WAJIB digerbang verifikasi", verify.stepId in send.dependencies)
        assertTrue("Verifikasi harus mendahului konsumen dalam urutan array", steps.indexOf(verify) < steps.indexOf(send))
        assertTrue("Verifikasi harus tetap setelah aksi pemutaran", steps.indexOf(verify) > indexOfId(steps, "play"))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    @Test
    fun independentMessagingBeforeAnchorIsNotGatedAndKeepsUserOrder() {
        // "Send a message to Ali, then play song Bunga": pesan TIDAK mengonsumsi hasil
        // pemutaran, jadi urutan yang diminta pengguna harus dipertahankan.
        val plan = planWithConsumerBeforeAnchor("Send a message to Ali, then play song Bunga", "Kirim pesan ke Ali")
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)
        val send = steps.first { it.stepId == "send" }

        assertFalse("Perintah pesan mandiri TIDAK boleh digerbang musik", verify.stepId in send.dependencies)
        assertTrue("Pesan mandiri tetap sebelum pemutaran sesuai permintaan pengguna", steps.indexOf(send) < steps.indexOf(verify))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    @Test
    fun independentCameraBeforeAnchorStaysIndependent() {
        val plan = PlannerEntity(
            taskId = "plan_cam_before",
            userGoal = "Play song Bunga, then take a photo",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("cam", "Buka Kamera", ToolRegistry.OPEN_APP, "Kamera"),
                    PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", dependencies = listOf("cam")),
                    PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
                )
            )
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verify = verifyStepOf(steps)

        assertFalse("Cabang kamera mandiri tidak boleh digerbang", verify.stepId in steps.first { it.stepId == "shutter" }.dependencies)
        assertFalse("Buka kamera mandiri tidak boleh digerbang", verify.stepId in steps.first { it.stepId == "cam" }.dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    @Test
    fun repeatedPolicyApplicationOnPreAnchorConsumerIsIdempotent() {
        val plan = planWithConsumerBeforeAnchor("Play song Bunga, then send it to Ali", "Kirim lagu Bunga ke Ali")
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(once)

        assertEquals("Graf idempoten", once.parseSteps().map { it.stepId }, twice.parseSteps().map { it.stepId })
        assertEquals(
            "Dependensi idempoten",
            once.parseSteps().map { it.dependencies },
            twice.parseSteps().map { it.dependencies }
        )
        assertEquals(1, twice.parseSteps().count { MediaPlaybackVerificationPolicy.isMusicVerificationStep(it) })
        val verify = verifyStepOf(twice.parseSteps())
        assertTrue(verify.stepId in twice.parseSteps().first { it.stepId == "send" }.dependencies)
    }

    // ================================================================
    // CRITICAL REMEDIATION (PR #4, policy): hubungan producer-consumer
    // yang andal (P1-A), siklus gagal-tertutup (P1-B), prasyarat internal
    // pemutar (P1-C), anti-over-gating (P2-A), dan konteks aplikasi (P2-B).
    // ================================================================

    private fun gateOf(plan: PlannerEntity): List<PlanStep> =
        MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()

    private fun verifyIdOf(steps: List<PlanStep>): String = verifyStepOf(steps).stepId

    private fun assertGatedOnVerify(steps: List<PlanStep>, consumerId: String, why: String) {
        val consumer = steps.first { it.stepId == consumerId }
        assertTrue(why, verifyIdOf(steps) in consumer.dependencies)
    }

    // (P1-A) Rujukan artifak eksplisit lewat anafora / penunjuk harus digerbang,
    // bahkan ketika konsumen muncul SEBELUM anchor pemutaran.
    @Test
    fun anaphoraConsumerBeforeAnchorIsGated() {
        val cases = listOf(
            "Play song Bunga, then send it to Ali." to "Kirim itu ke Ali",
            "Putar lagu Bunga lalu kirimkan hasilnya ke Ali." to "Kirimkan hasilnya ke Ali",
            "Play Bunga, then share that track." to "Bagikan lagu itu ke Ali",
            "Putar lagu Bunga, kemudian bagikan lagu tersebut." to "Bagikan lagu tersebut ke Ali"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertGatedOnVerify(steps, "send", "Konsumen '$consumer' harus digerbang pada bukti ($goal)")
            assertTrue("Verifikasi harus mendahului konsumen '$consumer'", steps.indexOf(verifyStepOf(steps)) < steps.indexOf(steps.first { it.stepId == "send" }))
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (P2-A) Rujukan topik/muatan mandiri TIDAK boleh digerbang: sistem tidak boleh
    // menyamakan setiap pesan yang menyebut musik dengan konsumen pemutaran.
    @Test
    fun independentPayloadConsumersAreNotGated() {
        val cases = listOf(
            "Putar lagu Bunga lalu kirim lokasi rapat ke Ali" to "Kirim lokasi rapat ke Ali",
            "Kirim pesan tentang musik ke Ali, lalu putar lagu Bunga" to "Kirim pesan tentang musik ke Ali",
            "Putar lagu Bunga lalu bagikan artikel tentang podcast" to "Bagikan artikel tentang podcast",
            "Putar lagu Bunga lalu kirim informasi tentang audio" to "Kirim informasi tentang audio"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertTrue("Verifikasi harus ada untuk tujuan '$goal'", MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
            val send = steps.first { it.stepId == "send" }
            assertFalse("Konsumen mandiri '$consumer' TIDAK boleh digerbang ($goal)", verifyIdOf(steps) in send.dependencies)
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (R1) Kata kerja pelaporan ("beri tahu", "tell", "inform") adalah transfer: pesan yang
    // melaporkan status pemutaran harus menunggu bukti, bukan dikirim lebih dulu.
    @Test
    fun reportVerbConsumersAreGatedOnVerification() {
        val cases = listOf(
            "Putar lagu Bunga lalu beri tahu Ali bahwa musik sedang diputar" to "Beri tahu Ali bahwa musik sedang diputar",
            "Putar lagu Bunga lalu beritahu Ali bahwa lagunya sedang diputar" to "Beritahu Ali bahwa lagu sedang diputar",
            "Putar lagu Bunga lalu kabari Ali bahwa musik sedang diputar" to "Kabari Ali bahwa musik sedang diputar",
            "Putar lagu Bunga lalu lapor ke Ali bahwa lagu sedang diputar" to "Lapor ke Ali bahwa lagu sedang diputar",
            "Play song Bunga, then tell Ali that the music is playing" to "Tell Ali that the music is playing",
            "Play song Bunga, then inform Ali that the song is playing" to "Inform Ali that the song is playing",
            "Play song Bunga, then report to Ali that the track is playing" to "Report to Ali that the track is playing"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertTrue("Verifikasi harus ada untuk tujuan '$goal'", MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
            assertGatedOnVerify(steps, "send", "Pelapor '$consumer' harus digerbang pada bukti ($goal)")
            assertTrue("Verifikasi harus mendahului pelapor '$consumer'", steps.indexOf(verifyStepOf(steps)) < steps.indexOf(steps.first { it.stepId == "send" }))
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (R2) "Kirim pesan itu ke Ali": "itu" merujuk pada PESAN, bukan artifak pemutaran,
    // jadi aksi ini mandiri dan urutannya tidak boleh dibalik. Ia harus tetap tidak
    // digerbang meski berada sebelum anchor.
    @Test
    fun genericMessageAnaphoraIsNotTreatedAsPlaybackConsumer() {
        val cases = listOf(
            "Play song Bunga, then send the message to Ali" to "Kirim pesan itu ke Ali",
            "Send the message to Ali, then play song Bunga" to "Kirim pesan itu ke Ali"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertTrue("Verifikasi harus ada untuk tujuan '$goal'", MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
            val send = steps.first { it.stepId == "send" }
            assertFalse("Pesan generik '$consumer' TIDAK boleh digerbang ($goal)", verifyIdOf(steps) in send.dependencies)
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (R1/R2) Muatan pesan yang MENGKLAIM status pemutaran ("bahwa itu sedang diputar",
    // "saying it's playing") adalah konsumen pemutaran walau mengandung kata objek pesan
    // ("pesan"/"text"). Kata objek pesan tidak otomatis membuat aksi menjadi mandiri.
    @Test
    fun playbackStatusMessagePayloadIsGatedDespiteMessageNoun() {
        val cases = listOf(
            "Putar lagu Bunga, lalu kirim pesan ke Ali bahwa itu sedang diputar." to "Kirim pesan ke Ali bahwa itu sedang diputar",
            "Putar lagu Bunga, lalu beri tahu Ali bahwa musik sedang diputar." to "Beri tahu Ali bahwa musik sedang diputar",
            "Play song Bunga, then send Ali a text saying it's playing." to "Send Ali a text saying it's playing",
            "Play song Bunga, then tell Ali that it is playing." to "Tell Ali that it is playing",
            "Putar lagu Bunga, lalu kirim pesan kepada Ali bahwa lagu tersebut sedang diputar." to "Kirim pesan kepada Ali bahwa lagu tersebut sedang diputar",
            "Putar lagu Bunga, lalu kirim pesan ke Ali bahwa lagunya masih diputar." to "Kirim pesan ke Ali bahwa lagunya masih diputar"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertTrue("Verifikasi harus ada untuk tujuan '$goal'", MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
            assertGatedOnVerify(steps, "send", "Klaim status '$consumer' harus digerbang pada bukti ($goal)")
            assertTrue("Verifikasi harus mendahului klaim status '$consumer'", steps.indexOf(verifyStepOf(steps)) < steps.indexOf(steps.first { it.stepId == "send" }))
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (R2) Pesan generik / muatan mandiri tetap mandiri walau ada kata objek pesan, dan
    // tidak boleh digerbang hanya karena tugas lain memutar musik.
    @Test
    fun independentMessagesWithMessageNounAreNotGated() {
        val cases = listOf(
            "Play song Bunga, then send that message to Ali" to "Kirim pesan itu ke Ali",
            "Send that message to Ali, then play song Bunga" to "Kirim pesan itu ke Ali",
            "Play song Bunga, then send Ali a text about the meeting" to "Send Ali a text about the meeting",
            "Putar lagu Bunga lalu kirim pesan tentang rapat ke Ali" to "Kirim pesan tentang rapat ke Ali",
            "Putar lagu Bunga lalu kirim lokasi rapat ke Ali" to "Kirim lokasi rapat ke Ali"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertTrue("Verifikasi harus ada untuk tujuan '$goal'", MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(steps))
            val send = steps.first { it.stepId == "send" }
            assertFalse("Pesan mandiri '$consumer' TIDAK boleh digerbang ($goal)", verifyIdOf(steps) in send.dependencies)
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (R3) Anti-over-gating: anafora yang merujuk PESAN lain (bukan artifak pemutaran)
    // TIDAK boleh membuat aksi mandiri dianggap konsumen pemutaran, walau di seluruh
    // teks ada predikat status ("...is playing") yang subjeknya bukan artifak pemutaran.
    @Test
    fun messageAnaphoraReferringToMessageIsNotGatedDespiteStatusPredicate() {
        val cases = listOf(
            "Play song Bunga, then send that message to Ali saying the meeting is playing." to
                "Send that message to Ali saying the meeting is playing",
            "Putar lagu Bunga, lalu kirim pesan itu ke Ali bahwa presentasi sedang diputar." to
                "Kirim pesan itu ke Ali bahwa presentasi sedang diputar"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            val send = steps.first { it.stepId == "send" }
            assertFalse(
                "Anafora yang merujuk pesan TIDAK boleh digerbang musik ('$consumer')",
                verifyIdOf(steps) in send.dependencies
            )
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (R3) Pesan generik dengan kata objek audio tapi subjek status non-pemutaran tetap
    // mandiri; pesan yang benar-benar merujuk artifak pemutaran tetap digerbang.
    @Test
    fun playbackStatusReportRequiresPlaybackSubjectLocally() {
        val gated = listOf(
            "Play song Bunga, then send Ali a text saying it's playing." to "Send Ali a text saying it's playing",
            "Play song Bunga, then tell Ali that the song is currently playing." to "Tell Ali that the song is currently playing",
            "Putar lagu Bunga, lalu laporkan bahwa lagu tersebut sudah diputar." to "Laporkan bahwa lagu tersebut sudah diputar",
            "Putar lagu Bunga, lalu beri tahu Ali bahwa musik sedang diputar." to "Beri tahu Ali bahwa musik sedang diputar"
        )
        for ((goal, consumer) in gated) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertGatedOnVerify(steps, "send", "Klaim status pemutaran '$consumer' harus digerbang ($goal)")
        }
        val independent = listOf(
            "Play song Bunga, then send that message to Ali saying the meeting is playing." to
                "Send that message to Ali saying the meeting is playing",
            "Play song Bunga, then send Ali a text about the meeting." to "Send Ali a text about the meeting",
            "Play song Bunga, then send that message to Ali." to "Kirim pesan itu ke Ali"
        )
        for ((goal, consumer) in independent) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            val send = steps.first { it.stepId == "send" }
            assertFalse(
                "Pesan mandiri '$consumer' TIDAK boleh digerbang ($goal)",
                verifyIdOf(steps) in send.dependencies
            )
        }
    }


    // (R4) "that" sebagai PENGHUBUNG klausa ("tell Ali that the meeting is playing") tidak
    // boleh dianggap anafora artifak; subjek setelah penghubung yang menentukan. Objek audio
    // atau anafora "it" yang benar-benar subjek tetap digerbang.
    @Test
    fun clauseConnectorThatIsNotPlaybackAnaphora() {
        val independent = listOf(
            "Play song Bunga, then tell Ali that the meeting is currently playing." to
                "Tell Ali that the meeting is currently playing",
            "Play song Bunga, then tell Ali that the presentation is currently playing." to
                "Tell Ali that the presentation is currently playing",
            "Play song Bunga, then tell Ali that meetings are currently playing." to
                "Tell Ali that meetings are currently playing",
            "Play song Bunga, then tell Ali that presentations are currently playing." to
                "Tell Ali that presentations are currently playing",
            "Putar lagu Bunga lalu beri tahu Ali bahwa rapat sedang diputar." to
                "Beri tahu Ali bahwa rapat sedang diputar"
        )
        for ((goal, consumer) in independent) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            val send = steps.first { it.stepId == "send" }
            assertFalse(
                "Penghubung klausa 'that' tidak boleh menggerbang '$consumer' ($goal)",
                verifyIdOf(steps) in send.dependencies
            )
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
        val gated = listOf(
            "Play song Bunga, then tell Ali that the song is currently playing." to
                "Tell Ali that the song is currently playing",
            "Play song Bunga, then tell Ali that it is currently playing." to
                "Tell Ali that it is currently playing",
            "Play song Bunga, then tell Ali that songs are currently playing." to
                "Tell Ali that songs are currently playing",
            "Putar lagu Bunga, lalu beri tahu Ali bahwa lagu sedang diputar." to
                "Beri tahu Ali bahwa lagu sedang diputar",
            "Play song Bunga, then send Ali a text saying it's playing." to
                "Send Ali a text saying it's playing"
        )
        for ((goal, consumer) in gated) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertGatedOnVerify(steps, "send", "Klaim status pemutaran '$consumer' harus digerbang ($goal)")
        }
    }

    // (R4) Bentuk anaforis yang sah tetap digerbang: "that song"/"the song"/"it's playing".
    @Test
    fun anaphoricAndDemonstrativePlaybackFormsRemainGated() {
        val cases = listOf(
            "Play song Bunga, then tell Ali that song is playing." to "Tell Ali that song is playing",
            "Play song Bunga, then tell Ali the song is playing." to "Tell Ali the song is playing",
            "Putar lagu Bunga, lalu beri tahu Ali lagu tersebut sedang diputar." to
                "Beri tahu Ali lagu tersebut sedang diputar",
            "Play song Bunga, then send Ali a message saying it's playing." to
                "Send Ali a message saying it's playing"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            assertGatedOnVerify(steps, "send", "Bentuk pemutaran sah '$consumer' harus digerbang ($goal)")
        }
    }

    // (R4) Muatan mandiri konkret (lokasi/rapat) dan rujukan pesan tetap tidak digerbang.
    @Test
    fun independentPayloadAndMessageReferenceRemainIndependent() {
        val cases = listOf(
            "Putar lagu Bunga lalu kirim lokasi rapat ke Ali." to "Kirim lokasi rapat ke Ali",
            "Play song Bunga, then send that message to Ali." to "Kirim pesan itu ke Ali",
            "Play song Bunga, then send Ali a text about the meeting." to "Send Ali a text about the meeting"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerBeforeAnchor(goal, consumer))
            val send = steps.first { it.stepId == "send" }
            assertFalse(
                "Muatan mandiri '$consumer' TIDAK boleh digerbang ($goal)",
                verifyIdOf(steps) in send.dependencies
            )
        }
    }


    @Test
    fun explicitIndependentTransferAfterVerificationDoesNotInheritMusicDependency() {
        val cases = listOf(
            "Play song Bunga, then send the schedule for the meeting to Ali" to
                "Send the schedule for the meeting to Ali",
            "Play song Bunga, then send the weather forecast to Ali" to
                "Send the weather forecast to Ali",
            "Play song Bunga, then send Ali a text about the conference" to
                "Send Ali a text about the conference",
            "Play song Bunga, then send a text about the conference to Ali" to
                "Send a text about the conference to Ali"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerAfterAnchor(goal, consumer))
            val verify = verifyStepOf(steps)
            val send = steps.first { it.stepId == "send" }
            assertTrue("Verifier memang berada sebelum payload independen", steps.indexOf(verify) < steps.indexOf(send))
            assertFalse(
                "Payload eksplisit '$consumer' tidak boleh mewarisi dependensi musik hanya karena urutannya",
                verify.stepId in send.dependencies
            )
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    @Test
    fun ambiguousOrAudioTransferAfterVerificationRemainsGated() {
        val cases = listOf(
            "Play song Bunga, then send it to Ali" to "Send it to Ali",
            "Play song Bunga, then send the song to Ali" to "Send the song to Ali",
            "Play song Bunga, then send to Ali" to "Send to Ali",
            "Play song Bunga, then send a message to Ali" to "Send a message to Ali",
            "Play song Bunga, then send Ali a text about it" to "Send Ali a text about it"
        )
        for ((goal, consumer) in cases) {
            val steps = gateOf(planWithConsumerAfterAnchor(goal, consumer))
            assertGatedOnVerify(steps, "send", "Transfer ambigu/berkaitan musik '$consumer' tetap wajib menunggu bukti")
            assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
        }
    }

    // (P1-C) Prasyarat internal pemutar (typeText/scroll/pencarian) bukan konsumen:
    // tidak boleh dipindah ke belakang aksi pemutaran downstream.
    @Test
    fun playerInternalPrerequisiteIsNotGatedOrReordered() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("type", "Ketik Bunga di kolom pencarian", ToolRegistry.TYPE_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("type")),
            PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Opsi", dependencies = listOf("play"))
        )
        val steps = gateOf(plan)
        val verify = verifyStepOf(steps)
        val type = steps.first { it.stepId == "type" }
        assertFalse("Prasyarat typeText TIDAK boleh digerbang", verify.stepId in type.dependencies)
        assertTrue("Prasyarat harus tetap sebelum aksi pemutaran", steps.indexOf(type) < steps.indexOf(steps.first { it.stepId == "play" }))
        assertTrue("Aksi pemutaran tetap anchor", "play" in verify.dependencies)
        assertTrue("Konsumen nyata tetap digerbang", verify.stepId in steps.first { it.stepId == "send" }.dependencies)
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    @Test
    fun searchClickPrerequisiteIsNotGatedButRealConsumerIs() {
        val plan = legacyPlan(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("search", "Cari lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("search")),
            PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Opsi", dependencies = listOf("play"))
        )
        val steps = gateOf(plan)
        val verify = verifyStepOf(steps)
        assertFalse("Klik pencarian bukan konsumen", verify.stepId in steps.first { it.stepId == "search" }.dependencies)
        assertTrue("Anchor tetap aksi pemutaran", "play" in verify.dependencies)
        assertTrue("Konsumen nyata digerbang", verify.stepId in steps.first { it.stepId == "send" }.dependencies)
    }

    // (P1-B) Konsumen yang merupakan leluhur anchor TIDAK boleh digerbang secara
    // diam-diam maupun dibiarkan lolos: ia harus diisolasi (BLOCKED), tanpa siklus.
    @Test
    fun consumerAncestorOfAnchorIsBlockedNotSilentlySkipped() {
        val plan = legacyPlan(
            PlanStep("send", "Kirim lagu Bunga ke Ali", ToolRegistry.CLICK_TEXT, "Kirim"),
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet", dependencies = listOf("send")),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open"))
        )
        val steps = gateOf(plan)
        val verify = verifyStepOf(steps)
        val send = steps.first { it.stepId == "send" }
        assertEquals("Konsumen leluhur anchor harus diisolasi BLOCKED", PlannerStatus.BLOCKED, send.status)
        assertFalse("Tidak boleh menambah sisi yang membentuk siklus", verify.stepId in send.dependencies)
        assertTrue("Graf tetap valid (tanpa siklus)", PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P2-B) Konsumen yang dipindah ke belakang verifikasi harus membuka ULANG
    // konteks aplikasi tujuannya, bukan menebak dari label layar.
    @Test
    fun preAnchorConsumerReopensDestinationAppContext() {
        val plan = planWithConsumerBeforeAnchor("Play song Bunga, then send it to Ali", "Kirim itu ke Ali")
        val steps = gateOf(plan)
        val verify = verifyStepOf(steps)
        val wa = steps.first { it.stepId == "wa" }
        val send = steps.first { it.stepId == "send" }

        assertTrue("Konsumen digerbang", verify.stepId in send.dependencies)
        assertTrue("Pembuka konteks aplikasi tujuan juga digerbang", verify.stepId in wa.dependencies)
        assertTrue("Verifikasi mendahului pembuka aplikasi", steps.indexOf(verify) < steps.indexOf(wa))
        assertTrue("Pembuka aplikasi mendahului konsumen", steps.indexOf(wa) < steps.indexOf(send))
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    // (P2-C) Transformasi tetap idempoten pada rencana dengan batas konteks aplikasi.
    @Test
    fun preAnchorConsumerReopenIsIdempotent() {
        val plan = planWithConsumerBeforeAnchor("Play song Bunga, then send it to Ali", "Kirim itu ke Ali")
        val once = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan)
        val twice = MediaPlaybackVerificationPolicy.ensureFinalObservation(once)
        assertEquals(once.parseSteps().map { it.stepId }, twice.parseSteps().map { it.stepId })
        assertEquals(once.parseSteps().map { it.dependencies }, twice.parseSteps().map { it.dependencies })
        assertEquals(1, twice.parseSteps().count { MediaPlaybackVerificationPolicy.isMusicVerificationStep(it) })
    }

    // ------------------------------------------------------------------
    // Workstream D: kontrak gerbang dependensi (dijaga, bukan arsitektur baru).
    // ------------------------------------------------------------------

    /**
     * Kontrak gerbang: dependensi eksplisit `dependencies=[verifyId]` yang benar-benar
     * tertulis di dalam rencana DIHORMATI apa pun bentuk interaksinya (klik teks, tapAt,
     * typeText). Pelanggaran kontrak ini akan mengeksekusi aksi konsumen sebelum bukti
     * pemutaran ada.
     */
    @Test
    fun declaredVerificationDependencyIsHonoredAcrossInteractionKinds() {
        val verifyId = "mv"
        val plan = PlannerEntity(
            taskId = "d_declared",
            userGoal = "Putar lagu Bunga lalu kirim ke Ali",
            status = PlannerStatus.READY,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    PlanStep(
                        "click", "Kirim", ToolRegistry.CLICK_TEXT, "Kirim",
                        dependencies = listOf("play", verifyId)
                    ),
                    PlanStep(
                        "tap", "Ketuk tombol kirim", ToolRegistry.TAP_AT, "500,1200",
                        dependencies = listOf("play", verifyId)
                    ),
                    PlanStep(
                        "type", "Tulis pesan", ToolRegistry.TYPE_TEXT, "Halo",
                        dependencies = listOf("play", verifyId)
                    ),
                    PlanStep(verifyId, "Verifikasi MediaSession memutar lagu target", ToolRegistry.OBSERVE_SCREEN, "musicPlayback", dependencies = listOf("play"))
                )
            )
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val resolvedVerify = steps.first { MediaPlaybackVerificationPolicy.isMusicVerificationStep(it) }.stepId
        listOf("click", "tap", "type").forEach { consumer ->
            assertTrue(
                "Dependensi verifikasi eksplisit wajib dipertahankan untuk $consumer",
                resolvedVerify in steps.first { it.stepId == consumer }.dependencies
            )
        }
        assertTrue("Graf harus tetap valid", PlannerPlanParser.hasValidStepGraph(steps))
    }

    /**
     * Dependensi transitif: konsumen -> perantara -> verifikasi. Seluruh rantai tetap
     * terkunci sebelum verifikasi: perantara menunggu verifikasi, dan konsumen menunggu
     * perantara (atau verifikasi secara langsung). Tidak ada jalur yang bisa berjalan
     * lebih dulu.
     */
    @Test
    fun transitiveVerificationDependencyKeepsWholeChainGated() {
        val plan = musicPlan(
            PlanStep("wa", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp", dependencies = listOf("play")),
            PlanStep("send", "Kirim pesan", ToolRegistry.CLICK_TEXT, "Kirim", dependencies = listOf("wa"))
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = verifyStepOf(steps).stepId
        val wa = steps.first { it.stepId == "wa" }
        val send = steps.first { it.stepId == "send" }
        assertTrue("Perantara harus menunggu verifikasi", verifyId in wa.dependencies)
        assertTrue(
            "Konsumen transitif tetap terkunci (langsung atau lewat perantara)",
            verifyId in send.dependencies || "wa" in send.dependencies
        )
        assertTrue(PlannerPlanParser.hasValidStepGraph(steps))
    }

    /**
     * Aksi mandiri (tidak bergantung pemutaran) TIDAK boleh mendapat dependensi
     * verifikasi: menambahkan gerbang di sini akan memblokir pekerjaan yang tidak
     * berkaitan dan melanggar isolasi lintas-aplikasi.
     */
    @Test
    fun independentActionAfterVerificationGetsNoVerificationDependency() {
        val plan = musicPlan(
            PlanStep("photo", "Ambil foto", ToolRegistry.OPEN_APP, "Kamera")
        )
        val steps = MediaPlaybackVerificationPolicy.ensureFinalObservation(plan).parseSteps()
        val verifyId = verifyStepOf(steps).stepId
        val photo = steps.first { it.stepId == "photo" }
        assertFalse("Aksi mandiri tidak boleh digerbang pada verifikasi musik", verifyId in photo.dependencies)
        assertTrue("Graf harus tetap valid", PlannerPlanParser.hasValidStepGraph(steps))
    }

    /**
     * FAILED/RESULT_UNKNOWN dari verifikasi TIDAK PERNAH membuka gerbang. Hanya verdict
     * VERIFIED yang membuka; setiap verdict lain tetap menutup (gagal-tertutup).
     */
    @Test
    fun everyNonVerifiedVerdictKeepsDependentsBlocked() {
        val cases = listOf(
            PlaybackState.Unavailable,
            PlaybackState.NotPlaying,
            PlaybackState.Playing("com.spotify.music", "Bunga"),
            PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Lagu Lain")
        )
        cases.forEach { state ->
            val outcome = MediaPlaybackVerificationPolicy.verifyObservation(
                "Putar lagu Bunga",
                ToolRegistry.OBSERVE_SCREEN,
                "musicPlayback",
                evidence(state),
                before = PlaybackState.NotPlayingPackage(MusicPlaybackEvidence.MUSICOLET_PACKAGE),
                expectedTitle = "Bunga"
            )
            assertNotEquals(
                "Verdict non-VERIFIED ($state) tidak boleh SUCCEEDED",
                ActionStatus.SUCCEEDED, outcome.status
            )
        }
    }

    // ================================================================
    // F1 — Pengikatan bukti pemutaran ke generasi rencana + identitas anchor.
    // Bukti valid hanya sah bila terikat pada generasi rencana dan anchor/aksi
    // yang SAMA dengan rencana aktif. Bukti generasi lama, anchor berubah, atau
    // tanpa pengikatan (legacy) DITOLAK (gagal-tertutup).
    // ================================================================

    private val musicoletPkg = MusicPlaybackEvidence.MUSICOLET_PACKAGE

    private fun playingBunga() = PlaybackState.Playing(musicoletPkg, "Bunga")

    /** Tugas berverifikasi yang benar-benar terikat (mensimulasikan hasil eksekusi). */
    private fun boundVerifiedTask(
        steps: List<PlanStep>,
        goal: String = "Putar lagu Bunga",
        verifyId: String = "mv",
        packageName: String = musicoletPkg,
        title: String = "Bunga"
    ): PlannerEntity {
        val base = PlannerEntity(
            taskId = "plan_binding",
            userGoal = goal,
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                steps.map {
                    if (it.stepId == verifyId) {
                        it.copy(
                            status = PlannerStatus.SUCCEEDED,
                            result = "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(playingBunga())
                        )
                    } else it
                }
            )
        )
        val binding = MediaPlaybackVerificationPolicy.buildEvidenceBinding(base, verifyId, packageName, title)
        val bound = base.parseSteps().map { if (it.stepId == verifyId) it.copy(evidenceBinding = binding) else it }
        return base.copy(stepsJson = PlannerEntity.serializeSteps(bound))
    }

    private fun verifyStep(id: String = "mv") =
        PlanStep(id, "Verifikasi MediaSession memutar lagu target", ToolRegistry.OBSERVE_SCREEN, "musicPlayback")

    /** (F1-1) Bukti valid pada generasi yang sama tetap diterima (resume tanpa perubahan). */
    @Test
    fun boundEvidenceOnSameGenerationIsAccepted() {
        val task = boundVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            )
        )
        assertTrue(
            "Bukti terikat pada generasi/anchor yang sama harus diterima",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(task, musicoletPkg)
        )
    }

    /**
     * (F1-2) Anchor berubah pada generasi berikutnya tetapi package/judul sama:
     * bukti generasi lama harus DITOLAK. Rencana diubah agar anchor pemutaran berbeda.
     */
    @Test
    fun staleGenerationEvidenceIsRejectedWhenAnchorChanges() {
        val task = boundVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            )
        )
        // Generasi baru: langkah "play" diganti target/aksi (anchor berbeda) -> generasi berubah.
        val evolved = task.parseSteps().map {
            if (it.stepId == "play") it.copy(target = "Bunga Terakhir", description = "Putar lagu Bunga Terakhir") else it
        }
        val evolvedTask = task.copy(stepsJson = PlannerEntity.serializeSteps(evolved))
        assertFalse(
            "Bukti generasi lama tidak boleh diterima pada anchor yang berubah",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(evolvedTask, musicoletPkg)
        )
    }

    /** (F1-3) Aksi pemutaran berubah (stepId anchor berbeda) -> bukti aksi sebelumnya ditolak. */
    @Test
    fun staleEvidenceIsRejectedWhenPlaybackActionReplaced() {
        val task = boundVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            )
        )
        // Aksi pemutaran diganti oleh stepId baru (mis. replan menyisipkan aksi baru).
        val replaced = task.parseSteps().map {
            when (it.stepId) {
                "play" -> it.copy(stepId = "play_v2")
                "mv" -> it.copy(dependencies = listOf("play_v2"))
                else -> it
            }
        }
        val replacedTask = task.copy(stepsJson = PlannerEntity.serializeSteps(replaced))
        assertFalse(
            "Bukti aksi pemutaran sebelumnya tidak boleh diterima setelah aksi diganti",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(replacedTask, musicoletPkg)
        )
    }

    /** (F1-5) Bukti tanpa pengikatan (legacy) atau malformed gagal-tertutup. */
    @Test
    fun unboundOrMalformedEvidenceIsRejected() {
        val legacySteps = listOf(
            PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
            PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
            PlanStep(
                "mv", "Verifikasi MediaSession memutar lagu target", ToolRegistry.OBSERVE_SCREEN, "musicPlayback",
                dependencies = listOf("play"), status = PlannerStatus.SUCCEEDED,
                result = "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(playingBunga())
            )
        )
        val legacyTask = PlannerEntity(
            taskId = "plan_legacy",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(legacySteps)
        )
        assertFalse(
            "Bukti legacy tanpa pengikatan harus gagal-tertutup",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(legacyTask, musicoletPkg)
        )
        val malformed = legacyTask.parseSteps()
            .map { if (it.stepId == "mv") it.copy(evidenceBinding = "{not-json") else it }
        val malformedTask = legacyTask.copy(stepsJson = PlannerEntity.serializeSteps(malformed))
        assertFalse(
            "Pengikatan malformed harus gagal-tertutup",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(malformedTask, musicoletPkg)
        )
    }

    /** (F1-7) Bukti baru yang benar pada generasi aktif menghasilkan verifikasi sukses. */
    @Test
    fun freshBindingOnActiveGenerationIsAccepted() {
        val task = boundVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            ),
            packageName = musicoletPkg,
            title = "Bunga"
        )
        assertTrue(MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(task, musicoletPkg))
    }

    /** (F1) Pengikatan tidak pernah menaikkan bukti package/judul yang salah. */
    @Test
    fun bindingDoesNotRescueWrongPackageOrTitle() {
        val wrongPkg = boundVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            ),
            packageName = "com.spotify.music"
        )
        assertFalse(
            "Pengikatan package yang salah tidak boleh diterima untuk target Musicolet",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(wrongPkg, musicoletPkg)
        )
    }

    /** (F1) Tanpa anchor tunggal (dua segmen pemutar), buildEvidenceBinding gagal-tertutup. */
    @Test
    fun buildBindingWithoutUniqueAnchorIsEmpty() {
        val twoPlayers = PlannerEntity(
            taskId = "plan_two",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    PlanStep("spotify", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
                    PlanStep("play2", "Putar lagu lain", ToolRegistry.CLICK_TEXT, "Lagu Lain", dependencies = listOf("spotify")),
                    verifyStep()
                )
            )
        )
        assertEquals(
            "Tanpa anchor tunggal, pengikatan harus kosong (gagal-tertutup)",
            "",
            MediaPlaybackVerificationPolicy.buildEvidenceBinding(twoPlayers, "mv", musicoletPkg, "Bunga")
        )
    }

    // ================================================================
    // F2 — Revalidasi strict-anchor pada jalur terminal.
    // Varian terminal harus menolak bukti yang anchor-nya tidak lagi merupakan
    // anchor tunggal pilihan resolver, meski pengikatan F1-nya masih cocok.
    // ================================================================

    /** Binding ketat dibangun dari rencana ber-anchor tunggal ("play"). */
    private fun strictBindingFromSingleAnchor(): String {
        val single = PlannerEntity(
            taskId = "plan_binding_src",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                    PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                    verifyStep()
                )
            )
        )
        return MediaPlaybackVerificationPolicy.buildEvidenceBinding(single, "mv", musicoletPkg, "Bunga")
    }

    private fun terminalVerifiedTask(steps: List<PlanStep>, binding: String): PlannerEntity =
        PlannerEntity(
            taskId = "plan_terminal",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.SUCCEEDED,
            stepsJson = PlannerEntity.serializeSteps(
                steps.map {
                    if (it.stepId == "mv") {
                        it.copy(
                            status = PlannerStatus.SUCCEEDED,
                            result = "Peta UI\n" + MusicPlaybackEvidence.renderEvidence(playingBunga()),
                            evidenceBinding = binding
                        )
                    } else it
                }
            )
        )

    /** (F2/D-1) Dua segmen pemutar: jalur normal DAN terminal WAJIB menolak (kanonik). */
    @Test
    fun terminalRejectsBindingWithTwoPlayerSegments() {
        val binding = strictBindingFromSingleAnchor()
        val task = terminalVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                PlanStep("spotify", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
                PlanStep("play2", "Putar lagu Lain", ToolRegistry.CLICK_TEXT, "Lain", dependencies = listOf("spotify")),
                verifyStep()
            ),
            binding
        )
        assertFalse(
            "D-1: dua segmen pemutar harus ditolak oleh validator kanonik (eksekusi normal)",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(task, musicoletPkg)
        )
        assertFalse(
            "D-1: jalur terminal memakai semantik kanonik yang sama",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepForTerminal(task, musicoletPkg)
        )
    }

    /** (F2/D-1) Anchor bukan pilihan resolver: normal DAN terminal WAJIB menolak. */
    @Test
    fun terminalRejectsBindingWhenAnchorNotResolverSelected() {
        val binding = strictBindingFromSingleAnchor()
        val task = terminalVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                PlanStep("play2", "Putar lagu Lain", ToolRegistry.CLICK_TEXT, "Lain", dependencies = listOf("open")),
                verifyStep()
            ),
            binding
        )
        assertFalse(
            "D-1: anchor bukan pilihan resolver ditolak oleh validator kanonik (eksekusi normal)",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(task, musicoletPkg)
        )
        assertFalse(
            "D-1: jalur terminal memakai semantik kanonik yang sama",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepForTerminal(task, musicoletPkg)
        )
    }

    /**
     * (D-1 §11) Eksekusi normal dan resume terminal memakai semantik validitas bukti yang
     * IDENTIK untuk seluruh kasus: tidak ada lagi definisi kedua yang lebih lemah.
     */
    @Test
    fun normalAndTerminalEvidenceSemanticsAreIdentical() {
        val binding = strictBindingFromSingleAnchor()
        val cases = listOf(
            // (nama, steps)
            "valid_single_anchor" to listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            ),
            "two_player_segments" to listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                PlanStep("spotify", "Buka Spotify", ToolRegistry.OPEN_APP, "Spotify"),
                PlanStep("play2", "Putar lagu Lain", ToolRegistry.CLICK_TEXT, "Lain", dependencies = listOf("spotify")),
                verifyStep()
            ),
            "non_resolver_anchor" to listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                PlanStep("play2", "Putar lagu Lain", ToolRegistry.CLICK_TEXT, "Lain", dependencies = listOf("open")),
                verifyStep()
            ),
            "duplicate_verification" to listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep("mv"),
                verifyStep("mv2")
            )
        )
        for ((name, steps) in cases) {
            val task = terminalVerifiedTask(steps, binding)
            assertEquals(
                "D-1 §11: normal dan terminal harus identik untuk kasus '$name'",
                MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(task, musicoletPkg),
                MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepForTerminal(task, musicoletPkg)
            )
        }
    }

    /** (D-1 §18) Struktur rencana tersimpan yang tidak valid tidak boleh mempertahankan bukti. */
    @Test
    fun canonicalValidatorRejectsInvalidStoredPlanGraph() {
        // Duplikasi stepId: graf rusak -> validator kanonik gagal-tertutup.
        val duplicateIds = terminalVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep("mv")
            ),
            strictBindingFromSingleAnchor()
        )
        val corrupted = duplicateIds.copy(
            stepsJson = "[{\"stepId\":\"open\",\"action\":\"openApp\",\"target\":\"Musicolet\"}," +
                "{\"stepId\":\"open\",\"action\":\"clickText\",\"target\":\"Bunga\"}]"
        )
        assertFalse(
            "D-1 §18: graf rencana rusak (id ganda) harus gagal-tertutup",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(corrupted, musicoletPkg)
        )
    }

    /** (D-1) Versi pengikatan tak didukung gagal-tertutup. */
    @Test
    fun canonicalValidatorRejectsUnsupportedBindingVersion() {
        val base = boundVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            )
        )
        val bumped = base.parseSteps().map {
            if (it.stepId == "mv") {
                val json = org.json.JSONObject(it.evidenceBinding).put("v", 999)
                it.copy(evidenceBinding = json.toString())
            } else it
        }
        val task = base.copy(stepsJson = PlannerEntity.serializeSteps(bumped))
        assertFalse(
            "D-1: versi pengikatan tak didukung harus gagal-tertutup",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(task, musicoletPkg)
        )
    }

    /** (F2-policy) Kontrol positif: anchor tunggal pilihan resolver tetap diterima. */
    @Test
    fun terminalAcceptsValidSingleAnchorBinding() {
        val task = boundVerifiedTask(
            listOf(
                PlanStep("open", "Buka Musicolet", ToolRegistry.OPEN_APP, "Musicolet"),
                PlanStep("play", "Putar lagu Bunga", ToolRegistry.CLICK_TEXT, "Bunga", dependencies = listOf("open")),
                verifyStep()
            )
        )
        assertTrue(
            "F2: bukti dengan anchor tunggal pilihan resolver harus diterima pada jalur terminal",
            MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepForTerminal(task, musicoletPkg)
        )
    }
}
