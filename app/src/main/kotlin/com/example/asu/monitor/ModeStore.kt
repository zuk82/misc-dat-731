package com.example.asu.monitor

import android.content.Context
import android.content.SharedPreferences

typealias AsuMode = com.example.asu.core.AsuMode

class ModeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(): AsuMode = synchronized(LOCK) { readUnlocked() }

    fun set(mode: AsuMode): Boolean = synchronized(LOCK) {
        if (com.example.asu.policy.OpenClaim.change { writeUnlocked(mode) }) return@synchronized true
        if (mode != AsuMode.OFF) com.example.asu.policy.OpenClaim.change { writeUnlocked(AsuMode.OFF) }
        false
    }

    fun setIfCurrent(expected: AsuMode, next: AsuMode): Boolean? = synchronized(LOCK) {
        if (readUnlocked() != expected) return@synchronized null
        com.example.asu.policy.OpenClaim.change { writeUnlocked(next) }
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
        prefs.edit().putString(KEY_MODE, mode.name)
            .remove(InteractionSession.KEY_LAST_ACTIVITY)
            .remove(InteractionSession.KEY_WEB_PAGE_COUNT)
            .remove(OneShotGrantStore.KEY_ID)
            .remove(OneShotGrantStore.KEY_ACTION)
            .remove(OneShotGrantStore.KEY_FINGERPRINT)
            .remove(OneShotGrantStore.KEY_ISSUED_AT)
            .remove(OneShotGrantStore.KEY_EXPIRES_AT)
            .commit()
    } catch (_: Exception) {
        false
    }

    internal companion object {
        const val PREFS_NAME = "asu_mode"
        const val KEY_MODE = "mode"
        val LOCK = Any()
    }
}
