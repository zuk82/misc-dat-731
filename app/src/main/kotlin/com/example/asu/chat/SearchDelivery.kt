package com.example.asu.chat

import com.example.asu.policy.Redactor
import java.net.URI

/** Parse only the query header and the final, indented URL of each formatted
 * hit. Titles, snippets and free-form model prose are never presentation data. */
internal object SearchDelivery {
    data class Result(val label:String, val links:List<String>)

    private val number=Regex("""^[0-9]+\. .*""")
    private val link=Regex("""https://[a-zA-Z0-9.-]+(?:/[a-zA-Z0-9_./~-]*)?""")

    private fun permitted(value:String):Boolean {
        if (value.length !in 12..320 || !link.matches(value) || value!=Redactor.redact(value)) return false
        val uri=runCatching { URI(value) }.getOrNull() ?: return false
        val host=uri.host ?: return false
        return '.' in host && host.substringAfterLast('.').all { it.isLetter() } &&
            !host.endsWith(".local",true) && !host.endsWith(".localhost",true) &&
            uri.path.split('/').none { it==".." || it=="." } && uri.normalize()==uri
    }

    fun extract(label:String, text:String):Result? {
        val lines=text.removeSuffix("\n").lines()
        if (lines.firstOrNull()!="Hasil pencarian \"$label\":") return null
        val links=mutableListOf<String>()
        var cursor=1
        var index=1
        while (cursor<lines.size && index<=6) {
            val header=lines[cursor++]
            if (!header.startsWith("$index. ")) break
            val start=cursor
            while (cursor<lines.size && !number.matches(lines[cursor])) cursor++
            if (cursor-start !in 1..2 || (start until cursor).any { !lines[it].startsWith("   ") }) break
            val value=lines[cursor-1].removePrefix("   ")
            if (permitted(value)) links+=value
            index++
        }
        return if (links.isEmpty()) null else Result(label,links.distinct().take(3))
    }

    fun format(results:List<Result>, selection:String=""):String {
        // A summary can only select a link index per result. Any other output,
        // including an empty or interrupted response, uses the first safe URL.
        val choices=selection.trim().split(" ").map { it.toIntOrNull()?.minus(1) }
        val valid=choices.size==results.size && results.indices.all { choices[it] in results[it].links.indices }
        return results.mapIndexed { i,item ->
            val link=item.links[if (valid) requireNotNull(choices[i]) else 0]
            "• ${item.label} — $link"
        }.joinToString("\n")
    }
}
