package com.example.asu.planner

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import com.example.asu.executor.MusicPlaybackTargetPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * N2 (audit): target PELUNCURAN aplikasi terpisah dari target VERIFIKASI musik.
 *
 * Aplikasi yang dibuka lewat openApp belum tentu pemutar audio (mis. WhatsApp). Package
 * non-pemutar TIDAK boleh menjadi target MediaSession hanya karena berhasil dibuka;
 * target hanya sah bila pemutar tepercaya (package peluncuran yang lolos deteksi pemutar,
 * pemutar yang disebut eksplisit, atau permintaan generik lewat kategori APP_MUSIC).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MusicVerificationTargetResolverTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val shadowPm = Shadows.shadowOf(app.packageManager)

    private fun registerMusicApp(pkg: String) {
        val ai = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.MainActivity"
            enabled = true
            applicationInfo = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = pkg }
            nonLocalizedLabel = pkg
        }
        shadowPm.addOrUpdateActivity(ai)
        shadowPm.addIntentFilterForActivity(
            ComponentName(pkg, ai.name),
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory("android.intent.category.APP_MUSIC") }
        )
    }

    // --- Non-player OPEN_APP results must never become the music target ---

    @Test
    fun openingWhatsAppNeverBecomesMusicVerificationTarget() {
        assertNull(
            "WhatsApp yang dibuka untuk musik tidak boleh menjadi target MediaSession",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga", "com.whatsapp", app
            )
        )
    }

    @Test
    fun nonPlayerOpenAppResultIsNotMusicTarget() {
        assertNull(
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga", "com.example.notes", app
            )
        )
    }

    @Test
    fun unknownGoalWithNonPlayerLaunchFailsClosed() {
        assertNull(
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "lakukan sesuatu", "com.whatsapp", app
            )
        )
    }

    // --- Supported players remain valid targets ---

    @Test
    fun validatedSpotifyLaunchRemainsMusicTarget() {
        assertEquals(
            "com.spotify.music",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga", "com.spotify.music", app
            )
        )
    }

    @Test
    fun validatedMusicoletLaunchRemainsMusicTarget() {
        assertEquals(
            "in.krosbits.musicolet",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga", "in.krosbits.musicolet", app
            )
        )
    }

    // --- Explicit player selection is preserved ---

    @Test
    fun explicitMentionedPlayerWinsOverNonPlayerLaunch() {
        // Pengguna menyebut Spotify secara eksplisit; WhatsApp yang terbuka tidak boleh
        // mengalahkan pilihan pengguna.
        assertEquals(
            "com.spotify.music",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga di Spotify", "com.whatsapp", app
            )
        )
    }

    @Test
    fun explicitMentionedPlayerResolvesWithoutLaunchPackage() {
        assertEquals(
            "com.spotify.music",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga di Spotify", null, app
            )
        )
    }

    // --- Generic player behavior preserved via APP_MUSIC category ---

    @Test
    fun genericMusicRequestResolvesThroughCategoryWhenLaunchUnknown() {
        registerMusicApp("in.krosbits.musicolet")
        assertEquals(
            "in.krosbits.musicolet",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage("music", null, app)
        )
    }

    @Test
    fun genericMusicRequestWithMultiplePlayersFailsClosed() {
        registerMusicApp("in.krosbits.musicolet")
        registerMusicApp("com.spotify.music")
        assertNull(
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage("musik", null, app)
        )
    }

    @Test
    fun nonGenericGoalWithNoPlayerFailsClosed() {
        assertNull(
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage("buka sesuatu", null, app)
        )
    }

    // ================================================================
    // N2 (final audit): pemutar EKSPLISIT menang; pemutar yang salah tidak
    // boleh menimpa pilihan pengguna.
    // ================================================================

    @Test
    fun explicitSpotifyWithMusicoletLaunchedResolvesToSpotify() {
        assertEquals(
            "Pemutar eksplisit Spotify harus menang atas Musicolet yang diluncurkan",
            "com.spotify.music",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga di Spotify", "in.krosbits.musicolet", app
            )
        )
    }

    @Test
    fun explicitMusicoletWithSpotifyLaunchedResolvesToMusicolet() {
        assertEquals(
            "Pemutar eksplisit Musicolet harus menang atas Spotify yang diluncurkan",
            "in.krosbits.musicolet",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga di Musicolet", "com.spotify.music", app
            )
        )
    }

    @Test
    fun explicitSpotifyWithWhatsAppLaunchedResolvesToSpotify() {
        assertEquals(
            "com.spotify.music",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga di Spotify", "com.whatsapp", app
            )
        )
    }

    @Test
    fun explicitSpotifyWithSpotifyLaunchedIsAccepted() {
        assertEquals(
            "com.spotify.music",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga di Spotify", "com.spotify.music", app
            )
        )
    }

    @Test
    fun unmappedExplicitPlayerFailsClosedInsteadOfUsingLaunchedPlayer() {
        // Pengguna meminta pemutar yang tidak dapat dipetakan ke package pasti:
        // jangan jatuh ke pemutar lain yang kebetulan diluncurkan -> gagal-tertutup.
        assertNull(
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage(
                "Putar lagu Bunga di Apple Music", "in.krosbits.musicolet", app
            )
        )
    }

    // ================================================================
    // N2: resolusi APP_MUSIC tepercaya diterima walau nama package tidak
    // memuat kata "music"/"audio"/"media"; resolver sistem selalu ditolak.
    // ================================================================

    @Test
    fun trustedAppMusicPackageWithoutMusicMarkerIsAccepted() {
        // Package "com.acme.beatbox" tidak memuat penanda pemutar apa pun, tetapi
        // di-resolve tepercaya lewat kategori APP_MUSIC -> harus diterima.
        registerMusicApp("com.acme.beatbox")
        assertEquals(
            "com.acme.beatbox",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage("music", null, app)
        )
    }

    @Test
    fun systemResolverPackageIsRejected() {
        registerMusicApp("com.android.intentresolver")
        assertNull(
            "ResolverActivity tidak boleh pernah menjadi target pemutaran",
            MediaPlaybackVerificationPolicy.resolveMusicVerificationTargetPackage("musik", null, app)
        )
    }

    @Test
    fun systemResolverDefaultIsRejectedByPolicy() {
        assertEquals(
            MusicPlaybackTargetPolicy.Result.NoMusicAppInstalled,
            MusicPlaybackTargetPolicy.resolve(
                defaultPackage = "com.android.intentresolver",
                candidates = listOf("com.android.intentresolver")
            )
        )
        assertTrue(MusicPlaybackTargetPolicy.isSystemResolverPackage("com.android.intentresolver"))
        assertTrue(MusicPlaybackTargetPolicy.isSystemResolverPackage("android"))
        assertFalse(MusicPlaybackTargetPolicy.isSystemResolverPackage("com.acme.beatbox"))
    }
}
