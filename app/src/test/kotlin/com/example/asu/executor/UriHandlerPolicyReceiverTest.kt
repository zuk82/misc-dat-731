package com.example.asu.executor

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.core.ActionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * (M-1) Invarian kebijakan: package yang diperiksa `verifyPolicy()` harus sama persis
 * dengan package yang dipasang pada Intent lewat `setPackage()`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UriHandlerPolicyReceiverTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val shadowPm = Shadows.shadowOf(app.packageManager)
    private val service: ASuAccessibilityService by lazy {
        Robolectric.buildService(ASuAccessibilityService::class.java).create().get()
    }

    private fun registerViewHandler(
        activityPackage: String,
        enabled: Boolean = true,
        exported: Boolean = true
    ) {
        val activity = ActivityInfo().apply {
            packageName = activityPackage
            name = "$activityPackage.Main"
            this.enabled = enabled
            this.exported = exported
            applicationInfo = ApplicationInfo().apply {
                packageName = activityPackage
                this.enabled = true
            }
        }
        shadowPm.addOrUpdateActivity(activity)
        shadowPm.addIntentFilterForActivity(
            ComponentName(activityPackage, activity.name),
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("https")
            }
        )
    }

    @Test
    fun policyChecksExactlyThePackagePinnedOnTheIntent() {
        registerViewHandler("com.android.chrome")
        var policyCheckedPackage: String? = null
        val executor = IntentGestureActionExecutor(
            runGuarded = { _, block -> block(service) },
            policyCheck = { _, _, packageName, _, _, _, _, _ ->
                policyCheckedPackage = packageName
                null
            }
        )

        val result = executor.executeOpenUri(
            rawUri = "https://example.com/x",
            context = app,
            details = "preferredApp: com.android.chrome"
        )

        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertEquals("com.android.chrome", policyCheckedPackage)
        assertEquals("com.android.chrome", result.packageName)
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull("Intent harus benar-benar dikirim", started)
        assertEquals("com.android.chrome", started!!.`package`)
    }

    @Test
    fun disabledHandlerDoesNotReceiveTheUri() {
        registerViewHandler("com.android.chrome", enabled = false)
        val executor = IntentGestureActionExecutor(
            runGuarded = { _, block -> block(service) },
            policyCheck = { _, _, _, _, _, _, _, _ -> null }
        )

        val result = executor.executeOpenUri(
            rawUri = "https://example.com/x",
            context = app,
            details = "preferredApp: com.android.chrome"
        )

        assertEquals(ActionStatus.FAILED, result.status)
        assertNull(Shadows.shadowOf(app).nextStartedActivity)
    }
}
