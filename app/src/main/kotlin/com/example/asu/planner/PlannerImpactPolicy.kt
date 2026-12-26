package com.example.asu.planner

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.IntentContextMatcher

/**
 * Pure policy for preventing impactful UI clicks from being reported as verified
 * when no visible post-condition was supplied. Intent negation is shared with the
 * MONITOR approval classifier so the planner does not reinterpret the same clause.
 */
internal object PlannerImpactPolicy {
    private const val IMPACT_KEYWORDS =
        """kirim|kirimkan|mengirim|mengirimkan|send|submit|simpan|menyimpan|save|bayar|membayar|bayarkan|pembayaran|pay|beli|membeli|belikan|pembelian|buy|order|place order|buat pesanan|konfirmasi pembayaran|hapus|menghapus|penghapusan|delete|remove|konfirmasi|mengonfirmasi|confirm|post|posting|publish|terbitkan|publikasikan|transfer|checkout|pesan sekarang|memesan|pemesanan|ambil foto|mengambil foto|jepret|foto|gambar|capture photo|take photo|take picture|capture|shoot"""

    private const val PERMISSION_BUTTON_LABELS =
        """allow|always allow|grant|grant access|accept|agree|i agree|authorize|izinkan|beri izin|beri akses|setujui|konfirmasi izin"""

    private const val PERMISSION_VERBS =
        """izinkan|mengizinkan|beri|memberi|memberikan|allow|allowing|grant|granting|give|giving|authorize|authorizing|accept|agree|setujui|menyetujui"""

    private const val PERMISSION_OBJECTS =
        """izin|akses|permission|access|lokasi|location|kamera|camera|mikrofon|microphone|kontak|contacts|notifikasi|notifications|terms|term|syarat|ketentuan"""

    fun isImpactfulUnverified(step: PlanStep): Boolean {
        if (step.action !in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT, ToolRegistry.OPEN_URI) ||
            step.verifyText.isNotBlank()
        ) return false

        // For coordinate taps and ACTION_VIEW deep links, the target is not a
        // semantic button label. Use the natural-language step intent instead.
        val intentContext = listOf(step.description, step.details)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val contextualImpact = IntentContextMatcher.hasPositiveKeyword(intentContext, IMPACT_KEYWORDS) ||
            IntentContextMatcher.hasPositiveIntent(intentContext, PERMISSION_VERBS, PERMISSION_OBJECTS)

        return when (step.action) {
            ToolRegistry.CLICK_TEXT ->
                IntentContextMatcher.hasPositiveKeyword(step.target, IMPACT_KEYWORDS) ||
                    IntentContextMatcher.hasPositiveKeyword(step.target, PERMISSION_BUTTON_LABELS) ||
                    contextualImpact
            ToolRegistry.TAP_AT, ToolRegistry.OPEN_URI -> contextualImpact
            else -> false
        }
    }

    fun unverifiedImpactResult(step: PlanStep, result: ActionResult): ActionResult? {
        // The opaque-camera executor only reports success after a fresh MediaStore
        // row is correlated with the shutter time. A preview label alone is not proof.
        if (step.action == ToolRegistry.TAP_AT &&
            step.target.equals("cameraShutter", ignoreCase = true) &&
            OutcomeEvidencePolicy.hasCameraEvidence(step, result.evidence)
        ) return null
        if (!isImpactfulUnverified(step) || result.status != ActionStatus.SUCCEEDED) return null
        return result.copy(
            status = ActionStatus.RESULT_UNKNOWN,
            message = "${result.message} (BELUM TERVERIFIKASI: aksi berdampak tanpa verifyText; hasil belum terbukti)"
        )
    }
}
