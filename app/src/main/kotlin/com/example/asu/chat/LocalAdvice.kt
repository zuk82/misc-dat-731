package com.example.asu.chat

import com.example.asu.core.ActiveMemoryContext
import com.example.asu.executor.ToolRegistry
import com.example.asu.executor.ToolRegistry.RetrySafety

/** Closed, read-only requests. No user text, target or receipt goes to a model. */
internal sealed interface LocalAdvice {
    object TermuxStatus : LocalAdvice
    data class Battery(val concise: Boolean?, val suggest: Boolean) : LocalAdvice
    data class Experience(val opening: Boolean) : LocalAdvice {
        suspend fun recommend(memory: ActiveMemoryContext): String {
            // Resolve again on each turn. Never promote a past success to a grant.
            val recent = memory.listDVerifiedExperiences(
                action = if (opening) ToolRegistry.OPEN_APP else null, limit = 20
            ).mapNotNull { row -> ToolRegistry.find(row.action)?.let { row to it } }
            val (row, tool) = recent.maxByOrNull { it.first.verifiedAt }
                ?: return "Belum ada hasil terverifikasi yang bisa dipakai. Sebutkan aplikasi atau tujuan yang kamu inginkan."
            val caution = when (tool.retrySafety) {
                RetrySafety.NEVER_AUTO_RETRY -> "Periksa hasil sebelumnya agar tindakan tidak terjadi dua kali."
                RetrySafety.STATE_DEPENDENT -> "Periksa layar dan tujuan saat ini sebelum mengulangi langkah."
                RetrySafety.IDEMPOTENT -> "Pastikan tujuan masih sesuai sebelum memberi perintah baru."
            }
            val pkg = row.targetPackage?.takeIf { opening && it.matches(Regex("""[a-zA-Z0-9_.]{3,120}""")) }
            val detail = pkg?.let { " Paket yang dibuka saat itu $it." }.orEmpty()
            return "Langkah terakhir yang terverifikasi melalui " + tool.surface + " • " + tool.purpose +
                detail + " " + caution + " Saya belum mengulangi tindakan."
        }
    }
    data class Clarify(val message: String) : LocalAdvice

    companion object {
        private val battery = Regex("""(?:(?:tolong|coba|berapa|cek|periksa|lihat|bagaimana|gimana|kondisi|status|sisa|daya|persen|tinggal) )*baterai(?:ku|nya)?(?: (?:ponsel|hp|saya|ini|sekarang|tersisa|tinggal|berapa|persen|ya|dong|dan|lalu|sesuai|kondisiku|beri|kasih|saran|rekomendasi|jawab|secara|singkat|ringkas|rinci|lengkap))*""")
        private val past = Regex("""(?:apa |bagaimana |gimana |sarankan |rekomendasikan )?(?:langkah|tindakan|aksi|aplikasi) (?:apa )?(?:yang )?(?:terakhir |sebelumnya )?(?:berhasil|sukses|terverifikasi)(?: dibuka)?(?: tadi| terakhir| sebelumnya)?""")
        fun parse(input: String): LocalAdvice? {
            if (input.length > 240) return null
            val text = input.lowercase().trim().trimEnd('?', '.', '!').replace(Regex("""[,\s]+"""), " ")
            if (Regex("""(?:tolong )?(?:cek |lihat |periksa |bagaimana )?status (?:pekerjaan |perintah |job )?termux (?:terakhir(?:ku)?|tadi|sebelumnya)""").matches(text))
                return TermuxStatus
            if (past.matches(text)) return Experience("aplikasi" in text || "dibuka" in text)
            if (!battery.matches(text)) return null
            val short = "ringkas" in text || "singkat" in text
            val long = "rinci" in text || "lengkap" in text
            val advice = "saran" in text || "rekomendasi" in text
            if (short && long) return Clarify("Kamu ingin persentase saja atau juga status pengisian daya?")
            return Battery(if (short || long) short else null, advice)
        }
    }
}
