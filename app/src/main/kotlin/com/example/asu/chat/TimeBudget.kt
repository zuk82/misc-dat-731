package com.example.asu.chat

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.Duration

/** Resolve one working interval. Never round a fractional minute, average
 * alternatives, or guess which of two local times a DST overlap meant. */
internal object TimeBudget {
    data class Slot(val minutes: Int, val label: String? = null)
    private val clock = """(?:pukul |jam )?([01]?\d|2[0-3])[:.]([0-5]\d)"""
    private val window = Regex("""\b(?:dari |antara |mulai )?$clock\s*(sampai|hingga|s/d|dan|–|-)\s*$clock\b""")
    private val decimal = Regex("""(?<![\d.,:\-−])\b(\d{1,3}[.,]\d{1,3})\s*jam\b""")
    private val part = Regex("""\b(?:(\d+|satu|dua|tiga|empat|lima|enam|tujuh|delapan|sembilan|sepuluh) )?(seperempat|tiga perempat|setengah) jam\b""")
    private val suffix = Regex("""\bjam (?:dan )?(seperempat|tiga perempat|setengah)\b""")
    private fun fraction(token: String) = when (token) {
        "seperempat" -> 15
        "setengah" -> 30
        else -> 45
    }
    fun normalized(raw: String): String? {
        var invalid = false
        var s = decimal.replace(raw) {
            val n = it.groupValues[1].replace(',','.').toBigDecimal().multiply(60.toBigDecimal())
            val minutes = runCatching { n.intValueExact() }.getOrNull()
            if (minutes == null || minutes !in 1..1440) invalid = true
            "$minutes menit"
        }
        if (invalid) return null
        s = s.replace(Regex("""\bsejam\b"""),"satu jam")
        s = suffix.replace(s) { "jam ${fraction(it.groupValues[1])} menit" }
        return part.replace(s) {
            val prefix = it.groupValues[1].takeIf(String::isNotEmpty)?.let { n -> "$n jam " }.orEmpty()
            prefix + "${fraction(it.groupValues[2])} menit"
        }
    }
    private val reserve = Regex("""\b(?:sisakan|cadangkan|potong|kurangi)\b""")
    private val amount = Regex("""([\p{L}\d., ]{1,55}?(?:jam|mnt|menit))(?: untuk (?:istirahat|jeda|perjalanan|persiapan))?[.!]?""")
    fun parse(line: String, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): Slot? {
        val s = line.replace(Regex("""\s+""")," ").trim().lowercase()
        if (Regex("""\b(?:atau|mungkin|kira-kira|kemarin|lusa)\b""").containsMatchIn(s)) return null
        val cut = reserve.findAll(s).toList()
        if (cut.isNotEmpty()) {
            val at = cut.singleOrNull() ?: return null
            val prefix = s.take(at.range.first).trimEnd(' ', ',', ';').removeSuffix(" dan")
            val tail = s.drop(at.range.last + 1).trim().split(Regex("""[.!] (?=fokus|prioritas|utamakan)"""),2)
            if (tail.size > 1 && Regex("""\d|\b(?:jam|mnt|menit|sejam)\b""").containsMatchIn(tail.last())) return null
            val raw = amount.matchEntire(tail.first())?.groupValues?.get(1) ?: return null
            val normalized = normalized(raw) ?: return null
            if (!Regex("""(?:[0-9]+|nol|satu|dua|tiga|empat|lima|enam|tujuh|delapan|sembilan|sepuluh|sebelas|belas|puluh|jam|menit|mnt|dan|lebih| )+""").matches(normalized)) return null
            val deduction = DurationId.parse(normalized)?.minutes ?: return null
            val total = parse(prefix,zone,today) ?: return null
            if (deduction >= total.minutes) return null
            return Slot(total.minutes - deduction, listOfNotNull(total.label,
                "${total.minutes} menit termasuk cadangan $deduction menit").joinToString(" • "))
        }
        val interval = window.findAll(s).singleOrNull()
        if (interval != null) {
            val (a,b,join,c,d) = interval.destructured
            if (join == "dan" && !interval.value.startsWith("antara ")) return null
            val outside = s.removeRange(interval.range)
            if (Regex("""\d[:.]\d|\b(?:menit|mnt|jam|sejam|pukul|sebelum|tenggat)\b""").containsMatchIn(outside)) return null
            val dates = Regex("""\b(?:hari ini|besok)\b""").findAll(s).toList()
            if (dates.size > 1) return null
            val tomorrow = dates.singleOrNull()?.takeIf { it.value == "besok" }
            val start = LocalTime.of(a.toInt(),b.toInt())
            val end = LocalTime.of(c.toInt(),d.toInt())
            if (start == end) return null
            // A trailing "besok" scopes a forward interval to tomorrow.
            // Across midnight it identifies the end day instead.
            val day = if (tomorrow != null && (tomorrow.range.first < interval.range.first || end > start))
                today.plusDays(1) else today
            if (end < start && dates.singleOrNull()?.value == "hari ini") return null
            val finish = if (end < start) day.plusDays(1) else day
            val from = day.atTime(start)
            val until = finish.atTime(end)
            val first = zone.rules.getValidOffsets(from).singleOrNull() ?: return null
            val last = zone.rules.getValidOffsets(until).singleOrNull() ?: return null
            val n = Duration.between(from.toInstant(first),until.toInstant(last)).toMinutes()
            if (n !in 1..1440) return null
            return Slot(n.toInt(), "$day $start – $finish $end (${zone.id})")
        }
        if (Regex("""\b(?:besok|pukul|tenggat|sebelum|setelah)\b""").containsMatchIn(s)) return null
        val clean = normalized(s) ?: return null
        return DurationId.parse(clean)?.minutes?.let { Slot(it) }
    }
}
