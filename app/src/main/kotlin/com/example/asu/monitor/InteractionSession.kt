package com.example.asu.monitor

import android.content.Context
import android.os.SystemClock

internal data class InteractionSessionState(
    val lastActivityElapsedMs: Long?,
    val monitorWebPagesRead: Int = 0
) {
    fun isActive(nowElapsedMs: Long, timeoutMs: Long = InteractionSession.SESSION_TIMEOUT_MS): Boolean {
        val last = lastActivityElapsedMs ?: return false
        return nowElapsedMs >= last && nowElapsedMs - last < timeoutMs
    }
    fun canReadMonitorWebPage(): Boolean = monitorWebPagesRead < InteractionSession.MAX_MONITOR_WEB_PAGES
}

/** Sesi MONITOR persisten berbasis jam monotonic; sesi kedaluwarsa saat perangkat reboot. */
class InteractionSession(
    context: Context,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val prefs = context.applicationContext.getSharedPreferences(ModeStore.PREFS_NAME, Context.MODE_PRIVATE)

    /** Dipanggil hanya oleh interaksi pengguna. Permintaan baru mereset kuota halaman. */
    fun start(): Boolean = synchronized(ModeStore.LOCK) {
        val now = safeNow() ?: return@synchronized false
        val saved = try {
            prefs.edit().putLong(KEY_LAST_ACTIVITY, now).putInt(KEY_WEB_PAGE_COUNT, 0).commit()
        } catch (_: Exception) { false }
        if (!saved) clearUnlocked()
        saved
    }

    fun isActive(): Boolean = synchronized(ModeStore.LOCK) {
        val state = readStateUnlocked() ?: return@synchronized false
        val now = safeNow() ?: run { clearUnlocked(); return@synchronized false }
        if (state.isActive(now)) return@synchronized true
        clearUnlocked()
        false
    }

    /** Memperbarui waktu hanya bila sesi yang sudah ada masih aktif. */
    fun touchIfActive(): Boolean = synchronized(ModeStore.LOCK) {
        val state = readStateUnlocked() ?: return@synchronized false
        val now = safeNow() ?: return@synchronized false
        if (!state.isActive(now)) {
            clearUnlocked()
            return@synchronized false
        }
        val saved = try { prefs.edit().putLong(KEY_LAST_ACTIVITY, now).commit() } catch (_: Exception) { false }
        if (!saved) clearUnlocked()
        saved
    }

    /** Satu halaman web per permintaan chat selama MONITOR. */
    fun consumeMonitorWebPage(): Boolean = synchronized(ModeStore.LOCK) {
        val state = readStateUnlocked() ?: return@synchronized false
        val now = safeNow() ?: return@synchronized false
        if (!state.isActive(now) || !state.canReadMonitorWebPage()) {
            if (!state.isActive(now)) clearUnlocked()
            return@synchronized false
        }
        val saved = try {
            prefs.edit().putLong(KEY_LAST_ACTIVITY, now)
                .putInt(KEY_WEB_PAGE_COUNT, state.monitorWebPagesRead + 1).commit()
        } catch (_: Exception) { false }
        if (!saved) clearUnlocked()
        saved
    }

    fun clear(): Boolean = synchronized(ModeStore.LOCK) { com.example.asu.policy.OpenClaim.change { clearUnlocked() } }

    private fun readStateUnlocked(): InteractionSessionState? {
        return try {
            if (!prefs.contains(KEY_LAST_ACTIVITY)) null
            else InteractionSessionState(
                lastActivityElapsedMs = prefs.getLong(KEY_LAST_ACTIVITY, -1L),
                monitorWebPagesRead = prefs.getInt(KEY_WEB_PAGE_COUNT, 0)
            )
        } catch (_: Exception) {
            clearUnlocked()
            null
        }
    }

    private fun safeNow(): Long? = try { clock().takeIf { it >= 0L } } catch (_: Exception) { null }

    private fun clearUnlocked(): Boolean = try {
        prefs.edit().remove(KEY_LAST_ACTIVITY).remove(KEY_WEB_PAGE_COUNT).commit()
    } catch (_: Exception) {
        false
    }

    internal companion object {
        const val SESSION_TIMEOUT_MS = 5 * 60_000L
        const val MAX_MONITOR_WEB_PAGES = 1
        const val KEY_LAST_ACTIVITY = "monitor_session_last_activity_elapsed"
        const val KEY_WEB_PAGE_COUNT = "monitor_web_page_count"
    }
}
