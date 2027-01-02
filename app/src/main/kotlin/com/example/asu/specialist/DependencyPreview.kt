package com.example.asu.specialist

/** Closed local estimates. No tool arguments, scheduling or persistence.
 * A join is feasible only if every predecessor has a known finish time. */
internal object DependencyPreview {
    private data class Node(val name: String, val cost: Int, val waits: Set<String>)
    private val item = Regex("""([\p{L}][\p{L} ]{0,38}?) (\d{1,4}) (?:menit|mnt)""")
    private val after = Regex("""([\p{L}]+) (?:harus )?setelah ([\p{L}]+)""")

    fun plan(raw: String): String? {
        if (raw.length !in 12..380) return null
        val line = raw.trim().lowercase().trimEnd('.','?','!').replace(Regex("""\s+""")," ")
        if (!Regex("""\b(?:susun|rancang|rencanakan|hitung|estimasi|rencana)\b""").containsMatchIn(line) ||
            Regex("""[“”"@/]|\b(?:jangan|kecuali|batal|tidak|contoh|kutip|kirim|jalankan|jadwalkan)\b""").containsMatchIn(line)) return null
        val parallel = "paralel" in line || "bersamaan" in line
        if (!parallel && "setelah" !in line) return null
        val edges = after.findAll(line).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val prerequisites = edges.groupBy({it.first},{it.second})
        fun cycle(id: String, seen: Set<String>): Boolean =
            id in seen || prerequisites[id].orEmpty().any { cycle(it,seen+id) }
        if (edges.size > 12) return null
        if (prerequisites.keys.any { cycle(it,emptySet()) })
            return "Konflik ketergantungan. Ada kegiatan yang menunggu dirinya sendiri. Ubah salah satu urutan dahulu."
        val budget = Regex("""\b(?:punya|tersedia|waktu|selama) (\d{1,4}) menit""").find(line)?.groupValues?.get(1)?.toInt()
        val reserve = Regex("""\b(?:sisakan|cadangkan) (\d{1,4}) menit""").find(line)?.groupValues?.get(1)?.toInt() ?: 0
        val body = if (parallel) line.substringAfter("paralel",line.substringAfter("bersamaan")).trimStart(' ', ',', ':')
            else line.substringAfter("rencanakan ",line.substringAfter("susun ",""))
        val parts = body.substringBefore(". ").substringBefore(", sisakan").substringBefore(", cadangkan")
            .split(Regex("""\s+(?:dan|setelah|lalu|kemudian)\s+|,\s*"""))
        if (parts.size !in 2..8 || !parallel && (parts.size != 2 || " setelah " !in body)) return null
        val join = if (parallel) Regex(""" (?:lalu|kemudian) """).findAll(body).toList() else emptyList()
        if (join.size > 1 || join.isNotEmpty() && !body.substringAfter(join.first().value).startsWith(parts.last())) return null
        val tasks = parts.map { text ->
            val match = item.matchEntire(text) ?: return null
            val minutes = match.groupValues[2].toInt()
            if (minutes !in 1..1440) return null
            Node(match.groupValues[1],minutes,emptySet())
        }
        if (tasks.distinctBy { it.name }.size != tasks.size) return null
        val ordered = when {
            !parallel -> listOf(tasks.last(),tasks.first().copy(waits = setOf(tasks.last().name)))
            join.isEmpty() -> tasks
            else -> tasks.dropLast(1) + tasks.last().copy(waits = tasks.dropLast(1).map { it.name }.toSet())
        }
        val ends = mutableMapOf<String,Int>()
        val slots = ordered.map { task ->
            val start = task.waits.maxOfOrNull { ends.getValue(it) } ?: 0
            val end = start + task.cost
            ends[task.name] = end
            "$start–$end  ${task.name}"
        }
        val total = ends.values.max()
        val slack = budget?.minus(total)
        val detail = when {
            slack == null -> ""
            slack < reserve -> " Kurang ${reserve-slack} menit termasuk cadangan."
            else -> " Sisa $slack menit termasuk cadangan $reserve menit."
        }
        return "Estimasi tanpa pelaksanaan. Minimum $total menit.$detail" +
            (if (parallel) " Asumsi sumber daya terpisah." else "") + "\n" + slots.joinToString("\n")
    }
}
