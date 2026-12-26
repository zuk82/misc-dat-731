package com.example.asu.executor

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The resolver must not silently pick the first package whose label merely
 * contains the requested name. Ambiguity is a resolution failure, not a guess.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppResolverRobolectricTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

    private fun addApp(pkg: String, label: String) {
        Shadows.shadowOf(app.packageManager).addResolveInfoForIntent(
            launcherIntent,
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = pkg
                    name = "$pkg.MainActivity"
                    nonLocalizedLabel = label
                }
            }
        )
    }

    @Test
    fun ambiguousSubstringDoesNotPickTheWrongPackage() {
        addApp("com.example.chrome.beta", "Chrome Beta")
        addApp("com.example.chromecast", "Chromecast")

        assertNull(AppResolver.resolveAppPackage("Chrome", app))
    }

    @Test
    fun exactLabelWinsOverASubstringMatch() {
        addApp("com.example.chrome", "Chrome")
        addApp("com.example.chrome.beta", "Chrome Beta")

        assertEquals("com.example.chrome", AppResolver.resolveAppPackage("Chrome", app))
    }

    @Test
    fun uniqueSubstringStillResolves() {
        addApp("com.example.chrome.beta", "Chrome Beta")

        assertEquals("com.example.chrome.beta", AppResolver.resolveAppPackage("Chrome", app))
    }

    @Test
    fun duplicateExactLabelsFailClosed() {
        addApp("com.example.atlas.a", "Atlas")
        addApp("com.example.atlas.b", "Atlas")

        assertNull(AppResolver.resolveAppPackage("Atlas", app))
    }

    @Test
    fun canonicalUnicodeLabelMatchesDecomposedQuery() {
        addApp("com.example.lua", "Lúa")

        assertEquals("com.example.lua", AppResolver.resolveAppPackage("Lu\u0301a", app))
    }
}
