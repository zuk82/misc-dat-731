package com.example.asu.chat

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.Settings
import com.example.asu.ExecutionControl
import com.example.asu.chat.Countdown.State.*
import com.example.asu.chat.ReadStrategy.Method.*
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29,33], application = Application::class)
internal class Adaptive24Test : LocalObserver {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = UserPrefs(app)
    private var now = 10L
    private val clock = Countdown { now }
    private val events = mutableListOf<String>()
    private val probes = mutableListOf<String>()
    override fun frame(frame: GoalFrame) = Unit
    override fun history() = error("unexpected export context")
    override fun timer(minutes: Int) { events.add("T$minutes") }
    override fun media(level: Int) { events.add("V$level") }
    override fun battery(method: String) { events.add(method) }
    override fun scheduled(local: String, delay: Long) { events.add("R") }
    override fun probe(method: ReadStrategy.Method, status: ReadStrategy.Status) { probes.add("$method=$status") }
    private fun property(n: Int) {
        shadowOf(app.getSystemService(BatteryManager::class.java)!!).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,n)
    }
    private fun broadcast(level: Int, scale: Int = 100) {
        app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL,level).putExtra(BatteryManager.EXTRA_SCALE,scale))
    }

    @Before fun setup() {
        requireNotNull(prefs.currentChatHistoryScope())
        check(ModeStore(app).set(AsuMode.ON))
        clock.observer = this
        property(-1)
        broadcast(37,50)
    }

    private fun say(text: String, trace: String, vararg expected: Countdown.State) = runBlocking {
        val ticket = ExecutionControl.ticket(app)
        fun allowed() = ExecutionControl.valid(app,ticket) && ModeStore(app).get() == AsuMode.ON
        val frame = GoalFrame.parse(text)
        events.clear()
        probes.clear()
        val states = clock.execute(ticket,frame,::allowed) {
            DeviceRoutes.perform(app,ticket,it,::allowed,this@Adaptive24Test,clock.strategy)
        }
        val actual = states.map { it.state }
        val observed = events.joinToString(",")
        println("AD24|${android.os.Build.VERSION.SDK_INT}|${frame.tasks.joinToString(","){it.op.name}}|$observed|${probes.joinToString(",")}|${actual.joinToString(",")}")
        check(observed == trace && expected.toList() == actual) { "$actual / $observed" }
        states
    }

    @Test fun changedValuesAndBoundedRetry() {
        check(say("Cek baterai","P,B",VERIFIED).single().value == "74%")
        check(probes == listOf("PROPERTY=INVALID","BROADCAST=VERIFIED"))
        property(81)
        now += 59_999
        broadcast(19)
        check("• 19%" in say("Cek daya lalu catat hasilnya","B",VERIFIED,VERIFIED).last().text)
        now++
        check(say("Lihat daya","P",VERIFIED).single().value == "81%")
        property(0)
        check(say("Cek baterai","P",VERIFIED).single().value == "0%")
    }

    @Test fun fallbackFailureAndPartialRecovery() {
        val audio = app.getSystemService(AudioManager::class.java)!!
        audio.setStreamVolume(AudioManager.STREAM_MUSIC,5,0)
        broadcast(72,0)
        val partial = say("Cek daya lalu pasang timer 5 menit. Naikkan volume media","P,B,V6",HELD,HELD,VERIFIED)
        check("belum diketahui" in partial.first().text && partial.first().value == null)
        broadcast(71)
        say("Cek baterai lalu pasang timer 5 menit","P,B,T5",VERIFIED,VERIFIED)
        broadcast(101)
        property(26)
        check(say("Cek daya","B,P",VERIFIED).single().value == "26%")
        check(audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 6)
        check("5 menit" in say("Cek timer","",VERIFIED).single().text)
    }

    @Test fun scopeAndRevocation() {
        say("Lihat daya","P,B",VERIFIED)
        check(prefs.rotateChatHistorySession())
        say("Lihat daya","P,B",VERIFIED)
        check(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
        say("Lihat daya","P,B",VERIFIED)
        check(ModeStore(app).set(AsuMode.OFF))
        say("Lihat daya","",HELD)
        check(ModeStore(app).set(AsuMode.ON))
        say("Lihat daya","P,B",VERIFIED)
    }

    @Test fun explicitToolAndIndependentClauses() {
        say("Pasang timer 4 menit. Pakai aplikasi Komet. Hitung 9 tambah 2","",HELD,HELD,HELD)
        say("Cetak tiket. Pasang timer 4 menit. Timer Chat juga boleh","T4",HELD,VERIFIED,HELD)
        say("Ralat timer jadi 3 menit. Pakai aplikasi Jam","",HELD,HELD)
        check("4 menit" in say("Cek timer","",VERIFIED).single().text)
        val mixed = say("Cek baterai dan catat hasilnya dan hitung 4 kali 2","P,B",VERIFIED,VERIFIED,VERIFIED)
        check("• 74%" in mixed[1].text && "= 8" in mixed[2].text)
        say("Cek daya. Pakai aplikasi Komet. Cek volume media","",HELD,HELD,HELD)
    }

    @Test fun wifiLookupNeverRetriesDispatch() {
        val action = Settings.ACTION_WIFI_SETTINGS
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
        repeat(2) { turn ->
            say("Lihat pengaturan wifi lalu pasang timer 4 menit","",UNKNOWN,HELD)
            check(probes == if (turn == 0) listOf("PANEL=UNAVAILABLE","SETTINGS=VERIFIED") else listOf("SETTINGS=VERIFIED"))
            val sent = shadowOf(app).nextStartedActivity
            check(sent.action == action && sent.component?.packageName == "test.handler")
            check(shadowOf(app).nextStartedActivity == null)
        }
        say("Lihat pengaturan wifi. Pakai aplikasi Komet","",HELD,HELD)
        check(probes.isEmpty() && shadowOf(app).nextStartedActivity == null)
    }
}
