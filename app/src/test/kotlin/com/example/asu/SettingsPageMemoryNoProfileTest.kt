package com.example.asu

import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.asu.prefs.UserPrefs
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
 * CP-08A-R1A: the memory settings page must stay usable when no profile owner exists.
 *
 * Before R1A this state re-entered renderPage() from renderMemory() forever. The page now
 * shows one stable placeholder, so this test finishing at all is the regression assertion.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class SettingsPageMemoryNoProfileTest {

    private lateinit var prefs: UserPrefs

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        prefs = UserPrefs(app)
        // No chat-history permission means currentChatHistoryScope() is null: no owner at all.
        prefs.setChatHistoryContextPermission(false)
        assertTrue("precondition: no owner", prefs.currentChatHistoryScope() == null)
    }

    @After
    fun tearDown() {
        prefs.setChatHistoryContextPermission(true)
        RuntimeEnvironment.getApplication().deleteDatabase("asu_chat.db")
    }

    private fun allTexts(root: View): List<String> = buildList {
        if (root is TextView) add(root.text?.toString().orEmpty())
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) addAll(allTexts(root.getChildAt(i)))
        }
    }

    private fun idle() {
        repeat(5) { shadowOf(Looper.getMainLooper()).idle() }
    }

    @Test(timeout = 30_000)
    fun memoryPageWithoutOwnerShowsStablePlaceholderAndOffersNoDestructiveAction() {
        val activity = Robolectric.buildActivity(
            SettingsPageActivity::class.java,
            Intent(RuntimeEnvironment.getApplication(), SettingsPageActivity::class.java)
                .putExtra(SettingsPageActivity.EXTRA_PAGE, SettingsPageActivity.PAGE_MEMORY)
        ).setup().get()

        idle()

        val root = activity.window.decorView
        val texts = allTexts(root).joinToString("\n")
        assertTrue(
            "the page must explain why nothing is displayed, got: $texts",
            texts.contains("Profil memori belum tersedia")
        )
        assertFalse(
            "no memory may be offered for deletion without an owner",
            texts.contains("Hapus semua memori")
        )

        // A render loop would re-enter forever; a second idle must leave exactly one placeholder.
        assertEquals(
            "exactly one placeholder, not a growing chain",
            1,
            allTexts(root).count { it.contains("Profil memori belum tersedia") }
        )
        val before = allTexts(root)
        idle()
        assertEquals("re-rendering must not duplicate the page", before, allTexts(root))

        activity.finish()
    }

    @Test(timeout = 30_000)
    fun placeholderOffersARefreshButStillNoDestructiveAction() {
        val activity = Robolectric.buildActivity(
            SettingsPageActivity::class.java,
            Intent(RuntimeEnvironment.getApplication(), SettingsPageActivity::class.java)
                .putExtra(SettingsPageActivity.EXTRA_PAGE, SettingsPageActivity.PAGE_MEMORY)
        ).setup().get()

        idle()

        val buttons = mutableListOf<Button>()
        fun collect(view: View) {
            if (view is Button) buttons.add(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
        }
        collect(activity.window.decorView)
        val labels = buttons.map { it.text?.toString().orEmpty() }

        assertTrue("a manual refresh keeps the page navigable: $labels", labels.contains("Muat ulang"))
        assertTrue("no destructive action without an owner: $labels", labels.none { it.startsWith("Hapus") })
        assertTrue(activity.findViewById<LinearLayout>(android.R.id.content) != null)

        activity.finish()
    }
}
