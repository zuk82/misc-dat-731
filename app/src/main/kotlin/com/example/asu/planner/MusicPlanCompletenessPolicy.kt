package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.Redactor

/**
 * Planner Completeness Gate untuk tujuan pemutaran musik.
 *
 * Membuka aplikasi musik tidak memutar apa pun. Rencana "putar lagu" yang hanya
 * memuat openApp dan verifikasi tidak mungkin mencapai tujuannya, jadi rencana
 * awal wajib memuat langkah interaksi UI (clickText/tapAt/typeText/scroll/swipe).
 * Kebijakan ini sengaja lebih sempit daripada MediaPlaybackVerificationPolicy:
 * gerbang pemblokir hanya boleh menyala pada perintah yang jelas meminta pemutaran.
 */
internal object MusicPlanCompletenessPolicy {

    // Aksi yang benar-benar berinteraksi dengan UI aplikasi musik.
    private val uiInteractionActions = setOf(
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TAP_AT,
        ToolRegistry.TYPE_TEXT,
        ToolRegistry.SCROLL,
        ToolRegistry.SWIPE
    )

    /**
     * Perintah pemutaran musik yang jelas (bukan sekadar menyebut kata musik).
     * Klasifikasi semantik di [MusicPlaybackIntent] menangkap parafrasa seperti
     * "Dengarkan podcast" atau "Aku ingin mendengar Bunga", dan menolak tugas yang
     * jelas bukan pemutaran ("putar video", "cari lirik lagu").
     */
    fun isMusicPlaybackGoal(text: String): Boolean =
        MusicPlaybackIntent.classify(text) == MusicPlaybackIntent.Classification.REQUESTED

    /** True bila rencana memuat setidaknya satu langkah interaksi UI. */
    fun hasUiInteractionStep(steps: List<PlanStep>): Boolean =
        steps.any { it.action in uiInteractionActions }

    /** Rencana awal musik yang tidak lengkap; perlu satu revisi AI sebelum ditolak. */
    fun isMissingInteraction(goal: String, steps: List<PlanStep>): Boolean =
        isMusicPlaybackGoal(goal) && !hasUiInteractionStep(steps)

    /** Prompt revisi sekelas PlanRefinement: AI diminta menyusun ulang rencana lengkap. */
    fun buildRefinementPrompt(planJson: String, goal: String): String = buildString {
        append("Rencana di bawah untuk tujuan \"")
        append(Redactor.redact(goal).take(300))
        append("\" tidak memuat langkah interaksi UI yang benar-benar mencari dan memutar lagu; ")
        append("membuka aplikasi saja tidak memutar apa pun.\n")
        append("Susun ulang menjadi rencana LENGKAP dengan urutan: ")
        append("1) openApp aplikasi musik, ")
        append("2) observeScreen untuk membaca PETA_UI_JSON aplikasi musik tersebut, ")
        append("3) langkah interaksi berbasis label/koordinat aktual dari observasi untuk mencari lagu lalu memutarnya (clickText/tapAt/typeText/scroll), ")
        append("4) langkah verifikasi bahwa audio benar-benar diputar. ")
        append("Beri field \"continue\": true pada tahap yang perlu membaca hasil observasinya dulu. ")
        append("Jangan mengarang label atau koordinat. Balas HANYA JSON plan.\n\nRENCANA:\n")
        append(planJson.take(6000))
    }

    /** Penolakan jujur ketika revisi tidak tersedia atau tetap tidak lengkap. */
    fun rejectionMessage(): String =
        "⚠️ Rencana ditolak sebelum dieksekusi: tujuannya memutar lagu, tetapi tidak ada satu pun langkah interaksi UI yang mencari atau memutar lagu (rencana hanya membuka aplikasi dan verifikasi). " +
            "Membuka aplikasi musik tidak memutar apa pun, jadi rencana ini tidak mungkin mencapai tujuannya. " +
            "Tidak ada tindakan yang dijalankan. Coba ulangi permintaannya agar rencana lengkap dapat disusun, atau sebutkan nama aplikasi musiknya."
}
