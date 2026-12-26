package com.example.asu.observe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraOpaqueUiPolicyTest {
    private fun cameraDigest(pkg: String = "com.sec.android.app.camera") = ScreenDigest(pkg, emptyList())

    @Test
    fun semanticShutterTargetMapsToBoundedPortraitRegionForExplicitPhotoTask() {
        val point = CameraOpaqueUiPolicy.resolveTap(cameraDigest(), "cameraShutter",
            "Buka kamera dan ambil foto", 1080, 2400)
        assertEquals(CameraTapPoint(540, 2064), point)
    }

    @Test
    fun semanticShutterTargetMapsToBoundedLandscapeRegion() {
        val point = CameraOpaqueUiPolicy.resolveTap(cameraDigest(), "cameraShutter",
            "Take a photo with the camera", 2400, 1080)
        assertEquals(CameraTapPoint(2064, 540), point)
    }

    @Test
    fun rejectsUnknownPackageUnrelatedIntentAndUnboundedCoordinates() {
        assertNull(CameraOpaqueUiPolicy.resolveTap(cameraDigest("com.telegram.messenger"),
            "cameraShutter", "Ambil foto", 1080, 2400))
        assertNull(CameraOpaqueUiPolicy.resolveTap(cameraDigest(),
            "cameraShutter", "Buka kamera", 1080, 2400))
        assertNull(CameraOpaqueUiPolicy.resolveTap(cameraDigest(),
            "10,10", "Buka kamera dan ambil foto", 1080, 2400))
    }

    @Test
    fun supportsSamsungCameraPackageAliasOnOpaquePreview() {
        val point = CameraOpaqueUiPolicy.resolveTap(
            cameraDigest("com.samsung.android.camera"),
            "cameraShutter",
            "Ambil foto",
            1080,
            2400
        )
        assertEquals(CameraTapPoint(540, 2064), point)
    }

    @Test
    fun neverAllowsTapWhenSystemPermissionDialogIsForeground() {
        val blocked = ScreenDigest("com.android.permissioncontroller", emptyList())
        assertNull(CameraOpaqueUiPolicy.resolveTap(blocked,
            "cameraShutter", "Buka kamera dan ambil foto", 1080, 2400))
    }

    @Test
    fun deviceCameraPackageIsRejectedByTheStaticDefaultList() {
        // The static list cannot know every OEM camera package. This is the
        // capability-resolution gap reported on a real device.
        assertNull(CameraOpaqueUiPolicy.resolveTap(
            cameraDigest("com.transsion.camera"), "cameraShutter", "Ambil foto", 1080, 2400
        ))
    }

    @Test
    fun deviceCameraPackageIsAcceptedOnceResolvedByCapability() {
        val resolved = setOf("com.transsion.camera")
        val digest = cameraDigest("com.transsion.camera")
        assertEquals(
            CameraTapPoint(540, 2064),
            CameraOpaqueUiPolicy.resolveTap(digest, "cameraShutter", "Ambil foto", 1080, 2400, resolved)
        )
        // Every existing guard still applies to the resolved package.
        assertNull(CameraOpaqueUiPolicy.resolveTap(digest, "cameraShutter", "Buka kamera", 1080, 2400, resolved))
        assertNull(CameraOpaqueUiPolicy.resolveTap(digest, "10,10", "Ambil foto", 1080, 2400, resolved))
    }

    @Test
    fun resolvedPackageSetStillRejectsBlockedScreens() {
        val blocked = ScreenDigest("com.android.permissioncontroller", emptyList())
        assertNull(CameraOpaqueUiPolicy.resolveTap(
            blocked, "cameraShutter", "Ambil foto", 1080, 2400,
            setOf("com.android.permissioncontroller")
        ))
    }
}
