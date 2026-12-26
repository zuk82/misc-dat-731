package com.example.asu.executor

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.core.ActionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Exercises the actual URI caller, not only the resolver return value. An ambiguous
 * app name must produce a clarification result and zero dispatch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class K01ResolutionCallerTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val shadowPm = Shadows.shadowOf(app.packageManager)
    private val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    private var nextUid = 10_001
    private val service: ASuAccessibilityService by lazy {
        Robolectric.buildService(ASuAccessibilityService::class.java).create().get()
    }

    @Before
    fun clearPendingDispatch() {
        Shadows.shadowOf(app).clearNextStartedActivities()
    }

    private fun install(
        pkg: String,
        label: String,
        supportsUri: Boolean = true,
        version: Long = 1,
        lastUpdateTime: Long = 20
    ) {
        val owner = ApplicationInfo().apply {
            packageName = pkg
            uid = nextUid++
            enabled = true
            flags = 0
        }
        shadowPm.installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = owner
            longVersionCode = version
            versionCode = version.toInt()
            firstInstallTime = 10
            this.lastUpdateTime = lastUpdateTime
        })
        val activity = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.Main"
            applicationInfo = owner
            enabled = true
            exported = true
        }
        shadowPm.addOrUpdateActivity(activity)
        shadowPm.addResolveInfoForIntent(
            launcherIntent,
            ResolveInfo().apply {
                activityInfo = activity
                nonLocalizedLabel = label
            }
        )
        if (supportsUri) {
            shadowPm.addIntentFilterForActivity(
                ComponentName(pkg, activity.name),
                IntentFilter(Intent.ACTION_VIEW).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addDataScheme("https")
                }
            )
        }
    }

    private fun executor(
        policyCheck: (String, String, String?, android.content.Context, String, String, String, String) -> ActionResult? =
            { _, _, _, _, _, _, _, _ -> null }
    ) = IntentGestureActionExecutor(
        runGuarded = { _, block -> block(service) },
        policyCheck = policyCheck
    )

    private fun open(appName: String): ActionResult = executor().executeOpenUri(
        rawUri = "https://example.com/x",
        context = app,
        details = "preferredApp: $appName"
    )

    @Test
    fun exactSingleTargetDispatchesOnce() {
        install("com.example.atlas", "Atlas")

        val result = open("Atlas")

        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals("com.example.atlas", result.packageName)
        assertEquals("com.example.atlas", Shadows.shadowOf(app).nextStartedActivity?.`package`)
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun duplicateExactLabelsAskForClarificationAndDoNotDispatch() {
        install("com.example.atlas.a", "Atlas")
        install("com.example.atlas.b", "Atlas")
        install("com.example.default", "Default Browser")

        val result = open("Atlas")

        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue(result.message.contains("beberapa aplikasi dengan nama yang sama"))
        assertTrue(result.message.contains("com.example.atlas.a"))
        assertTrue(result.message.contains("com.example.atlas.b"))
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun ambiguousAliasAlsoAsksForClarification() {
        install("com.example.wa.a", "WhatsApp")
        install("com.example.wa.b", "WhatsApp")
        install("com.example.default", "Default Browser")

        val result = open("wa")

        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue(result.message.contains("beberapa aplikasi dengan nama yang sama"))
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun ambiguousSubstringAlsoAsksForClarification() {
        install("com.example.chrome", "Chrome")
        install("com.example.chrome.beta", "Chrome Beta")
        install("com.example.default", "Default Browser")

        val result = open("Chrom")

        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue(result.message.contains("beberapa aplikasi dengan nama yang sama"))
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun uniqueSubstringStillDispatchesOnce() {
        install("com.example.chrome.beta", "Chrome Beta")

        val result = open("Chrome Beta")

        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals("com.example.chrome.beta", result.packageName)
        assertNotNull(Shadows.shadowOf(app).nextStartedActivity)
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun missingTargetIsReportedAsNotFoundWithoutFallback() {
        install("com.example.default", "Default Browser")

        val result = open("Ghost")

        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue(result.message.contains("tidak ditemukan"))
        assertTrue(!result.message.contains("beberapa aplikasi"))
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun installedAppWithoutUriHandlerIsNotReportedAsMissing() {
        install("com.example.atlas", "Atlas", supportsUri = false)
        install("com.example.default", "Default Browser")

        val result = open("Atlas")

        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue(result.message.contains("tidak mendukung URI"))
        assertTrue(!result.message.contains("tidak ditemukan"))
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun explicitTargetAfterAmbiguityDispatchesOnlyThatPackage() {
        install("com.example.atlas.a", "Atlas")
        install("com.example.atlas.b", "Atlas")

        val result = executor().executeOpenUri(
            rawUri = "https://example.com/x",
            context = app,
            details = "preferredApp: com.example.atlas.a"
        )

        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals("com.example.atlas.a", result.packageName)
        assertEquals("com.example.atlas.a", Shadows.shadowOf(app).nextStartedActivity?.`package`)
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun changedTargetAfterSelectionFailsClosedWithoutDispatch() {
        install("com.example.atlas", "Atlas")

        val result = executor { _, _, _, _, _, _, _, _ ->
            install("com.example.atlas", "Atlas", version = 2, lastUpdateTime = 30)
            null
        }.executeOpenUri(
            rawUri = "https://example.com/x",
            context = app,
            details = "preferredApp: Atlas"
        )

        assertEquals(ActionStatus.FAILED, result.status)
        assertTrue(result.message.contains("berubah"))
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }

    @Test
    fun samePackageDuplicateLauncherRowsRemainUnambiguous() {
        install("com.example.atlas", "Atlas")
        shadowPm.addResolveInfoForIntent(
            launcherIntent,
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "com.example.atlas"
                    name = "com.example.atlas.SecondActivity"
                    nonLocalizedLabel = "Atlas Pro"
                }
                nonLocalizedLabel = "Atlas Pro"
            }
        )

        val atlas = AppResolver.resolveAppTarget("Atlas", app)
        assertTrue(atlas is AppResolution.Resolved)
        assertEquals("com.example.atlas", (atlas as AppResolution.Resolved).packageName)

        val atlasPro = AppResolver.resolveAppTarget("Atlas Pro", app)
        assertTrue(atlasPro is AppResolution.Resolved)
        assertEquals("com.example.atlas", (atlasPro as AppResolution.Resolved).packageName)
    }
}
