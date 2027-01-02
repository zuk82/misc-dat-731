package com.example.asu.chat

/** Durations in minutes. A correction replaces one estimate. Ranges are never averaged. */
internal object DurationId {
    private val digits = listOf("nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan")
    private val spellings = buildMap {
        digits.forEachIndexed { index, word -> put(word, index) }
        put("sepuluh", 10)
        put("sebelas", 11)
        for (n in 12..99) {
            val name = if (n < 20) digits[n % 10] + " belas" else
                digits[n / 10] + " puluh" + if (n % 10 == 0) "" else " " + digits[n % 10]
            put(name, n)
        }
    }
    private val number = Regex("""\b(?:\d+|\p{L}+(?: (?:belas|puluh(?: \p{L}+)?)?)?)$""")
    private val units = Regex("""\b(jam|menit|mnt)\b""")
    private val correction = Regex("""\b(maksud(?:ku| saya)?|ralat|koreksi|eh|ganti jadi)\b""")
    private val range = Regex("""\b(antara|atau|sampai|hingga)\b|\d\s*[-–/]\s*\d""")
    data class Estimate(val minutes: Int?)
    fun parse(raw: String): Estimate? {
        val text = raw.replace(Regex("""(\d)(?=mnt|menit|jam)"""), "$1 ")
            .replace(Regex("""\bsejam\b"""), "satu jam")
            .replace(Regex("""\bjam (?:dan )?setengah\b"""), "jam 30 menit")
            .replace(Regex("""\b(\d+|\p{L}+) setengah jam\b""")) {
                if (it.groupValues[1] in spellings || it.groupValues[1].toIntOrNull() != null)
                    it.groupValues[1] + " jam 30 menit" else it.value
            }.replace("setengah jam", "30 menit").replace("seperempat jam", "15 menit")
        if (!units.containsMatchIn(text)) return Estimate(null)
        if (range.containsMatchIn(text) || Regex("""\d[.,:]\d|[-−]\s*\d""").containsMatchIn(text)) return null
        var result = 0
        var end = 0
        var lastHours = false
        for (unit in units.findAll(text)) {
            val left = text.substring(end, unit.range.first).trimEnd()
            val match = number.find(left) ?: return null
            val quantity = match.value.trim()
            val count = quantity.toIntOrNull() ?: spellings[quantity] ?: return null
            if (count !in 1..1440) return null
            val gap = left.substring(0, match.range.first).trim()
            if (gap.lastOrNull()?.isDigit() == true) return null
            val hours = unit.value == "jam"
            if (end > 0) {
                if (correction.containsMatchIn(gap)) result = 0
                else if (!lastHours || hours || count >= 60 || gap !in listOf("", "dan", "lebih")) return null
            }
            result += if (hours) count * 60 else count
            lastHours = hours
            end = unit.range.last + 1
        }
        if (text.substring(end).any(Char::isDigit)) return null
        return Estimate(result.takeIf { it in 1..1440 } ?: return null)
    }
}
