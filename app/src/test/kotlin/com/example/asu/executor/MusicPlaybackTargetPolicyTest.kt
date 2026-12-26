package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aplikasi target tidak tersedia untuk permintaan musik generik harus gagal
 * dengan pesan jujur; hanya satu kandidat unik atau default yang valid yang
 * boleh menghasilkan target — tidak pernah fuzzy-match ke aplikasi arbitrer.
 */
class MusicPlaybackTargetPolicyTest {

    @Test
    fun defaultMusicAppWinsOverMultipleCandidates() {
        val result = MusicPlaybackTargetPolicy.resolve(
            defaultPackage = "in.krosbits.musicolet",
            candidates = listOf("in.krosbits.musicolet", "com.spotify.music", "com.apple.android.music")
        )
        assertEquals(MusicPlaybackTargetPolicy.Result.Resolved("in.krosbits.musicolet"), result)
    }

    @Test
    fun singleInstalledMusicAppIsResolvedWithoutDefault() {
        val result = MusicPlaybackTargetPolicy.resolve(
            defaultPackage = null,
            candidates = listOf("in.krosbits.musicolet")
        )
        assertEquals(MusicPlaybackTargetPolicy.Result.Resolved("in.krosbits.musicolet"), result)
    }

    @Test
    fun noMusicAppInstalledFailsClosedWithActionableMessage() {
        val result = MusicPlaybackTargetPolicy.resolve(defaultPackage = null, candidates = emptyList())
        assertEquals(MusicPlaybackTargetPolicy.Result.NoMusicAppInstalled, result)
        val message = MusicPlaybackTargetPolicy.failureMessage(result)
        assertTrue(message.contains("tidak ditemukan"))
        assertTrue(message.contains("Sebutkan nama aplikasi musik"))
    }

    @Test
    fun multipleMusicAppsWithoutDefaultAreAmbiguous() {
        val result = MusicPlaybackTargetPolicy.resolve(
            defaultPackage = null,
            candidates = listOf("in.krosbits.musicolet", "com.spotify.music")
        )
        assertEquals(MusicPlaybackTargetPolicy.Result.AmbiguousNoDefault, result)
        val message = MusicPlaybackTargetPolicy.failureMessage(result)
        assertTrue(message.contains("beberapa aplikasi musik"))
        assertTrue(message.contains("Sebutkan nama aplikasi musik"))
    }

    @Test
    fun blankDefaultFallsBackToCandidates() {
        val result = MusicPlaybackTargetPolicy.resolve(
            defaultPackage = " ",
            candidates = listOf("com.mi.player")
        )
        assertEquals(MusicPlaybackTargetPolicy.Result.Resolved("com.mi.player"), result)
    }

    @Test
    fun duplicateCandidatesAreTreatedAsOneApp() {
        val result = MusicPlaybackTargetPolicy.resolve(
            defaultPackage = null,
            candidates = listOf("in.krosbits.musicolet", "in.krosbits.musicolet")
        )
        assertEquals(MusicPlaybackTargetPolicy.Result.Resolved("in.krosbits.musicolet"), result)
    }

    @Test
    fun resolvedHasNoFailureMessage() {
        assertEquals(
            "",
            MusicPlaybackTargetPolicy.failureMessage(
                MusicPlaybackTargetPolicy.Result.Resolved("in.krosbits.musicolet")
            )
        )
    }
}
