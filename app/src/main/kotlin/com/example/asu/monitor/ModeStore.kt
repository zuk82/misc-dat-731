package com.example.asu.monitor

import com.example.asu.PolicyHistory
import android.content.Context
import android.content.SharedPreferences

typealias AsuMode = com.example.asu.core.AsuMode

class ModeStore(context: Context) {
    private val ownerProcess = com.example.asu.ChatOwner.primary(context)
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(): AsuMode = synchronized(LOCK) { readUnlocked() }

    private fun writeWithAuthorizationBoundary(mode: AsuMode): Boolean {
        if (!ownerProcess) return false
        return com.example.asu.core.ControlWrite.changing { changeMode(mode) }
    }

    private fun changeMode(mode: AsuMode): Boolean {
        OneShotGrantStore.revokeLiveLocked()
        val modeChanged = readUnlocked() != mode
        val oneShotPresent = try { prefs.contains(OneShotGrantStore.KEY_ID) } catch (_: Exception) { true }
        // Mode transitions and one-shot invalidation revoke evidence issued under the
        // previous policy state. Advance before persistence so a failed write is fail-closed.
        if (modeChanged || oneShotPresent) com.example.asu.policy.AuthorizationGeneration.advance()
        return com.example.asu.policy.OpenClaim.change { writeUnlocked(mode) }
    }

    fun set(mode: AsuMode): Boolean = synchronized(LOCK) {
        if (writeWithAuthorizationBoundary(mode)) return@synchronized true
        if (mode != AsuMode.OFF) writeWithAuthorizationBoundary(AsuMode.OFF)
        false
    }

    fun setIfCurrent(expected: AsuMode, next: AsuMode): Boolean? = synchronized(LOCK) {
        if (readUnlocked() != expected) return@synchronized null
        writeWithAuthorizationBoundary(next)
    }

    fun addListener(onChange: (AsuMode) -> Unit): SharedPreferences.OnSharedPreferenceChangeListener {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_MODE) onChange(get())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return listener
    }

    fun removeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun readUnlocked(): AsuMode = try {
        AsuMode.valueOf(prefs.getString(KEY_MODE, null) ?: AsuMode.OFF.name)
    } catch (_: Exception) {
        AsuMode.OFF
    }

    private fun writeUnlocked(mode: AsuMode): Boolean = try {
        val edit = prefs.edit().putString(KEY_MODE, mode.name)
            .remove(InteractionSession.KEY_LAST_ACTIVITY)
            .remove(InteractionSession.KEY_WEB_PAGE_COUNT)
            .remove(OneShotGrantStore.KEY_ID)
            .remove(OneShotGrantStore.KEY_ACTION)
            .remove(OneShotGrantStore.KEY_FINGERPRINT)
            .remove(OneShotGrantStore.KEY_ISSUED_AT)
            .remove(OneShotGrantStore.KEY_EXPIRES_AT)
        if (mode != readUnlocked()) PolicyHistory.record(prefs, edit, PolicyHistory.Event.valueOf(mode.name))
        edit.commit() && prefs.getString(KEY_MODE, null) == mode.name && prefs.getString(OneShotGrantStore.KEY_ID, null) == null
    } catch (_: Exception) {
        false
    }

    internal companion object {
        const val PREFS_NAME = "asu_mode"
        const val KEY_MODE = "mode"
        val LOCK = Any()
    }
}
