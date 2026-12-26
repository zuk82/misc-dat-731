package com.example.asu.observe

import android.app.Application
import android.content.Intent
import android.provider.MediaStore
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Capability discovery for the opaque camera shutter: the device's own
 * ACTION_IMAGE_CAPTURE handler is accepted in addition to the static vendor list.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CameraOpaqueUiPolicyRobolectricTest {

    private val app: Application = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() {
        CameraOpaqueUiPolicy.declaredHandlerPackagesOverride = null
    }

    @Test
    fun declaredCameraHandlerIsMergedWithTheKnownVendorList() {
        val shadowPm = Shadows.shadowOf(app.packageManager)
        shadowPm.addResolveInfoForIntent(
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            android.content.pm.ResolveInfo().apply {
                activityInfo = android.content.pm.ActivityInfo().apply {
                    packageName = "com.transsion.camera"
                    name = "com.transsion.camera.CameraActivity"
                }
            }
        )

        val packages = CameraOpaqueUiPolicy.supportedCameraPackages(app)

        assertTrue("Device-declared camera handler must be accepted", "com.transsion.camera" in packages)
        assertTrue("Known vendor packages must remain accepted", "com.sec.android.app.camera" in packages)
    }

    @Test
    fun stillImageCameraHandlerIsDiscoveredWhenCaptureIntentIsNotDeclared() {
        val shadowPm = Shadows.shadowOf(app.packageManager)
        shadowPm.addResolveInfoForIntent(
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            android.content.pm.ResolveInfo().apply {
                activityInfo = android.content.pm.ActivityInfo().apply {
                    packageName = "com.oem.stillcamera"
                    name = "com.oem.stillcamera.CameraActivity"
                }
            }
        )

        val packages = CameraOpaqueUiPolicy.supportedCameraPackages(app)

        assertTrue(
            "A camera that only declares STILL_IMAGE_CAMERA must be discoverable",
            "com.oem.stillcamera" in packages
        )
    }

    @Test
    fun unrelatedPackagesAreNotAddedByDiscovery() {
        val packages = CameraOpaqueUiPolicy.supportedCameraPackages(app)
        assertFalse("com.telegram.messenger must not be added", "com.telegram.messenger" in packages)
    }

    @Test
    fun overrideSeamMergesDeclaredHandlersWithoutTouchingTheDevice() {
        CameraOpaqueUiPolicy.declaredHandlerPackagesOverride = { setOf("com.acme.camera") }
        val packages = CameraOpaqueUiPolicy.supportedCameraPackages(app)
        assertTrue("com.acme.camera" in packages)
        assertTrue("com.android.camera2" in packages)
    }
}
