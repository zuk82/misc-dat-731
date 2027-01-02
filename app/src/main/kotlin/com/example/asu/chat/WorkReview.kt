package com.example.asu.chat

import android.content.Context
import android.os.SystemClock
import com.example.asu.planner.*
import com.example.asu.prefs.ChatHistoryScope

internal enum class WorkFilter(val label: String, val states: Set<String>, val hint: Regex) {
    FAILED("gagal", setOf(PlannerStatus.FAILED), Regex("""\b(gagal|belum berhasil)\b""")),
    BLOCKED("terhambat", setOf(PlannerStatus.BLOCKED), Regex("""\bterhambat\b""")),
    RUNNING("berjalan", setOf(PlannerStatus.RUNNING), Regex("""\b(berjalan|lagi jalan|diproses)\b""")),
    APPROVAL("menunggu izin", setOf(PlannerStatus.WAITING_APPROVAL),
        Regex("""\b(?:menunggu|nunggu|perlu|butuh) (izin|persetujuan)\b""")),
    UNCERTAIN("hasil belum pasti", setOf(PlannerStatus.RESULT_UNKNOWN, PlannerStatus.WAITING_RESULT),
        Regex("""\bbelum (?:pasti|jelas)\b""")),
    ALL("terbuka", emptySet(), Regex("(?!)"));

    companion object {
        fun matches(text: String) = values().filter { it.hint.containsMatchIn(text) }.toSet()
    }
}

/** Remember only the topic, never a query, row, prior diagnosis or authority. */
internal class WorkReview {
    private data class Focus(val owner: ChatHistoryScope, val at: Long)
    @Volatile private var focus: Focus? = null
    @Synchronized fun remember(owner: ChatHistoryScope?) {
        focus = owner?.let { Focus(it, SystemClock.elapsedRealtime()) }
    }

    private val reference = Regex("""(?:tolong |coba )?(?:(?:kalau|bagaimana dengan|gimana|cek|lihat|periksa|kenapa|mengapa|ada) )?yang (?:hasilnya )?(?:masih )?(?:gagal|menggantung|tertunda|nyangkut|belum berhasil|belum pasti|belum jelas)(?: kenapa)?(?: tadi| itu| sebelumnya| barusan)?(?: ada berapa)?(?: ya)?[?.!]?""")
    private val range = Regex("""\b(\d{1,4})\s*(?:menit|mnt)?\s+atau\s+(\d{1,4})\s*(?:menit|mnt)\b""")
    private val quote = Regex("""(?:[“”‘’]|\b(?:kutip|kutipan|kutipkan|artinya|terjemahkan|arti kata|arti frasa|sinonim|istilah)\b)""")
    private val topic = Regex("""\b(?:baterai|termux|tugas|kerjaan|pekerjaan|batre|daya ponsel|task)\b""")
    // Treat linguistic examples, exclusions and third-party ownership as
    // separate intents. Never substitute this profile's state for theirs.
    private val language = Regex("""\b(?:kalimat|frasa|tata bahasa|ejaan|terjemahan|definisi|makna|kosakata|imperatif|interogatif|predikat)\b""")
    // "Punya" followed immediately by a quantity is a budget, not a person.
    // Strip only that verb. Keep all other owner and exclusion checks.
    private val allocation = Regex("""\bpunya (?=(?:(?:\d+(?:[.,]\d+)?|satu|dua|tiga|empat|lima|enam|tujuh|delapan|sembilan|sepuluh|sebelas|belas|puluh|setengah|seperempat|perempat) ){0,5}(?:jam|sejam|menit|mnt)\b|\d+(?:jam|mnt|menit)\b)""")
    private val foreign = Regex("""\b(?:(?:punya|milik|kepunyaan) (?!saya\b|aku\b|sendiri\b|waktu\b)|(?:teman|rekan|kolega|tetangga|atasan|adik|kakak|suami|istri)(?:ku| saya)?\b|orang lain|profil lain|akun lain)""")
    private val optOut = Regex("""\b(?:kecualikan|jangan sertakan|jangan cantumkan|tidak termasuk|keluarkan dari)\b""")
    fun boundary(text: String): String? {
        val line = text.trim().lowercase()
        if (line.length > 512 || line.startsWith("/") || !topic.containsMatchIn(line)) return null
        return when {
            language.containsMatchIn(line) -> "Saya membaca ini sebagai pertanyaan bahasa. Data perangkat tidak diperiksa."
            foreign.containsMatchIn(allocation.replace(line,"")) -> "Saya tidak memeriksa data orang lain. Sebutkan permintaan untuk profil ini jika diperlukan."
            optOut.containsMatchIn(line) -> "Saya tidak membaca data perangkat. Sebutkan bagian yang ingin ditampilkan saja."
            else -> null
        }
    }

    fun quoted(text: String): Boolean {
        if (text.length > 512 || text.startsWith("/")) return false
        val line = text.lowercase()
        return quote.containsMatchIn(line) && topic.containsMatchIn(line)
    }

    // A status class is not a unique task identifier. Never retire unrelated
    // chains or ask a provider to infer the object of a destructive request.
    private val unresolved = Regex("""\b(?:hapus(?:kan)?|batalkan|ulangi|jalankan|lanjutkan)\s+(?:semua\s+)?(?:tugas|kerjaan|pekerjaan|task)\s+(?:yang\s+)?(?:terakhir|aktif|berjalan|tertunda|terhenti|gagal|pending|menunggu|belum selesai)\b""")
    fun needsSelection(text: String) = text.length <= 512 && !text.trimStart().startsWith("/") &&
        unresolved.containsMatchIn(text.lowercase())

    @Synchronized fun parse(text: String, owner: ChatHistoryScope?): BriefPlan? {
        if (owner != focus?.owner) focus = null
        if (text.length !in 6..320 || quoted(text) || boundary(text) != null) return null
        val line = text.lowercase().trim()
        if (reference.matches(line)) {
            val same = focus?.let { owner == it.owner && SystemClock.elapsedRealtime() - it.at in 0..300000 } == true
            return BriefPlan(setOf(BriefPlan.Topic.WORK), null, needsSubject = !same, filters = WorkFilter.matches(line).ifEmpty { setOf(WorkFilter.ALL) })
        }
        val alternatives = range.findAll(line).singleOrNull() ?: return BriefPlan.parse(text)
        val core = BriefPlan.parse(line.replaceRange(alternatives.range, "")) ?: return null
        if (BriefPlan.Topic.WORK !in core.topics || BriefPlan.Topic.PLAN !in core.topics || core.minutes != null) return null
        // A leading ambiguity scopes the rest of the sentence. Only carry
        // out a separate review when it was requested before that ambiguity.
        val independent = BriefPlan.parse(line.take(alternatives.range.first))
        return if (independent != null && BriefPlan.Topic.WORK in independent.topics)
            core.copy(unclearBudget = true)
        else BriefPlan(setOf(BriefPlan.Topic.PLAN), null, unclearBudget = true)
    }

    suspend fun inspect(context: Context, dao: PlannerDao, filters: Set<WorkFilter> = setOf(WorkFilter.ALL),
                        yesterday: Boolean = false): String {
        val period = YesterdayWork.period()
        // Select the date before LIMIT. A busy morning must not hide yesterday's work.
        val (rows, limited) = YesterdayWork.scoped(context,dao,if (yesterday) period else Long.MIN_VALUE..Long.MAX_VALUE)
        fun count(vararg states: String) = rows.count { it.status in states }
        val all = WorkFilter.ALL in filters
        val selected = rows.filter { row -> all || filters.any { row.status in it.states } }
        val uncertain = count(PlannerStatus.RESULT_UNKNOWN, PlannerStatus.WAITING_RESULT)
        val approval = count(PlannerStatus.WAITING_APPROVAL)
        val failed = count(PlannerStatus.FAILED)
        val blocked = count(PlannerStatus.BLOCKED)
        return buildString {
            if (yesterday) {
                appendLine("Pemeriksaan pekerjaan yang diperbarui kemarin. Langkah berhasil tidak diulang.")
                appendLine("Saya tidak menyatakan keberhasilan tanpa bukti. Daftar ini mencakup pekerjaan terbuka, bukan bukti pengiriman.")
                if (failed > 0) appendLine("Alternatif aman untuk tugas gagal • periksa hasil di tujuan dan izin sebelum memilih aplikasi lain.")
            }
            appendLine("Dari maksimal 50 catatan terbuka, ${rows.size} pekerjaan profil ini belum tuntas.")
            if (limited) appendLine("Hasil terbatas. Utamakan pemeriksaan hasil yang belum pasti. Lihat Aktivitas untuk tugas lain.")
            if (all)
                appendLine("$approval menunggu izin, $uncertain perlu pemeriksaan hasil, $failed gagal, $blocked terhambat.")
            else for (filter in filters) {
                if (filter == WorkFilter.UNCERTAIN) appendLine("$uncertain perlu pemeriksaan hasil.")
                else appendLine("${selected.count { it.status in filter.states }} ${filter.label}.")
            }
            if (uncertain > 0 && (all || WorkFilter.UNCERTAIN in filters)) appendLine("Periksa efek di tujuan dahulu. Hasil yang belum pasti tidak boleh diulang.")
            if (approval > 0 && (all || WorkFilter.APPROVAL in filters)) appendLine("Tinjau izin untuk langkah tertunda di Aktivitas.")
            selected.sortedWith(compareByDescending<PlannerEntity> { it.priority }.thenBy { it.createdAt })
                .take(5).forEach { row ->
                    val steps = row.parseStepsStructural()
                    val active = steps?.getOrNull(row.currentStepIndex)
                    val done = steps?.count { it.status == PlannerStatus.SUCCEEDED } ?: 0
                    val waiting = steps?.count { s -> s.dependencies.any { d ->
                        steps.none { it.stepId == d && it.status == PlannerStatus.SUCCEEDED }
                    } } ?: 0
                    val reason = when {
                        active == null -> "Catatan langkah tidak lengkap. Periksa detail."
                        active.stopAfterResult -> "Penghentian diminta. Tunggu hasil."
                        row.status in setOf(PlannerStatus.RESULT_UNKNOWN, PlannerStatus.WAITING_RESULT) ->
                            "Bukti akhir belum ada. Cocokkan dengan aplikasi tujuan."
                        row.status == PlannerStatus.WAITING_APPROVAL -> "Izin langkah belum diberikan."
                        row.status == PlannerStatus.RUNNING -> "Sedang diproses. Jangan mulai salinan baru."
                        waiting > 0 -> "$waiting langkah menunggu prasyarat."
                        row.status == PlannerStatus.FAILED && active.dispatchStarted == false ->
                            "Gagal sebelum pengiriman. Periksa aplikasi dan izin."
                        row.status == PlannerStatus.FAILED -> "Penyebab belum pasti. Periksa hasil dan catatan kesalahan."
                        row.status == PlannerStatus.BLOCKED -> "Periksa hambatan di Aktivitas."
                        else -> "Tinjau kesiapan langkah selanjutnya di Aktivitas."
                    }
                    appendLine("• Prioritas ${row.priority}, langkah tercatat berhasil $done. $reason")
                }
            append("Tidak ada yang dijalankan ulang.")
        }
    }
}
