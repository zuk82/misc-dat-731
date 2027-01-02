package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * (M-5) Resolusi target openApp harus deterministik: kecocokan persis menang, kecocokan
 * sebagian hanya dipakai bila tunggal, dan beberapa kandidat parsial gagal-tertutup
 * (tidak pernah memilih provider secara arbitrer).
 */
class MusicPlayerTargetResolverTest {

    private fun candidate(pkg: String, label: String) =
        MusicPlayerTargetResolver.LauncherCandidate(packageName = pkg, label = label)

    private val musicolet = candidate("in.krosbits.musicolet", "Musicolet")
    private val youtubeMusic = candidate("com.google.android.apps.youtube.music", "YouTube Music")
    private val spotify = candidate("com.spotify.music", "Spotify")

    @Test
    fun exactLabelMatchWinsOverOtherPartialMatches() {
        val resolution = MusicPlayerTargetResolver.selectLauncherCandidate(
            trimmed = "Spotify",
            aliasTarget = "spotify",
            candidates = listOf(musicolet, youtubeMusic, spotify)
        )
        assertEquals(
            MusicPlayerTargetResolver.AppLaunchResolution.Resolved("com.spotify.music"),
            resolution
        )
    }

    @Test
    fun exactPackageMatchWinsOverPartialLabelMatches() {
        val resolution = MusicPlayerTargetResolver.selectLauncherCandidate(
            trimmed = "com.spotify.music",
            aliasTarget = "com.spotify.music",
            candidates = listOf(musicolet, youtubeMusic, spotify)
        )
        assertEquals(
            MusicPlayerTargetResolver.AppLaunchResolution.Resolved("com.spotify.music"),
            resolution
        )
    }

    @Test
    fun uniquePartialMatchStillResolves() {
        val resolution = MusicPlayerTargetResolver.selectLauncherCandidate(
            trimmed = "Musico",
            aliasTarget = "musico",
            candidates = listOf(musicolet, youtubeMusic)
        )
        assertEquals(
            MusicPlayerTargetResolver.AppLaunchResolution.Resolved("in.krosbits.musicolet"),
            resolution
        )
    }

    @Test
    fun ambiguousPartialMatchFailsClosedInsteadOfChoosingArbitrarily() {
        val resolution = MusicPlayerTargetResolver.selectLauncherCandidate(
            trimmed = "Music",
            aliasTarget = "music",
            candidates = listOf(musicolet, youtubeMusic, spotify)
        )
        assertTrue("Beberapa kandidat harus gagal-tertutup", resolution is MusicPlayerTargetResolver.AppLaunchResolution.Failed)
        val message = (resolution as MusicPlayerTargetResolver.AppLaunchResolution.Failed).message
        assertTrue("Pesan harus menyebut kandidat", message.contains("in.krosbits.musicolet"))
        assertTrue("Pesan harus menyebut kandidat", message.contains("com.google.android.apps.youtube.music"))
    }

    @Test
    fun duplicateExactLabelFromTwoPackagesFailsClosed() {
        val duplicateA = candidate("com.example.music.a", "Music")
        val duplicateB = candidate("com.example.music.b", "Music")
        val resolution = MusicPlayerTargetResolver.selectLauncherCandidate(
            trimmed = "Music",
            aliasTarget = "music",
            candidates = listOf(duplicateA, duplicateB, spotify)
        )
        assertTrue(
            "Label persis ganda harus gagal-tertutup",
            resolution is MusicPlayerTargetResolver.AppLaunchResolution.Failed
        )
        val message = (resolution as MusicPlayerTargetResolver.AppLaunchResolution.Failed).message
        assertTrue(message.contains("com.example.music.a"))
        assertTrue(message.contains("com.example.music.b"))
    }

    @Test
    fun duplicateExactAliasLabelFromTwoPackagesFailsClosed() {
        val duplicateA = candidate("com.example.player.a", "YT Music")
        val duplicateB = candidate("com.example.player.b", "YT Music")
        val resolution = MusicPlayerTargetResolver.selectLauncherCandidate(
            trimmed = "ytmusic",
            aliasTarget = "yt music",
            candidates = listOf(duplicateA, duplicateB, spotify)
        )
        assertTrue(
            "Alias label persis ganda harus gagal-tertutup",
            resolution is MusicPlayerTargetResolver.AppLaunchResolution.Failed
        )
        val message = (resolution as MusicPlayerTargetResolver.AppLaunchResolution.Failed).message
        assertTrue(message.contains("com.example.player.a"))
        assertTrue(message.contains("com.example.player.b"))
    }

    @Test
    fun noMatchReportsNotFound() {
        val resolution = MusicPlayerTargetResolver.selectLauncherCandidate(
            trimmed = "Tidal",
            aliasTarget = "tidal",
            candidates = listOf(musicolet, spotify)
        )
        assertTrue(resolution is MusicPlayerTargetResolver.AppLaunchResolution.Failed)
        assertTrue(
            (resolution as MusicPlayerTargetResolver.AppLaunchResolution.Failed).message
                .contains("tidak ditemukan")
        )
    }
}
