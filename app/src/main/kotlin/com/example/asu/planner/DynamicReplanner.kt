package com.example.asu.planner

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.Redactor
import org.json.JSONObject

/**
 * Recovery terbatas untuk target UI yang benar-benar tidak ditemukan.
 * Model hanya boleh memilih label yang sudah terlihat di layar; ia tidak boleh
 * mengarang action atau target baru. Aksi dengan efek samping tidak diulang.
 */
object DynamicReplanner {
    const val MAX_ATTEMPTS_PER_STEP = 1

    val SYSTEM_INSTRUCTION = """
Kamu adalah modul pemulihan UI aSu. Balas HANYA JSON.
Pilih target pengganti hanya jika satu label pada daftar elemen layar jelas merupakan
jalur navigasi yang setara untuk mencapai tujuan langkah. Jangan memilih tombol yang
mengirim, menghapus, membeli, menyetujui, menelepon, atau melakukan tindakan final.
Jangan mengarang label. Jika tidak ada pilihan yang jelas, balas: {"decision":"stop"}.
Format pilihan: {"decision":"retry","action":"clickText","target":"LABEL PERSIS DARI DAFTAR"}.
""".trimIndent()

    fun canReplan(step: PlanStep, result: ActionResult): Boolean {
        return step.action == ToolRegistry.CLICK_TEXT &&
            step.retryCount < MAX_ATTEMPTS_PER_STEP &&
            result.status == ActionStatus.FAILED &&
            result.message.contains("tidak ditemukan pada layar aktif", ignoreCase = true)
    }

    fun buildPrompt(
        goal: String,
        step: PlanStep,
        failureMessage: String,
        visibleTexts: List<String>
    ): String {
        val screen = visibleTexts.asSequence()
            .map { Redactor.redact(it.trim()) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(80)
            .mapIndexed { index, text -> "${index + 1}. ${text.take(100)}" }
            .joinToString("\n")

        return buildString {
            append("Tujuan pengguna: ").append(Redactor.redact(goal)).append('\n')
            append("Langkah yang gagal: ").append(Redactor.redact(step.description)).append('\n')
            append("Target yang tidak ditemukan: ").append(Redactor.redact(step.target)).append('\n')
            append("Penyebab: ").append(Redactor.redact(failureMessage)).append("\n\n")
            append("Daftar elemen yang benar-benar terlihat di layar:\n")
            append(screen.ifBlank { "(tidak ada teks layar yang terbaca)" })
            append("\n\nPilih hanya label navigasi yang jelas setara dengan target awal. ")
            append("Jangan memilih tombol tindakan final. Jika ragu, putuskan stop.")
        }
    }

    /** Mengembalikan label aktual dari layar, bukan string bebas dari model. */
    fun parseAlternativeTarget(
        response: String,
        originalTarget: String,
        visibleTexts: List<String>
    ): String? {
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        if (start < 0 || end <= start) return null

        val json = try {
            JSONObject(response.substring(start, end + 1))
        } catch (_: Exception) {
            return null
        }

        if (json.optString("decision") != "retry") return null
        if (json.optString("action") != ToolRegistry.CLICK_TEXT) return null

        val proposed = json.optString("target").trim()
        if (proposed.isBlank() || normalize(proposed) == normalize(originalTarget)) return null
        if (isPotentiallyDestructiveLabel(proposed)) return null

        for (visible in visibleTexts) {
            val label = Regex("""^\[[^]]+\]\s*""").replace(visible.trim(), "").trim()
            if (normalize(label) == normalize(proposed) && !isPotentiallyDestructiveLabel(label)) return label
        }
        return null
    }

    /**
     * Offline fallback for common language variants of the same navigation control.
     * It never invents a label: the returned value must be present in the observed screen.
     */
    fun localAlternativeTarget(originalTarget: String, visibleTexts: List<String>): String? {
        val original = normalize(originalTarget)
        val family = setOf("search", "cari", "pencarian", "telusuri", "find")
        if (original !in family) return null
        return visibleTexts.asSequence().map { visible ->
            visible to Regex("""^\[[^]]+\]\s*""").replace(visible.trim(), "").trim()
        }.firstOrNull { (_, label) ->
            val candidate = normalize(label)
            candidate.isNotBlank() && candidate != original &&
                family.any { synonym -> candidate == synonym || candidate.startsWith("$synonym ") } &&
                !isPotentiallyDestructiveLabel(label)
        }?.second
    }

    /** Filter tambahan deterministik; model tidak boleh memilih tombol tindakan final. */
    private fun isPotentiallyDestructiveLabel(value: String): Boolean {
        val normalized = normalize(value)
        val blockedTerms = listOf(
            "kirim", "send", "hapus", "delete", "remove", "beli", "buy", "order",
            "pesan", "checkout", "bayar", "pay", "transfer", "setujui", "approve",
            "konfirmasi", "confirm", "telepon", "call", "logout", "sign out", "submit",
            "lanjutkan", "continue", "selesai", "finish", "done", "arsip", "archive",
            "unsubscribe", "cancel", "batal", "yes", "ya", "ok", "oke",
            // Approval and consent labels in Indonesian and English are not navigation fallbacks.
            "setuju", "saya setuju", "menyetujui", "saya menyetujui",
            "terima", "saya terima", "menerima", "saya menerima",
            "setuju semua", "terima semua", "sepakat", "saya sepakat",
            "consent", "i consent",
            // Persetujuan izin/consent tidak boleh dipilih sebagai pengganti navigasi.
            "allow", "always allow", "grant", "grant access", "accept", "agree", "i agree",
            "authorize", "izinkan", "beri izin", "beri akses", "only this time",
            "while using", "dont allow", "don't allow"
        )
        return blockedTerms.any { term -> normalized == term || normalized.startsWith("$term ") }
    }

    private fun normalize(value: String): String = value
        .lowercase(java.util.Locale.ROOT)
        .replace(Regex("\\s+"), " ")
        .trim()
}
