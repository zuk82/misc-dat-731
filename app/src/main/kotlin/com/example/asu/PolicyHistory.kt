package com.example.asu

import android.content.Context
import android.content.SharedPreferences
import java.text.DateFormat
import java.util.Date

/** Device settings only. No account, app ID, grant ID, task or chat content. */
internal object PolicyHistory {
    private const val KEY = "policy_events_v1"
    enum class Event(val label: String) {
        ON("Mode aktif"), MONITOR("Mode monitor"), OFF("Mode mati"),
        HARD_BLOCK("Blokir total aplikasi"), SOFT_BLOCK("Blokir lunak aplikasi"),
        ALLOW("Izin penuh aplikasi"), REMOVE("Aturan aplikasi dihapus"), RESET("Aturan aplikasi direset")
    }
    private fun stores(context: Context) = listOf("asu_mode", "asu_package_rules").map {
        context.applicationContext.getSharedPreferences(it, Context.MODE_PRIVATE)
    }
    private fun entries(prefs: SharedPreferences) = runCatching {
        prefs.getString(KEY, null).orEmpty().lineSequence().take(20).mapNotNull { line ->
            val time = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
            val event = Event.entries.find { it.name == line.substringAfter(' ') } ?: return@mapNotNull null
            time to event
        }.toList()
    }.getOrDefault(emptyList())

    // Use the same edit as the setting, with no second disk write.
    fun record(prefs: SharedPreferences, edit: SharedPreferences.Editor, event: Event): SharedPreferences.Editor {
        val recent = listOf(System.currentTimeMillis() to event) + entries(prefs).take(19)
        return edit.putString(KEY, recent.joinToString("\n") { (at, e) -> "$at $e" })
    }

    fun recent(context: Context) = stores(context).flatMap(::entries).sortedByDescending { it.first }
    fun display(context: Context): String {
        val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        return recent(context).joinToString("\n") { (at, event) ->
            format.format(Date(at)) + "  ·  " + event.label
        }.ifBlank { "Belum ada perubahan." }
    }
    fun clear(context: Context) = stores(context).forEach { it.edit().remove(KEY).apply() }
}
