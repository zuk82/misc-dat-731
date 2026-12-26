package asu.sim

/** A hint never authorizes execution or supplies a target. Resolve the target separately. */
fun suggestTask(utterance: String): Task? {
    val s = utterance.lowercase().trim().trimEnd('.', '!', '?')
        .replace(Regex("[,\\s]+")," ")
        .replace(Regex("^(?:(?:brow?|coba|please|tolong) )+"),"")
    if (Regex("\\b(jangan|tidak|nggak|gak|bukan|not|never|don't|kirim|send|hapus|delete|ubah|aktifkan|matikan|unggah|upload|dan|atau|and|then|lalu|terus)\\b").containsMatchIn(s)) return null
    val rules = mapOf(
        Task.VIEW_PDF to "(?:buka|bukain|open|tampilkan) (?:file )?pdf",
        Task.PLAY_AUDIO to "(?:putar|putarin|mainkan|play) (?:musik|lagu|audio|music|song)",
        Task.PLAY_VIDEO to "(?:putar|putarin|mainkan|play) video",
        Task.SHOW_MAP to "(?:(?:lihat|buka|bukain|tampilkan|open) (?:peta|map)|cari rute ke)",
        Task.DRAFT_MESSAGE to "(?:buat|buatin|siapkan|tulis|compose) (?:draf|draft) (?:pesan|message)",
        Task.OPEN_WEB to "(?:buka|bukain|open) (?:situs|website|web|https://[^ ]+)",
        Task.SEARCH_WEB to "(?:cari di (?:web|internet)|search (?:the )?web)",
        Task.SHOW_SETTINGS to "(?:buka|bukain|open|tampilkan) (?:pengaturan|setelan|settings)"
    )
    return rules.entries.singleOrNull { Regex(it.value+"(?: .+)?").matches(s) }?.key
}
