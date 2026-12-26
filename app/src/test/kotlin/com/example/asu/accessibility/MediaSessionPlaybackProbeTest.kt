package com.example.asu.accessibility

import com.example.asu.observe.MusicPlaybackEvidence
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * F1 (audit lanjutan): pemilihan sesi MediaSession harus TARGET-AWARE dan deterministik.
 * Sesi PLAYING milik aplikasi lain tidak boleh menggantikan pemutar target, dan target
 * yang tidak diketahui harus gagal-tertutup (bukan memilih sesi pertama secara arbitrer).
 */
class MediaSessionPlaybackProbeTest {

    private val spotify = "com.spotify.music"
    private val musicolet = MusicPlaybackEvidence.MUSICOLET_PACKAGE

    private fun session(pkg: String, title: String) =
        MediaSessionPlaybackProbe.PlayingSession(pkg, title)

    @Test
    fun targetPlayerIsSelectedRegardlessOfSessionOrdering() {
        val forward = listOf(session(spotify, "Bunga"), session(musicolet, "Lagu Lain"))
        val reversed = forward.reversed()

        assertEquals(
            MusicPlaybackEvidence.PlaybackState.Playing(spotify, "Bunga"),
            MediaSessionPlaybackProbe.selectPlayingSession(forward, spotify)
        )
        assertEquals(
            "Urutan sesi tidak boleh memengaruhi hasil",
            MusicPlaybackEvidence.PlaybackState.Playing(spotify, "Bunga"),
            MediaSessionPlaybackProbe.selectPlayingSession(reversed, spotify)
        )
    }

    @Test
    fun foreignPlayingSessionNeverVerifiesTheTarget() {
        // Target Spotify, tetapi hanya Musicolet yang memutar -> target dianggap NotPlaying.
        assertEquals(
            MusicPlaybackEvidence.PlaybackState.NotPlayingPackage(spotify),
            MediaSessionPlaybackProbe.selectPlayingSession(listOf(session(musicolet, "Bunga")), spotify)
        )
    }

    @Test
    fun unknownTargetFailsClosedInsteadOfPickingFirstSession() {
        val sessions = listOf(session(spotify, "Bunga"), session(musicolet, "Lagu Lain"))
        assertEquals(
            MusicPlaybackEvidence.PlaybackState.Unavailable,
            MediaSessionPlaybackProbe.selectPlayingSession(sessions, null)
        )
        assertEquals(
            MusicPlaybackEvidence.PlaybackState.Unavailable,
            MediaSessionPlaybackProbe.selectPlayingSession(sessions, "   ")
        )
    }

    @Test
    fun currentUsesTargetAwareSelectionThroughTheReaderSeam() {
        val context = android.content.ContextWrapper(null)
        MediaSessionPlaybackProbe.sessionReaderOverride = {
            listOf(session(musicolet, "Bunga"), session(spotify, "Lagu Lain"))
        }
        try {
            assertEquals(
                MusicPlaybackEvidence.PlaybackState.Playing(spotify, "Lagu Lain"),
                MediaSessionPlaybackProbe.current(context, spotify)
            )
        } finally {
            MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }

    @Test
    fun baselineAndObservationSelectSameTargetAcrossReversedSessionOrdering() {
        val context = android.content.ContextWrapper(null)
        // Baseline and observation see the two players in opposite order; a third read has
        // only the foreign player. The target must be selected identically in every case.
        val reads = ArrayDeque(
            listOf(
                listOf(session(musicolet, "Bunga"), session(spotify, "Lagu Lain")),
                listOf(session(spotify, "Lagu Lain"), session(musicolet, "Bunga")),
                listOf(session(musicolet, "Bunga"))
            )
        )
        MediaSessionPlaybackProbe.sessionReaderOverride = { reads.removeFirst() }
        try {
            val baseline = MediaSessionPlaybackProbe.current(context, spotify)
            val observation = MediaSessionPlaybackProbe.current(context, spotify)
            val foreignOnly = MediaSessionPlaybackProbe.current(context, spotify)
            assertEquals(
                "Baseline dan observasi harus memilih pemutar target yang sama",
                MusicPlaybackEvidence.PlaybackState.Playing(spotify, "Lagu Lain"),
                baseline
            )
            assertEquals(
                "Urutan sesi yang dibalik tidak boleh mengubah pemutar yang dipilih",
                baseline,
                observation
            )
            assertEquals(
                "Tanpa sesi target, pemutar asing tidak boleh menggantikannya; identitas target tetap disimpan",
                MusicPlaybackEvidence.PlaybackState.NotPlayingPackage(spotify),
                foreignOnly
            )
        } finally {
            MediaSessionPlaybackProbe.sessionReaderOverride = null
        }
    }
}
