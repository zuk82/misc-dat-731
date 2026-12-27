package com.example.asu.llm

/** Separate a predicate about business hours from an imperative with an app object. */
internal object OpeningContext {
    private val meaning = Regex("""^(?:apa (?:arti|maksud)(?:nya)?|artinya apa|jelaskan (?:arti|maksud))\b.*\bbuka(?:kan|in)?\b""")
    private val hours = Regex("""\b(?:jam|waktu|jadwal|pukul) buka\b|\bbuka(?:nya)? (?:jam|pukul) (?:berapa|brp)\b|\b(?:kapan|jam berapa|pukul berapa) (?:\w+ ){0,6}buka\b""")
    private val state = Regex("""^(?:apakah |apa |apa benar )?.+ (?:sudah|udah|masih|belum|akan) buka(?:\b.*)?$""")
    private val another = Regex("""\b(?:lalu|kemudian|serta|dan|terus) (?:tolong )?(?:buka|kirim|jalankan|cari|putar)\w*\b""")

    fun information(input: String): Boolean {
        val s = input.trim().lowercase().replace(Regex("""\s+"""), " ")
        if ("buka" !in s || another.containsMatchIn(s)) return false
        if (meaning.containsMatchIn(s)) return true
        if (s.startsWith("buka aplikasi ") || s.startsWith("buka app ")) return false
        return hours.containsMatchIn(s) || state.matches(s)
    }
}
