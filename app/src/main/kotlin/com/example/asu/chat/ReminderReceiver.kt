package com.example.asu.chat

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import com.example.asu.ExecutionControl
import com.example.asu.R
import com.example.asu.chat.Countdown.Outcome
import com.example.asu.chat.Countdown.State
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // A delayed or duplicated alarm is only a wakeup. Recheck the current record.
        runCatching { Reminders.reconcile(context,intent.identifier) }
    }
}

/** Two independent slots. No message body, profile name or original prompt on disk.
 * A durable attempt precedes notify. A lost acknowledgement never authorizes another attempt. */
internal object Reminders {
    private const val CHANNEL = "local_deadlines"
    private const val TIMER = "timer"
    private const val REMINDER = "reminder"
    private fun store(c: Context) = c.getSharedPreferences("local_deadlines",Context.MODE_PRIVATE)
    private fun boot(c: Context) = Settings.Global.getInt(c.contentResolver,Settings.Global.BOOT_COUNT,-1)
    private fun scope(ticket: ExecutionControl.Ticket): String =
        MessageDigest.getInstance("SHA-256").digest((ticket.revision + ":" + ticket.owner).toByteArray())
            .joinToString("") { "%02x".format(it) }

    private data class Entry(val id: String, val wall: Long, val elapsed: Long, val boot: Int, val local: String) {
        fun encode() = listOf(id,wall,elapsed,boot,local).joinToString("|")
        fun remaining(c: Context): Long = when {
            local.isNotBlank() -> LocalDateTime.parse(local.substringBefore('@'))
                .atZone(local.substringAfter('@',"").takeIf { it.isNotEmpty() }?.let(ZoneId::of) ?: ZoneId.systemDefault())
                .toInstant().toEpochMilli() -
                System.currentTimeMillis()
            boot >= 0 && boot == boot(c) -> elapsed - SystemClock.elapsedRealtime()
            else -> wall - System.currentTimeMillis()
        }
        fun pending(c: Context) = PendingIntent.getBroadcast(c,0,
            Intent(c,ReminderReceiver::class.java).setIdentifier(id),PendingIntent.FLAG_IMMUTABLE)
        fun schedule(c: Context, delay: Long) {
            requireNotNull(c.getSystemService(AlarmManager::class.java)).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+delay.coerceAtLeast(1),pending(c))
        }
        fun cancel(c: Context) {
            requireNotNull(c.getSystemService(AlarmManager::class.java)).cancel(pending(c))
        }
    }
    private fun read(c: Context,key: String): Entry? {
        val parts = store(c).getString(key,null)?.split('|') ?: return null
        return Entry(parts[0],parts[1].toLong(),parts[2].toLong(),parts[3].toInt(),parts[4])
    }
    private fun enabled(n: NotificationManager) = n.areNotificationsEnabled() &&
        n.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    internal enum class Delivery(val label: String) {
        SCHEDULED("terjadwal"), CLAIMED("sedang diperiksa"),
        ATTEMPTED("pengajuan dicoba, hasil belum pasti"),
        SUBMITTED("diajukan ke Android, penerimaan belum terverifikasi"),
        BLOCKED("diblokir oleh sesi, kontrol atau izin"), EXPIRED("kedaluwarsa"),
        CANCELLED("dibatalkan"), UNKNOWN("hasil pengajuan belum pasti")
    }

    // Slot, operation and last pointer are committed together. Old five-field
    // entries are valid scheduled operations until their first transition.
    private fun operation(key: String, id: String) = "op:$key:$id"
    private fun status(c: Context, key: String, id: String): Delivery =
        store(c).getString(operation(key,id),null)?.let { value ->
            Delivery.values().firstOrNull { it.name == value } ?: Delivery.UNKNOWN
        } ?: Delivery.SCHEDULED

    private fun transition(c: Context, key: String, entry: Entry, state: Delivery): Boolean {
        if (read(c,key) != entry) return false
        val edit = store(c).edit().putString(operation(key,entry.id),state.name)
            .putString("last:$key",entry.id)
        if (state != Delivery.CLAIMED && state != Delivery.ATTEMPTED) edit.remove(key)
        return edit.commit()
    }

    internal fun last(c: Context, ticket: ExecutionControl.Ticket, timer: Boolean): Delivery? {
        if (ticket.owner == null || !ExecutionControl.valid(c,ticket)) return null
        val key = scope(ticket) + if (timer) TIMER else REMINDER
        val id = store(c).getString("last:$key",null) ?: read(c,key)?.id ?: return null
        return status(c,key,id)
    }

    @Synchronized fun update(c: Context, ticket: ExecutionControl.Ticket, task: GoalFrame.Task,
                             observer: LocalObserver? = null, allowed: () -> Boolean): Outcome {
        val timer = task.qualifier == "persistent"
        val slot = if (timer) TIMER else REMINDER
        val label = if (timer) "Timer persisten" else "Pengingat"
        val key = scope(ticket) + slot
        val previous = read(c,key)
        val denied = Outcome(State.HELD,"Sesi atau izin berubah.")
        val unknown = Outcome(State.UNKNOWN,"Status jadwal belum pasti. Periksa sebelum mengulang.",true)
        fun valid() = allowed() && ExecutionControl.valid(c,ticket) && ticket.owner != null
        if (!valid()) return denied
        if (previous == null && task.op == Op.CHECK_SCHEDULE) {
            val state = last(c,ticket,timer)
            return if (state == null) Outcome(State.HELD,"Tidak ada jadwal $label di sesi ini.")
                else Outcome(if (state == Delivery.UNKNOWN) State.UNKNOWN else State.HELD,
                    "$label terakhir • ${state.label}. Tidak ada jadwal aktif.")
        }
        if (previous != null && status(c,key,previous.id) == Delivery.ATTEMPTED)
            return Outcome(State.UNKNOWN,"Pengajuan sudah dicoba. Periksa notifikasi sebelum mengulang.")
        if (task.op in setOf(Op.RESCHEDULE,Op.CANCEL_REMINDER,Op.CHECK_SCHEDULE) && previous == null)
            return Outcome(State.HELD,"Tidak ada jadwal $label di sesi ini.")
        if (task.op == Op.CHECK_SCHEDULE) {
            val left = requireNotNull(previous).remaining(c)
            return Outcome(State.VERIFIED,"$label tercatat. " + if (left > 0) "Sisa ${(left+999)/1000} detik."
                else "Jatuh tempo. Pengiriman belum terverifikasi.")
        }
        if (task.op == Op.CANCEL_REMINDER) {
            if (!valid() || previous != read(c,key)) return denied
            if (!transition(c,key,requireNotNull(previous),Delivery.CANCELLED)) return unknown
            requireNotNull(previous).cancel(c)
            return if (valid() && read(c,key) == null) Outcome(State.VERIFIED,"Jadwal $label dibatalkan.",true)
                else unknown
        }
        if (previous != null && task.op != Op.RESCHEDULE)
            return Outcome(State.HELD,"$label masih tercatat. Ubah waktu atau batalkan dahulu.")
        val notifications = requireNotNull(c.getSystemService(NotificationManager::class.java))
        notifications.createNotificationChannel(NotificationChannel(CHANNEL,"Pengingat lokal",NotificationManager.IMPORTANCE_DEFAULT))
        if (!enabled(notifications)) return Outcome(State.HELD,"Aktifkan notifikasi pengingat dahulu.")
        val local = if (task.op == Op.AT || task.op == Op.RESCHEDULE && ':' in task.value) {
            val zone = if (task.qualifier.isEmpty()) ZoneId.systemDefault() else ZoneId.of(task.qualifier)
            val now = LocalDateTime.now(zone)
            val today = now.toLocalDate().atTime(LocalTime.parse(task.value))
            val at = if (today > now) today else today.plusDays(1)
            if (zone.rules.getValidOffsets(at).size != 1)
                return Outcome(State.HELD,"Waktu setempat tidak unik atau tidak ada. Pilih waktu lain.")
            at.toString() + if (task.qualifier.isBlank()) "" else "@${zone.id}"
        } else ""
        val delay = if (local.isEmpty()) task.value.toLong()*60000 else 0L
        val next = Entry(UUID.randomUUID().toString(),System.currentTimeMillis()+delay,
            SystemClock.elapsedRealtime()+delay,boot(c),local)
        if (!valid() || read(c,key) != previous) return denied
        // Stage a unique, inert wakeup first. The old alarm remains valid until commit.
        next.schedule(c,next.remaining(c))
        if (!valid()) {
            next.cancel(c)
            return denied
        }
        val edit = store(c).edit().putString(key,next.encode()).putString("last:$key",next.id)
            .putString(operation(key,next.id),Delivery.SCHEDULED.name)
        if (previous != null) edit.putString(operation(key,previous.id),Delivery.CANCELLED.name)
        if (!edit.commit()) return unknown
        observer?.scheduled(local,delay)
        previous?.cancel(c)
        if (!valid() || read(c,key) != next) return unknown
        val target = local.ifEmpty { "${task.value} menit" }
        return Outcome(State.VERIFIED,"$label tercatat untuk $target. Notifikasi bisa terlambat atau diblokir.",true)
    }

    @Synchronized fun reconcile(c: Context, id: String? = null) {
        val ticket = ExecutionControl.ticket(c)
        val owner = scope(ticket)
        val prefs = store(c)
        for (key in prefs.all.keys) {
            if (':' in key || !(key.endsWith(TIMER) || key.endsWith(REMINDER))) continue
            val entry = runCatching { read(c,key) }.getOrNull() ?: continue
            if (id != null && id != entry.id) continue
            try {
                reconcileOne(c,key,entry,ticket,owner)
            } catch (_: RuntimeException) {
                // Isolate a broken slot. Never turn submission failure into success.
                transition(c,key,entry,Delivery.UNKNOWN)
            }
        }
    }

    private fun reconcileOne(c: Context, key: String, entry: Entry,
                             ticket: ExecutionControl.Ticket, owner: String) {
        when (status(c,key,entry.id)) {
            Delivery.SCHEDULED, Delivery.CLAIMED -> Unit
            else -> {
                transition(c,key,entry,Delivery.UNKNOWN)
                return
            }
        }
        val delay = entry.remaining(c)
        if (delay > 0) {
            val refreshed = if (entry.local.isEmpty()) entry.copy(wall=System.currentTimeMillis()+delay,
                elapsed=SystemClock.elapsedRealtime()+delay,boot=boot(c)) else entry
            refreshed.schedule(c,delay)
            store(c).edit().putString(key,refreshed.encode())
                .putString(operation(key,entry.id),Delivery.SCHEDULED.name).commit()
            return
        }
        if (delay < -3600000L) {
            transition(c,key,entry,Delivery.EXPIRED)
            return
        }
        if (!transition(c,key,entry,Delivery.CLAIMED)) return
        val n = requireNotNull(c.getSystemService(NotificationManager::class.java))
        fun eligible() = ticket.owner != null && key.startsWith(owner) &&
            ModeStore(c).get() == AsuMode.ON && enabled(n) && n.getNotificationChannel(CHANNEL) != null &&
            ExecutionControl.valid(c,ticket) && read(c,key) == entry
        if (!eligible()) {
            transition(c,key,entry,Delivery.BLOCKED)
            return
        }
        val label = if (key.endsWith(TIMER)) "Timer persisten selesai" else "Waktu pengingat"
        val note = Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(label).setContentText(if (delay < -60000) "Terlambat ${-delay/60000} menit" else "aSu")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build()
        if (!transition(c,key,entry,Delivery.ATTEMPTED)) return
        if (!eligible()) {
            transition(c,key,entry,Delivery.BLOCKED)
            return
        }
        n.notify(entry.id,22,note)
        transition(c,key,entry,Delivery.SUBMITTED)
    }
}
