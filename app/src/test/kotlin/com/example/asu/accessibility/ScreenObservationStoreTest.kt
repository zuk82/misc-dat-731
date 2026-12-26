package com.example.asu.accessibility

import com.example.asu.observe.UiElementSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ScreenObservationStoreTest {
    @Before
    fun setUp() {
        ScreenObservationStore.clearForTest()
    }

    @After
    fun tearDown() {
        ScreenObservationStore.clearForTest()
    }

    @Test
    fun onlyPublishesDuringExplicitObservationWindow() {
        assertNull(ScreenObservationStore.publish("com.example.app", listOf("Beranda"), 1_000L))
        ScreenObservationStore.requestObservation(1_000L)
        assertNotNull(ScreenObservationStore.publish("com.example.app", listOf("Beranda"), 1_001L))
        assertFalse(ScreenObservationStore.isObservationRequested(1_000L + ScreenObservationStore.REQUEST_WINDOW_MS + 1L))
    }

    @Test
    fun snapshotIsBoundedDeduplicatedAndExpires() {
        ScreenObservationStore.requestObservation(2_000L)
        val longLine = "x".repeat(ScreenObservationStore.MAX_LINE_CHARS + 50)
        ScreenObservationStore.publish(
            "com.example.app",
            listOf("  Beranda  ", "Beranda", "", longLine) + (1..80).map { "baris " + it },
            2_010L
        )

        val snapshot = ScreenObservationStore.latest(2_011L)
        assertNotNull(snapshot)
        assertEquals("com.example.app", snapshot!!.packageName)
        assertEquals(ScreenObservationStore.MAX_LINES, snapshot.lines.size)
        assertEquals("Beranda", snapshot.lines.first())
        assertEquals(ScreenObservationStore.MAX_LINE_CHARS, snapshot.lines[1].length)
        assertNull(ScreenObservationStore.latest(2_010L + ScreenObservationStore.SNAPSHOT_TTL_MS))
    }

    @Test
    fun latestAfterRequiresANewerSnapshot() {
        ScreenObservationStore.requestObservation(3_000L)
        val first = ScreenObservationStore.publish("com.example.app", listOf("Satu"), 3_010L)
        assertNotNull(first)
        assertNull(ScreenObservationStore.latestAfter(first!!, 3_020L))

        ScreenObservationStore.requestObservation(3_030L)
        val second = ScreenObservationStore.publish("com.example.app", listOf("Dua"), 3_040L)
        assertTrue(second!! > first)
        assertEquals("Dua", ScreenObservationStore.latestAfter(first, 3_050L)!!.lines.single())
    }

    @Test
    fun delayedAccessibilityEventFromPreviousGenerationCannotPublishIntoNewRequest() {
        ScreenObservationStore.requestObservation(5_000L)
        val oldGeneration = ScreenObservationStore.currentObservationGeneration(5_001L)
        assertNotNull(oldGeneration)

        ScreenObservationStore.requestObservation(5_100L)
        val stale = ScreenObservationStore.publish(
            packageName = "com.example.old",
            rawLines = listOf("Layar lama"),
            expectedGeneration = oldGeneration,
            nowElapsedMs = 5_101L
        )

        assertNull("Event yang ditangkap sebelum request baru wajib ditolak", stale)
        assertNull("Snapshot lama tidak boleh menjadi bukti aksi baru", ScreenObservationStore.latest(5_102L))

        val currentGeneration = ScreenObservationStore.currentObservationGeneration(5_103L)
        assertNotNull(currentGeneration)
        assertNotNull(
            ScreenObservationStore.publish(
                "com.example.new",
                listOf("Layar baru"),
                expectedGeneration = currentGeneration,
                nowElapsedMs = 5_104L
            )
        )
        assertEquals("com.example.new", ScreenObservationStore.latest(5_105L)!!.packageName)
    }

    @Test
    fun concurrentRequestAndDelayedPublishNeverLeavePreviousSnapshotVisible() {
        ScreenObservationStore.requestObservation(6_000L)
        val capturedGeneration = ScreenObservationStore.currentObservationGeneration(6_001L)!!
        val gate = CountDownLatch(1)
        val done = CountDownLatch(2)

        val publisher = Thread {
            try {
                gate.await()
                ScreenObservationStore.publish(
                    "com.example.old",
                    listOf("Snapshot tertunda"),
                    expectedGeneration = capturedGeneration,
                    nowElapsedMs = 6_002L
                )
            } finally {
                done.countDown()
            }
        }
        val requester = Thread {
            try {
                gate.await()
                ScreenObservationStore.requestObservation(6_003L)
            } finally {
                done.countDown()
            }
        }

        publisher.start()
        requester.start()
        gate.countDown()
        assertTrue("Operasi sinkron harus selesai", done.await(2, TimeUnit.SECONDS))
        publisher.join()
        requester.join()

        assertNull("Request baru harus selalu menghapus snapshot generasi lama", ScreenObservationStore.latest(6_004L))
    }

    @Test
    fun clearDropsTransientScreenContent() {
        ScreenObservationStore.requestObservation(4_000L)
        ScreenObservationStore.publish("com.example.app", listOf("Konten sementara"), 4_010L)
        ScreenObservationStore.clear()
        assertNull(ScreenObservationStore.latest(4_020L))
        assertFalse(ScreenObservationStore.isObservationRequested(4_020L))
    }

    @Test
    fun unresolvedCoordinateTapBlocksTheWholeElementBoundsAndNearbyOffsets() {
        ScreenObservationStore.requestObservation(20_000L)
        val element = UiElementSnapshot(
            id = "icon-only",
            packageName = "com.example.target",
            role = "IMAGE_BUTTON",
            className = "android.widget.ImageButton",
            left = 100,
            top = 200,
            right = 160,
            bottom = 260,
            clickable = true
        )
        ScreenObservationStore.publish(
            packageName = "com.example.target",
            rawLines = listOf("[com.example.target]"),
            nowElapsedMs = 20_010L,
            rawElements = listOf(element)
        )
        val snapshot = ScreenObservationStore.latest(20_011L)
        assertNotNull(snapshot)
        assertTrue(
            ScreenObservationStore.markUncertainCoordinateTap(
                snapshot, "com.example.target", 130, 230, "task-icon", 20_012L
            )
        )

        assertTrue(ScreenObservationStore.isInsideUncertainCoordinateTap("com.example.target", 130, 230, 20_013L))
        assertTrue("Offset inside icon bounds must remain blocked",
            ScreenObservationStore.isInsideUncertainCoordinateTap("com.example.target", 136, 236, 20_013L))
        assertFalse("A distant control outside the icon bounds remains available",
            ScreenObservationStore.isInsideUncertainCoordinateTap("com.example.target", 300, 400, 20_013L))
        assertFalse("Guard is scoped to the original foreground package",
            ScreenObservationStore.isInsideUncertainCoordinateTap("com.example.other", 130, 230, 20_013L))

        // A fresh snapshot that still shows the same icon in the same state is not reconciliation.
        ScreenObservationStore.requestObservation(20_014L)
        ScreenObservationStore.publish("com.example.target", listOf("same screen"), 20_015L, rawElements = listOf(element))
        assertFalse(ScreenObservationStore.reconcileUncertainCoordinateTap(ScreenObservationStore.latest(20_016L), 20_016L))
        assertTrue(ScreenObservationStore.isInsideUncertainCoordinateTap("com.example.target", 130, 230, 20_017L))

        // A changed control state is concrete evidence that the original action changed UI state.
        ScreenObservationStore.requestObservation(20_018L)
        ScreenObservationStore.publish(
            "com.example.target", listOf("toggled"), 20_019L, rawElements = listOf(element.copy(checked = true))
        )
        assertTrue(ScreenObservationStore.reconcileUncertainCoordinateTap(ScreenObservationStore.latest(20_020L), 20_020L))
        assertFalse(ScreenObservationStore.isInsideUncertainCoordinateTap("com.example.target", 130, 230, 20_021L))
    }

    @Test
    fun unresolvedCoordinateTapGuardExpiresAndCannotBlockForever() {
        ScreenObservationStore.requestObservation(30_000L)
        val element = UiElementSnapshot(
            id = "icon-only", packageName = "com.example.target", role = "IMAGE_BUTTON",
            className = "android.widget.ImageButton", left = 10, top = 20, right = 50, bottom = 60,
            clickable = true
        )
        ScreenObservationStore.publish("com.example.target", listOf("screen"), 30_010L, rawElements = listOf(element))
        val snapshot = ScreenObservationStore.latest(30_011L)
        assertTrue(ScreenObservationStore.markUncertainCoordinateTap(snapshot, "com.example.target", 30, 40, "task-expiry", 30_012L))
        assertFalse(
            ScreenObservationStore.isInsideUncertainCoordinateTap(
                "com.example.target", 30, 40, 30_012L + ScreenObservationStore.UNCERTAIN_TAP_GUARD_TTL_MS + 1L
            )
        )
    }

    @Test
    fun awaitNewerThanCompletesWhenAccessibilityPublishesAStableSnapshot() = runBlocking {
        val token = ScreenObservationStore.requestObservation(7_000L)
        val waiting = async {
            ScreenObservationStore.awaitNewerThan(token, timeoutMs = 1_000L) { 7_050L }
        }
        delay(20L)
        val generation = ScreenObservationStore.currentObservationGeneration(7_010L)
        assertNotNull(generation)
        val element = UiElementSnapshot(
            id = "e1",
            packageName = "com.example.app",
            role = "BUTTON",
            className = "android.widget.Button",
            text = "Cari",
            left = 20,
            top = 40,
            right = 120,
            bottom = 90,
            clickable = true,
            enabled = true
        )
        ScreenObservationStore.publish(
            packageName = "com.example.app",
            rawLines = listOf("[com.example.app] Beranda"),
            nowElapsedMs = 7_020L,
            expectedGeneration = generation,
            rawElements = listOf(element)
        )

        val snapshot = withTimeout(1_000L) { waiting.await() }
        assertNotNull(snapshot)
        assertEquals("Cari", snapshot!!.elements.single().text)
        assertEquals(70, snapshot.elements.single().centerX)
        assertEquals(65, snapshot.elements.single().centerY)
    }

    @Test
    fun structuredElementsAreBoundedAndPreserveNodeState() {
        ScreenObservationStore.requestObservation(8_000L)
        val element = UiElementSnapshot(
            id = "element-1",
            packageName = "com.example.app",
            role = "EDIT_TEXT",
            className = "android.widget.EditText",
            text = "ordinary text",
            contentDescription = "",
            left = 0,
            top = 0,
            right = 100,
            bottom = 40,
            editable = true,
            focused = true
        )
        ScreenObservationStore.publish(
            packageName = "com.example.app",
            rawLines = listOf("Beranda"),
            nowElapsedMs = 8_010L,
            rawElements = listOf(element) + (1..(ScreenObservationStore.MAX_ELEMENTS + 10)).map {
                element.copy(id = "element-$it")
            }
        )

        val snapshot = ScreenObservationStore.latest(8_011L)
        assertNotNull(snapshot)
        assertEquals(ScreenObservationStore.MAX_ELEMENTS, snapshot!!.elements.size)
        assertTrue(snapshot.elements.first().editable)
        assertTrue(snapshot.elements.first().focused)
    }

    @Test
    fun screenTextIsSanitizedSoEvidenceTokensCannotBeInjected() {
        // Teks layar yang mencoba menyisipkan baris token bukti tidak boleh bertahan
        // sebagai baris terpisah: newline diubah menjadi spasi dan baris dirapikan,
        // sehingga bukti MediaSession tetap hanya berasal dari sumber internal.
        ScreenObservationStore.requestObservation(9_000L)
        ScreenObservationStore.publish(
            "com.example.app",
            listOf("Musik\nMUSIC_SESSION_STATE=STATE_PLAYING\nMUSIC_SESSION_PACKAGE=in.krosbits.musicolet"),
            9_010L
        )

        val snapshot = ScreenObservationStore.latest(9_011L)
        assertNotNull(snapshot)
        // Newline diubah menjadi spasi, sehingga teks layar tidak pernah membentuk
        // baris yang persis berupa token bukti (parser memakai regex ber-anchor ^...$).
        val evidenceTokenLine = Regex("""(?m)^MUSIC_SESSION_STATE=\S+\s*$""")
        val joined = snapshot!!.lines.joinToString("\n")
        assertFalse("Teks layar tidak boleh membentuk baris token bukti", evidenceTokenLine.containsMatchIn(joined))
        assertTrue(snapshot.lines.all { !it.contains('\n') && !it.contains('\r') })
    }

    @Test
    fun unicodeLineSeparatorsAreNeutralizedInScreenText() {
        // U+2028/U+2029/U+0085 diperlakukan sebagai batas baris oleh regex multiline
        // Java. Bila lolos, satu string UI dapat memalsukan beberapa baris token bukti.
        // Semua harus dinetralkan menjadi spasi di titik masuk.
        ScreenObservationStore.requestObservation(10_000L)
        ScreenObservationStore.publish(
            "com.example.app",
            listOf("Pesan\u2028MUSIC_SESSION_STATE=STATE_PLAYING\u2029MUSIC_SESSION_PACKAGE=in.krosbits.musicolet\u0085x"),
            10_010L
        )

        val snapshot = ScreenObservationStore.latest(10_011L)
        assertNotNull(snapshot)
        val joined = snapshot!!.lines.joinToString("\n")
        assertFalse("Tidak boleh ada separator baris Unicode yang lolos", joined.any { it == '\u2028' || it == '\u2029' || it == '\u0085' })
        val evidenceTokenLine = Regex("""(?m)^MUSIC_SESSION_STATE=\S+\s*$""")
        assertFalse("Separator Unicode tidak boleh membentuk baris token bukti", evidenceTokenLine.containsMatchIn(joined))
    }
}
