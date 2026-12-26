package com.example.asu.executor

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import com.example.asu.accessibility.ASuAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Resolusi target openApp diuji terhadap PackageManager Robolectric yang NYATA
 * (bukan actionDispatchOverride): query launcher dan kategori APP_MUSIC dijawab
 * sungguhan, termasuk getLaunchIntentForPackage.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppLaunchActionExecutorTest {
    private val bareContext: Context = ContextWrapper(null)
    private val app: Application = RuntimeEnvironment.getApplication()
    private val shadowPm = Shadows.shadowOf(app.packageManager)
    private val service: ASuAccessibilityService by lazy {
        Robolectric.buildService(ASuAccessibilityService::class.java).create().get()
    }

    private fun registerApp(label: String, pkg: String, category: String) {
        val ai = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.MainActivity"
            enabled = true
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                nonLocalizedLabel = label
            }
            nonLocalizedLabel = label
        }
        shadowPm.addOrUpdateActivity(ai)
        shadowPm.addIntentFilterForActivity(
            ComponentName(pkg, ai.name),
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category) }
        )
    }

    /** Aplikasi yang muncul di launcher (label -> package) dan dapat diluncurkan. */
    private fun registerLauncherApp(label: String, pkg: String) =
        registerApp(label, pkg, Intent.CATEGORY_LAUNCHER)

    /** Aplikasi pemutar: handler kategori APP_MUSIC sekaligus dapat diluncurkan. */
    private fun registerMusicApp(pkg: String) {
        registerApp(pkg, pkg, "android.intent.category.APP_MUSIC")
        registerApp(pkg, pkg, Intent.CATEGORY_LAUNCHER)
    }

    private fun executorWithGuardedBlock() = AppLaunchActionExecutor(
        serviceProvider = { service },
        runGuardedActionResult = { _, block -> block(service) },
        verifyPolicy = { _, _, _, _, _, _, _ -> null }
    )

    // ================================================================
    // N2: satu sumber kebenaran resolusi target openApp
    // ================================================================

    @Test
    fun genericMusicResolvesThroughAppMusicCategoryNotLauncherLabel() {
        // Kecocokan label launcher menunjuk Musicolet ("Music"), tetapi kategori
        // APP_MUSIC (dan karena itu target final + baseline) menunjuk Spotify.
        registerLauncherApp("Music", "in.krosbits.musicolet")
        registerMusicApp("com.spotify.music")

        assertEquals(
            "com.spotify.music",
            MusicPlayerTargetResolver.resolveOpenAppTargetPackage("music", app)
        )
    }

    @Test
    fun explicitSpotifyResolvesToSpotifyPackage() {
        registerMusicApp("com.spotify.music")
        assertEquals(
            "com.spotify.music",
            MusicPlayerTargetResolver.resolveOpenAppTargetPackage("Spotify", app)
        )
    }

    @Test
    fun genericMusicWithSinglePlayerResolvesToIt() {
        registerMusicApp("in.krosbits.musicolet")
        assertEquals(
            "in.krosbits.musicolet",
            MusicPlayerTargetResolver.resolveOpenAppTargetPackage("music", app)
        )
    }

    @Test
    fun genericMusicWithMultiplePlayersAndNoDefaultFailsClosed() {
        registerMusicApp("in.krosbits.musicolet")
        registerMusicApp("com.spotify.music")
        assertEquals(
            null,
            MusicPlayerTargetResolver.resolveOpenAppTargetPackage("music", app)
        )
    }

    @Test
    fun genericMusicWithNoPlayerFailsClosed() {
        assertEquals(
            null,
            MusicPlayerTargetResolver.resolveOpenAppTargetPackage("music", app)
        )
    }

    @Test
    fun preResolvedPackageIsLaunchedWithoutReResolution() {
        // Kategori musik hanya berisi Musicolet; resolver memilih Spotify. Executor
        // TIDAK boleh memilih Musicolet sendiri saat package sudah di-resolve.
        registerMusicApp("in.krosbits.musicolet")
        registerLauncherApp("Spotify", "com.spotify.music")

        val result = executorWithGuardedBlock().executeOpenApp(
            "music",
            context = app,
            preResolvedPackage = "com.spotify.music"
        )

        assertEquals(ActionStatus.RESULT_UNKNOWN, result.status)
        assertEquals("com.spotify.music", result.packageName)
    }

    @Test
    fun genericMusicTargetLaunchesDefaultMusicPackage() {
        registerMusicApp("com.spotify.music")
        val result = executorWithGuardedBlock().executeOpenApp("music", context = app)
        assertEquals(ActionStatus.RESULT_UNKNOWN, result.status)
        assertEquals("com.spotify.music", result.packageName)
    }

    // ================================================================
    // Perilaku yang sudah ada (tetap hijau)
    // ================================================================

    @Test
    fun blankAppNameFailsBeforePolicyOrGuardedExecution() {
        var policyCalls = 0
        var guardCalls = 0
        val executor = AppLaunchActionExecutor(
            serviceProvider = { null },
            runGuardedActionResult = { _, _ -> guardCalls++; null },
            verifyPolicy = { _, _, _, _, _, _, _ -> policyCalls++; null }
        )

        val result = executor.executeOpenApp("   ", context = bareContext)

        assertEquals(ActionStatus.FAILED, result.status)
        assertEquals("Nama aplikasi tidak boleh kosong.", result.message)
        assertEquals(0, policyCalls)
        assertEquals(0, guardCalls)
    }

    @Test
    fun directPackagePolicyRejectionStopsBeforeLaunch() {
        val rejected = ActionResult(ActionStatus.REJECTED, "Hard block")
        var guardCalls = 0
        var policyCalls = 0
        val executor = AppLaunchActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            runGuardedActionResult = { _, _ -> guardCalls++; null },
            verifyPolicy = { action, target, packageName, _, _, _, _ ->
                policyCalls++
                assertEquals("openApp", action)
                assertEquals("com.example.safeapp", target)
                assertEquals("com.example.safeapp", packageName)
                rejected
            }
        )

        val result = executor.executeOpenApp("com.example.safeapp", context = bareContext)

        assertEquals(ActionStatus.REJECTED, result.status)
        assertEquals("openApp", result.action)
        assertEquals("com.example.safeapp", result.target)
        assertEquals("com.example.safeapp", result.packageName)
        assertEquals(1, policyCalls)
        assertEquals(0, guardCalls)
    }

    @Test
    fun precheckedDirectPackageDoesNotRepeatEarlyPolicyCheck() {
        var policyCalls = 0
        var guardCalls = 0
        val executor = AppLaunchActionExecutor(
            serviceProvider = { null },
            runGuardedActionResult = { action, _ ->
                assertEquals(ToolRegistry.OPEN_APP, action)
                guardCalls++
                null
            },
            verifyPolicy = { _, _, _, _, _, _, _ -> policyCalls++; null }
        )

        val result = executor.executeOpenApp(
            appName = "com.example.safeapp",
            context = bareContext,
            policyPrechecked = true
        )

        assertEquals(ActionStatus.FAILED, result.status)
        assertEquals("Service aksesibilitas tidak aktif atau mode bukan ON.", result.message)
        assertEquals(0, policyCalls)
        assertEquals(1, guardCalls)
    }

    @Test
    fun hardBlockedDirectPackageFailsClosedWhenNoPolicyContextExists() {
        var guardCalls = 0
        val executor = AppLaunchActionExecutor(
            serviceProvider = { null },
            runGuardedActionResult = { _, _ -> guardCalls++; null },
            verifyPolicy = { _, _, _, _, _, _, _ -> null }
        )

        val result = executor.executeOpenApp("com.google.android.apps.authenticator2")

        assertEquals(ActionStatus.REJECTED, result.status)
        assertTrue(result.message.contains("diblokir permanen"))
        assertEquals("openApp", result.action)
        assertEquals(0, guardCalls)
    }
}
