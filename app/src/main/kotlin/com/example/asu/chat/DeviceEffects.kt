package com.example.asu.chat

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.Settings
import com.example.asu.ExecutionControl
import com.example.asu.chat.Countdown.Outcome
import com.example.asu.chat.Countdown.State
import com.example.asu.chat.ReadStrategy.Goal
import com.example.asu.chat.ReadStrategy.Method
import com.example.asu.chat.ReadStrategy.Sample
import com.example.asu.chat.ReadStrategy.Status
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private fun held(reason: String) = Outcome(State.HELD,reason)
private fun unknown(reason: String) = Outcome(State.UNKNOWN,reason,true)
private val effects = java.util.concurrent.locks.ReentrantLock()

/** Called only from the guarded local frame on IO. Never exposed to provider proposals. */
internal fun DeviceRoutes.perform(ctx: Context, ticket: ExecutionControl.Ticket, task: GoalFrame.Task,
                                  current: () -> Boolean, observer: LocalObserver? = null,
                                  strategy: ReadStrategy = ReadStrategy()): Outcome? {
    val reading = task.op in setOf(Op.POWER,Op.MEDIA_LEVEL)
    if (!reading && !effects.tryLock()) return held("Perangkat sedang digunakan. Tidak ada percobaan baru.")
    var sent = false
    fun admit(): Boolean {
        if (!current() || ticket.owner == null || !ExecutionControl.valid(ctx,ticket)) return false
        sent = true
        return true
    }
    val stale = held("Izin atau sesi berubah.")
    val uncertain = unknown("Hasil perangkat belum pasti. Periksa sebelum mengulang.")
    try {
        if (!current() || ticket.owner == null || !ExecutionControl.valid(ctx,ticket)) return stale
        val result = when (task.op) {
            Op.REMIND,Op.RESCHEDULE,Op.CHECK_SCHEDULE,Op.AT,Op.CANCEL_REMINDER -> {
                sent = task.op != Op.CHECK_SCHEDULE
                Reminders.update(ctx,ticket,task,observer,current)
            }
            Op.POWER -> {
                val level = strategy.read<Int>(Goal.BATTERY, ticket, current,
                    setOf(Method.PROPERTY, Method.BROADCAST), { method, status -> observer?.probe(method, status) }
                ) { method ->
                    if (method == Method.PROPERTY) {
                        observer?.battery("P")
                        val manager = ctx.getSystemService(BatteryManager::class.java)
                            ?: return@read Sample(Status.UNAVAILABLE)
                        val percent = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                        when {
                            percent == Int.MIN_VALUE -> Sample(Status.UNAVAILABLE)
                            percent !in 0..100 -> Sample(Status.INVALID)
                            else -> Sample(Status.VERIFIED, percent)
                        }
                    } else {
                        observer?.battery("B")
                        PowerRecovery.broadcast(ctx)
                    }
                } ?: return held("Baterai belum diketahui. Pembacaan tidak terverifikasi.")
                Outcome(State.VERIFIED,"Baterai terbaca $level%.",true,"$level%")
            }
            Op.MEDIA_LEVEL -> {
                val audio = ctx.getSystemService(AudioManager::class.java) ?: return held("Audio tidak tersedia.")
                val level = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (max <= 0 || level !in 0..max) return held("Volume belum terbaca.")
                Outcome(State.VERIFIED,"Volume media terbaca $level/$max.",true,"$level/$max")
            }
            Op.VOLUME -> {
                if (task.qualifier != "media") return held("Sebutkan volume media agar kanalnya jelas.")
                val audio = ctx.getSystemService(AudioManager::class.java) ?: return held("Audio tidak tersedia.")
                val stream = AudioManager.STREAM_MUSIC
                val before = audio.getStreamVolume(stream)
                val target = before + if (task.value == "up") 1 else -1
                if (audio.isVolumeFixed || target !in audio.getStreamMinVolume(stream)..audio.getStreamMaxVolume(stream))
                    return held("Volume media tetap atau sudah di batas ($before).")
                if (before != audio.getStreamVolume(stream) || !admit()) return stale
                audio.setStreamVolume(stream,target,0)
                observer?.media(target)
                val after = audio.getStreamVolume(stream)
                if (after == target) Outcome(State.VERIFIED,"Volume media terbaca $before → $after.",true)
                else unknown("Volume media $before → $after. Target $target belum terbukti.")
            }
            Op.TORCH -> torch(ctx,task.value == "on",::admit)
            Op.WIFI,Op.ALARM,Op.SYSTEM_TIMER -> {
                val intent = when (task.op) {
                    Op.WIFI -> strategy.read<Intent>(Goal.WIFI_HANDLER, ticket, current,
                        setOf(Method.PANEL, Method.SETTINGS), { method, status -> observer?.probe(method, status) }
                    ) { method ->
                        val action = if (method == Method.PANEL) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
                        handler(ctx, Intent(action))
                    }
                    Op.ALARM -> {
                        val hour = hour24(task.value.toInt(),task.qualifier)
                            ?: return held("Perjelas jam alarm pagi atau malam.")
                        handler(ctx,Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR,hour)
                            .putExtra(AlarmClock.EXTRA_MINUTES,0)).value
                    }
                    else -> handler(ctx,Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH,task.value.toInt()*60)).value
                }
                    ?: return held("Rencana ditahan. Handler Android yang sesuai belum tersedia.")
                // Reconcile the same target immediately before the single dispatch.
                if (handler(ctx,intent).value?.component != intent.component) return stale
                if (!admit()) return stale
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                if (task.op == Op.WIFI) unknown("Panel Wi-Fi diminta. Tampilan dan perubahan jaringan belum terverifikasi.")
                else unknown("Permintaan dikirim ke aplikasi Jam. Periksa dan konfirmasi di sana, penyimpanan belum terbukti.")
            }
            else -> return null
        }
        return if (current()) result else if (sent) uncertain else stale
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        return if (sent) uncertain else held("Akses perangkat tidak tersedia. Belum dijalankan.")
    } finally { if (!reading) effects.unlock() }
}

// Resolve an implicit request every time. Pin the validated component so that
// a changed default or a second app cannot receive the original dispatch.
private fun handler(ctx: Context, intent: Intent): Sample<Intent> {
    val implicit = Intent(intent).setComponent(null)
    val info = ctx.packageManager.resolveActivity(implicit,PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        ?: return Sample(Status.UNAVAILABLE)
    if (!info.enabled || !info.applicationInfo.enabled || info.packageName == "android" ||
        info.packageName.isNullOrBlank() || info.name.isNullOrBlank()) return Sample(Status.UNAVAILABLE)
    if (!info.exported || info.permission != null && ctx.checkSelfPermission(info.permission) != PackageManager.PERMISSION_GRANTED)
        return Sample(Status.DENIED)
    return Sample(Status.VERIFIED, implicit.setClassName(info.packageName,info.name))
}

internal fun hour24(hour: Int, period: String): Int? = when {
    period == "" && (hour == 0 || hour in 13..23) -> hour
    period == "pagi" && hour in 1..11 -> hour
    period == "subuh" && hour in 1..6 -> hour
    period == "siang" && hour == 12 -> 12
    period == "malam" && hour == 12 -> 0
    period == "siang" && hour in 1..3 || period == "sore" && hour in 3..6 ||
        period == "malam" && hour in 6..11 -> hour + 12
    else -> null
}

private fun torch(ctx: Context, enabled: Boolean, admit: () -> Boolean): Outcome {
    if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
        return held("Rencana senter ditahan. Perlu izin Kamera di pengaturan aplikasi. Belum dijalankan.")
    val manager = ctx.getSystemService(CameraManager::class.java) ?: return held("Kamera tidak tersedia.")
    val id = manager.cameraIdList.firstOrNull {
        val caps = manager.getCameraCharacteristics(it)
        caps.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
            caps.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    } ?: return held("Senter belakang tidak tersedia.")
    val samples = LinkedBlockingQueue<Boolean>(4)
    val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, state: Boolean) {
            if (cameraId == id) samples.offer(state)
        }
    }
    manager.registerTorchCallback(callback,Handler(Looper.getMainLooper()))
    try {
        val before = samples.poll(750,TimeUnit.MILLISECONDS) ?: return held("Status senter belum terbaca.")
        if (before != enabled) {
            samples.clear()
            if (!admit()) return held("Izin senter berubah.")
            manager.setTorchMode(id,enabled)
            if (samples.poll(1000,TimeUnit.MILLISECONDS) != enabled) return unknown("Status akhir senter belum pasti.")
        }
        return Outcome(State.VERIFIED,"Senter teramati " + (if (enabled) "menyala." else "mati."),before != enabled)
    } finally { manager.unregisterTorchCallback(callback) }
}
