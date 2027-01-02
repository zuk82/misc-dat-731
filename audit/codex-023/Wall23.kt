package com.example.asu.chat

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import com.example.asu.chat.Reminders.Delivery.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29,33], application = Application::class)
class Wall23 {
    private val c = RuntimeEnvironment.getApplication()
    private val records = c.getSharedPreferences("local_deadlines",Context.MODE_PRIVATE)
    private val manager = shadowOf(c.getSystemService(NotificationManager::class.java)!!)
    private val ticket by lazy { ExecutionControl.ticket(c) }
    private fun start() {
        requireNotNull(UserPrefs(c).currentChatHistoryScope())
        check(ModeStore(c).set(AsuMode.ON))
        Settings.Global.putInt(c.contentResolver,Settings.Global.BOOT_COUNT,5)
        manager.setNotificationsEnabled(true)
        update("ingatkan saya dalam 1 menit")
    }
    private fun update(text: String) {
        val result = Reminders.update(c,ticket,GoalFrame.parse(text).tasks.single()) { true }
        check(result.state == Countdown.State.VERIFIED)
    }
    private fun event(action: String) =
        ReminderReceiver().onReceive(c,android.content.Intent(action))

    @Test fun wallJumpAndBoot() {
        start()
        val key = records.all.keys.single { ':' !in it }
        val fields = records.getString(key,null)!!.split('|').toMutableList()
        fields[1] = (System.currentTimeMillis()-7200000).toString()
        check(records.edit().putString(key,fields.joinToString("|")).commit())
        event(android.content.Intent.ACTION_TIME_CHANGED)
        check(Reminders.last(c,ticket,false)==SCHEDULED)
        val refreshed = records.getString(key,null)!!.split('|')
        check(refreshed[1].toLong() > System.currentTimeMillis())
        Settings.Global.putInt(c.contentResolver,Settings.Global.BOOT_COUNT,6)
        event(android.content.Intent.ACTION_BOOT_COMPLETED)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(2))
        repeat(2) { Reminders.reconcile(c) }
        check(Reminders.last(c,ticket,false)==SUBMITTED && manager.size()==1)
    }
    @Test fun changeOffset() {
        val initial = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
            start()
            update("batalkan pengingat")
            val target = java.time.LocalTime.now().plusHours(4).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
            update("ingatkan saya jam $target")
            val alarms = shadowOf(c.getSystemService(android.app.AlarmManager::class.java)!!)
            val original = alarms.scheduledAlarms.single().triggerAtTime
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT+02:00"))
            event(android.content.Intent.ACTION_TIMEZONE_CHANGED)
            val delta = original - alarms.scheduledAlarms.single().triggerAtTime
            check(kotlin.math.abs(delta-7200000L)<5000L)
            check(manager.size()==0)
        } finally { java.util.TimeZone.setDefault(initial) }
    }
}
