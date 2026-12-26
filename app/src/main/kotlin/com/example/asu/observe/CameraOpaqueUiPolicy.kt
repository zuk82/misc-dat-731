package com.example.asu.observe

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import java.util.Locale

data class CameraTapPoint(val x: Int, val y: Int)

/** Narrow exception for camera preview surfaces whose Accessibility tree exposes no text. */
object CameraOpaqueUiPolicy {
    const val SHUTTER_TARGET = "cameraShutter"
    private val knownCameraPackages = setOf(
        "com.sec.android.app.camera", "com.samsung.android.camera", "com.samsung.android.app.camera",
        "com.android.camera2", "com.android.camera",
        "com.google.android.GoogleCamera", "org.codeaurora.snapcam", "com.miui.camera",
        "com.oneplus.camera"
    )
    private val captureVerb = Regex("""\b(ambil|jepret|take|capture|shoot|fotokan)\b""", RegexOption.IGNORE_CASE)
    private val photoNoun = Regex("""\b(foto|gambar|photo|picture|kamera|camera)\b""", RegexOption.IGNORE_CASE)
    private val coordinates = Regex("""^\s*(\d{1,5})\s*,\s*(\d{1,5})\s*$""")

    /** Test seam for the handlers Android declares for a photo-capture Intent. */
    internal var declaredHandlerPackagesOverride: ((Context) -> Set<String>)? = null

    /**
     * Camera packages allowed to receive the opaque shutter tap: the known vendor
     * list plus whatever application Android itself resolves for ACTION_IMAGE_CAPTURE.
     *
     * The device's declared camera handler is the authoritative capability for this
     * device. Expanding this set does not weaken any guard: the goal must still be an
     * explicit photo request, the screen must be unblocked, the point must stay inside
     * the bounded shutter region, and success still requires new MediaStore evidence.
     */
    fun supportedCameraPackages(context: Context): Set<String> {
        val declared = try {
            declaredHandlerPackagesOverride?.invoke(context) ?: queryDeclaredCameraHandlers(context)
        } catch (_: Exception) {
            emptySet()
        }
        return knownCameraPackages + declared
    }

    private fun queryDeclaredCameraHandlers(context: Context): Set<String> = try {
        val packageManager = context.packageManager
        val captureIntents = listOf(
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE)
        )
        val packages = captureIntents.flatMap { intent ->
            val handlers = packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo?.packageName }
            // Some OEM package managers return an empty query list but still resolve the
            // default handler, so both sources are consulted.
            val resolved = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
            handlers + listOfNotNull(resolved)
        }
        packages.filter { it.isNotBlank() }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    /**
     * Guard entry point: resolves the shutter point using the same discovered camera
     * handlers as the executor. Keeping one source of truth prevents a discovered
     * device camera from being allowed by the executor but blocked by the guard.
     */
    fun resolveTapForContext(
        context: Context,
        digest: ScreenDigest,
        target: String,
        userGoal: String,
        width: Int,
        height: Int
    ): CameraTapPoint? = resolveTap(
        digest, target, userGoal, width, height,
        supportedPackages = supportedCameraPackages(context)
    )

    fun resolveTap(
        digest: ScreenDigest,
        target: String,
        userGoal: String,
        width: Int,
        height: Int,
        supportedPackages: Set<String> = knownCameraPackages
    ): CameraTapPoint? {
        if (width <= 0 || height <= 0) return null
        val packageName = digest.packageName.trim().lowercase(Locale.ROOT)
        if (supportedPackages.none { it.trim().lowercase(Locale.ROOT) == packageName }) return null
        if (ScreenGuard.assess(digest).blocked || !isExplicitPhotoCapture(userGoal)) return null
        val point = if (target.trim().equals(SHUTTER_TARGET, ignoreCase = true)) {
            if (width >= height) CameraTapPoint((width * 0.86f).toInt(), (height * 0.50f).toInt())
            else CameraTapPoint((width * 0.50f).toInt(), (height * 0.86f).toInt())
        } else {
            val match = coordinates.matchEntire(target) ?: return null
            CameraTapPoint(match.groupValues[1].toIntOrNull() ?: return null,
                match.groupValues[2].toIntOrNull() ?: return null)
        }
        if (point.x !in 0 until width || point.y !in 0 until height) return null
        val insideShutterRegion = if (width >= height) {
            point.x in (width * 0.72f).toInt()..(width * 0.96f).toInt() &&
                point.y in (height * 0.35f).toInt()..(height * 0.65f).toInt()
        } else {
            point.x in (width * 0.35f).toInt()..(width * 0.65f).toInt() &&
                point.y in (height * 0.72f).toInt()..(height * 0.96f).toInt()
        }
        return point.takeIf { insideShutterRegion }
    }

    fun isExplicitPhotoCapture(userGoal: String): Boolean =
        captureVerb.containsMatchIn(userGoal) && photoNoun.containsMatchIn(userGoal)
}
