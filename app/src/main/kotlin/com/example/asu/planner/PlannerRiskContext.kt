package com.example.asu.planner

/**
 * Satu sumber konteks semantik untuk klasifikasi risiko pada setiap jalur eksekusi.
 * Isi target dan details sengaja tidak digabungkan: konteks ini membaca maksud tugas,
 * bukan konten yang akan diketik atau parameter sensitif yang disiapkan untuk aksi.
 */
internal object PlannerRiskContext {
    fun forStep(userGoal: String, step: PlanStep): String =
        listOf(userGoal, step.description)
            .filter { it.isNotBlank() }
            .joinToString(" ")
}
