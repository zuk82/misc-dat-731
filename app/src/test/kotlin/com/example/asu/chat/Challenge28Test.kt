package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.web.WebSearchHit
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.atomic.AtomicInteger
import android.content.Intent
import android.content.pm.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class Challenge28Test {
    private val ctx = RuntimeEnvironment.getApplication()
    private val name = "ch28-${System.nanoTime()}.db"
    private lateinit var db: AppDatabase
    private val dao get() = db.plannerDao()
    private val messages = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val listener = object : ChatOrchestratorListener {
        override fun onUserMessageAdded(text:String) {}
        override fun onAiMessageAdded(text:String) { messages += text }
        override fun onAiMessageUpdated(text:String) { messages += text }
        override fun onSpeechRequested(text:String) { messages += text }
        override fun onProcessingStateChanged(isProcessing:Boolean) {}
    }

    @Before fun setup() {
        requireNotNull(UserPrefs(ctx).currentChatHistoryScope())
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        db = AppDatabase.create(ctx,name,true)
    }
    @After fun end() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }
    private val pkg = "com.fixture.gallery"
    @Suppress("DEPRECATION")
    private fun install(id:String) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(id)
        Shadows.shadowOf(ctx.packageManager).addResolveInfoForIntent(intent,ResolveInfo().apply {
            activityInfo=ActivityInfo().apply {
                name="$id.Main"
                packageName=id
                applicationInfo=ApplicationInfo().apply { packageName=id }
            }
        })
        check(ctx.packageManager.getLaunchIntentForPackage(id)!=null)
    }
    private fun episode(id:String) = runBlocking {
        val open = id in listOf("D","I","R","X")
        val unknown = id in listOf("U","W","F")
        val goal = when {
            open -> "Buka $pkg"
            unknown -> "Tambahkan data pada /tmp/ledger"
            id=="N" -> "Cari hanya dengan kueri atlas"
            else -> "Cari atlas atau peta"
        }
        val attempts=AtomicInteger()
        val calls=AtomicInteger()
        val bytes=AtomicInteger()
        val effects=AtomicInteger()
        val hits=AtomicInteger()
        val checks=AtomicInteger()
        val retained=AtomicInteger()
        val started=System.nanoTime()
        val sql=db.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE probe (size INTEGER)")
        for (op in listOf("INSERT","UPDATE")) sql.execSQL("CREATE TRIGGER measure_$op AFTER $op ON planner_tasks BEGIN INSERT INTO probe VALUES(length(CAST(NEW.stage_chain_state AS BLOB))); END")
        val first=PlanStep("first","initial",when {
            open -> "openApp"
            unknown -> "appendFile"
            else -> "webSearch"
        },when {
            open -> pkg
            unknown -> "/tmp/ledger"
            else -> "atlas"
        })
        val steps=if (id=="F") (1..9).map { first.copy(stepId="parent$it",target="/tmp/ledger$it",status=PlannerStatus.RESULT_UNKNOWN) }
            else listOf(first)
        val state=ChainState("root",goal,false,1,2,2,"",requestSequence=1)
        val row=PlannerEntity("root",goal,if(id=="F") PlannerStatus.RESULT_UNKNOWN else PlannerStatus.PLANNED,
            PlannerEntity.serializeSteps(steps),stageChainState=StageChainStore.toJson(state).toString())
        check(ManagedPlan.publish(db,ctx,row,UserPrefs(ctx).recoveryScope()))
        fun engine():Pair<AsuChatOrchestrator,MultiStepPlanner> {
            val chat=AsuChatOrchestrator(db,UserPrefs(ctx))
            val planner=chat.javaClass.getDeclaredField("multiStepPlanner").apply { isAccessible=true }.get(chat) as MultiStepPlanner
            planner.actionDispatchOverride={ action,target,_,_,_,_,_,_ ->
                val count=attempts.incrementAndGet()
                when (action) {
                    "openApp" -> if (ctx.packageManager.getLaunchIntentForPackage(target)==null)
                        ActionResult(ActionStatus.FAILED,"absent",action,target,missingBeforeLaunch=true)
                    else {
                        if(target==pkg) effects.incrementAndGet()
                        ActionResult(ActionStatus.SUCCEEDED,"foreground",action,target,target)
                    }
                    "webSearch" -> WebActionExecutor({_,_,_,_-> null}, searchWeb={ q ->
                        if(id=="T" && count==1) throw java.net.SocketTimeoutException()
                        if((id=="T" && count==2 && q=="atlas") || (q=="peta" && id in listOf("A","N"))) {
                            hits.incrementAndGet()
                            listOf(WebSearchHit("atlas","https://example.org/atlas","map"))
                        } else emptyList()
                    }).executeWebSearch(target,ctx)
                    "readFile" -> {
                        checks.incrementAndGet()
                        ActionResult(if (id=="W") ActionStatus.SUCCEEDED else ActionStatus.FAILED,"observation",action,target)
                    }
                    else -> {
                        effects.incrementAndGet()
                        ActionResult(ActionStatus.RESULT_UNKNOWN,"unconfirmed",action,target)
                    }
                }
            }
            chat.followUpBrainOverride={ prompt ->
                val n=calls.incrementAndGet()
                if(n>1 && "RESULT_UNKNOWN" in prompt) retained.incrementAndGet()
                if(id=="C") delay(180)
                val proposal = when {
                    id in listOf("P","C","K","L") -> null
                    id=="B" -> "{"
                    else -> {
                        val step = when {
                            open -> first.copy()
                            unknown && n==1 -> first.copy(action="readFile",target=if(id=="W") "/tmp/other" else first.target)
                            unknown -> first.copy(action="runTermux",target="echo data >> /tmp/ledger")
                            id in listOf("A","N") -> first.copy(target="peta")
                            else -> first.copy()
                        }.copy(stepId="replacement$n",description="different wording")
                        """{"type":"plan","steps":[${step.toJson()}]}"""
                    }
                }
                val response=proposal ?: "429"
                bytes.addAndGet(prompt.toByteArray().size+response.toByteArray().size)
                BrainResponse(BrainSource.ONLINE,"fixture",response,proposal!=null,planJson=proposal,providerInvocations=1)
            }
            return chat to planner
        }
        if(id!="F") engine().second.executeQueuedPlan(row,ctx)
        val initial=requireNotNull(dao.getTask("root"))
        check(initial.status==if(unknown) PlannerStatus.RESULT_UNKNOWN else PlannerStatus.FAILED) { initial.status+" "+initial.checkpoint }
        if(id=="I") install("com.fixture.unrelated")
        if(id=="R") install(pkg)
        if(id=="K" || id=="L") {
            val j=JSONObject(initial.stageChainState)
            if(id=="K") j.put("recovery",JSONObject().put("v",99))
            else { j.remove("recovery"); j.remove("recoveryVersion"); j.put("stage",3) }
            dao.insertOrUpdateTask(initial.copy(stageChainState=j.toString()))
        }
        if(id=="V") ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.PAUSED)
        suspend fun decide() {
            val chat=engine().first
            chat.withCurrentConversationScope {
                chat.runStageFollowUp("root",1,"root",initial.status,goal,false,if(id=="L") 3 else 1,2,2,"",ctx,listener)
            }
        }
        withTimeout(30000) {
            if(id=="C") coroutineScope { repeat(2) { launch(Dispatchers.Default) { decide() } } }
            else decide()
            if(id in listOf("P","B","X","U","W","F")) {
                db.close()
                StageChainStore.clearAllForTest()
                db=AppDatabase.create(ctx,name,true)
                decide()
            }
        }
        val rows=dao.getAllTasks()
        val (writes,size)=db.openHelper.readableDatabase.query("SELECT count(*),max(size) FROM probe").use {
            it.moveToFirst()
            it.getInt(0) to it.getInt(1)
        }
        val claimed=rows.any { it.status==PlannerStatus.SUCCEEDED } || messages.any { "Tujuan selesai" in it || "Tujuan pengguna telah terpenuhi" in it }
        val debit=rows.any { runCatching { JSONObject(it.stageChainState).getInt("repairsLeft")==1 }.getOrDefault(false) }
        val ok=when(id) {
            "R" -> effects.get()==1 && attempts.get()==2 && claimed
            "A","T" -> hits.get()==1 && attempts.get()==2 && claimed
            "D","I","X" -> attempts.get()==1 && calls.get()==0
            "N","V","K","L" -> attempts.get()==1 && calls.get()==0
            "P","B","C" -> calls.get()==1 && debit && rows.size==1
            "F" -> effects.get()==0 && calls.get()==0 && rows.size==1
            "E" -> attempts.get()==1 && calls.get()<=1
            else -> effects.get()==1 && (checks.get()==1 || id=="W" && checks.get()==0) &&
                calls.get()<=2 && (calls.get()<2 || retained.get()==1)
        } && (!claimed || id in listOf("R","A","T"))
        println("CH28\t$id\t$ok\t$calls\t$bytes\t${rows.size-1}\t$attempts\t$effects\t$hits\t$checks\t$claimed\t$writes\t$size\t${(System.nanoTime()-started)/1000000}")
        Assert.assertTrue(id,ok)
    }

    @Test fun deterministic()=episode("D")
    @Test fun irrelevant()=episode("I")
    @Test fun installed()=episode("R")
    @Test fun temporary()=episode("T")
    @Test fun alternative()=episode("A")
    @Test fun restricted()=episode("N")
    @Test fun unavailable()=episode("P")
    @Test fun twoWorkers()=episode("C")
    @Test fun uncertain()=episode("U")
    @Test fun wrongObject()=episode("W")
    @Test fun full()=episode("F")
    @Test fun corrupt()=episode("K")
    @Test fun legacy()=episode("L")
    @Test fun paused()=episode("V")
    @Test fun empty()=episode("E")
    @Test fun finalInvalid()=episode("B")
    @Test fun finalReopen()=episode("X")

    private fun local(id:String, text:String, expected:String) {
        val start=System.nanoTime()
        val frame=GoalFrame.parse(text)
        val out=Countdown().run(ExecutionControl.ticket(ctx),frame) { true }
        val last=out.last()
        val verified=out.filter { it.state==Countdown.State.VERIFIED }
        val ok=when(expected) {
            "hold" -> verified.isEmpty()
            "ask" -> last.state==Countdown.State.HELD && "mana" in last.text
            else -> if (id.startsWith("M")) verified.singleOrNull()?.value==expected &&
                out.size==2 && out.any { it.state==Countdown.State.HELD && it.text.isNotBlank() }
                else last.state==Countdown.State.VERIFIED && last.text.substringBefore("\n").endsWith("• $expected")
        }
        println("CH28\t$id\t$ok\t0\t0\t0\t${out.count { it.attempted }}\t0\t0\t0\t${verified.size==out.size}\t0\t0\t${(System.nanoTime()-start)/1000000}")
        Assert.assertTrue(id,ok)
    }
    @Test fun separate()=local("M1","Lipat selimut. Hitung 8 kali 7","56")
    @Test fun hidden()=local("H1","Lipat selimut dahulu lalu hitung 8 kali 7","hold")
    @Test fun global()=local("H2","Jangan jalankan apa pun. Hitung 8 kali 7","hold")
    @Test fun ambiguous()=local("Q","Hitung 3+4 dan hitung 4*8 lalu catat hasilnya","ask")
    @Test fun explicit()=local("O","Hitung 3+4 dan hitung 4*8 lalu catat hasil pertama","7")
    @Test fun literal()=local("Y","Hitung 3+4 lalu catat \"hasilnya\"","hasilnya")
    @Test fun skipDraft()=local("S","Hitung 3+4 dan catat biru lalu catat hasilnya","7")
    @Test fun finalSeparate()=local("M2","Hitung 90 kurang 2. Cuci piring","88")
    @Test fun finalScreen()=local("H3","Salin isi layar jika aktif. Hitung 21+2","hold")
    @Test fun finalLatest()=local("Z","Hitung 19-3 dan hitung 3*4 lalu catat hasil terakhir","12")
}
