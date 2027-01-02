package com.example.asu.planner

import android.content.Context
import com.example.asu.executor.ToolRegistry
import com.example.asu.observe.ScreenDigest
import com.example.asu.observe.ScreenGuard
import org.json.JSONArray
import org.json.JSONObject

/** A narrow, grounded outcome. A proposal never creates an approval. */
internal data class PublicationIntent(val title: String, val request: String) {
    val draft = "Draf artikel $title"
    val expected = "Artikel $title terbit"
    fun matches(screen: ScreenDigest): Boolean {
        if (screen.packageName.isBlank() || ScreenGuard.assess(screen).blocked) return false
        val visible = screen.elements.filter { it.packageName == screen.packageName && it.visible }
        return visible.count { it.text.equals(draft, true) } == 1 &&
            visible.none { it.text.equals(expected, true) } &&
            visible.count { it.enabled && it.clickable && it.text.equals("Terbitkan", true) } == 1
    }

    fun plan(context: Context, planner: MultiStepPlanner, screen: ScreenDigest): PlannerEntity? {
        if (!matches(screen)) return null
        val step = PlanStep("article-publication", request, ToolRegistry.CLICK_TEXT, "Terbitkan",
            details = request, verifyText = expected, verifyPackage = screen.packageName, verifyExact = true)
        val json = JSONObject().put("type", "plan").put("goal", request)
            .put("steps", JSONArray().put(step.toJson()))
        return planner.parsePlan(json.toString(), request, context)
    }

    companion object {
        private val command = Regex("""(?:tolong\s+)?(?:terbitkan|publikasikan)\s+artikel\s+([\p{L}\d][\p{L}\d -]{0,60})[.!]?""", RegexOption.IGNORE_CASE)
        fun parse(text: String): PublicationIntent? {
            val title = command.matchEntire(text.trim())?.groupValues?.get(1)?.trim() ?: return null
            if (Regex("""(?i)\b(jangan|tidak|nanti|dan|atau|setelah|besok|dulu|belum|tanpa|batal)\b""").containsMatchIn(title))
                return null
            return PublicationIntent(title, text.trim())
        }
    }
}
