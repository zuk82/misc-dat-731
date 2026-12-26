package com.example.asu.monitor

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager

typealias ModeAction = com.example.asu.core.ModeAction
typealias ModeGateDecision = com.example.asu.core.ModeGateDecision

/** Satu sumber keputusan untuk hak akses tiap mode. evaluate() murni dan dapat diuji. */
object ModeGate {
    fun forTool(action: String): ModeAction = when (action) {
        "openApp", "openUri", "tapAt", "swipe", "clickText", "typeText", "scroll", "globalBack" -> ModeAction.UI_ACTION
        "runTermux" -> ModeAction.TERMUX_COMMAND
        "runTermuxScript" -> ModeAction.TERMUX_SCRIPT
        "readFile" -> ModeAction.FILE_READ
        "listDir" -> ModeAction.FILE_LIST
        "webSearch" -> ModeAction.WEB_SEARCH
        "webOpen" -> ModeAction.WEB_OPEN
        "observeScreen" -> ModeAction.SCREEN_OBSERVATION
        "observeNotifications" -> ModeAction.NOTIFICATION_OBSERVATION
        "writeFile", "appendFile" -> ModeAction.DEVELOPER_WRITE
        "git" -> ModeAction.DEVELOPER_GIT
        "runTests" -> ModeAction.DEVELOPER_TESTS
        else -> ModeAction.UNKNOWN
    }

    fun evaluate(mode: AsuMode, action: ModeAction, monitorSessionActive: Boolean = false, screenInteractive: Boolean = true): ModeGateDecision {
        if (action == ModeAction.UNKNOWN) return ModeGateDecision.UNSUPPORTED_ACTION
        if (mode == AsuMode.MONITOR && requiresMonitorSession(action) && !screenInteractive) {
            return ModeGateDecision.SCREEN_REQUIRED
        }
        when (action) {
            ModeAction.CHAT, ModeAction.LOCAL_CAPABILITY, ModeAction.TASK_STATUS,
            ModeAction.SAVE_PREFERENCE -> return ModeGateDecision.ALLOW
            ModeAction.MONITOR_SERVICE ->
                return if (mode == AsuMode.MONITOR) ModeGateDecision.ALLOW else ModeGateDecision.MODE_NOT_ALLOWED
            ModeAction.SHAKE ->
                return if (mode == AsuMode.OFF) ModeGateDecision.MODE_OFF else ModeGateDecision.ALLOW
            ModeAction.BACKGROUND_ACTION ->
                return if (mode == AsuMode.ON) ModeGateDecision.ALLOW else ModeGateDecision.ON_REQUIRED
            else -> Unit
        }
        return when (mode) {
            AsuMode.OFF -> ModeGateDecision.MODE_OFF
            AsuMode.MONITOR -> if (monitorSessionActive) ModeGateDecision.ALLOW else ModeGateDecision.SESSION_REQUIRED
            AsuMode.ON -> ModeGateDecision.ALLOW
        }
    }

    /** Sesi tidak dibuat otomatis; harus dimulai oleh interaksi pengguna. */
    fun authorize(mode: AsuMode, action: ModeAction, session: InteractionSession?, screenInteractive: Boolean = true): ModeGateDecision {
        val active = if (mode == AsuMode.MONITOR) {
            try { session?.isActive() == true } catch (_: Exception) { false }
        } else false
        val decision = evaluate(mode, action, active, screenInteractive)
        if (decision != ModeGateDecision.ALLOW) return decision
        if (mode == AsuMode.MONITOR && requiresMonitorSession(action)) {
            val refreshed = try { session?.touchIfActive() == true } catch (_: Exception) { false }
            if (!refreshed) return ModeGateDecision.SESSION_REQUIRED
        }
        return ModeGateDecision.ALLOW
    }

    /** MONITOR hanya aktif saat layar menyala dan perangkat tidak terkunci. */
    fun isScreenInteractive(context: Context): Boolean = try {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        power?.isInteractive == true && keyguard?.isKeyguardLocked != true
    } catch (_: Exception) { false }

    fun message(decision: ModeGateDecision): String = when (decision) {
        ModeGateDecision.ALLOW -> ""
        ModeGateDecision.MODE_OFF -> "aSu sedang OFF. Aktifkan mode MONITOR atau ON untuk menjalankan aksi."
        ModeGateDecision.SESSION_REQUIRED -> "Sesi MONITOR tidak aktif atau telah habis. Panggil aSu lagi untuk melanjutkan."
        ModeGateDecision.SCREEN_REQUIRED -> "MONITOR hanya berjalan saat layar menyala dan perangkat terbuka. Buka kunci layar lalu panggil aSu kembali."
        ModeGateDecision.ON_REQUIRED -> "Aksi latar belakang memerlukan mode ON."
        ModeGateDecision.MODE_NOT_ALLOWED -> "Mode aSu saat ini tidak mengizinkan fungsi tersebut."
        ModeGateDecision.UNSUPPORTED_ACTION -> "Aksi tidak dikenal dan ditolak oleh ModeGate."
    }

    private fun requiresMonitorSession(action: ModeAction): Boolean = when (action) {
        ModeAction.UI_ACTION, ModeAction.TERMUX_COMMAND, ModeAction.TERMUX_SCRIPT,
        ModeAction.FILE_READ, ModeAction.FILE_LIST, ModeAction.WEB_SEARCH, ModeAction.WEB_OPEN,
        ModeAction.SCREEN_OBSERVATION, ModeAction.DEVELOPER_WRITE, ModeAction.DEVELOPER_GIT,
        ModeAction.DEVELOPER_TESTS, ModeAction.PLANNER, ModeAction.APPROVAL,
        ModeAction.NOTIFICATION_OBSERVATION -> true
        else -> false
    }
}
