package com.example.asu.awareness

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager


fun androidSources(context: Context): List<Provider> {
    val app = context.applicationContext
    fun battery(id: String, topic: Topic, extract: (Intent) -> String?) =
        Provider(id, topic, { true }) {
            app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.let(extract)?.let { Reading(it, System.currentTimeMillis(), 30_000) }
        }
    return listOf(
        localTimeProvider(),
        Provider("power", Topic.POWER_SAVE, { true }) {
            app.getSystemService(android.os.PowerManager::class.java)?.let {
                Reading(it.isPowerSaveMode.toString(), System.currentTimeMillis(), 30_000)
            }
        },
        Provider("locale", Topic.LOCALE, { true }) {
            Reading(java.util.Locale.getDefault().toLanguageTag(), System.currentTimeMillis(), 60_000)
        },
        Provider("zone", Topic.ZONE, { true }) {
            Reading(java.time.ZoneId.systemDefault().id, System.currentTimeMillis(), 60_000)
        },
        battery("battery", Topic.BATTERY) {
            val level = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (scale > 0 && level in 0..scale) (100L * level / scale).toString() else null
        },
        battery("charging", Topic.CHARGING) {
            when (it.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> "true"
                BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "false"
                else -> null
            }
        }
    )
}

// Device observation uses the existing Room-backed ActiveMemoryContext for adaptation.
// There is no second user-preference file store in the Android execution path.
internal class DeviceAwareness(
    context: Context,
    private val memory: com.example.asu.core.ActiveMemoryContext =
        com.example.asu.memory.ActiveMemoryManager.fromContext(context)
) {
    private val engine = SituationEngine(androidSources(context))

    internal suspend fun conciseBatteryPreferred(): Boolean = try {
        memory.listMemorySummaries(100).any {
            it.category == com.example.asu.core.MemoryCategories.PREFERENCE &&
                it.factKey == "gaya" &&
                it.factValue.equals("ringkas", ignoreCase = true) &&
                it.verificationStatus == com.example.asu.core.MemoryVerification.VERIFIED
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    suspend fun batteryReply(): String {
        val situation = engine.snapshot(
            setOf(Topic.BATTERY, Topic.CHARGING),
            setOf("battery", "charging")
        )
        val level = situation.known[Topic.BATTERY]?.reading?.value
            ?: return "Baterai tidak tersedia."
        if (conciseBatteryPreferred()) return "$level%"
        val status = when (situation.known[Topic.CHARGING]?.reading?.value) {
            "true" -> " Sedang mengisi daya."
            "false" -> " Tidak mengisi daya."
            else -> ""
        }
        return "Baterai $level%.$status"
    }
}
