package com.example.asu.llm

import com.example.asu.policy.Redactor

/** Literal query groups are shared by semantic admission and the planner.
 * The owner of persisted receipts supplies its existing comparison key. */
internal object LiteralSearch {
    val prefix = Regex("""(?i)^(?:tolong\s+)?cari(?:kan)?\s+""")
    private val join = Regex("""(?i)\s+(dan|serta|kemudian|lalu)\s+cari(?:kan)?\s+""")
    private val option = Regex("""(?i)\s+atau\s+(?:cari(?:kan)?\s+)?""")
    private val qualifier = Regex("""(?i)\b(?:hanya|khusus|wajib|harus|saja|cuma|jangan|tanpa|dilarang|kecuali|via|pakai|gunakan|lewat|jika|kalau|bila|sesudah|setelah|sebelum|berdasarkan|hasilnya|sebelumnya|tadi|tersebut|itu|dari|layar|lokal|offline|lalu|kemudian|cari|carikan|atau)\b""")
    private val literal = Regex("""[\p{L}\p{N} ]{1,100}""")
    data class Group(val choices: List<String>, val requires: Int)

    fun groups(goal: String, key: (String) -> String = ::normalized): List<Group> {
        val text = goal.trim().removeSuffix(".")
        if (!prefix.containsMatchIn(text)) return emptyList()
        val body = text.replaceFirst(prefix,"")
        val parts = body.split(join)
        if (parts.size !in 1..4) return emptyList() // existing 5–8 literal route stays in RecoveryPolicy
        val links = join.findAll(body).map { it.groupValues[1].lowercase() }.toList()
        val seen = mutableSetOf<String>()
        var deps = 0
        return parts.mapIndexed { index, part ->
            if (index>0 && links[index-1] in setOf("lalu","kemudian")) deps=(1 shl index)-1
            val choices = part.split(option).map(String::trim)
            if (choices.size !in 1..4 || choices.any {
                    !literal.matches(it) || qualifier.containsMatchIn(it) || Redactor.redact(it)!=it ||
                        !seen.add(key(it))
                }) return emptyList()
            Group(choices,deps)
        }
    }

    private val spaces = Regex("""\s+""")
    private fun normalized(query: String) = query.trim().lowercase().replace(spaces, " ")

    fun accepts(spec: List<Group>, targets: List<String>): Boolean {
        val selected = mutableSetOf<Int>()
        for (target in targets) {
            val index = spec.indexOfFirst { target in it.choices }
            if (index < 0 || !selected.add(index)) return false
            if (spec.indices.any { spec[index].requires and (1 shl it) != 0 && it !in selected }) return false
        }
        return selected.isNotEmpty()
    }
}
