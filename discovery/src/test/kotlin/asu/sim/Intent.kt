package asu.sim

import java.time.Instant
import java.time.ZoneId

enum class Goal { FIND, VIEW }
enum class Period { ALL, RECENT, LATEST, YESTERDAY, TODAY, LAST_MONTH }
data class Intent(val goal: Goal, val period: Period, val category: String?)
private fun tokens(value: String) = value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
private val actions = mapOf(
    Goal.FIND to setOf("cari","carikan","cariin","temukan","mana","dimana","find","where","locate"),
    Goal.VIEW to setOf("buka","bukain","bukakan","lihat","lihatkan","tampilkan","tampilin","open","show","view")
)
private val nouns = setOf("pdf","dokumen","file","berkas","document","documents","files")
private val filler = setOf("aku","gue","saya","ku","yang","yg","di","unduh","diunduh","download",
    "downloaded","unduhan","dari","hasil","untuk","the","my","is","me","i","from","please",
    "tolong","brow","bro","dong","ya","coba","bisa","boleh","bantu","saja","aja")
private val periods = mapOf(
    Period.LAST_MONTH to listOf("bulan lalu","bulan kemarin","bulan sebelumnya","last month"),
    Period.TODAY to listOf("hari ini","today"),
    Period.YESTERDAY to listOf("kemarin","yesterday"),
    Period.RECENT to listOf("baru saja","tadi","barusan","recently"),
    Period.LATEST to listOf("paling baru","terbaru","terakhir","latest","newest","last")
)
private val defaults = mapOf(
    "invoice" to setOf("invoice","tagihan","faktur","bill","invoices"),
    "receipt" to setOf("struk","kuitansi","kwitansi","receipt"),
    "report" to setOf("laporan","report")
)

/** Trusted category vocabulary, independent of the set of reader applications. */
class IntentIndex(private val zone: ZoneId = ZoneId.of("Asia/Jakarta"),
                  extra: Map<String,Set<String>> = emptyMap()) {
    private val dictionary = buildMap<String,String> {
        for ((category,aliases) in defaults.entries.toList()+extra.entries.toList()) {
            for (alias in aliases) {
                require(tokens(alias) == listOf(alias) && category.isNotBlank())
                require(!unsafeAsReference(alias) && alias !in actions.getValue(Goal.VIEW) &&
                    alias !in nouns && alias !in filler && periods.values.flatten().none { alias in tokens(it) })
                require(put(alias,category) in listOf(null,category))
            }
        }
    }
    fun unsafeAsReference(raw: String): Boolean {
        val words = tokens(raw)
        return words.any { it in actions.getValue(Goal.FIND) ||
            it in setOf("jangan","tidak","gak","nggak","never","not","don","hapus","delete","kirim","send","share","upload","unggah","edit","terus","lalu","and","dan","atau","or") }
    }
    fun parse(raw: String): Intent? {
        parsePdf(raw)?.let {
            return Intent(Goal.VIEW,if (it == Query.RECENT) Period.RECENT else Period.LATEST,null)
        }
        val parts = tokens(raw)
        val verbs = parts.filter { w -> actions.values.any { w in it } }
        val verb = verbs.singleOrNull() ?: return null
        val goal = actions.entries.single { verb in it.value }.key
        val words = parts.toMutableList()
        words.remove(verb)
        var time = Period.ALL
        for ((period,phrases) in periods) for (phrase in phrases) {
            val p = phrase.split(" ")
            val start = words.windowed(p.size).indexOf(p)
            if (start < 0) continue
            if (time != Period.ALL) return null
            time = period
            repeat(p.size) { words.removeAt(start) }
        }
        val categories = words.mapNotNull { dictionary[it] }.distinct()
        if (categories.size > 1 || (categories.isEmpty() && words.none { it in nouns })) return null
        if (words.any { it !in dictionary && it !in nouns && it !in filler }) return null
        return Intent(goal,time,categories.singleOrNull())
    }
    fun select(intent: Intent, f: Frame): Selection {
        val today = Instant.ofEpochSecond(f.now).atZone(zone).toLocalDate()
        val rows = f.rows.distinct()
        val valid = rows.filter { row ->
            row.complete && row.mime.equals("application/pdf",true) &&
                (intent.category == null || tokens(row.name).any { dictionary[it] == intent.category })
        }
        val ids = valid.map { it.id }.toSet()
        if (rows.filter { it.id in ids }.groupBy { it.id }.any { it.value.size > 1 })
            return Selection(Finding.CONFLICT)
        val (unknown,known) = valid.partition { it.at == null || it.at !in 0..f.now }
        val latest = known.maxOfOrNull { it.at!! }
        val matches = known.filter {
            val at = it.at!!
            val date = Instant.ofEpochSecond(at).atZone(zone).toLocalDate()
            when (intent.period) {
                Period.ALL -> true
                Period.RECENT -> at >= f.since
                Period.LATEST -> at == latest
                Period.YESTERDAY -> date == today.minusDays(1)
                Period.TODAY -> date == today
                Period.LAST_MONTH -> date.withDayOfMonth(1) == today.withDayOfMonth(1).minusMonths(1)
            }
        }.sortedByDescending { it.at }
        val found = matches + unknown
        return when {
            found.isEmpty() -> Selection(Finding.MISSING)
            found.size != 1 || (unknown.isNotEmpty() && intent.period != Period.ALL) ->
                Selection(Finding.CHOOSE,found)
            else -> Selection(Finding.READY,found)
        }
    }
}
