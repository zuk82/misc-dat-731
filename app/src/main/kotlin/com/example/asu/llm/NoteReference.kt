package com.example.asu.llm

import com.example.asu.llm.GoalFrame.Op

/** null means literal. An unresolved link is still a request for evidence. */
internal data class NoteReference(val source: Int?) {
    companion object {
        private val concepts = mapOf(
            Op.CALC to setOf("hitung","hitungan","perhitungan","kalkulasi","matematika"),
            Op.POWER to setOf("baterai","batere","batre","daya"),
            Op.STORAGE to setOf("ruang","penyimpanan","memori"),
            Op.MEDIA_LEVEL to setOf("volume","suara")
        )
        private val operators = mapOf("perkalian" to setOf("*","kali"),"pembagian" to setOf("/","bagi"),
            "penjumlahan" to setOf("+","tambah"),"pengurangan" to setOf("-","kurang"))
        private val labels = setOf("hasil","nilai","angka","persentase","persen","bacaan","pembacaan","data")
        private val wrappers = setOf("dari","yang","tadi","itu","sebelumnya","cek","pemeriksaan","internal","media","sisa","terakhir")
        private val order = listOf("pertama","kedua","ketiga","keempat","kelima","keenam")
        fun resolve(body: String, tasks: List<GoalFrame.Task>, after: Int? = null): NoteReference? {
            val tokens = body.lowercase().trim().split(Regex("""\s+""")).map { it.removeSuffix("nya") }
            val words = tokens.filterNot { it in labels || it in wrappers }
            val kinds = concepts.filterValues { names -> words.any { it in names } }.keys
            val ops = words.mapNotNull(operators::get)
            val ordinal = words.filter { it in order }
            val explicit = tokens.first() in labels || tokens.first() in setOf("langkah","itu","tadi","yang") ||
                tokens.any { it in setOf("itu","tadi","sebelumnya","terakhir") } && (kinds.isNotEmpty() || ops.isNotEmpty())
            if (!explicit && kinds.isEmpty() && ops.isEmpty()) return null
            val unresolved = NoteReference(null)
            if (words.any { word ->
                    word !in operators && word !in order && word!="langkah" && concepts.values.none { word in it } &&
                        word.toIntOrNull()==null
                }) return if (explicit) unresolved else null
            if (kinds.size>1 || ops.size>1 || ordinal.size>1) return unresolved
            val kind = kinds.singleOrNull() ?: if (ops.isNotEmpty()) Op.CALC else null
            val percentage = tokens.any { it in setOf("persen","persentase") }
            fun matches(t: GoalFrame.Task) = !t.denied && !t.exception && t.missing.isBlank() &&
                (t.op in concepts || t.op==Op.VOLUME) &&
                (kind==null || t.op==kind || kind==Op.MEDIA_LEVEL && t.op==Op.VOLUME) &&
                (!percentage || t.op==Op.POWER) &&
                (ops.isEmpty() || t.op==Op.CALC && t.value.split(" ").getOrNull(1) in ops.single())
            val index = ordinal.singleOrNull()?.let { order.indexOf(it)+1 }
            val numbers = words.mapNotNull(String::toIntOrNull)
            if ("langkah" in words) {
                val n = (numbers+listOfNotNull(index)).singleOrNull() ?: return unresolved
                return NoteReference(n.takeIf { it in 1..tasks.size && matches(tasks[it-1]) })
            }
            if (numbers.isNotEmpty()) return unresolved
            val candidates = tasks.indices.filter { matches(tasks[it]) }.map { it+1 }
            val source = when {
                index!=null -> candidates.getOrNull(index-1)
                "terakhir" in tokens -> candidates.lastOrNull()
                // A fresh media read after changing the level is a new version.
                // An explicit sequence immediately after the only sensor read
                // binds that read, even alongside a separate calculation.
                kind==null && tasks.size in candidates && tasks.last().op==Op.MEDIA_LEVEL &&
                    tasks.dropLast(1).lastOrNull { it.op in setOf(Op.VOLUME,Op.MEDIA_LEVEL) }?.op==Op.VOLUME &&
                    candidates.all { tasks[it-1].op in setOf(Op.VOLUME,Op.MEDIA_LEVEL) } -> tasks.size
                kind==null && after==tasks.size && after in candidates && tasks.last().op in
                    setOf(Op.POWER,Op.STORAGE,Op.MEDIA_LEVEL) &&
                    candidates.count { tasks[it-1].op!=Op.CALC }==1 -> after
                else -> candidates.singleOrNull()
            }
            return NoteReference(source)
        }
    }
}
