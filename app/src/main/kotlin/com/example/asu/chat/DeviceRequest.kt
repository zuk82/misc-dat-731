package com.example.asu.chat

import android.content.Context
import com.example.asu.discovery.AndroidCatalog
import com.example.asu.discovery.Capability
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.Policy

/** One foreground goal at a time. Only exact user-supplied names are considered
 * before dispatch. Unknown or ambiguous handlers never trigger a second send. */
internal data class DeviceRequest(
    val names: List<String>, val readPower: Boolean, val threshold: Int? = null, val next: String? = null
) {
    companion object {

        private const val LABEL = """([\p{L}\p{N}]+(?: [\p{L}\p{N}]+){0,2}?)"""
        private const val OPEN = "(?:tolong |coba )?buka(?:kan|in)? (?:aplikasi )?$LABEL"
        private const val POWER = "(?:cek|periksa|lihat) (?:baterai|batre|daya)(?: ponsel)?"
        private val alternative = Regex("(?i)$OPEN,? (?:jika|kalau|bila) (?:tidak|belum) (?:terpasang|tersedia|ada) (?:buka|gunakan|pakai) $LABEL")
        private val chain = Regex("(?i)$OPEN,? (?:lalu|kemudian|setelah itu|dan|serta) $OPEN")
        private val pair = Regex("(?i)$OPEN (?:dan|serta) aplikasi $LABEL")
        private val redirect = Regex("(?i)batal(?:kan)? $LABEL saja,? (?:tetap|lanjut) $OPEN[.!]?")
        private val condition = Regex("(?i)$OPEN (?:hanya )?(?:jika|kalau) (?:baterai|daya) (?:di atas|lebih dari) ([0-9]{1,3})(?: persen|%)(?:,? (?:kalau|jika) tidak laporkan (?:dayanya|baterai))?")
        private val powerPrefix = Regex("(?i)^$POWER,? (?:dan|lalu|kemudian|sambil|serta) ")
        private val powerSuffix = Regex("(?i),? (?:dan|sambil|serta|sekaligus) $POWER$")
        private val leadingGuard = Regex("(?i)(?:jika|bila|kalau) (?:baterai|daya) (?:di atas|lebih dari) ([0-9]{1,3})(?: persen|%),? $OPEN")
        private val readFirst = Regex("(?i)$POWER (?:dan|lalu|kemudian|sambil) $OPEN")
        private val readAlso = Regex("(?i)$OPEN(?:,? gagal pun tetap| dan(?: secara paralel)?| sambil|,? sekaligus) $POWER")
        private val readiness = Regex("(?i)(?:cek|periksa|lihat) (?:kesiapan|akses|ketersediaan) termux (?:dan|serta|sambil) $POWER")
        private val casual = Regex("(?i)(?:tolong |coba )?bukain $LABEL (?:bentar|sebentar)(?: dong| ya)?")
        private val replacement = Regex("(?i)(?:pakai|gunakan|coba) (?:aplikasi )?$LABEL (?:sebagai gantinya|saja sebagai pengganti)[.!]?")
        private val unsafe = Regex("""(?i)\b(?:dan|atau|jika|tidak|jangan|tapi|saja|kalau|lalu|setelah|buka|kirim|hapus|dulu|sambil|nanti|kecuali|tanpa|hanya)\b""")
        fun redirect(text: String): Pair<String,String>? {
            if (text.length > 200) return null
            val (old,next) = redirect.matchEntire(text.trim())?.destructured ?: return null
            if (old.equals(next,true) || listOf(old,next).any { it.length > 64 || unsafe.containsMatchIn(it) }) return null
            return old to next
        }

        fun replacementName(text: String): String? =
            if (text.length > 120) null else replacement.matchEntire(text.trim())?.groupValues?.get(1)
                ?.takeUnless { unsafe.containsMatchIn(it) }

        fun parse(text: String): DeviceRequest? {
            if (text.length !in 10..220) return null
            val line = text.trim().trimEnd('.','!').replace(Regex("""\s+""")," ")
            val spoken = com.example.asu.llm.LocalGoal.parse(line)
            if (spoken?.capability == "open" && (spoken.excluded.isNotBlank() ||
                    line.contains("lihat aplikasi",true) || line.contains("bukain aplikasi",true)) &&
                !unsafe.containsMatchIn(spoken.value) && spoken.value.length <= 64)
                return DeviceRequest(listOf(spoken.value),false)
            if (readiness.matches(line)) return DeviceRequest(emptyList(),true)
            // Detach one independent observation. Keep the foreground sequence
            // ordered and preserve alternatives as pre-dispatch choices only.
            val core = powerPrefix.find(line)?.let { line.removeRange(it.range) }
                ?: powerSuffix.find(line)?.let { line.removeRange(it.range) } ?: line
            val independent = core != line
            (chain.matchEntire(core) ?: pair.matchEntire(core))?.let {
                val (first,second) = it.destructured
                if (first.equals(second,true) || listOf(first,second).any { name ->
                        name.length > 64 || unsafe.containsMatchIn(name)
                    }) return null
                return DeviceRequest(listOf(first),independent,next = second)
            }
            val choice = alternative.matchEntire(core.removeSuffix(" saja"))
            val guard = condition.matchEntire(line)
            val leading = leadingGuard.matchEntire(line)
            val result = when {
                casual.matches(line) -> DeviceRequest(listOf(casual.matchEntire(line)!!.groupValues[1]),false)
                choice != null -> DeviceRequest(choice.groupValues.drop(1).distinct(),independent)
                leading != null -> DeviceRequest(listOf(leading.groupValues[2]),true,
                    leading.groupValues[1].toInt().takeIf { it in 0..100 } ?: return null)
                guard != null -> DeviceRequest(listOf(guard.groupValues[1]),true,
                    guard.groupValues[2].toInt().takeIf { it in 0..100 } ?: return null)
                else -> DeviceRequest(listOf((readFirst.matchEntire(line) ?: readAlso.matchEntire(line)
                    ?: return null).groupValues[1]),true)
            }
            return result.takeIf { r -> r.names.none { it.length > 64 || unsafe.containsMatchIn(it) } }
        }
    }

    fun select(ctx: Context): LaunchPlan? {
        if (names.isEmpty()) return null
        val apps = AndroidCatalog(ctx).visible().filter { Capability.LAUNCH in it.capabilities }
        for (label in names) {
            val matches = apps.filter { it.labels.any { name -> name.equals(label,true) } }
            if (matches.isEmpty()) continue
            val pkg = matches.singleOrNull()?.handler?.component?.pkg ?: return null
            if (Policy.isCoreHardBlocked(pkg)) return null
            val candidate = LaunchPlan(ToolRegistry.OPEN_APP,pkg,pkg,"")
            LaunchPlan.available(ctx,listOf(candidate))?.let { return it }
        }
        return null
    }
}
