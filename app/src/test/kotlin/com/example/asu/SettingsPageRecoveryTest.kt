package com.example.asu

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * CP-08D-OR1: the owner must be able to see, and only then act on, a corrupt checkpoint.
 *
 * The page is read-only until the owner opens a confirmation; nothing is revoked by rendering it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SettingsPageRecoveryTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        kotlinx.coroutines.runBlocking {
            val dao = AppDatabase.getInstance(app).plannerDao()
            dao.getAllTasks().forEach { dao.clearStageChainState(it.taskId) }
        }
    }

    @After
    fun tearDown() {
        app.deleteDatabase("asu_memory.db")
    }

    private fun allTexts(root: View): List<String> = buildList {
        if (root is TextView) add(root.text?.toString().orEmpty())
        if (root is ViewGroup) for (i in 0 until root.childCount) addAll(allTexts(root.getChildAt(i)))
    }

    private fun open() = Robolectric.buildActivity(
        SettingsPageActivity::class.java,
        Intent(app, SettingsPageActivity::class.java)
            .putExtra(SettingsPageActivity.EXTRA_PAGE, SettingsPageActivity.PAGE_RECOVERY)
    ).setup().get()

    private fun idle() = repeat(6) { shadowOf(Looper.getMainLooper()).idle() }

    /** Renders off the main thread, so wait for the content instead of assuming one idle pass. */
    private fun awaitText(root: View, needle: String, timeoutMs: Long = 5_000): List<String> {
        val deadline = System.currentTimeMillis() + timeoutMs
        var texts = allTexts(root)
        while (System.currentTimeMillis() < deadline) {
            idle()
            texts = allTexts(root)
            if (texts.any { it.contains(needle) }) return texts
            Thread.sleep(25)
        }
        return texts
    }

    @Test(timeout = 30_000)
    fun healthyStateReportsThatNothingIsBlocked() {
        val activity = open()

        val texts = awaitText(activity.window.decorView, "Tidak ada checkpoint").joinToString("\n")
        assertTrue("the page must say recovery is normal: $texts",
            texts.contains("Tidak ada checkpoint tahap yang rusak"))
        assertFalse(texts.contains("Perbaiki checkpoint ini"))

        activity.finish()
    }

    @Test(timeout = 30_000)
    fun corruptCheckpointIsListedWithItsEvidenceDigestAndAnOwnerAction() {
        val db = AppDatabase.getInstance(app)
        kotlinx.coroutines.runBlocking {
            db.plannerDao().insertOrUpdateTask(
                PlannerEntity(
                    taskId = "task-rusak",
                    userGoal = "goal-rusak",
                    status = PlannerStatus.READY,
                    stepsJson = "",
                    stageChainState = """{"taskId":"task-rusak","goal":"goal-rusak"}"""
                )
            )
        }

        val activity = open()

        val texts = awaitText(activity.window.decorView, "task-rusak").joinToString("\n")
        assertTrue("the barrier must be visible to the owner: $texts",
            texts.contains("Pemulihan otomatis sedang DITAHAN"))
        assertTrue("the corrupt task must be identified: $texts", texts.contains("task-rusak"))
        assertTrue("the evidence digest must be shown: $texts", texts.contains("SHA-256"))
        assertTrue("the owner needs an explicit action: $texts", texts.contains("Perbaiki checkpoint ini"))

        // Rendering must not have changed anything.
        kotlinx.coroutines.runBlocking {
            assertEquals(
                """{"taskId":"task-rusak","goal":"goal-rusak"}""",
                db.plannerDao().getTask("task-rusak")!!.stageChainState
            )
            assertEquals("no remediation may start from rendering", 0, db.stageChainRemediationDao().all().size)
        }

        activity.finish()
    }
}
