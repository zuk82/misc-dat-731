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
class Scheduler23Test {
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
    private fun due(minutes: Long = 2) {
        ShadowSystemClock.advanceBy(Duration.ofMinutes(minutes))
        repeat(2) { Reminders.reconcile(c) }
    }
    private fun last() = Reminders.last(c,ticket,false)
    private fun stage(state: Reminders.Delivery) {
        val key = records.all.keys.single { it.startsWith("op:") }
        check(records.edit().putString(key,state.name).commit())
    }
    @Test fun interruptedClaim() {
        start()
        stage(CLAIMED)
        due()
        check(last()==SUBMITTED && manager.size()==1)
        c.getSystemService(NotificationManager::class.java)!!.cancelAll()
        Reminders.reconcile(c)
        check(manager.size()==0)
    }
    @Test fun lostAcknowledgement() {
        start()
        stage(ATTEMPTED)
        due()
        check(last()==UNKNOWN && manager.size()==0)
    }
    @Test fun blockedAndExpired() {
        start()
        manager.setNotificationsEnabled(false)
        due()
        check(last()==BLOCKED)
        manager.setNotificationsEnabled(true)
        Reminders.reconcile(c)
        check(last()==BLOCKED && manager.size()==0)
        update("ingatkan saya dalam 1 menit")
        due(63)
        check(last()==EXPIRED && manager.size()==0)
    }
    @Test fun replacementAndOwner() {
        start()
        val old = records.all.keys.single { it.startsWith("op:") }
        update("ubah pengingat jadi 2 menit")
        check(records.getString(old,null)=="CANCELLED")
        Reminders.reconcile(c,old.substringAfterLast(':'))
        check(last()==SCHEDULED)
        update("batalkan pengingat")
        check(last()==CANCELLED)
        update("ingatkan saya dalam 1 menit")
        check(UserPrefs(c).rotateChatHistorySession())
        due()
        check(last()==null && manager.size()==0 && records.all.values.contains("BLOCKED"))
    }
    @Test fun modeOff() {
        start()
        check(ModeStore(c).set(AsuMode.OFF))
        due()
        check(manager.size()==0 && records.all.values.contains("BLOCKED"))
    }
}
