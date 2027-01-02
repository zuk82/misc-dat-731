package com.example.asu.accessibility

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.observe.MusicPlaybackEvidence

/**
 * Probe MediaSession nyata untuk [MusicPlaybackEvidence].
 *
 * Membaca sesi MediaSession aktif melalui komponen Notification Listener aSu.
 * Tanpa izin Notification Access, `getActiveSessions` melempar `SecurityException`;
 * itu dipetakan ke [MusicPlaybackEvidence.PlaybackState.Unavailable] dan tidak
 * pernah dianggap bukti pemutaran.
 */
object MediaSessionPlaybackProbe {
    private const val TAG = "aSuMediaSession"

    /** Sesi MediaSession yang sedang berstatus PLAYING, diringkas agar dapat diuji tanpa Android. */
    internal data class PlayingSession(val packageName: String, val title: String)

    /**
     * Seam pengujian/observasi: sumber daftar sesi PLAYING. Mengembalikan `null` bila
     * akses MediaSession tidak tersedia (mis. SecurityException). Bila diisi, pembacaan
     * MediaSession nyata dilewati. Dipakai untuk menguji pemilihan sesi target-aware.
     */
    internal var sessionReaderOverride: ((Context) -> List<PlayingSession>?)? = null

    /**
     * Keadaan pemutaran untuk [expectedPackage].
     *
     * Pemilihan sesi bersifat TARGET-AWARE dan deterministik:
     * - Paket target diketahui: hanya sesi milik paket itu yang dilaporkan. Bila paket
     *   itu tidak memutar apa pun -> [MusicPlaybackEvidence.PlaybackState.NotPlaying];
     *   sesi aplikasi lain TIDAK pernah menggantikannya (mencegah aplikasi lain lolos
     *   verifikasi, dan mencegah baseline/observasi membandingkan dua aplikasi berbeda).
     * - Paket target tidak diketahui (null/kosong): [MusicPlaybackEvidence.PlaybackState.Unavailable]
     *   (eksplisit tak dapat dipastikan), bukan sesi PLAYING pertama yang arbitrer.
     *
     * Tidak ada default ke satu aplikasi.
     */
    internal fun current(
        context: Context,
        expectedPackage: String? = null
    ): MusicPlaybackEvidence.PlaybackState {
        val playing = sessionReaderOverride?.invoke(context)
            ?: readPlayingSessions(context)
            ?: return MusicPlaybackEvidence.PlaybackState.Unavailable
        return selectPlayingSession(playing, expectedPackage)
    }

    /**
     * Keputusan murni: pilih sesi target dari daftar sesi PLAYING. Mengembalikan
     * [MusicPlaybackEvidence.PlaybackState.Unavailable] bila target tak diketahui, atau
     * [MusicPlaybackEvidence.PlaybackState.NotPlayingPackage] (identitas target tetap
     * disimpan) bila target diketahui tetapi tidak memutar. Urutan daftar tidak pernah
     * memengaruhi hasil.
     */
    internal fun selectPlayingSession(
        playing: List<PlayingSession>,
        expectedPackage: String?
    ): MusicPlaybackEvidence.PlaybackState {
        if (expectedPackage.isNullOrBlank()) return MusicPlaybackEvidence.PlaybackState.Unavailable
        val match = playing.firstOrNull { it.packageName.equals(expectedPackage, ignoreCase = true) }
        return if (match != null) {
            MusicPlaybackEvidence.PlaybackState.Playing(match.packageName, match.title)
        } else {
            // Target diketahui tetapi tidak memutar: simpan identitas package agar
            // baseline terikat pada target yang sama (integritas identitas baseline).
            MusicPlaybackEvidence.PlaybackState.NotPlayingPackage(expectedPackage)
        }
    }

    /** Membaca sesi PLAYING nyata; `null` bila akses tidak tersedia. */
    private fun readPlayingSessions(context: Context): List<PlayingSession>? {
        val appContext = try { context.applicationContext ?: context } catch (_: Exception) { context }
        val manager = try {
            appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        } catch (_: Exception) {
            null
        } ?: return null

        val component = ComponentName(appContext, ASuNotificationListenerService::class.java)
        val sessions = try {
            manager.getActiveSessions(component)
        } catch (error: SecurityException) {
            Log.i(TAG, "MEDIA_SESSION_ACCESS_UNAVAILABLE")
            return null
        } catch (error: Exception) {
            Log.w(TAG, "MEDIA_SESSION_QUERY_FAILED", error)
            return null
        }

        return sessions.mapNotNull { controller ->
            val state = try { controller.playbackState?.state } catch (_: Exception) { null }
            if (state != PlaybackState.STATE_PLAYING) return@mapNotNull null
            val title = try {
                controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            } catch (_: Exception) {
                ""
            }
            PlayingSession(controller.packageName.orEmpty(), title)
        }
    }
}
