package com.example.asu.chat

import com.example.asu.policy.IntentContextMatcher

/**
 * Conservative classifier for deciding whether a regular user message supersedes
 * an autonomous stage chain. Ambiguous messages preserve the chain.
 */
internal object StageChainInterruptionPolicy {
    private val explicitSwitch =
        """ganti topik|topik lain|hal lain|tugas baru|permintaan baru|alih ke tugas|lupakan tugas tadi|abaikan tugas sebelumnya|switch topics?|new task|different task|forget the previous task"""
    private val stopVerbs = """hentikan|berhenti|stop|cancel|batalkan|pause"""
    private val continuationSignals = """
        lanjut|lanjutkan|terus|teruskan|continue|proceed|next|cek|periksa|pastikan|verifikasi
        hasil|output|log|status|progress|progres|checkpoint|tahap|stage|perbaiki|perbaikan
        betulkan|fix|revisi|update|ubah|ganti|pakai|gunakan|tambahkan|kurangi|optimasi|cepatkan
        jelaskan|uraikan|detail|ringkas|tunjukkan|lihat|buktikan|uji|tes|test|build
    """.trimIndent().replace("\n", "|")
    private val newRequestVerbs = """
        buat|buatkan|membuat|bikin|bangun|membangun|cari|carikan|mencari|pesan|pesankan|kirim|mengirim|mengirimkan|buka|membuka|pasang|memasang|install|hapus|menghapus|delete
        tulis|menulis|terjemahkan|menerjemahkan|analisis|menganalisis|hitung|menghitung|desain|rancang|konfigurasi|deploy|publish|download
        upload|belikan|booking|pesankan|siapkan
    """.trimIndent().replace("\n", "|")
    private val newRequestVerbPattern = Regex("""\b(?:$newRequestVerbs)\b""")
    private val negationTokens = setOf(
        "jangan", "tidak", "bukan", "belum", "tanpa", "no", "never", "not",
        "dont", "cant", "cannot", "wont", "doesnt", "didnt", "without"
    )
    private val clauseBoundary = Regex("""[.!?;,]|\b(?:but|tapi|tetapi|namun|dan|and)\b""")
    private val ignoredTokens = setOf(
        "tolong", "mohon", "silakan", "saya", "aku", "kamu", "anda", "kita", "elu", "gua",
        "yang", "dan", "atau", "di", "ke", "dari", "untuk", "dengan", "pada", "ini", "itu",
        "sekarang", "nanti", "lalu", "juga", "sudah", "belum", "masih", "agar", "supaya",
        "please", "could", "would", "should", "the", "and", "for", "with", "from", "this",
        "that", "now", "then", "make", "help", "please"
    )

    /**
     * True only when the message explicitly changes topic/stops the chain, or
     * clearly requests a different action with no meaningful overlap to its goal.
     * Follow-ups, corrections, extra constraints, and ambiguous messages keep running.
     */
    fun supersedes(message: String, goal: String, notes: String = ""): Boolean {
        if (message.isBlank()) return false
        if (IntentContextMatcher.hasPositiveKeyword(message, stopVerbs)) return true
        if (IntentContextMatcher.hasPositiveKeyword(message, explicitSwitch)) return true
        if (IntentContextMatcher.hasPositiveKeyword(message, continuationSignals)) return false

        val messageTokens = contentTokens(message)
        if (messageTokens.size < 4) return false
        val goalTokens = contentTokens("$goal $notes")
        if (goalTokens.isEmpty()) return false
        if (messageTokens.any { it in goalTokens }) return false

        return hasPositiveNewRequestVerb(message)
    }

    /**
     * Match a new-request verb within its own clause. Keep negation local to that
     * clause, but preserve affirmative idioms such as "jangan lupa buatkan".
     */
    internal fun hasPositiveNewRequestVerb(message: String): Boolean {
        val normalized = IntentContextMatcher.normalize(message)
        return clauseBoundary.split(normalized).any { clause ->
            val verbMatch = newRequestVerbPattern.find(clause)
            if (verbMatch == null) {
                false
            } else {
                val prefix = clause.substring(0, verbMatch.range.first)
                    .split(Regex("[^\\p{L}\\p{N}]+"))
                    .filter { it.isNotBlank() }
                    .takeLast(4)
                val negated = prefix.any { it in negationTokens }
                val affirmativeReminder = prefix.takeLast(2) == listOf("jangan", "lupa") ||
                    prefix.takeLast(2) == listOf("dont", "forget") ||
                    prefix.takeLast(3) == listOf("do", "not", "forget")
                !negated || affirmativeReminder
            }
        }
    }

    internal fun contentTokens(value: String): Set<String> =
        IntentContextMatcher.normalize(value)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it !in ignoredTokens }
            .toSet()
}
