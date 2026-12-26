package com.example.asu.executor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.example.asu.policy.Policy
import java.util.Locale

/**
 * Menentukan package aplikasi pemutar target untuk verifikasi MediaSession dari target
 * yang benar-benar di-resolve planner (label/nama aplikasi pada langkah openApp).
 *
 * Tujuan: verifikasi tidak boleh terpaku pada satu aplikasi pemutar. Bila pengguna
 * memilih Spotify, bukti MediaSession Spotify yang sah harus dapat diverifikasi;
 * Musicolet tetap bekerja. Identitas package tetap divalidasi ketat — hanya package
 * pemutar target yang di-resolve di sini yang diterima sebagai bukti.
 *
 * Fail-closed: label yang tidak dapat dipetakan ke package yang pasti mengembalikan
 * null, sehingga pemanggil memakai status tidak pasti (bukan klaim sukses palsu).
 */
internal object MusicPlayerTargetResolver {

    /**
     * Pemetaan deterministik label pemutar yang dikenal -> package. Dipakai ketika
     * Context tidak tersedia (mis. unit test) atau sebagai jalur cepat sebelum
     * query PackageManager. Bersifat aditif: tidak membatasi aplikasi pemutar lain,
     * yang tetap di-resolve lewat [AppResolver].
     */
    private val knownPlayerPackages = mapOf(
        "musicolet" to "in.krosbits.musicolet",
        "spotify" to "com.spotify.music",
        "deezer" to "com.deezer.android.app",
        "soundcloud" to "com.soundcloud.android",
        "vlc" to "org.videolan.vlc",
        "youtube music" to "com.google.android.apps.youtube.music",
        "yt music" to "com.google.android.apps.youtube.music"
    )

    /**
     * Package pemutar target, atau null bila target tidak dapat dipastikan.
     * Urutan: package eksplisit -> label pemutar dikenal -> alias aplikasi ->
     * resolusi PackageManager berbasis Context.
     */
    fun resolve(target: String, context: Context?): String? {
        val trimmed = target.trim()
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (Policy.isValidPackageName(trimmed)) return lower
        knownPlayerPackages[lower]?.let { return it }
        AppResolver.appAliases[lower]?.let { alias ->
            if (Policy.isValidPackageName(alias)) return alias.lowercase(Locale.ROOT)
        }
        if (context != null) {
            val resolved = try { AppResolver.resolveAppPackage(trimmed, context) } catch (_: Exception) { null }
            if (resolved != null && Policy.isValidPackageName(resolved)) return resolved.lowercase(Locale.ROOT)
        }
        return null
    }

    /**
     * Package pemutar yang disebut secara eksplisit di dalam [text] (mis. "putar lagu
     * Bunga di Spotify"), atau null bila tidak ada yang disebut dengan pasti. Dipakai
     * pada jalur aksi tunggal, di mana target langkah bukan nama aplikasi.
     */
    fun resolveMentionedPlayer(text: String): String? {
        if (text.isBlank()) return null
        for ((label, pkg) in knownPlayerPackages) {
            if (AppResolver.isAppMentioned(text, label)) return pkg
        }
        return null
    }

    /**
     * Label pemutar yang dikenali secara eksplisit, termasuk merek yang belum dipetakan ke
     * package pasti (mis. Apple Music). Dipakai untuk mendeteksi permintaan pemutar yang
     * EKSPLISIT: bila pengguna menyebut pemutar tetapi tidak dapat dipetakan dengan pasti,
     * pemanggil harus gagal-tertutup, BUKAN jatuh ke aplikasi yang kebetulan diluncurkan.
     */
    private val explicitPlayerLabels = listOf(
        "musicolet", "spotify", "deezer", "soundcloud", "vlc", "youtube music", "yt music",
        "apple music", "amazon music", "tidal", "jiosaavn", "gaana", "wynk", "poweramp",
        "jetaudio", "pulsar", "blackplayer", "shuttle", "aimp", "foobar", "gonemad",
        "n7player", "mx player"
    )

    /** True bila [text] menyebut pemutar audio tertentu secara eksplisit. */
    fun namesAnyPlayer(text: String): Boolean =
        text.isNotBlank() && explicitPlayerLabels.any { AppResolver.isAppMentioned(text, it) }

    /**
     * True bila [target] adalah permintaan aplikasi musik GENERIK ("music", "musik",
     * "app musik", ...) yang harus di-resolve lewat kategori Android APP_MUSIC, bukan
     * pencocokan label arbitrer.
     */
    fun isGenericMusicRequest(target: String): Boolean =
        target.trim().lowercase(Locale.ROOT) in GENERIC_MUSIC_TARGETS

    /** Hasil resolusi target openApp: package pasti, atau pesan kegagalan yang jujur. */
    internal sealed class AppLaunchResolution {
        data class Resolved(val packageName: String) : AppLaunchResolution()
        data class Failed(val message: String) : AppLaunchResolution()
    }

    /**
     * SATU algoritma resolusi target openApp, dipakai BERSAMA oleh executor dan
     * pemanggil yang menetapkan target/baseline sebelum dispatch. Urutan identik dengan
     * jalur eksekusi: package eksplisit/alias -> permintaan musik generik lewat kategori
     * APP_MUSIC -> pencocokan label/package aplikasi launcher. Tidak pernah menebak
     * Musicolet; bila tidak pasti hasilnya [AppLaunchResolution.Failed] (gagal-tertutup).
     */
    fun resolveLaunchTarget(appName: String, pm: PackageManager?): AppLaunchResolution {
        val trimmed = appName.trim()
        if (trimmed.isBlank()) return AppLaunchResolution.Failed("Nama aplikasi tidak boleh kosong.")
        val query = trimmed.lowercase(Locale.ROOT)
        val aliasTarget = AppResolver.appAliases[query] ?: query
        if (Policy.isValidPackageName(trimmed)) return AppLaunchResolution.Resolved(trimmed)
        if (Policy.isValidPackageName(aliasTarget)) return AppLaunchResolution.Resolved(aliasTarget)
        // Label pemutar yang dikenal -> package deterministik (tanpa perlu PackageManager).
        knownPlayerPackages[query]?.let { return AppLaunchResolution.Resolved(it) }
        if (pm == null) return AppLaunchResolution.Failed("PackageManager tidak tersedia.")

        if (isGenericMusicRequest(query)) {
            return when (val musicTarget = resolveGenericMusic(pm)) {
                is MusicPlaybackTargetPolicy.Result.Resolved -> AppLaunchResolution.Resolved(musicTarget.packageName)
                null -> AppLaunchResolution.Failed("PackageManager tidak tersedia.")
                else -> AppLaunchResolution.Failed(MusicPlaybackTargetPolicy.failureMessage(musicTarget))
            }
        }

        val apps = try {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        } catch (_: Exception) {
            emptyList()
        }
        val candidates = apps.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = try { info.loadLabel(pm).toString() } catch (_: Exception) { "" }
            LauncherCandidate(packageName = pkg, label = label)
        }
        return selectLauncherCandidate(trimmed, aliasTarget, candidates)
    }

    /** Satu kandidat launcher yang dapat dipilih untuk target openApp. */
    internal data class LauncherCandidate(val packageName: String, val label: String)

    /**
     * Pemilihan kandidat tanpa efek samping. Label PERSIS hanya menang bila package-nya
     * unik: dua aplikasi boleh memakai label launcher yang sama, dan memilih yang pertama
     * berarti memilih pemutar secara arbitrer. Package PERSIS selalu deterministik karena
     * satu package hanya dimiliki satu aplikasi. Pencocokan sebagian juga harus unik.
     */
    internal fun selectLauncherCandidate(
        trimmed: String,
        aliasTarget: String,
        candidates: List<LauncherCandidate>
    ): AppLaunchResolution {
        uniqueExact(candidates.filter { it.label.equals(trimmed, ignoreCase = true) }, trimmed)
            ?.let { return it }
        uniqueExact(candidates.filter { it.label.equals(aliasTarget, ignoreCase = true) }, trimmed)
            ?.let { return it }
        candidates.firstOrNull { it.packageName.equals(trimmed, ignoreCase = true) }?.let {
            return AppLaunchResolution.Resolved(it.packageName)
        }
        candidates.firstOrNull { it.packageName.equals(aliasTarget, ignoreCase = true) }?.let {
            return AppLaunchResolution.Resolved(it.packageName)
        }
        val partial = candidates.filter {
            it.label.contains(aliasTarget, ignoreCase = true) ||
                it.label.contains(trimmed, ignoreCase = true) ||
                it.packageName.contains(aliasTarget, ignoreCase = true) ||
                it.packageName.contains(trimmed, ignoreCase = true)
        }.map { it.packageName }.distinct()
        return when {
            partial.size == 1 -> AppLaunchResolution.Resolved(partial.first())
            partial.size > 1 -> ambiguous(trimmed, partial)
            else -> AppLaunchResolution.Failed("Aplikasi \"$trimmed\" tidak ditemukan.")
        }
    }

    /** Hasil exact-label: null bila tidak ada, Resolved bila unik, Failed bila duplikat. */
    private fun uniqueExact(
        matches: List<LauncherCandidate>,
        trimmed: String
    ): AppLaunchResolution? {
        val packages = matches.map { it.packageName }.distinct()
        return when {
            packages.isEmpty() -> null
            packages.size == 1 -> AppLaunchResolution.Resolved(packages.first())
            else -> ambiguous(trimmed, packages)
        }
    }

    private fun ambiguous(trimmed: String, packages: List<String>) = AppLaunchResolution.Failed(
        "Beberapa aplikasi cocok dengan \"$trimmed\" (${packages.sorted().joinToString(", ")}); " +
            "aSu tidak memilih salah satunya secara acak."
    )

    /**
     * Package yang akan benar-benar diluncurkan untuk [appName], memakai algoritma yang
     * SAMA dengan executor ([resolveLaunchTarget]). Dipakai pemanggil (mis.
     * AsuChatOrchestrator) untuk menetapkan target dan baseline dari package yang sama,
     * sehingga tidak ada dua algoritma yang dapat memilih target berbeda untuk satu aksi.
     *
     * Mengembalikan null (gagal-tertutup) bila target tidak dapat dipastikan. Bila
     * PackageManager tidak tersedia (mis. unit test), jatuh ke pemetaan deterministik
     * label pemutar yang dikenal.
     */
    fun resolveOpenAppTargetPackage(appName: String, context: Context?): String? {
        val pm = try { context?.packageManager } catch (_: Exception) { null }
        when (val resolution = resolveLaunchTarget(appName, pm)) {
            is AppLaunchResolution.Resolved -> return resolution.packageName
            is AppLaunchResolution.Failed -> {
                // Fallback deterministik ketika PackageManager tidak ada (unit test).
                if (pm == null) {
                    val query = appName.trim().lowercase(Locale.ROOT)
                    return knownPlayerPackages[query]
                }
                return null
            }
        }
    }

    /**
     * Resolusi kategori APP_MUSIC: satu default, satu kandidat, atau gagal-tertutup.
     * Algoritma identik dengan jalur eksekusi [AppLaunchActionExecutor]. Hasil
     * dikembalikan mentah agar pemanggil dapat menyusun pesan kegagalan yang jujur.
     */
    fun resolveGenericMusic(pm: PackageManager?): MusicPlaybackTargetPolicy.Result? {
        if (pm == null) return null
        return try {
            val musicIntent = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_MUSIC")
            val musicHandlers = try {
                pm.queryIntentActivities(musicIntent, 0)
            } catch (_: Exception) {
                emptyList()
            }
            val defaultMusicPackage = try {
                pm.resolveActivity(musicIntent, PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName
            } catch (_: Exception) {
                null
            }
            MusicPlaybackTargetPolicy.resolve(
                defaultPackage = defaultMusicPackage,
                candidates = musicHandlers.mapNotNull { it.activityInfo?.packageName }
            )
        } catch (_: Exception) {
            null
        }
    }

    private val GENERIC_MUSIC_TARGETS = setOf("music", "musik", "music app", "app musik", "pemutar musik")
}
