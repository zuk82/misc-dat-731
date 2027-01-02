package com.example.asu.planner

import com.example.asu.observe.ScreenDigest
import com.example.asu.observe.UiElementSnapshot
import org.junit.Assert.*
import org.junit.Test

class PublicationIntentTest {
    private fun node(name: String, button: Boolean = false) = UiElementSnapshot(name, "org.board", "TEXT", "View",
        text = name, left = 0, top = 0, right = 10, bottom = 10, clickable = button)
    @Test fun requiresExactVisibleDraftAndUniqueControl() {
        val intent = requireNotNull(PublicationIntent.parse("Tolong publikasikan artikel Lembah Biru"))
        val title = node("Draf artikel Lembah Biru")
        val button = node("Terbitkan", true)
        fun ready(vararg nodes: UiElementSnapshot) = intent.matches(ScreenDigest("org.board", emptyList(), nodes.toList()))
        assertTrue(ready(title, button))
        assertFalse(ready(title, button, button))
        assertFalse(ready(title, button.copy(enabled = false)))
        assertFalse(ready(title.copy(packageName = "other.org"), button))
        assertFalse(ready(title, button, node("Artikel Lembah Biru terbit")))
    }
    @Test fun negationQuestionsAndCompoundsCannotAuthorize() {
        listOf("Jangan terbitkan artikel Kenari", "Terbitkan artikel Melati dan Kenari", "Terbitkan artikel Nanti",
            "Terbitkan artikel Merah?").forEach { assertNull(PublicationIntent.parse(it)) }
    }
}
