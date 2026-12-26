package com.example.asu.chat

import android.content.Context
import com.example.asu.prefs.UserPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatHistoryScopeTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("asu_user_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("asu_user_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun profileAndSessionIdentityAreStableAcrossPrefsInstances() {
        val first = UserPrefs(context)
        val scope = first.currentChatHistoryScope()
        assertNotNull(scope)
        val second = UserPrefs(context)
        assertEquals(scope, second.currentChatHistoryScope())
        assertTrue(second.isCurrentChatHistoryScope(requireNotNull(scope)))
    }

    @Test
    fun clearingSessionRotatesIdentityAndInvalidatesLateSnapshot() {
        val prefs = UserPrefs(context)
        val before = requireNotNull(prefs.currentChatHistoryScope())
        assertTrue(prefs.rotateChatHistorySession())
        val after = requireNotNull(prefs.currentChatHistoryScope())
        assertNotEquals(before.sessionId, after.sessionId)
        assertTrue(after.generation > before.generation)
        assertFalse(prefs.isCurrentChatHistoryScope(before))
        assertTrue(prefs.isCurrentChatHistoryScope(after))
    }

    @Test
    fun revokeAndRegrantRotateSessionAndInvalidateLateResults() {
        val prefs = UserPrefs(context)
        val before = requireNotNull(prefs.currentChatHistoryScope())
        assertTrue(prefs.setChatHistoryContextPermission(false))
        assertFalse(prefs.isCurrentChatHistoryScope(before))
        assertEquals(null, prefs.currentChatHistoryScope())

        assertTrue(prefs.setChatHistoryContextPermission(true))
        val after = requireNotNull(prefs.currentChatHistoryScope())
        assertNotEquals(before.sessionId, after.sessionId)
        assertTrue(after.generation > before.generation)
        assertFalse(prefs.isCurrentChatHistoryScope(before))
        assertTrue(prefs.isCurrentChatHistoryScope(after))
    }

    @Test
    fun profileSwitchChangesOwnerAndInvalidatesOldSnapshot() {
        val prefs = UserPrefs(context)
        val before = requireNotNull(prefs.currentChatHistoryScope())
        val nextProfile = "22222222-2222-4222-8222-222222222222"
        assertTrue(prefs.selectChatHistoryProfile(nextProfile))
        val after = requireNotNull(prefs.currentChatHistoryScope())
        assertEquals(nextProfile, after.profileId)
        assertNotEquals(before.sessionId, after.sessionId)
        assertFalse(prefs.isCurrentChatHistoryScope(before))
    }

    @Test
    fun malformedProfileIdentifierIsRejectedWithoutChangingScope() {
        val prefs = UserPrefs(context)
        val before = requireNotNull(prefs.currentChatHistoryScope())
        assertFalse(prefs.selectChatHistoryProfile("not-a-uuid"))
        assertEquals(before, prefs.currentChatHistoryScope())
    }
}
