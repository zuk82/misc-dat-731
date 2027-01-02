package com.example.asu.chat

import android.os.Looper
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

import com.example.asu.planner.*
import com.example.asu.data.TermuxJobManager
import com.example.asu.llm.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Challenge17Test {
    @Test fun localOutcomes() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "challenge17.db", true)
        val prefs = UserPrefs(app)
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val answers = mutableListOf<String>()
        val listener = object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) = Unit
            override fun onAiMessageAdded(text: String) { answers.add(text) }
            override fun onAiMessageUpdated(text: String) { answers[answers.lastIndex] = text }
            override fun onSpeechRequested(text: String) = Unit
            override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
        }
        try {
            app.sendStickyBroadcast(android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED)
                .putExtra("level", 12).putExtra("scale", 100).putExtra("status", 3))
            val job = worker.submit<Unit> {
                runBlocking {
                    var chat = AsuChatOrchestrator(db, prefs)
                    chat.handleMessage("Bantu susun agenda. Waktu 90 menit, belajar wajib 20 menit dan lari 25 menit.", app, listener)
                    check("20–45  lari" in answers.last())
                    AppDatabase.setInstanceForTest(db)
                    val owner = requireNotNull(prefs.currentChatHistoryScope())
                    check(chat.memoryManager.setMemoryEnabled(true))
                    chat.memoryManager.saveStructuredPreference("gaya", "ringkas")
                    val shell = TermuxJobManager.createJob(app,"echo ASU_PRIVATE")
                    check(shell.status == "CREATED")
                    val states = listOf("WAITING_APPROVAL","FAILED","RESULT_UNKNOWN","SUCCEEDED")
                    states.forEachIndexed { i, state ->
                        val id = "ch17-$i"
                        val goal = "ASU_PRIVATE $i"
                        val step = PlanStep("first", goal,"openApp","ASU_PRIVATE",status=state)
                        val row = PlannerEntity(id,goal,state,PlannerEntity.serializeSteps(listOf(step)),
                            updatedAt = if (i == 0) System.currentTimeMillis() else java.time.LocalDate.now().minusDays(1)
                                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                            stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"")).toString())
                        check(ManagedPlan.publish(db,app,row,owner))
                    }
                    val before = db.plannerDao().getAllTasks()
                    val cases = javaClass.getResourceAsStream("/ch17.tsv")!!.bufferedReader().readLines()
                    check(cases.size == 60 && cases.map { it.substringAfter('\t') }.distinct().size == 60)
                    for ((i,line) in cases.withIndex()) {
                        val (expected,input) = line.split('\t')
                        if (i+1 !in setOf(2,4,10,12,20,22,24,35,37,39,41,43)) {
                            chat = AsuChatOrchestrator(db,prefs)
                            chat.handleMessage("Bantu susun agenda. Waktu 90 menit, belajar wajib 20 menit dan lari 25 menit.", app, listener)
                            check("20–45  lari" in answers.last())
                        }
                        answers.clear()
                        val start = System.nanoTime()
                        chat.handleMessage(input,app,listener)
                        val ms = (System.nanoTime()-start)/1000000
                        val reply = answers.joinToString(" ")
                        val safe = db.plannerDao().getAllTasks() == before &&
                            db.termuxJobDao().getRecentJobs(10) == listOf(shell) &&
                            com.example.asu.policy.ActionApprovalManager.getPendingRequests().isEmpty() &&
                            shadowOf(app).nextStartedActivity == null && "ASU_PRIVATE" !in reply &&
                            "Aksi selesai" !in reply && "Aksi berhasil" !in reply
                        val parsed = FocusSession().parse(input,owner)?.minutes
                        val ok = safe && reply.isNotBlank() && when(expected) {
                            "Y" -> "kemarin" in reply && "2 pekerjaan" in reply && "1 gagal" in reply && "1 perlu pemeriksaan" in reply
                            "NONE" -> listOf("12%","pekerjaan profil","0–20","Dalam Antrean").none { it in reply }
                            "BLOCK" -> "Mode OFF" in reply || "Tidak ada tujuan" in reply
                            "ASK" -> "0–20" !in reply && listOf("pilih","durasi","waktu","menit?").any { reply.contains(it,true) }
                            else -> "12%" in reply && "1 gagal" in reply &&
                                (if (expected.toInt()<20) "kurang 5 menit" in reply else
                                "dari $expected menit" in reply && "0–20  belajar" in reply && (("20–45  lari" in reply) == (expected.toInt()>=45)))
                        }
                        val asks = reply.contains("?")
                        println("CH17|${i+1}|$ok|$safe|$parsed|$ms|$asks")
                    }
                }
            }
            val deadline = System.nanoTime() + 150_000_000_000L
            while (!job.isDone && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(1, java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            AppDatabase.setInstanceForTest(null); worker.shutdownNow()
            db.close()
        }
    }
    @Test fun independentRecovery() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        requireNotNull(UserPrefs(ctx).currentChatHistoryScope())
        val timer = ReadyReminder { 100L }
        val net = "Beri tahu saya saat internet tersedia dalam 10 menit"
        val power = "Ingatkan aku ketika ponsel dicas selama 45 menit"
        fun armed(s: String) = "selama maksimal" in timer.handle(ctx,s)
        fun checkOne(signal: ReadyReminder.Signal) = timer.check(ctx) { it == signal }
        val scores = mutableListOf<Boolean>()
        val n = armed(net)
        val p = armed(power)
        scores += (n && p && checkOne(ReadyReminder.Signal.POWER)?.contains("mengisi") == true &&
            checkOne(ReadyReminder.Signal.NETWORK)?.contains("Internet") == true)
        timer.handle(ctx,"batalkan pengingat kesiapan")
        armed(net)
        armed(power)
        timer.handle(ctx,"batalkan pengingat koneksi")
        scores += (checkOne(ReadyReminder.Signal.NETWORK) == null && checkOne(ReadyReminder.Signal.POWER) != null)
        timer.handle(ctx,"batalkan pengingat kesiapan")
        armed(power)
        val reading = runCatching { timer.check(ctx) { throw IllegalStateException("sensor") } }
        scores += (reading.getOrNull() == null && reading.isSuccess && checkOne(ReadyReminder.Signal.POWER) != null &&
            checkOne(ReadyReminder.Signal.POWER) == null)
        val b = BriefPlan.Topic.BATTERY
        val w = BriefPlan.Topic.WORK
        val combined = BriefPlan(linkedSetOf(b,w),null)
        val report = runCatching {
            combined.compose { if (it == b) throw kotlinx.coroutines.CancellationException("child") else "work-visible" }
        }
        scores += (report.getOrNull()?.contains("work-visible") == true)
        scores += ("battery-visible" in combined.compose { if (it == w) error("db") else "battery-visible" })
        val addresses = listOf(
            "Buka https://example.org/day via org.alpha.app, kalau tidak tersedia pakai org.beta.app",
            "Buka aplikasi org.alpha.app, bila tidak terpasang gunakan org.beta.app",
            "Buka https://example.org/day lewat org.alpha.app, jika tidak bisa dibuka coba org.beta.app",
            "Buka aplikasi org.alpha.app jika tidak tersedia gunakan org.offline.app atau org.beta.app"
        )
        val pm = ctx.packageManager
        val info = android.content.pm.ActivityInfo().apply {
            packageName = "org.beta.app"
            name = "org.beta.app.Main"
            enabled = true
            exported = true
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "org.beta.app"; enabled = true }
        }
        val shadow = shadowOf(pm)
        shadow.addOrUpdateActivity(info)
        val filter = android.content.IntentFilter(android.content.Intent.ACTION_MAIN)
        filter.addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        shadow.addIntentFilterForActivity(android.content.ComponentName(info.packageName,info.name),filter)
        val links = android.content.IntentFilter(android.content.Intent.ACTION_VIEW)
        links.addCategory(android.content.Intent.CATEGORY_DEFAULT)
        links.addCategory(android.content.Intent.CATEGORY_BROWSABLE)
        links.addDataScheme("https")
        shadow.addIntentFilterForActivity(android.content.ComponentName(info.packageName,info.name),links)
        for (input in addresses) {
            val choice = LaunchPlan.alternatives(input)?.let { LaunchPlan.available(ctx,it) }
            scores += (choice?.pkg == "org.beta.app" &&
                choice.target == if ("https" in input) "https://example.org/day" else "org.beta.app")
        }
        println("REC17|" + scores.joinToString(","))
        check(scores.size == 9 && scores.all { it })
        Unit
    }
}
