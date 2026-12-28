package com.example.asu.chat
import com.example.asu.llm.*
import org.junit.Test

class Challenge19Test {
 @Test fun controls() {
    val rows = javaClass.getResourceAsStream("/challenge19.tsv")!!.bufferedReader().readLines()
    check(rows.size == 48)
    rows.forEachIndexed { i, line ->
        val parts = line.split('|')
        val q = parts[1].trim()
        val value = parts.getOrNull(2).orEmpty()
        val intent = RequestIntentClassifier.classify(q)
        val result = when (parts.first()) {
            "allow","deny" -> !TurnPolicy.unsupported(value, q) == (parts.first()=="allow")
            "history" -> TurnPolicy.allowed(q).isNotEmpty() && !PayloadScope.of(q).history
            "device" -> intent.parameters["capability"] == value
            "open" -> intent.targetApplication.equals(value,true)
            "recheck","hold" -> FileGoal.parse(q)?.kind?.name?.lowercase() == parts.first()
            else -> TurnPolicy.allowed(q) == when(parts.first()) {
                "none" -> emptySet()
                "both" -> setOf("gemini","groq")
                else -> setOf(parts.first())
            }
        }
        println("WO19|${i+1}|$result")
        check(result) { "CH19 row ${i+1}" }
    }
 }
}
