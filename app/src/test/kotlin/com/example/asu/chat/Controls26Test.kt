package com.example.asu.chat

import android.content.Intent
import android.os.BatteryManager
import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class Controls26Test {
    @Test fun scopeAndCost() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = UserPrefs(app)
        val db = AppDatabase.create(app,"scope26.db",true)
        val pool = Executors.newSingleThreadExecutor()
        try {
            AppDatabase.setInstanceForTest(db)
            requireNotNull(prefs.currentChatHistoryScope())
            check(ModeStore(app).set(AsuMode.ON))
            val battery = shadowOf(app.getSystemService(BatteryManager::class.java)!!)
            fun supply(n: Int) = app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL,n).putExtra(BatteryManager.EXTRA_SCALE,100))
            battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,-1)
            supply(36)
            pool.submit<Unit> {
                runBlocking {
                    val dao = db.memoryControlDao()
                    fun session() = AdaptiveReads(app,db,prefs,prefs.currentChatHistoryScope(),ExecutionControl.ticket(app))
                    suspend fun command(name: String) = session().control("/strategi $name")
                    check("sementara" in command("status"))
                    check(dao.setEnabled(true))
                    val probes = mutableListOf<String>()
                    val observer = object : LocalObserver {
                        override fun probe(method: ReadStrategy.Method,status: ReadStrategy.Status) { probes.add(method.name) }
                        override fun frame(frame: GoalFrame) {}
                        override fun timer(minutes: Int) {}
                        override fun history() = error("history")
                        override fun media(level: Int) = error("effect")
                        override fun battery(method: String) {}
                        override fun scheduled(local: String,delay: Long) = error("schedule")
                    }
                    suspend fun read(expected: String, value: String="36%", memory: Boolean=true) {
                        probes.clear()
                        val start = System.nanoTime()
                        val outcome = session().read(GoalFrame.Task(GoalFrame.Op.POWER),memory,observer) { true }
                        val ns = System.nanoTime()-start
                        check(probes.joinToString(",")==expected && outcome?.value==value)
                        println("COST26|$memory|$expected|$ns")
                    }
                    command("aktif")
                    val both = "PROPERTY,BROADCAST"
                    read(both)
                    check("BROADCAST" in command("status"))
                    read("BROADCAST")
                    read(both,memory=false)
                    command("nonaktif")
                    read(both)
                    read(both)
                    command("aktif")
                    read(both)
                    read("BROADCAST")
                    check(dao.setEnabled(false))
                    read(both)
                    check(dao.setEnabled(true))
                    read(both)
                    check(prefs.rotateChatHistorySession())
                    read(both)
                    check(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
                    command("aktif")
                    read(both)
                    read("BROADCAST")
                    command("cabut")
                    check("dipulihkan" !in command("pulihkan"))
                    read(both)
                    command("aktif")
                    read(both)
                    supply(120)
                    battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY,65)
                    read("BROADCAST,PROPERTY","65%")
                    read("PROPERTY","65%")
                    val disk=app.filesDir
                    org.robolectric.shadows.ShadowStatFs.registerStats(disk,0,0,0)
                    suspend fun diskRead(memory: Boolean, expected: String): String {
                        probes.clear()
                        val start=System.nanoTime()
                        val outcome=session().read(GoalFrame.Task(GoalFrame.Op.STORAGE),memory,observer) { true }
                        val ns=System.nanoTime()-start
                        check(probes.joinToString(",")==expected && outcome?.state==Countdown.State.VERIFIED)
                        println("COST26|$memory|$expected|$ns")
                        return requireNotNull(outcome?.value)
                    }
                    diskRead(true,"STAT,FILE")
                    check("MiB" in diskRead(true,"FILE"))
                    check("MiB" in diskRead(false,"STAT,FILE"))
                    check("dihapus" in command("hapus"))
                    diskRead(true,"STAT,FILE")
                }
            }.get()
        } finally {
            pool.shutdownNow()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }
}
