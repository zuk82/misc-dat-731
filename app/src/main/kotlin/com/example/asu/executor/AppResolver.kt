package com.example.asu.executor

import android.content.Context
import android.content.Intent
import com.example.asu.policy.Policy
import java.text.Normalizer
import java.util.Locale

internal data class AppCandidate(val packageName: String, val label: String)

internal sealed class AppResolution {
    data class Resolved(val packageName: String, val label: String? = null) : AppResolution()
    data class Ambiguous(val query: String, val candidates: List<AppCandidate>) : AppResolution()
    data class NotFound(val query: String) : AppResolution()
}

internal object AppResolver {
    val appAliases = mapOf(
        "wa" to "whatsapp", "ig" to "instagram", "yt" to "youtube",
        "fb" to "facebook", "tele" to "telegram", "tokped" to "tokopedia",
        "shopee" to "shopee", "tiktok" to "tiktok", "maps" to "maps",
        "chrome" to "chrome", "gmail" to "gmail", "drive" to "drive",
        "musicolet" to "in.krosbits.musicolet",
        "playstore" to "play store", "ps" to "play store",
        "via browser" to "via"
    )

    fun isAppMentioned(userText: String, appName: String): Boolean {
        val goal = userText.lowercase(Locale.ROOT)
        val name = appName.trim().lowercase(Locale.ROOT)
        if (name.isBlank()) return false
        fun has(word: String): Boolean =
            if (word.length <= 3) Regex("\\b" + Regex.escape(word) + "\\b").containsMatchIn(goal) else goal.contains(word)
        if (has(name)) return true
        val aliasTarget = appAliases[name] ?: name
        if (has(aliasTarget)) return true
        return appAliases.any { (alias, full) -> full == aliasTarget && has(alias) }
    }

    fun resolveAppPackage(appName: String, context: Context): String? =
        when (val result = resolveAppTarget(appName, context)) {
            is AppResolution.Resolved -> result.packageName
            is AppResolution.Ambiguous, is AppResolution.NotFound -> null
        }

    /**
     * Resolves an explicit app target and preserves why resolution failed.
     * Callers must not collapse ambiguity or unsupported targets into "not found".
     */
    fun resolveAppTarget(appName: String, context: Context): AppResolution {
        val trimmed = appName.trim()
        if (trimmed.isBlank()) return AppResolution.NotFound("")
        val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
        val query = normalized.lowercase(Locale.ROOT)
        val aliasTarget = Normalizer.normalize(appAliases[query] ?: query, Normalizer.Form.NFC)
        if (Policy.isValidPackageName(trimmed)) return AppResolution.Resolved(trimmed)
        if (Policy.isValidPackageName(aliasTarget)) return AppResolution.Resolved(aliasTarget)
        return try {
            val pm = context.packageManager
            val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            val candidates = apps.mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = Normalizer.normalize(info.loadLabel(pm).toString().trim(), Normalizer.Form.NFC)
                AppCandidate(pkg, label)
            }.sortedWith(compareBy<AppCandidate>({ it.label.lowercase(Locale.ROOT) }, { it.packageName }))

            val exact = uniqueByPackage(candidates.filter {
                it.label.equals(normalized, ignoreCase = true) || it.label.equals(aliasTarget, ignoreCase = true)
            })
            when {
                exact.size == 1 -> AppResolution.Resolved(exact.single().packageName, exact.single().label)
                exact.size > 1 -> AppResolution.Ambiguous(normalized, exact)
                else -> {
                    val partial = uniqueByPackage(candidates.filter {
                        it.label.contains(aliasTarget, ignoreCase = true)
                    })
                    when {
                        partial.size == 1 -> AppResolution.Resolved(partial.single().packageName, partial.single().label)
                        partial.size > 1 -> AppResolution.Ambiguous(normalized, partial)
                        else -> AppResolution.NotFound(normalized)
                    }
                }
            }
        } catch (_: Exception) {
            AppResolution.NotFound(normalized)
        }
    }

    private fun uniqueByPackage(matches: List<AppCandidate>): List<AppCandidate> =
        matches.groupBy { it.packageName }
            .map { (packageName, labels) -> AppCandidate(packageName, labels.first().label) }
            .sortedWith(compareBy<AppCandidate>({ it.label.lowercase(Locale.ROOT) }, { it.packageName }))
}
