package com.example.asu.policy

import com.example.asu.PolicyHistory
import android.content.Context
import java.util.Locale

class PackageRulesStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("asu_package_rules", Context.MODE_PRIVATE)

    enum class Tier(val label: String) {
        HARD_BLOCK("BLOKIR TOTAL"),
        SOFT_BLOCK("BLOKIR LUNAK"),
        ALLOW("IZIN PENUH");
    }

    fun tierOf(pkg: String): Tier? {
        val normalized = normalize(pkg)
        if (!Policy.isValidPackageName(normalized)) return null
        if (Policy.isCoreHardBlocked(normalized)) return Tier.HARD_BLOCK
        val value = prefs.getString(key(normalized), null) ?: return null
        return runCatching { Tier.valueOf(value) }.getOrNull()
    }

    fun setTier(pkg: String, tier: Tier): Boolean {
        val normalized = normalize(pkg)
        if (!Policy.isValidPackageName(normalized)) return false
        if (Policy.isCoreHardBlocked(normalized) && tier != Tier.HARD_BLOCK) return false
        if (tierOf(normalized) == tier) return true
        val saved = com.example.asu.policy.AuthorizationGeneration.change {
            com.example.asu.policy.OpenClaim.change {
                PolicyHistory.record(prefs, prefs.edit().putString(key(normalized), tier.name),
                    PolicyHistory.Event.valueOf(tier.name)).commit()
            }
        }
        return saved
    }

    fun removeRule(pkg: String) {
        val normalized = normalize(pkg)
        if (Policy.isValidPackageName(normalized) && prefs.contains(key(normalized))) {
            com.example.asu.policy.AuthorizationGeneration.change {
                com.example.asu.policy.OpenClaim.change { PolicyHistory.record(prefs, prefs.edit().remove(key(normalized)), PolicyHistory.Event.REMOVE).commit() }
            }
        }
    }

    fun allRules(): Map<String, Tier> {
        val out = mutableMapOf<String, Tier>()
        for ((k, v) in prefs.all) {
            if (v !is String || !k.startsWith(PREFIX)) continue
            val pkg = k.removePrefix(PREFIX)
            if (!Policy.isValidPackageName(pkg)) continue
            val tier = runCatching { Tier.valueOf(v) }.getOrNull() ?: continue
            out[pkg] = when {
                Policy.isCoreHardBlocked(pkg) -> Tier.HARD_BLOCK
                else -> tier
            }
        }
        return out
    }

    fun resetToDefault() {
        if (prefs.all.keys.any { it.startsWith(PREFIX) }) {
            com.example.asu.policy.AuthorizationGeneration.change {
                com.example.asu.policy.OpenClaim.change { PolicyHistory.record(prefs, prefs.edit().clear(), PolicyHistory.Event.RESET).commit() }
            }
        }
    }

    private fun normalize(pkg: String) = pkg.trim().lowercase(Locale.ROOT)
    private fun key(pkg: String) = "$PREFIX$pkg"

    companion object { private const val PREFIX = "tier:" }
}
