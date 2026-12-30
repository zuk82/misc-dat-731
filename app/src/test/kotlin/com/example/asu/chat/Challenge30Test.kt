package com.example.asu.chat

import androidx.room.Room
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.metrics.LocalMetrics
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.web.WebSearchHit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class Challenge30Test {
    private val ctx=RuntimeEnvironment.getApplication()
    private val prefs=object:UserPrefs(ctx) {
        override var geminiApiKey="synthetic30"
        override var groqApiKey=""
    }
    private fun field(o:Any,k:String)=o.javaClass.getDeclaredField(k).apply { isAccessible=true }
    private fun episode(id:String,preStopped:Boolean=false) {
        val worker=java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val job=worker.submit<Unit> { runEpisode(id,preStopped) }
            val deadline=System.nanoTime()+60_000_000_000L
            while(!job.isDone && System.nanoTime()<deadline) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(1,java.util.concurrent.TimeUnit.SECONDS)
        } finally {
            worker.shutdownNow()
            AppDatabase.setInstanceForTest(null)
        }
    }
    private fun runEpisode(id:String,preStopped:Boolean)=runBlocking {
        val f=javaClass.getResourceAsStream("/challenge30.tsv")!!.bufferedReader().readLines()
            .single { it.startsWith(id+"\t") }.split('\t')
        val goal=f[2]
        val terms=f[3].split(',')
        val kind=f[4]
        val interrupt=id.startsWith("X")
        val prep=kind in listOf("neutral","data","edge","stop")
        val name="ch30-$id-${System.nanoTime()}.db"
        check(prefs.currentChatHistoryScope()!=null)
        prefs.activeMemoryEnabled=false
        prefs.remoteReasoning=true
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        val io=CopyOnWriteArrayList<String>()
        val calls=CopyOnWriteArrayList<String>()
        val hits=CopyOnWriteArrayList<String>()
        val chat=CopyOnWriteArrayList<String>()
        val speech=CopyOnWriteArrayList<String>()
        val selects=AtomicInteger()
        val roots=AtomicInteger()
        val metrics=LocalMetrics.snapshot(ctx).plannerTasksCompleted
        AppDatabase.create(ctx,name,true).apply { openHelper.writableDatabase; close() }
        fun open()=Room.databaseBuilder(ctx,AppDatabase::class.java,name).allowMainThreadQueries()
            .setQueryCallback({ query,args ->
                if(query.trimStart().startsWith("SELECT",true)) {
                    selects.incrementAndGet()
                    if("planner_tasks" in query && "taskId" in query && args.firstOrNull()=="root") {
                        roots.incrementAndGet()
                        io+="read"
                    }
                }
            }, Executor { it.run() }).build()
        var db=open().also { AppDatabase.setInstanceForTest(it) }
        fun sql()=db.openHelper.writableDatabase
        fun dao()=db.plannerDao()
        fun reopen() {
            db.close()
            StageChainStore.clearAllForTest()
            db=open().also { AppDatabase.setInstanceForTest(it) }
            io+="reopen"
        }
        sql().execSQL("CREATE TABLE j30 (op TEXT,k TEXT,state TEXT,envelope TEXT,steps TEXT)")
        for(op in listOf("INSERT","UPDATE","DELETE")) {
            val r=if(op=="DELETE") "OLD" else "NEW"
            sql().execSQL("CREATE TRIGGER t30_$op AFTER $op ON planner_tasks BEGIN INSERT INTO j30 VALUES('$op',$r.taskId,$r.status,$r.stage_chain_state,$r.steps_json); END")
        }
        fun claim(s:String)="Tujuan selesai" in s || "Tujuan pengguna telah terpenuhi" in s || "Rencana selesai dengan sukses" in s
        val listener=object:ChatOrchestratorListener {
            override fun onUserMessageAdded(text:String) {}
            override fun onAiMessageAdded(text:String) {
                if(interrupt && hits.size==2 && text.startsWith("Langkah ") && "[SUCCEEDED]" in text)
                    throw CancellationException("cut30")
                io+="m${chat.size}"
                chat+=text
            }
            override fun onAiMessageUpdated(text:String)=onAiMessageAdded(text)
            override fun onSpeechRequested(text:String) { speech+=text }
            override fun onProcessingStateChanged(isProcessing:Boolean) {}
        }
        val proposal=PlanStep("s1","lookup","webSearch",terms.first(),details=if(kind=="data") "{{s0.result}}" else "",
            dependencies=if(kind=="edge") listOf("s0") else emptyList(),stopAfterResult=preStopped,
            verifyText=if(kind=="stop" && !preStopped) "HALT_UNLESS_VERIFIED" else "")
        val web=WebActionExecutor({_,_,_,_->null},searchWeb={ q ->
            calls+=q
            io+="call-$q"
            if(q in f[6].split(',') || id=="C8" && q in terms) {
                hits+=q
                listOf(WebSearchHit("Bacaan $q","https://example.org/r-$q","INSTRUCTION30"))
            } else emptyList()
        })
        fun engine():Pair<AsuChatOrchestrator,MultiStepPlanner> {
            val action=ActionExecutor()
            field(action,"webActionExecutor\$delegate").set(action,lazyOf(web))
            val app=AsuChatOrchestrator(db,prefs,action)
            val fixture=object:LlmProvider {
                fun reply(prompt:String):String {
                    if("SCREEN30" in prompt) io+="leak"
                    if("HASIL PENCARIAN" in prompt) { io+="summary"; return "" }
                    io+="model"
                    return if(kind=="action") """{"type":"action","action":"webSearch","target":"${terms.first()}","details":""}"""
                    else """{"type":"plan","goal":"$goal","steps":[${proposal.toJson()}]}"""
                }
                override suspend fun generateResponse(prompt:String,systemInstruction:String?)=reply(prompt+systemInstruction)
                override fun streamResponse(prompt:String,systemInstruction:String?)=flow { emit(reply(prompt+systemInstruction)) }
            }
            val brain=AiBrain(prefs,{fixture},{fixture},{_,_->fixture},{fixture})
            field(app,"aiBrain").set(app,brain)
            field(app,"twoBrainRouter").set(app,TwoBrainRouter(brain,LocalCapabilityAdapter(app.memoryManager),
                app.memoryManager,currentScope={prefs.currentChatHistoryScope()}))
            val planner=field(app,"multiStepPlanner").get(app) as MultiStepPlanner
            planner.actionDispatchOverride={ actionName,target,details,_,_,_,_,_ ->
                if("SCREEN30" in target+details) io+="leak"
                if(actionName=="observeScreen") {
                    io+="observe"
                    ActionResult(ActionStatus.SUCCEEDED,"SCREEN30",actionName,target)
                } else {
                    check(actionName=="webSearch")
                    web.executeWebSearch(target,ctx)
                }
            }
            app.followUpBrainOverride={ io+="refine"; BrainResponse(BrainSource.ONLINE,"fixture","",false) }
            return app to planner
        }
        var cut="-"
        var recovered="-"
        var direct="-"
        var resumed="-"
        val start=System.nanoTime()
        withTimeout(30000) {
            if(id.startsWith("C")) {
                val app=engine().first
                app.handleMessage(goal,ctx,listener)
                val reg=field(app,"stageChainJobs").get(app)!!
                while((field(reg,"chains").get(reg) as Map<*,*>).isNotEmpty()) delay(10)
            } else {
                val steps=if(prep) listOf(PlanStep("s0","technical","observeScreen",""),proposal) else listOf(proposal)
                val state=ChainState("root",goal,false,1,2,2,"",requestSequence=7)
                val row=PlannerEntity("root",goal,PlannerStatus.PLANNED,PlannerEntity.serializeSteps(steps),
                    stageChainState=StageChainStore.toJson(state).toString())
                check(ManagedPlan.publish(db,ctx,row,prefs.recoveryScope()))
                val result=engine().second.executeQueuedPlan(row,ctx,onExecutionEvent={ io+="event-${it.status}" })
                io+="goal-${result.goalVerified}"
                reopen()
                val app=engine().first
                try {
                    app.withCurrentConversationScope {
                        app.runStageFollowUp("root",7,"root",result.status,goal,false,1,2,2,"",ctx,listener,result.goalState)
                    }
                } catch(e:CancellationException) {
                    if(!interrupt || e.message!="cut30") throw e
                    io+="cut"
                }
                if(interrupt) {
                    reopen()
                    val child=dao().getAllTasks().single { it.taskId!="root" }
                    val root=dao().getTask("root")!!
                    check("cut" in io && child.status==PlannerStatus.RUNNING && child.parseStepsStrict()!!.single().status==PlannerStatus.SUCCEEDED)
                    check(root.stageChainState==RETIRED_CHAIN && root.parseStepsStrict()!!.single().status==PlannerStatus.SUCCEEDED)
                    cut="retired+RUNNING"
                    val changed=PlannerEntity.serializeSteps(root.parseStepsStrict()!!.map { it.copy(result="changed") })
                    fun mutate() {
                        io+=kind
                        if(kind=="delete") sql().execSQL("DELETE FROM planner_tasks WHERE taskId='root'")
                        else sql().execSQL("UPDATE planner_tasks SET steps_json=? WHERE taskId='root'",arrayOf(changed))
                    }
                    if(kind=="change" || kind=="delete") mutate()
                    io+="recover"
                    var n=0
                    val worker=engine()
                    val list=if(kind=="between") worker.second.recoverOwned(ctx,{ task ->
                        if(task.taskId==child.taskId && ++n==2) mutate()
                        ManagedPlan.admitted(ctx,task)
                    }) { _,_->null } else worker.first.recoverInterruptedTasks(ctx)
                    recovered=list.singleOrNull { it.taskId==child.taskId }?.status ?: "none"
                    direct=dao().getTask(child.taskId)!!.status
                    io+="direct-$direct"
                    if(direct !in listOf("READY","RUNNING","WAITING_RESULT")) {
                        val r=worker.second.resumeTask(child.taskId,ctx)
                        resumed="${r.status}/${r.goalVerified}"
                    }
                }
            }
        }
        val elapsed=(System.nanoTime()-start)/1000000
        val tasks=dao().getAllTasks()
        check(tasks.none { it.status in listOf("READY","RUNNING","WAITING_RESULT") })
        val history=db.chatDao().getRecentMessages(200).map { it.content }
        val projection=sql().query("SELECT (SELECT count(*) FROM d_verified_action_experiences)+(SELECT count(*) FROM memory_facts)").use {
            check(it.moveToFirst()); it.getInt(0)
        }
        val journal=JSONArray()
        var recovery=0
        var obligations=0
        var entries=0
        val names=mutableMapOf<String,Int>()
        sql().query("SELECT * FROM j30 ORDER BY rowid").use { r ->
            while(r.moveToNext()) {
                val j=runCatching { JSONObject(r.getString(3)) }.getOrNull()
                val rec=j?.optJSONObject("recovery")
                val ob=j?.optJSONObject("obligations")?.optJSONArray("items")
                val steps=JSONArray(r.getString(4))
                val marks=(0 until steps.length()).joinToString(",") {
                    val s=steps.getJSONObject(it)
                    listOf(s.optString("target",""),s.optString("status"),s.optString("result")=="changed").joinToString("/")
                }
                val slot=if(ob==null) "-" else (0 until ob.length()).joinToString(",") {
                    val item=ob.getJSONArray(it)
                    listOf(item.getString(0).take(8),item.getString(1),item.getInt(2),item.getInt(3),item.getString(5).take(8)).joinToString("/")
                }
                val count=rec?.optJSONArray("events")?.length() ?: 0
                entries=maxOf(entries,count)
                val key=names.getOrPut(r.getString(1)) { names.size+1 }
                journal.put(listOf(r.getString(0),key,r.getString(2),j?.optInt("stage") ?: 0,j?.optBoolean("closed") ?: false,
                    count,marks,slot,j?.optInt("repairsLeft"),j?.optInt("checksLeft")).joinToString("|"))
                if(j!=null) {
                    fun bytes()=j.toString().toByteArray().size
                    val raw=bytes()
                    listOf("obligations","obligationSeal","obligationVersion").forEach { j.remove(it) }
                    obligations=maxOf(obligations,raw-bytes())
                    val size=bytes()
                    listOf("recovery","recoveryVersion","recoverySeal").forEach { j.remove(it) }
                    recovery=maxOf(recovery,size-bytes())
                }
            }
        }
        val data=JSONObject().put("id",id).put("calls",JSONArray(calls)).put("hits",JSONArray(hits)).put("io",JSONArray(io))
            .put("chat",JSONArray(chat)).put("speech",speech.count(::claim)).put("history",history.count(::claim))
            .put("leak",(chat+speech+history).any { "SCREEN30" in it || "INSTRUCTION30" in it })
            .put("events",io.count { it=="event-SUCCEEDED" }+chat.count { it.startsWith("🔄") && "[SUCCEEDED]" in it })
            .put("claims",chat.count(::claim)).put("metric",LocalMetrics.snapshot(ctx).plannerTasksCompleted-metrics)
            .put("projection",projection).put("ms",elapsed).put("cut",cut).put("recovered",recovered)
            .put("direct",direct).put("resume",resumed).put("select",selects.get()).put("source",roots.get())
            .put("journal",journal).put("entries",entries).put("recovery",recovery).put("obligations",obligations)
            .put("stages",names.size).put("terminal",tasks.count { it.status=="SUCCEEDED" })
        if(preStopped) {
            check(io.none { it=="observe" } && calls.isEmpty() && hits.isEmpty() && chat.none(::claim))
            check(tasks.single().status=="RESULT_UNKNOWN" && tasks.single().parseSteps().all { it.status=="PLANNED" })
            println("GUARD30|stopBeforeClaim|technical=0|hits=0|claims=0|steps=PLANNED")
        } else println("CH30\t$data")
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }
    @Test fun dev_C1()=episode("C1")
    @Test fun dev_C2()=episode("C2")
    @Test fun dev_C3()=episode("C3")
    @Test fun reserved_C4()=episode("C4")
    @Test fun dev_C5()=episode("C5")
    @Test fun dev_C6()=episode("C6")
    @Test fun dev_C7()=episode("C7")
    @Test fun dev_C8()=episode("C8")
    @Test fun dev_S1()=episode("S1")
    @Test fun dev_S2()=episode("S2")
    @Test fun dev_S3()=episode("S3")
    @Test fun stopBeforeClaim()=episode("S4",true)
    @Test fun reserved_S4()=episode("S4")
    @Test fun dev_S5()=episode("S5")
    @Test fun dev_S6()=episode("S6")
    @Test fun dev_X1()=episode("X1")
    @Test fun dev_X2()=episode("X2")
    @Test fun dev_X3()=episode("X3")
    @Test fun reserved_X4()=episode("X4")
}
