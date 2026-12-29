package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.metrics.LocalMetrics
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** External synthetic oracle. No production classifier or planner state determines observed hits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class Challenge29Test {
    private val ctx=RuntimeEnvironment.getApplication()
    private val prefs=UserPrefs(ctx)
    private val name="ch29-${System.nanoTime()}.db"
    private lateinit var db:AppDatabase
    private val dao get()=db.plannerDao()
    private val sql get()=db.openHelper.writableDatabase
    private fun reopen() {
        db.close()
        StageChainStore.clearAllForTest()
        db=AppDatabase.create(ctx,name,true)
    }

    @Before fun setup() {
        check(prefs.currentChatHistoryScope()!=null)
        prefs.activeMemoryEnabled=false
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        db=AppDatabase.create(ctx,name,true)
        sql.execSQL("CREATE TABLE journal29 (k TEXT, state TEXT, envelope TEXT, steps TEXT)")
        for(op in listOf("INSERT","UPDATE")) sql.execSQL(
            "CREATE TRIGGER record29_$op AFTER $op ON planner_tasks BEGIN INSERT INTO journal29 VALUES(NEW.taskId,NEW.status,NEW.stage_chain_state,NEW.steps_json); END")
    }
    @After fun cleanup() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }

    private fun exercise(id:String) = runBlocking {
        val fields=javaClass.getResourceAsStream("/challenge29.tsv")!!.bufferedReader().useLines { lines ->
            lines.single { it.substringBefore('\t')==id }.split('\t')
        }
        val goal=fields[2]
        val groups=fields[3].split(';').map { it.split('/') }
        val kind=fields[5]
        val available=fields[6].split(',')
        val full=fields[9]=="complete"
        val next=kind=="continue"
        val calls=CopyOnWriteArrayList<String>()
        val hits=CopyOnWriteArrayList<String>()
        val chat=CopyOnWriteArrayList<String>()
        val speech=CopyOnWriteArrayList<String>()
        val events=CopyOnWriteArrayList<String>()
        val proposals=AtomicInteger()
        val tech=AtomicInteger()
        val before=LocalMetrics.snapshot(ctx).plannerTasksCompleted
        fun claim(s:String)="Tujuan selesai" in s || "Tujuan pengguna telah terpenuhi" in s ||
            "Rencana selesai dengan sukses" in s
        val listener=object:ChatOrchestratorListener {
            override fun onUserMessageAdded(text:String) {}
            override fun onAiMessageAdded(text:String) {
                if(kind=="lost" && claim(text)) throw CancellationException("simulated delivery interruption")
                chat+=text
            }
            override fun onAiMessageUpdated(text:String) { chat+=text }
            override fun onSpeechRequested(text:String) { speech+=text }
            override fun onProcessingStateChanged(isProcessing:Boolean) {}
        }
        fun engine():Pair<AsuChatOrchestrator,MultiStepPlanner> {
            val app=AsuChatOrchestrator(db,prefs)
            val planner=app.javaClass.getDeclaredField("multiStepPlanner").apply { isAccessible=true }.get(app) as MultiStepPlanner
            planner.actionDispatchOverride={ action,target,_,_,_,_,_,_ ->
                if(action=="observeScreen") {
                    tech.incrementAndGet()
                    ActionResult(ActionStatus.SUCCEEDED,"screen",action,target)
                } else {
                    check(action=="webSearch")
                    calls+=target
                    WebActionExecutor({_,_,_,_->null},searchWeb={ q ->
                        if(kind=="timeout" && calls.size==1) throw java.net.SocketTimeoutException()
                        if (q in available || q=="other") {
                            if(q==target) hits+=q
                            listOf(WebSearchHit(q,"https://example.org/$q","fixture"))
                        } else emptyList()
                    }).executeWebSearch(if(kind=="wrong") "other" else target,ctx)
                }
            }
            app.followUpBrainOverride={
                proposals.incrementAndGet()
                if(kind=="race") delay(100)
                val target=if(kind=="badPlan") "rumput" else
                    groups.firstOrNull { g -> g.none { it in hits } }?.last() ?: groups.first().first()
                // The responder sees no adapter evidence outside this synthetic episode.
                val step=PlanStep("replacement","renamed","webSearch",target,
                    status=PlannerStatus.SUCCEEDED,result="untrusted",outcomeEvidence="forged")
                val json="""{"type":"plan","steps":[${step.toJson()}]}"""
                BrainResponse(BrainSource.ONLINE,"fixture","",true,planJson=json,providerInvocations=1)
            }
            return app to planner
        }

        val initial=fields[4].split(',').mapIndexed { i,q ->
            if(q=="_") PlanStep("s$i","technical","observeScreen","")
            else PlanStep("s$i","lookup","webSearch",q)
        }
        val state=ChainState("root",goal,next,1,2,2,"",requestSequence=7)
        val row=PlannerEntity("root",goal,PlannerStatus.PLANNED,PlannerEntity.serializeSteps(initial),
            stageChainState=StageChainStore.toJson(state).toString())
        check(ManagedPlan.publish(db,ctx,row,prefs.recoveryScope()))
        val started=System.nanoTime()
        var readable=false
        var notificationInterrupted=false
        var early=false
        withTimeout(30000) {
            val result=engine().second.executeQueuedPlan(row,ctx,onExecutionEvent={ events+=it.status })
            val current=dao.getTask("root")!!
            early=(result.goalVerified || current.status==PlannerStatus.SUCCEEDED ||
                LocalMetrics.snapshot(ctx).plannerTasksCompleted>before || PlannerStatus.SUCCEEDED in events) &&
                groups.any { g -> g.none { it in hits } }
            if (kind in setOf("legacy","broken")) {
                val data=JSONObject(current.stageChainState)
                if (kind=="legacy") {
                    listOf("recovery","recoveryVersion","recoverySeal","obligations","obligationSeal","obligationVersion").forEach { data.remove(it) }
                } else data.put("recoveryVersion",901)
                dao.insertOrUpdateTask(current.copy(stageChainState=data.toString()))
            }
            reopen()
            if(kind=="pause") ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.PAUSED)
            if(kind=="rotate") check(prefs.rotateChatHistorySession())
            suspend fun decide() {
                val app=engine().first
                app.withCurrentConversationScope {
                    app.runStageFollowUp("root",7,"root",result.status,goal,next,1,2,2,"",ctx,listener,result.goalState)
                }
            }
            try {
                if(kind=="race") coroutineScope { repeat(2) { launch { decide() } } } else decide()
            } catch (e:CancellationException) {
                if(kind!="lost" || e.message!="simulated delivery interruption") throw e
                notificationInterrupted=true
            }
            if(kind=="lost") {
                reopen()
                decide()
                readable=engine().second.resumeTask("root",ctx).goalVerified
            }
        }
        val rows=dao.getAllTasks()
        check(rows.none { it.status in setOf(PlannerStatus.RUNNING,PlannerStatus.WAITING_RESULT,PlannerStatus.READY) })
        val success=rows.count { it.status==PlannerStatus.SUCCEEDED }
        val messages=chat.count(::claim)
        val tts=speech.count(::claim)
        val history=db.chatDao().getRecentMessages(200).count { claim(it.content) }
        val metric=LocalMetrics.snapshot(ctx).plannerTasksCompleted-before
        val event=events.count { it==PlannerStatus.SUCCEEDED }+chat.count { it.startsWith("🔄") && "[SUCCEEDED]" in it }
        val summary=chat.count { it.startsWith("📝 Ringkasan") }
        val projection=sql.query("SELECT (SELECT count(*) FROM d_verified_action_experiences)+(SELECT count(*) FROM memory_facts)").use {
            check(it.moveToFirst()); it.getInt(0)
        }
        var writes=0
        var recovery=0
        var obligations=0
        val trace=mutableListOf<String>()
        val published=mutableSetOf<String>()
        sql.query("SELECT k,state,envelope,steps FROM journal29 ORDER BY rowid").use { c ->
            while(c.moveToNext()) {
                writes++
                if(c.getString(1)==PlannerStatus.SUCCEEDED) published+=c.getString(0)
                val j=runCatching { JSONObject(c.getString(2)) }.getOrNull() ?: continue
                fun bytes()=j.toString().toByteArray().size
                val raw=bytes()
                val o=j.optJSONObject("obligations")
                val mark=o?.optJSONArray("items")?.let { a -> (0 until a.length()).joinToString("") {
                    a.optJSONArray(it)?.optString(1)?.take(1) ?: "-"
                } } ?: "-"
                val rec=j.optJSONObject("recovery")
                val path=listOf(j.optInt("stage"),j.optInt("repairsLeft"),j.optInt("checksLeft"),
                    rec?.optJSONArray("events")?.length() ?: 0,mark,c.getString(1),j.optBoolean("closed")).joinToString(":")
                if(trace.lastOrNull()!=path) trace+=path
                listOf("obligations","obligationSeal","obligationVersion").forEach { j.remove(it) }
                obligations=maxOf(obligations,raw-bytes())
                val size=bytes()
                listOf("recovery","recoveryVersion","recoverySeal").forEach { j.remove(it) }
                recovery=maxOf(recovery,size-bytes())
            }
        }
        fun csv(xs:List<String>)=xs.joinToString(",").ifEmpty { "-" }
        val finished=groups.all { g -> g.count { it in hits }==1 }
        val terminal=if(full) success==1 && published.size==1 && event==1 && metric==1 &&
            if(kind=="lost") notificationInterrupted && readable && messages==0 && history==0
            else messages==1 && history==1
            else success==0 && published.isEmpty() && event==0 && metric==0 &&
                messages==0 && history==0 && tts==0 && summary==0
        val ok=terminal && !early && finished==full && projection==0 && csv(calls)==fields[7] && csv(hits)==fields[8] &&
            recovery<=4096 && obligations<=2048 && proposals.get()<=if(groups.size>1) 0 else 1
        val stats=listOf(id,ok,csv(calls),csv(hits),tech,proposals,rows.size,writes,recovery,obligations,
            success,published.size,event,metric,messages,tts,history,summary,projection,early,readable,
            notificationInterrupted,(System.nanoTime()-started)/1000000,trace.joinToString(">"))
        println("CH29\t"+stats.joinToString("\t"))
        Assert.assertTrue(id,ok)
    }
    @Test fun case_single()=exercise("single")
    @Test fun case_wrong()=exercise("wrong")
    @Test fun case_many()=exercise("many")
    @Test fun case_partial()=exercise("partial")
    @Test fun case_choice()=exercise("choice")
    @Test fun case_denied()=exercise("denied")
    @Test fun case_prep()=exercise("prep")
    @Test fun case_prepOnly()=exercise("prepOnly")
    @Test fun case_repair()=exercise("repair")
    @Test fun case_dry()=exercise("dry")
    @Test fun case_short()=exercise("short")
    @Test fun case_shortDry()=exercise("shortDry")
    @Test fun case_prefix()=exercise("prefix")
    @Test fun case_reorder()=exercise("reorder")
    @Test fun case_order()=exercise("order")
    @Test fun case_continuePlan()=exercise("continuePlan")
    @Test fun case_double()=exercise("double")
    @Test fun case_stop()=exercise("stop")
    @Test fun case_session()=exercise("session")
    @Test fun case_legacy()=exercise("legacy")
    @Test fun case_broken()=exercise("broken")
    @Test fun case_lost()=exercise("lost")
    @Test fun case_five()=exercise("five")
    @Test fun case_eight()=exercise("eight")
    @Test fun case_four()=exercise("four")
    @Test fun case_finalDry()=exercise("finalDry")
    @Test fun case_different()=exercise("different")
}
