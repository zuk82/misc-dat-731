package com.example.asu.chat

import android.app.*
import android.content.Intent
import android.content.pm.*
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.Settings
import com.example.asu.ExecutionControl
import com.example.asu.chat.Countdown.State.*
import com.example.asu.llm.GoalFrame
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29,33], application = Application::class)
class Device22Test {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = UserPrefs(app)
    private val notifications = shadowOf(app.getSystemService(NotificationManager::class.java)!!)
    private val alarms = shadowOf(app.getSystemService(AlarmManager::class.java)!!)
    private val clock = Countdown()
    private lateinit var ticket: ExecutionControl.Ticket

    @Before fun setup() {
        check(prefs.currentChatHistoryScope() != null)
        check(ModeStore(app).set(AsuMode.ON))
        ticket = ExecutionControl.ticket(app)
        Settings.Global.putInt(app.contentResolver,Settings.Global.BOOT_COUNT,7)
        notifications.setNotificationsEnabled(true)
    }

    private fun say(q: String) = runBlocking {
        fun valid() = ModeStore(app).get() == AsuMode.ON && ExecutionControl.valid(app,ticket)
        clock.execute(ticket,GoalFrame.parse(q),::valid) { DeviceRoutes.perform(app,ticket,it,::valid) }
    }

    @Test fun relativeAndWallSlots() {
        check(say("ingatkan aku dalam 12 menit").single().state == VERIFIED)
        check(say("ingatkan aku dalam 12 menit").single().state == HELD)
        check(say("ubah pengingat jadi 8 menit").single().state == VERIFIED)
        check(say("pasang timer persisten 7 menit").single().state == VERIFIED)
        check(alarms.scheduledAlarms.size == 2)
        check(say("batalkan pengingat").single().state == VERIFIED)
        check(say("cek timer persisten").single().state == VERIFIED)
        check(say("ingatkan saya jam 08:30").single().state == VERIFIED)
        ReminderReceiver().onReceive(app,Intent(Intent.ACTION_TIMEZONE_CHANGED))
        Settings.Global.putInt(app.contentResolver,Settings.Global.BOOT_COUNT,8)
        ReminderReceiver().onReceive(app,Intent(Intent.ACTION_BOOT_COMPLETED))
        check(alarms.scheduledAlarms.size == 2)
        check(say("batalkan timer persisten").single().state == VERIFIED)
        check(say("cek pengingat").single().state == VERIFIED)
        check(alarms.scheduledAlarms.size == 1)
    }

    @Test fun staleDeliveryAndRevocation() {
        check(say("ingatkan aku dalam 1 menit").single().state == VERIFIED)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        Reminders.reconcile(app,"unrelated")
        check(notifications.size() == 0)
        repeat(2) { Reminders.reconcile(app) }
        check(notifications.size() == 1)
        check(say("cek pengingat").single().state == HELD)
        check(say("ingatkan aku dalam 2 menit").single().state == VERIFIED)
        notifications.setNotificationsEnabled(false)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(3))
        Reminders.reconcile(app)
        check(notifications.size() == 1)
        check(say("ingatkan aku dalam 2 menit").single().state == HELD)
    }

    @Test fun ownerAndMode() {
        check(say("pasang timer persisten 1 menit").single().state == VERIFIED)
        check(prefs.rotateChatHistorySession())
        check(say("batalkan timer persisten").single().state == HELD)
        ticket = ExecutionControl.ticket(app)
        check(say("cek timer persisten").single().state == HELD)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(2))
        Reminders.reconcile(app)
        check(notifications.size() == 0)
        check(ModeStore(app).set(AsuMode.OFF))
        check(say("naikkan volume media").single().state == HELD)
    }

    @Test fun hardware() {
        val audio = app.getSystemService(AudioManager::class.java)!!
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,4,0)
        check(say("kecilkan volume media dikit").single().state == VERIFIED)
        check(audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 3)
        check(say("tolong naikin suara media").single().state == VERIFIED)
        check(audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 4)
        check(say("jangan kecilkan volume media, kecilkan volume media").none { it.attempted })
        check(audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 4)
        shadowOf(app.getSystemService(BatteryManager::class.java)!!).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,68)
        val result = say("cek baterai dan catat kabel")
        check(result.size == 2 && result.all { it.state == VERIFIED } && "68%" in result.first().text)
        shadowOf(app).denyPermissions(android.Manifest.permission.CAMERA)
        check(say("cek baterai lalu nyalakan senter").map { it.state } == listOf(VERIFIED,HELD))
    }

    private fun advertise(action: String) {
        val info = ResolveInfo().apply {
            isDefault = true
            activityInfo = ActivityInfo().apply {
                packageName = "test.handler"
                name = "test.handler.Main"
                applicationInfo = ApplicationInfo().apply { enabled = true; packageName = "test.handler" }
                enabled = true
                exported = true
            }
        }
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(action),info)
    }

    @Test fun intentsAreNotProof() {
        advertise(AlarmClock.ACTION_SET_ALARM)
        advertise(AlarmClock.ACTION_SET_TIMER)
        advertise(Settings.ACTION_WIFI_SETTINGS)
        check(say("atur alarm jam tujuh pagi lalu catat siap").map { it.state } == listOf(UNKNOWN,HELD))
        check(shadowOf(app).nextStartedActivity.getIntExtra(AlarmClock.EXTRA_HOUR,-1) == 7)
        check(say("bangunin aku jam delapan malam").single().state == UNKNOWN)
        check(shadowOf(app).nextStartedActivity.getIntExtra(AlarmClock.EXTRA_HOUR,-1) == 20)
        check(say("setel timer android 5 menit").single().state == UNKNOWN)
        check(shadowOf(app).nextStartedActivity.getIntExtra(AlarmClock.EXTRA_LENGTH,-1) == 300)
        check(say("lihat pengaturan wifi").single().state == UNKNOWN)
        check(shadowOf(app).nextStartedActivity.action == Settings.ACTION_WIFI_SETTINGS)
        check(say("atur alarm jam tujuh").single().state == HELD)
        check(shadowOf(app).nextStartedActivity == null)
    }
}
