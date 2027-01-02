package com.example.asu.policy

import com.example.asu.core.StructuredErrorLogger
import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.security.MessageDigest

/**
 * Izin implisit per tugas: aplikasi yang DISEBUT PENGGUNA sendiri dalam perintahnya otomatis diizinkan
 * untuk tugas itu (dan tahap lanjutannya) tanpa meminta persetujuan per aksi.
 *
 * Batas keras: HardBlock tidak pernah bisa diberi izin; izin hanya untuk taskId + package tertentu;
 * kedaluwarsa otomatis. Aplikasi di luar perintah pengguna tetap memakai alur persetujuan biasa.
 */
object TaskGrantStore {
    const val TTL_MS = 2 * 60 * 60 * 1000L
    private const val PREFS = "asu_task_grants"
    private const val KEY = "grants"

    private val grants = ConcurrentHashMap<String, Long>()
    private const val MAX_GRANTS = 256
    @Volatile private var loaded = false

    private fun current(context: Context?, id: String) =
        context == null || com.example.asu.ExecutionControl.allowedTask(context, id)

    private fun key(taskId: String, pkg: String) = "$taskId|$pkg"

    fun grant(context: Context?, taskId: String, packages: Collection<String>, now: Long = System.currentTimeMillis()): Int {
        if (taskId.isBlank() || taskId.contains('|') || !current(context, taskId)) return 0
        loadOnce(context)
        val candidates = packages.mapNotNull { rawPackage ->
            val pkg = rawPackage.trim().lowercase(java.util.Locale.ROOT)
            pkg.takeIf { canGrant(it, readUserTier(context, it)) }
        }
        if (candidates.isEmpty()) return 0
        return AuthorizationGeneration.change {
            var count = 0
            for (pkg in candidates) {
                grants[key(taskId, pkg)] = now + TTL_MS
                count++
            }
            if (count > 0) persist(context, now)
            count
        }
    }

    /** HardBlock inti dan aturan HardBlock buatan pengguna tidak dapat dilewati izin tugas. */
    internal fun canGrant(pkg: String, userTier: PackageRulesStore.Tier?): Boolean =
        Policy.isValidPackageName(pkg) &&
            !Policy.isCoreHardBlocked(pkg) &&
            userTier != PackageRulesStore.Tier.HARD_BLOCK

    private fun readUserTier(context: Context?, pkg: String): PackageRulesStore.Tier? {
        if (context == null || !Policy.isValidPackageName(pkg)) return null
        return try {
            PackageRulesStore(context.applicationContext ?: context).tierOf(pkg)
        } catch (_: Exception) {
            // Context test/host yang tidak mempunyai SharedPreferences tidak boleh merusak izin yang ada.
            null
        }
    }

    fun isGranted(context: Context?, taskId: String, pkg: String, now: Long = System.currentTimeMillis()): Boolean {
        if (taskId.isBlank() || pkg.isBlank() || !current(context, taskId)) return false
        loadOnce(context)
        val normalized = pkg.trim().lowercase(java.util.Locale.ROOT)
        val k = key(taskId, normalized)
        val expiry = grants[k] ?: return false
        // Tepat pada waktu kedaluwarsa, izin sudah tidak berlaku.
        if (expiry <= now || !canGrant(normalized, readUserTier(context, normalized))) {
            AuthorizationGeneration.change {
                grants.remove(k)
                persist(context, now)
            }
            return false
        }
        return true
    }

    fun revokeTask(context: Context?, taskId: String) {
        loadOnce(context)
        AuthorizationGeneration.change {
            com.example.asu.policy.OpenClaim.change {
                grants.keys.filter { it.startsWith("$taskId|") }.forEach { grants.remove(it) }
            }
            persist(context, System.currentTimeMillis())
        }
    }

    /** Opaque stable reference to the exact task/package grant used by the dispatcher. */
    internal fun authorizationGrantId(
        context: Context?,
        taskId: String,
        pkg: String,
        now: Long = System.currentTimeMillis()
    ): String? {
        if (!isGranted(context, taskId, pkg, now)) return null
        val normalized = pkg.trim().lowercase(java.util.Locale.ROOT)
        val expiry = grants[key(taskId, normalized)] ?: return null
        val material = "$taskId\u001f$normalized\u001f$expiry"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        return "task-" + digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }.take(40)
    }

    /**
     * Carry a task's grants into the next stage task created by the same logical
     * chain. Inspect, verification, recovery, retry and resume must not ask again
     * for a package the user already authorized within the same task scope.
     */
    fun copyGrants(
        context: Context?,
        fromTaskId: String,
        toTaskId: String,
        now: Long = System.currentTimeMillis()
    ): Int {
        if (fromTaskId.isBlank() || toTaskId.isBlank() || fromTaskId == toTaskId) return 0
        if (fromTaskId.contains('|') || toTaskId.contains('|')) return 0
        if (!current(context, fromTaskId) || !current(context, toTaskId)) return 0
        loadOnce(context)
        return AuthorizationGeneration.change {
            var count = 0
            val prefix = "$fromTaskId|"
            for ((entryKey, expiry) in grants.entries.toList()) {
                if (!entryKey.startsWith(prefix) || expiry <= now) continue
                val pkg = entryKey.substringAfter(prefix)
                if (!canGrant(pkg, readUserTier(context, pkg))) continue
                grants[key(toTaskId, pkg)] = expiry
                count++
            }
            if (count > 0) persist(context, now)
            count
        }
    }

    internal fun clearAllForTest() {
        AuthorizationGeneration.change {
            grants.clear()
            loaded = false
        }
    }

    private fun prefsOf(context: Context?) = (context?.applicationContext ?: context)?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun loadOnce(context: Context?) {
        if (loaded || context == null) return
        try {
            val prefs = prefsOf(context) ?: return
            val now = System.currentTimeMillis()
            prefs.getStringSet(KEY, emptySet())?.forEach { entry ->
                val parts = entry.split('|')
                if (parts.size == 3) {
                    val expiry = parts[2].toLongOrNull() ?: return@forEach
                    if (expiry > now) grants.putIfAbsent(key(parts[0], parts[1]), expiry)
                }
            }
            loaded = true
        } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuTaskGrant", "TASK_GRANT_PERSISTENCE_FAILED_USING_MEMORY_FALLBACK", error)
            }
    }

    private fun persist(context: Context?, now: Long) {
        try {
            val prefs = prefsOf(context) ?: return
            grants.entries.removeIf { it.value <= now }
            val entries = grants.entries
                .sortedByDescending { it.value }
                .take(MAX_GRANTS)
                .map { "${it.key}|${it.value}" }
                .toSet()
            prefs.edit().putStringSet(KEY, entries).apply()
        } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuTaskGrant", "TASK_GRANT_CLEANUP_FAILED", error)
            }
    }
}