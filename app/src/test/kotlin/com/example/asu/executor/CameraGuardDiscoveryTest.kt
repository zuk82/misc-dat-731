package com.example.asu.executor

import android.content.Context
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.core.AsuMode
import com.example.asu.observe.CameraOpaqueUiPolicy
import com.example.asu.observe.ScreenDigest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The executor already resolved the device's declared camera handler, but the
 * pre-execution guard still used the static vendor list. This test exercises the
 * guard path itself so a discovered camera is not blocked before dispatch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CameraGuardDiscoveryTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() {
        CameraOpaqueUiPolicy.declaredHandlerPackagesOverride = null
    }

    @Test
    fun guardResolverUsesDeclaredCameraHandler() {
        CameraOpaqueUiPolicy.declaredHandlerPackagesOverride = { setOf("com.acme.camera") }

        assertNotNull(
            CameraOpaqueUiPolicy.resolveTapForContext(
                context,
                ScreenDigest("com.acme.camera", emptyList()),
                "cameraShutter",
                "Ambil foto",
                1080,
                2400
            )
        )
    }

    @Test
    fun guardResolverStillRejectsUndeclaredPackage() {
        CameraOpaqueUiPolicy.declaredHandlerPackagesOverride = { emptySet() }

        assertNull(
            CameraOpaqueUiPolicy.resolveTapForContext(
                context,
                ScreenDigest("com.acme.camera", emptyList()),
                "cameraShutter",
                "Ambil foto",
                1080,
                2400
            )
        )
    }

    @Test
    fun guardResolverStillRequiresExplicitPhotoGoal() {
        CameraOpaqueUiPolicy.declaredHandlerPackagesOverride = { setOf("com.acme.camera") }

        assertNull(
            CameraOpaqueUiPolicy.resolveTapForContext(
                context,
                ScreenDigest("com.acme.camera", emptyList()),
                "cameraShutter",
                "Buka kamera",
                1080,
                2400
            )
        )
    }

    @Test
    fun executorGuardAllowsDiscoveredCameraAndRejectsUnknownPackage() {
        CameraOpaqueUiPolicy.declaredHandlerPackagesOverride = { setOf("com.acme.camera") }
        val service = Robolectric.buildService(ASuAccessibilityService::class.java).create().get()
        val executor = ActionExecutor(serviceProvider = { service }, modeProvider = { AsuMode.ON })

        assertTrue(
            "Kamera hasil discovery harus lolos guard",
            executor.allowsOpaqueCameraTap(
                ToolRegistry.TAP_AT,
                "cameraShutter",
                "Ambil foto",
                ScreenDigest("com.acme.camera", emptyList())
            )
        )
        assertFalse(
            "Paket yang tidak dideklarasikan tetap ditolak",
            executor.allowsOpaqueCameraTap(
                ToolRegistry.TAP_AT,
                "cameraShutter",
                "Ambil foto",
                ScreenDigest("com.other.app", emptyList())
            )
        )
    }
}
