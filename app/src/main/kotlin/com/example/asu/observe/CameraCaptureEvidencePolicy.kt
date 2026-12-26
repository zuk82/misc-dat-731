package com.example.asu.observe

import java.util.Locale

/**
 * Strict, evidence-only verifier for camera shutter actions on opaque previews.
 *
 * A completed Accessibility gesture is never capture evidence by itself, and a
 * screen-text indication ("pratinjau", "review", "foto terakhir") only proves
 * that the camera moved to a follow-up screen. It is never proof that a new
 * photo was written to MediaStore, so callers must keep treating the result as
 * unverified and demand a new MediaStore row instead.
 */
internal object CameraCaptureEvidencePolicy {
    private val cameraPackages = setOf(
        "com.sec.android.app.camera", "com.samsung.android.camera", "com.samsung.android.app.camera",
        "com.android.camera2", "com.android.camera",
        "com.google.android.GoogleCamera", "org.codeaurora.snapcam", "com.miui.camera",
        "com.oneplus.camera"
    )
    private val photoReviewPackages = setOf(
        "com.sec.android.gallery3d", "com.google.android.apps.photos",
        "com.android.gallery3d", "com.google.android.gallery3d"
    )
    private val explicitCaptureEvidence = Regex(
        """(?iu)\b(foto|photo|picture|gambar)\b.{0,48}\b(tersimpan|disimpan|berhasil|diambil|captured|saved|taken|preview|pratinjau|review)\b|\b(pratinjau|preview|review)\s+(foto|photo|picture|gambar)\b|\b(photo preview|hasil foto|foto terakhir|last photo|review photo)\b"""
    )

    fun isKnownCameraPackage(packageName: String?): Boolean =
        packageName?.trim()?.lowercase(Locale.ROOT) in cameraPackages

    /**
     * True only when the post-shutter screen shows a NEW explicit capture indication.
     * Even then this signal only schedules the follow-up MediaStore observation: a
     * preview/review/"foto terakhir" label may describe an OLDER photo, so it never
     * proves that a new file was written. Callers must confirm a new MediaStore row.
     */
    fun hasFollowUpCaptureSignal(
        beforePackage: String?,
        beforeLines: List<String>,
        afterPackage: String?,
        afterLines: List<String>
    ): Boolean {
        val sourcePackage = beforePackage?.lowercase(Locale.ROOT) ?: return false
        val resultPackage = afterPackage?.lowercase(Locale.ROOT) ?: return false
        if (sourcePackage !in cameraPackages || resultPackage !in cameraPackages + photoReviewPackages) return false
        if (afterLines.isEmpty()) return false

        val normalizedBefore = beforeLines.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val newlyVisible = afterLines
            .map { it.trim() }
            .filter { it.isNotBlank() && it !in normalizedBefore }

        // Require a new, explicit capture/review/save indication. Generic screen
        // changes, clocks, shutter controls, and a finished tap are not sufficient.
        return newlyVisible.any(explicitCaptureEvidence::containsMatchIn)
    }

    /**
     * Preview/review/"foto terakhir" text may only schedule a follow-up observation.
     * It never counts as capture evidence, because such a screen can be an old photo.
     */
    fun isPreviewOrReviewText(text: String): Boolean = explicitCaptureEvidence.containsMatchIn(text)
}
