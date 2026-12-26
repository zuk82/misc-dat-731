package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Planner Completeness Gate: rencana "putar lagu" wajib memuat langkah interaksi UI;
 * rencana openApp+verifikasi saja harus terdeteksi tidak lengkap dan ditolak.
 */
class MusicPlanCompletenessPolicyTest {

    private fun step(action: String, target: String = ""): PlanStep =
        PlanStep("s_" + action + "_" + target.hashCode(), "x", action, target)

    @Test
    fun playbackGoalsAreDetectedInIndonesianAndEnglish() {
        assertTrue(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("Putar lagu berjudul bunga di musik"))
        assertTrue(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("mainkan playlist santai"))
        assertTrue(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("setel album baru"))
        assertTrue(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("play the song bunga"))
    }

    @Test
    fun nonPlaybackRequestsAreNotTreatedAsMusicGoals() {
        assertFalse(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("buka aplikasi musik"))
        assertFalse(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("apakah lagu itu sudah selesai direkam?"))
        assertFalse(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("cari lirik lagu bunga"))
        assertFalse(MusicPlanCompletenessPolicy.isMusicPlaybackGoal("putar video lucu di youtube"))
    }

    @Test
    fun openAppPlusVerificationOnlyIsNotAnInteractionPlan() {
        val halfPlan = listOf(
            step(ToolRegistry.OPEN_APP, "Musicolet"),
            step(ToolRegistry.OBSERVE_SCREEN, "musicPlayback")
        )
        assertFalse(MusicPlanCompletenessPolicy.hasUiInteractionStep(halfPlan))
        assertTrue(
            MusicPlanCompletenessPolicy.isMissingInteraction("Putar lagu berjudul bunga di musik", halfPlan)
        )
    }

    @Test
    fun interactionStepsMakeThePlanComplete() {
        for (action in listOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT, ToolRegistry.TYPE_TEXT, ToolRegistry.SCROLL, ToolRegistry.SWIPE)) {
            val plan = listOf(
                step(ToolRegistry.OPEN_APP, "Musicolet"),
                step(ToolRegistry.OBSERVE_SCREEN, ""),
                step(action, "Bunga")
            )
            assertTrue(MusicPlanCompletenessPolicy.hasUiInteractionStep(plan))
            assertFalse(
                MusicPlanCompletenessPolicy.isMissingInteraction("Putar lagu berjudul bunga di musik", plan)
            )
        }
    }

    @Test
    fun nonMusicGoalsNeverNeedTheGate() {
        val openOnly = listOf(step(ToolRegistry.OPEN_APP, "Chrome"))
        assertFalse(MusicPlanCompletenessPolicy.isMissingInteraction("buka chrome dan cari berita", openOnly))
    }

    @Test
    fun refinementPromptForbidsInventedLabelsAndRequiresObservation() {
        val prompt = MusicPlanCompletenessPolicy.buildRefinementPrompt(
            "{\"type\":\"plan\",\"goal\":\"Putar lagu bunga\",\"steps\":[{\"action\":\"openApp\",\"target\":\"Musicolet\"}]}",
            "Putar lagu berjudul bunga di musik"
        )
        assertTrue(prompt.contains("Putar lagu berjudul bunga di musik"))
        assertTrue(prompt.contains("observeScreen"))
        assertTrue(prompt.contains("continue"))
        assertTrue(prompt.contains("HANYA JSON plan"))
        assertTrue(prompt.contains("Musicolet"))
    }

    @Test
    fun rejectionMessageIsHonestAboutNoActionTaken() {
        val message = MusicPlanCompletenessPolicy.rejectionMessage()
        assertTrue(message.contains("tidak ada satu pun langkah interaksi UI"))
        assertTrue(message.contains("Tidak ada tindakan yang dijalankan"))
    }
}
