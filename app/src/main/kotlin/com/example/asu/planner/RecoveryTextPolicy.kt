package com.example.asu.planner

import java.util.Locale

/**
 * K16 recovery rule: after a restart an uncertain step may be reconciled from what
 * the screen shows, but visible text is not proof that a transition happened. Only a
 * post-condition label that is distinguishable from the pressed control, from the
 * request itself and from generic system chrome is admitted; the step is still never
 * treated as outcome evidence.
 */
internal object RecoveryTextPolicy {

    private const val MIN_LENGTH = 3

    private val GENERIC_LABELS = setOf(
        "ok", "oke", "ya", "yes", "no", "tidak", "batal", "cancel", "tutup", "close",
        "kembali", "back", "beranda", "home", "menu", "loading", "memuat", "tunggu",
        "pilih", "lanjut", "next", "selesai", "done", "simpan", "save", "kirim", "send"
    )

    /**
     * @param baselineText screen text observed BEFORE the step was dispatched, when the
     *   checkpoint kept one. A post-condition that was already visible then describes the
     *   old state, so it cannot reconcile the step: only a real change is admitted.
     */
    fun admits(step: PlanStep, goal: String = "", baselineText: String? = null): Boolean {
        val expected = step.verifyText.trim()
        if (expected.length < MIN_LENGTH) return false
        val normalized = expected.lowercase(Locale.ROOT)
        if (normalized in GENERIC_LABELS) return false
        // A control that was pressed cannot also be its own confirmation.
        if (normalized == step.target.trim().lowercase(Locale.ROOT)) return false
        if (normalized == step.action.trim().lowercase(Locale.ROOT)) return false
        // Text already present in the request carries no information about the result.
        if (goal.isNotBlank() && normalized == goal.trim().lowercase(Locale.ROOT)) return false
        if (!baselineText.isNullOrBlank() &&
            baselineText.lowercase(Locale.ROOT).contains(normalized)
        ) return false
        return true
    }

    /** Result wording for a step reconciled from screen text only. */
    fun recoveredMessage(): String =
        "Hasil sebelumnya tidak pasti; teks post-condition terlihat tanpa mengulang aksi, " +
            "tetapi pembacaan layar bukan bukti transisi. Status dipertahankan sebagai pemulihan."
}
