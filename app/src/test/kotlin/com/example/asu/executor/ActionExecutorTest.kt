package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.monitor.AsuMode
import com.example.asu.observe.ScreenDigest
import com.example.asu.policy.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class ActionExecutorTest {

    private val fakeContext: Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    @Test
    fun actionFailsWhenServiceIsNull() {
        val executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.Allowed("test") }
        )

        assertFalse("clickText must fail when service is null", executor.clickText("Lanjut"))
        assertFalse("typeText must fail when service is null", executor.typeText("Halo"))
        assertFalse("scroll must fail when service is null", executor.scroll("down"))
        assertFalse("globalBack must fail when service is null", executor.globalBack())
    }

    @Test
    fun actionFailsWhenModeIsOffOrMonitor() {
        val mockService = ASuAccessibilityService()

        // Test mode OFF
        val executorOff = ActionExecutor(
            serviceProvider = { mockService },
            modeProvider = { AsuMode.OFF },
            policyChecker = { _, _ -> Policy.Decision.Allowed("test") }
        )
        assertFalse("clickText must fail in mode OFF", executorOff.clickText("Lanjut"))
        assertFalse("typeText must fail in mode OFF", executorOff.typeText("Halo"))
        assertFalse("scroll must fail in mode OFF", executorOff.scroll("down"))
        assertFalse("globalBack must fail in mode OFF", executorOff.globalBack())

        // Test mode MONITOR
        val executorMonitor = ActionExecutor(
            serviceProvider = { mockService },
            modeProvider = { AsuMode.MONITOR },
            policyChecker = { _, _ -> Policy.Decision.Allowed("test") }
        )
        assertFalse("clickText must fail in mode MONITOR", executorMonitor.clickText("Lanjut"))
        assertFalse("typeText must fail in mode MONITOR", executorMonitor.typeText("Halo"))
        assertFalse("scroll must fail in mode MONITOR", executorMonitor.scroll("down"))
        assertFalse("globalBack must fail in mode MONITOR", executorMonitor.globalBack())
    }

    @Test
    fun blankTextFailsImmediatelyWithoutTraversal() {
        val executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON }
        )
        assertFalse(executor.clickText(""))
        assertFalse(executor.clickText("   "))
    }

    @Test
    fun actionFailsWhenPolicyReturnsHardBlock() {
        val mockService = ASuAccessibilityService()

        val executor = ActionExecutor(
            serviceProvider = { mockService },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.HardBlock("com.google.android.apps.authenticator2", "hard blocked") }
        )

        // When rootInActiveWindow is null or throws, it safely returns false
        assertFalse(executor.clickText("Authenticator"))
        assertFalse(executor.typeText("123456"))
    }

    @Test
    fun directAiUiActionsFailClosedWithoutAUsableScreenSnapshot() {
        val missing = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON }
        )
        val missingResult = missing.executeAction("clickText", "Kirim", fakeContext)
        assertEquals(ActionStatus.RESULT_UNKNOWN, missingResult.status)
        assertTrue(missingResult.message.contains("Snapshot layar tidak tersedia"))

        val blocked = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON }
        ).apply {
            screenObserverOverride = { ScreenDigest("com.android.permissioncontroller", listOf("Izinkan", "Tolak")) }
        }
        val blockedResult = blocked.executeAction("clickText", "Izinkan", fakeContext)
        assertEquals(ActionStatus.RESULT_UNKNOWN, blockedResult.status)
        assertTrue(blockedResult.message.contains("terhalang"))
    }

    @Test
    fun traversalConstantsAdhereToLimits() {
        assertEquals("Traversal limit must be exactly 1500 nodes", 1500, ActionExecutor.MAX_TRAVERSAL_NODES)
        assertEquals("Depth limit must be 32", 32, ActionExecutor.MAX_TRAVERSAL_DEPTH)
    }

    // ================================================================
    // F1 (audit lanjutan): jalur produksi nyata executeObserveScreen ->
    // MediaSessionPlaybackProbe harus TARGET-AWARE. Sesi aplikasi lain tidak
    // boleh menggantikan pemutar target, dan urutan sesi tidak memengaruhi hasil.
    // ================================================================

    private fun observeExecutor() = ActionExecutor(
        serviceProvider = { null },
        modeProvider = { AsuMode.ON },
        policyChecker = { _, _ -> Policy.Decision.Allowed("test") }
    )

    private fun session(pkg: String, title: String) =
        com.example.asu.accessibility.MediaSessionPlaybackProbe.PlayingSession(pkg, title)

    @Test
    fun executeObserveScreenSelectsTargetPlayerNotForeignSession() {
        val executor = observeExecutor()
        executor.screenObserverOverride = {
            ScreenDigest("com.spotify.music", listOf("[com.spotify.music] Bunga"))
        }
        com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(
                session(com.example.asu.observe.MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Lagu Lain"),
                session("com.spotify.music", "Bunga")
            )
        }
        try {
            val result = executor.executeObserveScreen(fakeContext, "com.spotify.music")
            assertEquals(com.example.asu.core.ActionStatus.SUCCEEDED, result.status)
            assertEquals(
                "Observasi harus memilih sesi pemutar target, bukan sesi pertama",
                com.example.asu.observe.MusicPlaybackEvidence.PlaybackState.Playing("com.spotify.music", "Bunga"),
                com.example.asu.observe.MusicPlaybackEvidence.parseEvidence(result.message)
            )
        } finally {
            com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }

    @Test
    fun executeObserveScreenDoesNotSubstituteForeignPlayingSessionForTarget() {
        val executor = observeExecutor()
        executor.screenObserverOverride = {
            ScreenDigest("com.spotify.music", listOf("[com.spotify.music] Bunga"))
        }
        com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(session(com.example.asu.observe.MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga"))
        }
        try {
            val result = executor.executeObserveScreen(fakeContext, "com.spotify.music")
            assertEquals(
                "Aplikasi lain yang memutar tidak boleh memenuhi verifikasi target",
                com.example.asu.observe.MusicPlaybackEvidence.PlaybackState.NotPlayingPackage("com.spotify.music"),
                com.example.asu.observe.MusicPlaybackEvidence.parseEvidence(result.message)
            )
        } finally {
            com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }

    // ================================================================
    // F4 (audit lanjutan): langkah verifikasi musik (`musicPlayback`) harus
    // memakai package pemutar TARGET yang di-resolve planner (via MusicPlaybackTargetStore),
    // bukan sesi pertama yang kebetulan sedang memutar.
    // ================================================================

    @Test
    fun musicVerificationStepUsesResolvedTargetPackage() {
        com.example.asu.observe.MusicPlaybackTargetStore.clearForTest()
        com.example.asu.observe.MusicPlaybackTargetStore.record("task-x", "com.spotify.music")
        val executor = observeExecutor()
        executor.screenObserverOverride = {
            ScreenDigest("com.spotify.music", listOf("[com.spotify.music] Bunga"))
        }
        com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(
                session(com.example.asu.observe.MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Lagu Lain"),
                session("com.spotify.music", "Bunga")
            )
        }
        try {
            val result = executor.executeAction(
                com.example.asu.executor.ToolRegistry.OBSERVE_SCREEN,
                "musicPlayback",
                fakeContext,
                taskId = "task-x"
            )
            assertEquals(
                "Langkah verifikasi musik harus memakai pemutar target yang di-resolve",
                com.example.asu.observe.MusicPlaybackEvidence.PlaybackState.Playing("com.spotify.music", "Bunga"),
                com.example.asu.observe.MusicPlaybackEvidence.parseEvidence(result.message)
            )
        } finally {
            com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = null
            com.example.asu.observe.MusicPlaybackTargetStore.clearForTest()
        }
    }

    // ================================================================
    // F2 (audit lanjutan): jalur produksi aksi tunggal untuk verifikasi musik.
    // Rantai nyata: executeAction(observeScreen) -> MediaSessionPlaybackProbe ->
    // MediaPlaybackVerificationPolicy.verifySingleAction. Sukses hanya boleh
    // tercapai setelah bukti pemutaran NYATA oleh pemutar target.
    // ================================================================

    private val spotifyGoal = "Putar lagu Bunga di Spotify"
    private val spotifyPkg = "com.spotify.music"
    private val beforeNotPlaying =
        com.example.asu.observe.MusicPlaybackEvidence.PlaybackState.NotPlayingPackage(spotifyPkg)

    private fun verifySingle(goal: String, result: com.example.asu.core.ActionResult) =
        com.example.asu.planner.MediaPlaybackVerificationPolicy.verifySingleAction(
            goal,
            com.example.asu.executor.ToolRegistry.OBSERVE_SCREEN,
            result,
            before = beforeNotPlaying,
            expectedTitle = "Bunga",
            expectedPackage = spotifyPkg
        )

    @Test
    fun singleActionSpotifyReachesVerifiedOnlyWithRealTargetPlaybackEvidence() {
        val executor = observeExecutor()
        executor.screenObserverOverride = {
            ScreenDigest(spotifyPkg, listOf("[com.spotify.music] Bunga"))
        }
        com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(session(spotifyPkg, "Bunga"))
        }
        try {
            // Sama seperti orkestrator: observasi pasca-aksi memakai package pemutar target
            // yang sudah di-resolve (bukan lewat MusicPlaybackTargetStore).
            val observation = executor.executeObserveScreen(fakeContext, spotifyPkg)
            assertEquals(
                com.example.asu.core.ActionStatus.SUCCEEDED,
                verifySingle(spotifyGoal, observation).status
            )
        } finally {
            com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }

    @Test
    fun singleActionSpotifyStaysUnverifiedWhenOnlyForeignPlayerIsPlaying() {
        val executor = observeExecutor()
        executor.screenObserverOverride = {
            ScreenDigest(spotifyPkg, listOf("[com.spotify.music] Bunga"))
        }
        com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(session(com.example.asu.observe.MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Bunga"))
        }
        try {
            val observation = executor.executeObserveScreen(fakeContext, spotifyPkg)
            assertEquals(
                "Pemutar asing tidak boleh membuat permintaan aksi tunggal terverifikasi",
                com.example.asu.core.ActionStatus.RESULT_UNKNOWN,
                verifySingle(spotifyGoal, observation).status
            )
        } finally {
            com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }

    @Test
    fun singleActionResolvesTargetPackageFromGoalAndVerifies() {
        val executor = observeExecutor()
        executor.screenObserverOverride = {
            ScreenDigest(spotifyPkg, listOf("[com.spotify.music] Bunga"))
        }
        com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(session(spotifyPkg, "Bunga"))
        }
        try {
            val observation = executor.executeObserveScreen(fakeContext, spotifyPkg)
            // Tanpa expectedPackage eksplisit: package target di-resolve dari tujuan nyata.
            val result = com.example.asu.planner.MediaPlaybackVerificationPolicy.verifySingleAction(
                spotifyGoal,
                com.example.asu.executor.ToolRegistry.OBSERVE_SCREEN,
                observation,
                before = beforeNotPlaying,
                expectedTitle = "Bunga"
            )
            assertEquals(com.example.asu.core.ActionStatus.SUCCEEDED, result.status)
        } finally {
            com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }

    @Test
    fun singleActionWithUnresolvedTargetStaysUnverified() {
        val executor = observeExecutor()
        executor.screenObserverOverride = {
            ScreenDigest(spotifyPkg, listOf("[com.spotify.music] Bunga"))
        }
        com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(session(spotifyPkg, "Bunga"))
        }
        try {
            val observation = executor.executeObserveScreen(fakeContext, spotifyPkg)
            // Tujuan tidak menyebut pemutar apa pun -> package target tak terurai -> gagal-tertutup.
            val result = com.example.asu.planner.MediaPlaybackVerificationPolicy.verifySingleAction(
                "Putar lagu Bunga",
                com.example.asu.executor.ToolRegistry.OBSERVE_SCREEN,
                observation,
                before = beforeNotPlaying,
                expectedTitle = "Bunga"
            )
            assertEquals(com.example.asu.core.ActionStatus.RESULT_UNKNOWN, result.status)
        } finally {
            com.example.asu.accessibility.MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }
}
