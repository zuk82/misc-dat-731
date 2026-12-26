package com.example.asu.observe

import com.example.asu.observe.MusicPlaybackBaselineStore.Baseline
import com.example.asu.observe.MusicPlaybackEvidence.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * Baseline MediaSession sebelum aksi. Baseline pertama untuk satu taskId tidak boleh
 * ditimpa oleh percobaan berikutnya, supaya "lagu sudah diputar sebelumnya" tetap
 * terdeteksi ketika rencana dijalankan ulang/dilanjutkan.
 */
class MusicPlaybackBaselineStoreTest {

    @Before
    fun setUp() = MusicPlaybackBaselineStore.clearForTest()

    @After
    fun tearDown() = MusicPlaybackBaselineStore.clearForTest()

    private fun baseline(title: String) = Baseline(
        state = PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, title),
        expectedTitle = "Bunga",
        expectedPackage = MusicPlaybackEvidence.MUSICOLET_PACKAGE
    )

    @Test
    fun firstRecordWinsSoAlreadyPlayingStateSurvivesResume() {
        MusicPlaybackBaselineStore.record("task-1", baseline("Lagu Lama"))
        MusicPlaybackBaselineStore.record("task-1", baseline("Lagu Lain"))

        assertEquals(
            PlaybackState.Playing(MusicPlaybackEvidence.MUSICOLET_PACKAGE, "Lagu Lama"),
            MusicPlaybackBaselineStore.get("task-1")?.state
        )
    }

    @Test
    fun blankTaskIdIsIgnored() {
        MusicPlaybackBaselineStore.record("", baseline("Bunga"))
        assertNull(MusicPlaybackBaselineStore.get(""))
    }

    @Test
    fun clearRemovesOnlyTheGivenTask() {
        MusicPlaybackBaselineStore.record("task-1", baseline("Bunga"))
        MusicPlaybackBaselineStore.record("task-2", baseline("Bunga"))
        MusicPlaybackBaselineStore.clear("task-1")

        assertNull(MusicPlaybackBaselineStore.get("task-1"))
        assertEquals("Bunga", (MusicPlaybackBaselineStore.get("task-2")?.state as PlaybackState.Playing).title)
    }

    @Test
    fun oldestEntriesAreEvictedPastCapacity() {
        val count = MusicPlaybackBaselineStore.MAX_ENTRIES + 3
        for (i in 0 until count) {
            MusicPlaybackBaselineStore.record("task-$i", baseline("Bunga"))
        }
        assertNull(MusicPlaybackBaselineStore.get("task-0"))
        assertEquals(
            "Bunga",
            (MusicPlaybackBaselineStore.get("task-${count - 1}")?.state as PlaybackState.Playing).title
        )
    }
}
