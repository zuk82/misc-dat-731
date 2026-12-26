package com.example.asu.executor

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class P02CUriTargetGuardTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val shadowPm = Shadows.shadowOf(app.packageManager)

    private fun install(
        pkg: String,
        activityEnabled: Boolean = true,
        activityExported: Boolean = true,
        permission: String? = null,
        uid: Int = 10_001,
        version: Long = 1,
        firstInstallTime: Long = 10,
        lastUpdateTime: Long = 20
    ) {
        val owner = ApplicationInfo().apply {
            packageName = pkg
            this.uid = uid
            enabled = true
            flags = 0
        }
        shadowPm.installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = owner
            longVersionCode = version
            this.versionCode = version.toInt()
            this.firstInstallTime = firstInstallTime
            this.lastUpdateTime = lastUpdateTime
        })
        val activity = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.Main"
            applicationInfo = owner
            enabled = activityEnabled
            exported = activityExported
            this.permission = permission
        }
        shadowPm.addOrUpdateActivity(activity)
        shadowPm.addIntentFilterForActivity(
            ComponentName(pkg, activity.name),
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("https")
            }
        )
    }

    private fun intent(pkg: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/a"))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(pkg)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @Test
    fun exactLiveTargetIsCapturedAndStillCurrent() {
        install("com.example.browser")
        val target = intent("com.example.browser")
        val snapshot = UriTargetGuard.capture(app, target, "com.example.browser")

        assertNotNull(snapshot)
        assertTrue(UriTargetGuard.isCurrent(app, target, snapshot!!))
    }

    @Test
    fun disabledActivityIsRejected() {
        install("com.example.browser", activityEnabled = false)
        assertNull(UriTargetGuard.capture(app, intent("com.example.browser"), "com.example.browser"))
    }

    @Test
    fun nonExportedActivityIsRejected() {
        install("com.example.browser", activityExported = false)
        assertNull(UriTargetGuard.capture(app, intent("com.example.browser"), "com.example.browser"))
    }

    @Test
    fun missingOsPermissionIsRejected() {
        install("com.example.browser", permission = "com.example.permission.URI")
        assertNull(UriTargetGuard.capture(app, intent("com.example.browser"), "com.example.browser"))
    }

    @Test
    fun changedInstallationIdentityIsRejectedBeforeDispatch() {
        install("com.example.browser", version = 1, lastUpdateTime = 20)
        val target = intent("com.example.browser")
        val snapshot = UriTargetGuard.capture(app, target, "com.example.browser")!!
        install("com.example.browser", version = 2, lastUpdateTime = 30)

        assertFalse(UriTargetGuard.isCurrent(app, target, snapshot))
    }
}
