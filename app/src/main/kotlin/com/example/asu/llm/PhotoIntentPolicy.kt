package com.example.asu.llm

import com.example.asu.policy.IntentContextMatcher

/**
 * Shared photography semantics used by request classification and goal coverage.
 *
 * A generic capture verb such as "ambil" is not photography by itself. It needs a
 * photo-specific object. Strong photo verbs ("fotoin", "potret", ...) carry the
 * photography meaning without an explicit object. Generic physical nouns such as
 * "barang" or "benda" are deliberately not photo objects: "ambil daftar barang"
 * is a retrieval request, not a camera request.
 */
internal object PhotoIntentPolicy {
    private const val PHOTO_VERBS =
        """fotoin|memfoto|memfotoi|fotokan|jepret|menjepret|potret|memotret|memotretkan|swafoto"""
    private const val CAPTURE_VERBS = """ambil|mengambil|take|capture|shoot"""
    private const val PHOTO_OBJECTS = """foto|gambar|photo|picture|selfie|potret|swafoto"""

    fun isPhotoCaptureRequest(text: String): Boolean =
        IntentContextMatcher.hasPositiveKeyword(text, PHOTO_VERBS) ||
            IntentContextMatcher.hasPositiveIntent(text, CAPTURE_VERBS, PHOTO_OBJECTS)
}
