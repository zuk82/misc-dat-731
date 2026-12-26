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
        com.example.asu.policy.AttestationAuthority.resetForTest(app)
        AppDatabase.setInstanceForTest(AppDatabase.create(app, dbName))
    }

    private val dbName = "settings-recovery-${System.nanoTime()}.db"

    @After
    fun tearDown() {
        AppDatabase.getInstance(app).close()
        AppDatabase.setInstanceForTest(null)
        app.deleteDatabase(dbName)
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
            insertOwned(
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

    private fun views(root: View): List<View> = buildList {
        add(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) addAll(views(root.getChildAt(i)))
    }

    private suspend fun insertOwned(row: PlannerEntity) {
        AppDatabase.getInstance(app).plannerDao().insertOrUpdateTask(row)
        val profile = requireNotNull(com.example.asu.prefs.UserPrefs(app).currentChatHistoryScope())
        assertTrue(com.example.asu.policy.AttestationAuthority.bindNewTask(app, row, profile.profileId, row.taskId))
    }

    private fun seed() = kotlinx.coroutines.runBlocking {
        insertOwned(
            PlannerEntity(taskId = "repair", userGoal = "goal", status = PlannerStatus.READY,
                stepsJson = "", stageChainState = """{"taskId":"repair"}""")
        )
    }

    private fun confirm(activity: SettingsPageActivity): androidx.appcompat.app.AlertDialog {
        val root = activity.window.decorView
        val label = "Perbaiki checkpoint ini"
        assertTrue(awaitText(root, label).contains(label))
        val button = views(root).filterIsInstance<TextView>().single { it.text.toString() == label }
        button.performClick()
        idle()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        button.performClick()
        idle()
        assertTrue(dialog === org.robolectric.shadows.ShadowDialog.getLatestDialog())
        views(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().single().setText("repair")
        return dialog
    }

    @Test(timeout = 30000)
    fun pendingInventoryAndConflictingAuditNeverDisplaySuccess() {
        seed()
        val db = AppDatabase.getInstance(app)
        val repo = com.example.asu.chat.StageChainRemediationRepository(
            db.plannerDao(), com.example.asu.chat.StageChainCheckpointRepository(db.plannerDao()),
            db.stageChainRemediationDao(), com.example.asu.chat.RoomRemediationTransaction(db)
        )
        val raw = """{"taskId":"repair"}"""
        val pending = com.example.asu.planner.StageChainRemediationEntity(
            taskId = "repair", evidenceSha256 = repo.sha256(raw), evidence = raw, state = "REVOKING",
            actor = "fixture", reason = "fixture", operationIds = """["pending"]""",
            latestIds = """["pending"]""", revokedIds = "[]", failedIds = """["pending"]""",
            createdAt = 1, updatedAt = 1
        )
        kotlinx.coroutines.runBlocking {
            val dao = db.stageChainRemediationDao()
            assertTrue(dao.insertIfAbsent(pending) > 0)
            // A newer terminal audit for another digest must not obscure the current one.
            assertTrue(dao.insertIfAbsent(pending.copy(
                evidenceSha256 = repo.sha256("older"), evidence = "older", state = "RESOLVED", updatedAt = 2
            )) > 0)
        }
        val intent = Intent(app, SettingsPageActivity::class.java)
            .putExtra(SettingsPageActivity.EXTRA_PAGE, SettingsPageActivity.PAGE_RECOVERY)
        Robolectric.buildActivity(SettingsPageActivity::class.java, intent).setup().use { page ->
            val texts = awaitText(page.get().window.decorView, "Lanjutkan pemulihan")
            assertTrue(texts.any { "1 belum terkonfirmasi" in it })
            assertTrue(texts.any { "Lanjutkan pemulihan" in it })
            assertFalse(texts.any { "Pemulihan selesai" in it })
            // A contradictory terminal record with a still-corrupt planner is unproven.
            db.openHelper.writableDatabase.execSQL("UPDATE stage_chain_remediations SET state='RESOLVED'")
            page.recreate()
            val unknown = awaitText(page.get().window.decorView, "Status belum dapat dipastikan")
            assertTrue(unknown.any { "Status belum dapat dipastikan" in it })
            assertFalse(unknown.any { "Pemulihan selesai" in it })
        }
    }

    @Test(timeout = 45000)
    fun settingsNavigationConfirmationAndRecreationUseRoom() {
        seed()
        Robolectric.buildActivity(SettingsActivity::class.java).setup().use { settings ->
            settings.get().findViewById<View>(R.id.catRecovery).performClick()
            val intent = shadowOf(settings.get()).nextStartedActivity
            assertEquals(SettingsPageActivity::class.java.name, intent.component!!.className)
            Robolectric.buildActivity(SettingsPageActivity::class.java, intent).setup().use { page ->
                confirm(page.get()).getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
                val healthy = "Tidak ada checkpoint"
                assertTrue(awaitText(page.get().window.decorView, healthy).any { healthy in it })
                page.recreate()
                assertTrue(awaitText(page.get().window.decorView, healthy).any { healthy in it })
                kotlinx.coroutines.runBlocking {
                    val db = AppDatabase.getInstance(app)
                    assertEquals("RESOLVED", db.stageChainRemediationDao().all().single().state)
                    assertTrue(org.json.JSONObject(db.plannerDao().getTask("repair")!!.stageChainState).getBoolean("closed"))
                }
            }
        }
    }

    @Test(timeout = 30000)
    fun changedProfileRejectsOpenDialogAndPauseDismissesIt() {
        seed()
        val intent = Intent(app, SettingsPageActivity::class.java)
            .putExtra(SettingsPageActivity.EXTRA_PAGE, SettingsPageActivity.PAGE_RECOVERY)
        Robolectric.buildActivity(SettingsPageActivity::class.java, intent).setup().use { page ->
            val original = com.example.asu.prefs.UserPrefs(app).recoveryScope()!!.profileId
            val dialog = confirm(page.get())
            assertTrue(com.example.asu.prefs.UserPrefs(app).selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (System.nanoTime() < deadline &&
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast()?.startsWith("Ditolak") != true) {
                idle()
                Thread.yield()
            }
            assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast().startsWith("Ditolak"))
            page.pause().resume()
            assertTrue(awaitText(page.get().window.decorView, "Pemilik belum terverifikasi")
                .any { "Pemilik belum terverifikasi" in it })
            assertFalse(allTexts(page.get().window.decorView).contains("repair"))
            assertTrue(com.example.asu.prefs.UserPrefs(app).selectChatHistoryProfile(original))
            page.pause().resume()
            val next = confirm(page.get())
            page.pause()
            assertFalse(next.isShowing)
            page.resume()
            kotlinx.coroutines.runBlocking {
                assertTrue(AppDatabase.getInstance(app).stageChainRemediationDao().all().isEmpty())
            }
        }
    }
}
