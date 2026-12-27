package com.example.asu.specialist

import com.example.asu.core.LlmProvider
import com.example.asu.core.SpecialistAnswer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow

/**
 * The primary keeps labels and mandatory constraints private. Each solver sees
 * only the available minutes and anonymous duration/weight pairs. No tools.
 */
internal object Agenda {
    const val HELP = "Contoh /agenda 60; !Rapat|20|5; Laporan|35|4; Email|15|2\n" +
        "Angka awal = menit tersedia. Isi nama|menit|prioritas (1–5). Awali tugas wajib dengan !. Tambahkan 'jumlah' setelah menit untuk mengutamakan banyaknya tugas."
    private data class Item(val name: String, val minutes: Int, val weight: Int, val required: Boolean)
    private data class Pick(val mask: Int, val points: Int, val count: Int, val time: Int)
    private val skills = listOf("priority", "quantity")
    private fun score(p: Pick, many: Boolean) = if (many) p.count * 200 + p.points else p.points * 32 + p.count

    // All reachable times are multiples of the duration GCD. A remainder
    // in the budget cannot change feasibility or the time tie-break.
    internal tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    fun install(registry: AgentRegistry) {
        for (skill in skills) {
            val agent = Agent(skill, skill, "Pilih tugas sesuai waktu", "local-dp-v1", Location.LOCAL, complexity = 3,
                support = ModelSupport(estimateMicros = 0L))
            registry.register(agent, object : LlmProvider {
                override suspend fun generateResponse(prompt: String, systemInstruction: String?): String {
                    val data = prompt.split(";")
                    val items = data.drop(1).map { it.split(",").map(String::toInt) }
                    val unit = items.fold(0) { g, item -> gcd(g, item.first()) }.coerceAtLeast(1)
                    val budget = data.first().toInt() / unit
                    val dp = Array(budget + 1) { Pick(0, 0, 0, 0) }
                    val many = skill == "quantity"
                    items.forEachIndexed { i, value ->
                        currentCoroutineContext().ensureActive()
                        val minutes = value.first() / unit
                        val points = value[1]
                        for (free in budget downTo minutes) {
                            val prev = dp[free - minutes]
                            val pick = Pick(prev.mask or (1 shl i), prev.points + points, prev.count + 1, prev.time + minutes)
                            val diff = score(pick, many) - score(dp[free], many)
                            if (diff > 0 || diff == 0 && pick.time < dp[free].time) dp[free] = pick
                        }
                    }
                    return dp.last().mask.toString()
                }
                override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                    emit(generateResponse(prompt, systemInstruction))
                }
            }, false, 1L, Trust.ON_DEVICE)
            registry.configure(skill, true, Health.READY)
        }
    }

    suspend fun plan(message: String, consult: suspend (List<Consultation>) -> List<Advice>): String = evaluate(message, consult).text

    suspend fun evaluate(message: String, consult: suspend (List<Consultation>) -> List<Advice>): SpecialistAnswer {
        fun invalid(reason: String) = SpecialistAnswer(reason, false)
        if (message.length > 4096) return invalid(HELP)
        val parts = message.split(';', '\n').map(String::trim)
        val header = Regex("/agenda\\s+([0-9]{1,4})(?:\\s+(jumlah|prioritas))?", RegexOption.IGNORE_CASE)
            .matchEntire(parts.first()) ?: return invalid(HELP)
        val budget = header.groupValues[1].toInt().takeIf { it in 1..1440 } ?: return invalid(HELP)
        val many = header.groupValues[2].equals("jumlah", true)
        if (parts.size !in 2..25) return invalid(HELP)
        val items = parts.drop(1).map {
            val fields = it.split('|').map(String::trim)
            if (fields.size != 3) return invalid(HELP)
            val name = fields[0].removePrefix("!").trim()
            if (name.length !in 1..80 || name.any(Char::isISOControl)) return invalid(HELP)
            Item(name, fields[1].toIntOrNull()?.takeIf { n -> n in 1..1440 } ?: return invalid(HELP),
                fields[2].toIntOrNull()?.takeIf { n -> n in 1..5 } ?: return invalid(HELP), fields[0].startsWith("!"))
        }
        if (items.distinctBy { it.name.lowercase() }.size != items.size) return invalid("Nama tugas berulang. Beri nama berbeda agar tidak dihitung dua kali.")
        val (required, rest) = items.partition { it.required }
        val free = budget - required.sumOf { it.minutes }
        if (free < 0) return invalid("Tugas wajib melebihi waktu sebesar ${-free} menit. Tambah waktu atau ubah tugas wajib.")
        val options = rest.filter { it.minutes <= free }
        var note = "Perhitungan langsung"
        val selected = if (options.sumOf { it.minutes } <= free) options else {
            val prompt = free.toString() + options.joinToString("", transform = { ";${it.minutes},${it.weight}" })
            val primary = if (many) "quantity" else "priority"
            val tasks = skills.sortedByDescending { it == primary }.map {
                Consultation(it, it, prompt, complexity = 3, online = false,
                    preferred = it, economy = true, maxMicros = 0L)
            }
            val replies = consult(tasks)
            currentCoroutineContext().ensureActive()
            // Never trust totals, labels or action instructions from a provider.
            val picks = skills.mapNotNull { key ->
                val answer = replies.singleOrNull { it.taskId == key && it.status == Status.ANSWERED } ?: return@mapNotNull null
                val mask = answer.text?.toIntOrNull() ?: return@mapNotNull null
                if (mask !in 1 until (1 shl options.size)) return@mapNotNull null
                val chosen = options.filterIndexed { i, _ -> (mask and (1 shl i)) != 0 }
                Pick(mask, chosen.sumOf { it.weight }, chosen.size, chosen.sumOf { it.minutes }).takeIf { it.time <= free }
            }
            val winner = picks.maxWithOrNull(compareBy<Pick> { score(it, many) }.thenBy { -it.time })
                ?: return invalid("Usulan belum dapat diverifikasi. Coba lagi atau kurangi jumlah tugas.")
            note = when {
                picks.size < 2 -> "Hanya satu usulan lokal valid. Tinjau kembali pilihan ini"
                picks.first().mask == picks.last().mask -> "Kedua spesialis lokal sepakat"
                many -> "Usulan berbeda. Jumlah tugas diutamakan"
                else -> "Usulan berbeda. Total prioritas diutamakan"
            }
            options.filterIndexed { i, _ -> (winner.mask and (1 shl i)) != 0 }
        }
        val chosen = required + selected.sortedByDescending { it.weight }
        val deferred = items - chosen.toSet()
        var elapsed = 0
        val starts = linkedMapOf<String, Int>()
        return SpecialistAnswer(buildString {
            appendLine("Draf agenda • $note")
            for (item in chosen) {
                starts[item.name] = elapsed
                appendLine("Menit $elapsed–${elapsed + item.minutes}  ${item.name}")
                elapsed += item.minutes
            }
            appendLine("Terpakai $elapsed dari $budget menit. Sisa ${budget - elapsed} menit.")
            if (deferred.isNotEmpty()) appendLine("Ditunda: " + deferred.joinToString { it.name })
            append("Belum ada acara kalender yang dibuat.")
        }, true, starts)
    }
}
