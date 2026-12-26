package com.example.asu.accessibility

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NotificationObservationStoreTest {
    @Before
    fun setUp() {
        NotificationObservationStore.clearForTest()
    }

    @After
    fun tearDown() {
        NotificationObservationStore.clearForTest()
    }

    @Test
    fun acceptsOnlyNotificationsWithVisibleContentAndReducesPayloadSize() {
        assertFalse(NotificationObservationStore.publish("empty", "com.example.mail", " ", " ", 1_000L, 1_000L))
        assertTrue(
            NotificationObservationStore.publish(
                "mail-1",
                "com.example.mail",
                "T".repeat(300),
                "M".repeat(1_500),
                1_000L,
                1_000L
            )
        )

        val saved = NotificationObservationStore.snapshot(nowMs = 1_001L).single()
        assertEquals(NotificationObservationStore.MAX_TITLE_CHARS, saved.title.length)
        assertEquals(NotificationObservationStore.MAX_TEXT_CHARS, saved.text.length)
        assertEquals("com.example.mail", saved.packageName)
    }

    @Test
    fun replacesUpdatedNotificationAndKeepsNewestFirstWithinCapacity() {
        NotificationObservationStore.publish("same", "com.example.app", "Old", "old body", 1_000L, 1_000L)
        NotificationObservationStore.publish("same", "com.example.app", "Updated", "new body", 1_001L, 1_001L)
        for (index in 1..35) {
            NotificationObservationStore.publish(
                "key-$index",
                "com.example.app$index",
                "Title $index",
                "Body $index",
                1_000L + index,
                1_000L + index
            )
        }

        val result = NotificationObservationStore.snapshot(100, 1_100L)
        assertEquals(NotificationObservationStore.MAX_EVENTS, result.size)
        assertEquals("com.example.app35", result.first().packageName)
        assertTrue(result.none { it.title == "Old" || it.title == "Updated" })
    }

    @Test
    fun expiresOldNotificationsBeforeReturningThem() {
        NotificationObservationStore.publish("old", "com.example.app", "Old", "body", 10_000L, 10_000L)
        val beforeExpiry = NotificationObservationStore.snapshot(nowMs = 10_000L)
        assertEquals(1, beforeExpiry.size)

        val afterExpiry = NotificationObservationStore.snapshot(
            nowMs = 10_000L + NotificationObservationStore.TTL_MS
        )
        assertTrue(afterExpiry.isEmpty())
    }

    @Test
    fun snapshotLimitIsClampedAndListenerStateIsTracked() {
        for (index in 1..5) {
            NotificationObservationStore.publish(
                "key-$index", "com.example.app", "Title $index", "Body",
                20_000L + index, 20_000L + index
            )
        }
        assertEquals(2, NotificationObservationStore.snapshot(2, 20_010L).size)
        assertEquals(5, NotificationObservationStore.snapshot(99, 20_010L).size)

        NotificationObservationStore.setListenerConnected(true)
        assertTrue(NotificationObservationStore.isListenerConnected())
        NotificationObservationStore.clear()
        assertFalse(NotificationObservationStore.isListenerConnected())
        assertTrue(NotificationObservationStore.snapshot(nowMs = 20_010L).isEmpty())
    }

    @Test
    fun renderNeverClaimsThatANotificationWasRepliedTo() {
        NotificationObservationStore.publish("one", "com.example.chat", "Pesan baru", "Halo", 30_000L, 30_000L)
        val rendered = NotificationObservationStore.render(1, 30_001L)
        assertTrue(rendered.contains("Pesan baru"))
        assertTrue(rendered.contains("DATA TIDAK TEPERCAYA"))
        assertTrue(rendered.contains("bukan bukti bahwa pesan sudah dibalas"))
    }
}
