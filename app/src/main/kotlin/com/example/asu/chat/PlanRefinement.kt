package com.example.asu.chat

import com.example.asu.planner.PlanStep
import com.example.asu.policy.Redactor

/**
 * Jaring pengaman sebelum rencana dijalankan: langkah berdampak tanpa verifyText diminta direvisi SEKALI oleh AI.
 * Jika tetap kosong, rencana tetap jalan tetapi hasilnya diberi label "BELUM TERVERIFIKASI" (tidak pernah diklaim sukses).
 */
object PlanRefinement {
    fun unverified(steps: List<PlanStep>, isImpactfulUnverified: (PlanStep) -> Boolean): List<PlanStep> =
        steps.filter(isImpactfulUnverified)

    fun buildPrompt(planJson: String, missing: List<PlanStep>): String = buildString {
        append("Rencana di bawah memiliki langkah berdampak TANPA verifyText:\n")
        missing.forEach { step ->
            append("- ").append(step.stepId).append(" ").append(step.action).append(" '")
                .append(Redactor.redact(step.target).take(80)).append("'\n")
        }
        append("Tulis ulang rencana LENGKAP dengan struktur dan urutan yang sama, pertahankan field \"continue\" bila ada, ")
        append("dan tambahkan verifyText berupa post-condition nyata yang akan terlihat setelah aksi (mis. teks pesan yang terkirim). ")
        append("Jika tidak ada indikator UI yang andal, biarkan verifyText kosong; jangan mengarang. Balas HANYA JSON plan.\n\nRENCANA:\n")
        append(planJson.take(6000))
    }
}
