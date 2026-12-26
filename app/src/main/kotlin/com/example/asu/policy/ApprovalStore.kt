package com.example.asu.policy

import android.content.Context
import java.util.Locale

class ApprovalStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("asu_approval", Context.MODE_PRIVATE)

    fun isApproved(pkg: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val normalized = normalizeValidPackage(pkg) ?: return false
        if (Policy.isCoreHardBlocked(normalized) || Policy.isCoreSoftMin(normalized) || normalized == "com.termux" || normalized == "com.termux.api") return false
        val ts = readTimestamp { prefs.getLong(key(normalized), 0L) }
        return isTimestampApproved(ts, nowMs, TTL_MS)
    }

    fun approve(pkg: String, nowMs: Long = System.currentTimeMillis()) {
        val normalized = normalizeValidPackage(pkg) ?: return
        if (Policy.isCoreHardBlocked(normalized) || Policy.isCoreSoftMin(normalized) || normalized == "com.termux" || normalized == "com.termux.api" || nowMs <= 0L) return
        AuthorizationGeneration.change {
            com.example.asu.policy.OpenClaim.change { prefs.edit().putLong(key(normalized), nowMs).commit() }
        }
    }

    fun revoke(pkg: String) {
        val normalized = normalizeValidPackage(pkg) ?: return
        AuthorizationGeneration.change {
            com.example.asu.policy.OpenClaim.change { prefs.edit().remove(key(normalized)).commit() }
        }
    }

    fun revokeAll() {
        AuthorizationGeneration.change {
            com.example.asu.policy.OpenClaim.change { prefs.edit().clear().commit() }
        }
    }

    fun listApproved(nowMs: Long = System.currentTimeMillis()): List<Pair<String, Long>> =
        prefs.all.mapNotNull { (storedKey, value) ->
            if (value !is Long || !storedKey.startsWith(PREFIX)) return@mapNotNull null
            val rawPkg = storedKey.removePrefix(PREFIX)
            val normalized = normalizeValidPackage(rawPkg) ?: return@mapNotNull null
            if (normalized != rawPkg || Policy.isCoreHardBlocked(normalized) || Policy.isCoreSoftMin(normalized) || normalized == "com.termux" || normalized == "com.termux.api") return@mapNotNull null
            if (!isTimestampApproved(value, nowMs, TTL_MS)) return@mapNotNull null
            val remaining = TTL_MS - (nowMs - value)
            if (remaining > 0L) normalized to remaining else null
        }

    private fun normalizeValidPackage(pkg: String?): String? {
        val normalized = pkg?.trim()?.lowercase(Locale.ROOT) ?: return null
        return normalized.takeIf { Policy.isValidPackageName(it) }
    }

    private fun key(pkg: String) = "$PREFIX$pkg"

    companion object {
        private const val PREFIX = "pkg:"
        const val TTL_MS = 48L * 60L * 60L * 1000L

        internal fun readTimestamp(read: () -> Long): Long = runCatching(read).getOrDefault(0L)

        internal fun isTimestampApproved(timestamp: Long, nowMs: Long, ttlMs: Long = TTL_MS): Boolean {
            if (timestamp <= 0L || nowMs <= 0L || nowMs < timestamp || ttlMs <= 0L) return false
            return nowMs - timestamp < ttlMs
        }
    }
}
