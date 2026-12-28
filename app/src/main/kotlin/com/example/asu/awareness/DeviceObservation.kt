package com.example.asu.awareness

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.os.SystemClock
import com.example.asu.awareness.DeviceObservation.Status

/** Monotonic acquisition time is not the OEM sampling time. Never persist a reading as a grant. */
internal data class DeviceObservation<T : Any>(
    val source: Source, val status: Status, val value: T? = null,
    val observedAt: Long = SystemClock.elapsedRealtime()
) {
    enum class Status { VERIFIED, INVALID, UNAVAILABLE, TEMPORARY, FAILED }
    enum class Source { CAPACITY, BATTERY_CHANGED, MEDIA }
    enum class Use(val ttl: Long) { REPORT(30_000), DECISION(3_000) }
    init { require((status == Status.VERIFIED) == (value != null)) }
    fun forUse(use: Use, now: Long = SystemClock.elapsedRealtime()): T? =
        value?.takeIf { now - observedAt in 0..use.ttl }
}

internal object DeviceFacts {
    data class Battery(val percent: Int, val charging: Boolean? = null)
    data class Media(val level: Int, val maximum: Int, val minimum: Int)

    fun broadcast(context: Context): DeviceObservation<Battery> =
        decode(context.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED)))

    fun decode(intent: Intent?): DeviceObservation<Battery> {
        val source = DeviceObservation.Source.BATTERY_CHANGED
        if (intent == null) return DeviceObservation(source,Status.TEMPORARY)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE,-1)
        if (intent.action != Intent.ACTION_BATTERY_CHANGED ||
            !intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true) ||
            scale <= 0 || level !in 0..scale) return DeviceObservation(source,Status.INVALID)
        val charging = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS,-1)) {
            BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
            else -> null
        }
        return DeviceObservation(source,Status.VERIFIED,Battery((100L*level/scale).toInt(),charging))
    }

    fun capacity(context: Context): DeviceObservation<Battery> {
        val level = context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val source = DeviceObservation.Source.CAPACITY
        return when {
            level == null || level == Int.MIN_VALUE -> DeviceObservation(source,Status.UNAVAILABLE)
            level !in 0..100 -> DeviceObservation(source,Status.INVALID)
            else -> DeviceObservation(source,Status.VERIFIED,Battery(level))
        }
    }

    fun media(audio: AudioManager): DeviceObservation<Media> {
        val stream = AudioManager.STREAM_MUSIC
        val value = Media(audio.getStreamVolume(stream),audio.getStreamMaxVolume(stream),audio.getStreamMinVolume(stream))
        val source = DeviceObservation.Source.MEDIA
        if (value.maximum <= 0 || value.minimum < 0 || value.level !in value.minimum..value.maximum)
            return DeviceObservation(source,Status.INVALID)
        return DeviceObservation(source,Status.VERIFIED,value)
    }
}
