package com.example.asu.observe

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Package pemutar target yang benar-benar di-resolve per tugas. Nilai pertama menang
 * (resume/replan tidak mengubah target), dan state tidak boleh bocor antar-tugas.
 */
class MusicPlaybackTargetStoreTest {

    @Before
    fun setUp() = MusicPlaybackTargetStore.clearForTest()

    @After
    fun tearDown() = MusicPlaybackTargetStore.clearForTest()

    @Test
    fun firstRecordWinsSoResumeKeepsResolvedPlayer() {
        MusicPlaybackTargetStore.record("task-1", "com.spotify.music")
        MusicPlaybackTargetStore.record("task-1", "in.krosbits.musicolet")

        assertEquals("com.spotify.music", MusicPlaybackTargetStore.get("task-1"))
    }

    @Test
    fun blankTaskIdOrPackageIsIgnored() {
        MusicPlaybackTargetStore.record("", "com.spotify.music")
        MusicPlaybackTargetStore.record("task-1", "   ")

        assertNull(MusicPlaybackTargetStore.get(""))
        assertNull(MusicPlaybackTargetStore.get("task-1"))
    }

    @Test
    fun targetDoesNotLeakBetweenTasks() {
        MusicPlaybackTargetStore.record("task-1", "com.spotify.music")
        MusicPlaybackTargetStore.record("task-2", "in.krosbits.musicolet")

        assertEquals("com.spotify.music", MusicPlaybackTargetStore.get("task-1"))
        assertEquals("in.krosbits.musicolet", MusicPlaybackTargetStore.get("task-2"))
        assertNull(MusicPlaybackTargetStore.get("task-3"))
    }

    @Test
    fun clearRemovesOnlyTheGivenTask() {
        MusicPlaybackTargetStore.record("task-1", "com.spotify.music")
        MusicPlaybackTargetStore.record("task-2", "in.krosbits.musicolet")
        MusicPlaybackTargetStore.clear("task-1")

        assertNull(MusicPlaybackTargetStore.get("task-1"))
        assertEquals("in.krosbits.musicolet", MusicPlaybackTargetStore.get("task-2"))
    }
}
