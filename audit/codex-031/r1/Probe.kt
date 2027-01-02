package com.example.asu.chat

import android.os.Looper
import android.os.StrictMode
import androidx.room.Room
import com.example.asu.ExecutionControl
import com.example.asu.core.AsuMode
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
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
import java.io.File
import java.util.concurrent.*
import kotlinx.coroutines.CancellationException

internal object Recorder31 {
    @Volatile var sink: ((String,Long)->Unit)? = null
    @Volatile var slow=false
    fun note(k:String) { sink?.invoke(k,0L) }
    inline fun <T> read(op:String, f:()->T):T {
        val start=System.nanoTime()
        try {
            if(slow && (op=="file.readText()" || op=="scope")) Thread.sleep(5)
            return f()
        } finally { sink?.invoke(op,System.nanoTime()-start) }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class Probe31 {
    private val ctx = RuntimeEnvironment.getApplication()
    private fun field(o:Any,k:String) = o.javaClass.getDeclaredField(k).apply { isAccessible=true }
    private val output=File(System.getenv("R1_OUT")!!)
    private val events=ConcurrentLinkedQueue<JSONArray>()
    private var start=0L
    private var phase="send"
    private fun main()=Looper.myLooper()==Looper.getMainLooper()
    private fun event(k:String,vararg args:Any?) {
        events.add(JSONArray(listOf((System.nanoTime()-start)/1000,k,phase,main(),Thread.currentThread().id)+args))
    }
    private val prefs=object:UserPrefs(ctx) {
        override var geminiApiKey="mock-r1"
        override var groqApiKey=""
    }
    private var mode=""
    private lateinit var db:AppDatabase
    private lateinit var name:String
    private fun reopen() {
        db=Room.databaseBuilder(ctx,AppDatabase::class.java,name).setQueryCallback({q,_->
            val op=q.trimStart().substringBefore(" ").uppercase()
            if(op in setOf("SELECT","INSERT","UPDATE","DELETE","REPLACE")) event("sql",op)
        },Executor { it.run() }).build()
        AppDatabase.setInstanceForTest(db)
    }
    private fun close() { AppDatabase.setInstanceForTest(null); db.close() }
    private fun reset(cold:Boolean) {
        val state=ExecutionControl.state(ctx)
        if(state!=ExecutionControl.State.ACTIVE) ExecutionControl.change(ctx,state,ExecutionControl.State.ACTIVE)
        check(prefs.setChatHistoryContextPermission(true))
        checkNotNull(prefs.currentChatHistoryScope())
        prefs.activeMemoryEnabled=false
        prefs.clearProviderLimits()
        prefs.remoteReasoning=mode!="off"
        if(cold || !File(ctx.noBackupFilesDir,"dispatch-revision").isFile) {
            ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.PAUSED)
            ExecutionControl.change(ctx,ExecutionControl.State.PAUSED,ExecutionControl.State.ACTIVE)
        }
        check(ModeStore(ctx).set(AsuMode.ON))
        check(ExecutionControl.state(ctx)==ExecutionControl.State.ACTIVE)
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        name="synthetic-"+System.nanoTime()+".db"
        AppDatabase.create(ctx,name,true).apply { openHelper.writableDatabase; close() }
        reopen()
        if(!cold) db.openHelper.writableDatabase
    }
    private fun chat():AsuChatOrchestrator {
        val action=ActionExecutor()
        val adapter=field(action,"webActionExecutor\$delegate").get(action) as Lazy<*>
        val web=adapter.value!!
        val lookup:(String)->List<WebSearchHit> = { q ->
            event("web",q)
            if(mode=="empty" || q=="nilam") emptyList()
            else listOf(WebSearchHit("title","https://example.org/r-"+q.replace(" ","-"),"snippet"))
        }
        field(web,"searchWeb").set(web,lookup)
        val app=AsuChatOrchestrator(db,prefs,action)
        val provider=object:LlmProvider {
            override suspend fun generateResponse(prompt:String,systemInstruction:String?):String {
                event("model","gemini",prompt,systemInstruction.orEmpty())
                if(mode=="down") throw LlmException("offline")
                if(mode=="full" || mode=="partial") {
                    val terms=if(mode=="full") listOf("kenari") else listOf("kenari","nilam")
                    val goal="Cari "+terms.joinToString(" lalu cari ")
                    return """{"type":"plan","goal":"$goal","steps":[${terms.joinToString { PlanStep(it,"find","webSearch",it).toJson().toString() }}]}"""
                }
                return JSONObject().put("type","action").put("action","webSearch")
                    .put("target",prompt.trim().substringAfter(" ").trimEnd('.')).put("details","").toString()
            }
            override fun streamResponse(prompt:String,systemInstruction:String?)=flow {
                emit(generateResponse(prompt,systemInstruction))
            }
        }
        val brain=AiBrain(prefs,{provider},{provider},{_,_->provider},{provider})
        field(app,"aiBrain").set(app,brain)
        field(app,"twoBrainRouter").set(app,TwoBrainRouter(brain,LocalCapabilityAdapter(app.memoryManager),
            app.memoryManager,currentScope={prefs.currentChatHistoryScope()}))
        val planner=field(app,"multiStepPlanner").get(app) as MultiStepPlanner
        planner.actionDispatchOverride={ a,target,c,details,task,step,risk,callback ->
            event("adapter",a,target,details,risk)
            check(a=="webSearch")
            if(mode=="uncertain") ActionResult(ActionStatus.RESULT_UNKNOWN,"I/O belum pasti",a,target)
            else action.executeActionAfterScreenGuard(a,target,c,details,task,step,risk,callback)
        }
        app.countdown.observer=object:LocalObserver {
            override fun frame(frame:GoalFrame) {
                frame.graph.forEach { n -> event("node",n.id,n.task.op.name,n.span.first,n.span.last+1,
                    n.task.value,n.dataSource,n.effectSource,frame.planOnly,n.task.denied) }
            }
            override fun event(event:GoalEvent) { event("local",event.phase.name,event.position,
                event.op.name,event.state?.name,event.reason?.name,event.effects,event.edges.joinToString()) }
            override fun history()=event("historyRead")
            override fun timer(minutes:Int)=event("effect","timer")
            override fun media(level:Int)=event("effect","media")
            override fun battery(method:String)=event("effect","battery")
            override fun scheduled(local:String,delay:Long)=event("effect","schedule")
        }
        return app
    }
    private suspend fun settled(app:AsuChatOrchestrator) {
        val reg=field(app,"stageChainJobs").get(app)!!
        val chains=field(reg,"chains").get(reg) as Map<*,*>
        withTimeout(15000) { while(chains.isNotEmpty()) delay(2) }
    }
    private lateinit var turn:Job
    private var late:(()->String?)?=null
    private var disturbed=false
    private fun disturb() {
        if (disturbed || mode !in listOf("pause","rotate","mode","regrant","history","marker","damaged","stop","cancel","voice")) return
        disturbed=true
        event("inject",mode)
        // Test-only barrier. Do not attribute this synchronous injected writer to delivery.
        val old=phase
        phase="writer"
        when(mode) {
            "pause","voice"->ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.PAUSED)
            "stop"->ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.STOPPED)
            "rotate"->check(prefs.rotateChatHistorySession())
            "mode"->check(ModeStore(ctx).set(AsuMode.OFF))
            "regrant"->{ prefs.remoteReasoning=false; prefs.remoteReasoning=true }
            "history"->check(prefs.setChatHistoryContextPermission(false))
            "marker"->File(ctx.noBackupFilesDir,"dispatch-changing").writeText("interrupted")
            "damaged"->File(ctx.noBackupFilesDir,"dispatch-revision").writeText("corrupt")
            "cancel"->turn.cancel()
        }
        event("after",ExecutionControl.state(ctx).name)
        phase=old
    }
    private val listener=object:ChatOrchestratorListener {
            // GAP_CALLBACK
            override fun onUserMessageAdded(text:String) {
                event("user",text)
                if(!hasLocal && mode!="voice") disturb()
            }
            override fun onAiMessageAdded(text:String) {
                event("chat",text)
                if(mode=="voice") disturb()
            }
            override fun onAiMessageUpdated(text:String)=event("update",text)
            override fun onSpeechRequested(text:String)=event("tts",text)
            override fun onProcessingStateChanged(isProcessing:Boolean)=event("processing",isProcessing)
            override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                val text=take() ?: return false
                check(take()==null)
                if(speech) onSpeechRequested(text) else onAiMessageAdded(text)
                return !ambiguous
            }
    }
    private val hasLocal=ChatOrchestratorListener::class.java.methods.any { it.name=="onLocalReady" }
    private var ambiguous=false
    private suspend fun send(app:AsuChatOrchestrator,text:String,lane:String)=coroutineScope {
        event("turn",text)
        turn=launch(if(lane=="main") Dispatchers.Main else Dispatchers.Default,start=CoroutineStart.LAZY) {
            event("entry")
            app.handleMessage(text,ctx,listener)
        }
        turn.start()
        turn.join()
        settled(app)
        late?.let { event("late",it()) }
        event("settled",turn.isCancelled)
    }
    private suspend fun episode(r:JSONObject) {
        val id=r.getString("id")
        mode=r.getString("mode")
        disturbed=false
        late=null
        reset(r.optString("group")=="cold")
        val app=chat()
        start=System.nanoTime()
        events.clear()
        phase="send"
        Recorder31.slow=mode=="slow"
        Recorder31.sink={k,n->event("io",k,n)}
        try {
            if(id.startsWith("P3")) resume(app,r) else {
                val lane=r.getString("lane")
                send(app,r.getString("input"),lane)
                if(r.getString("answer")!="") send(app,r.getString("answer"),lane)
            }
            phase="readback"
            close()
            reopen()
            val history=db.chatDao().getRecentMessages(100).map { listOf(it.role,it.content,it.promptEligible) }
            val result=JSONObject().put("id",id).put("sha",System.getenv("R1_SHA"))
                .put("pid",java.lang.management.ManagementFactory.getRuntimeMXBean().name.substringBefore("@"))
                .put("events",JSONArray(events.toList())).put("history",JSONArray(history))
            output.appendText("$result\n")
        } finally {
            Recorder31.sink=null
            Recorder31.slow=false
            close()
            ctx.deleteDatabase(name)
        }
    }
    private fun pump(rows:List<JSONObject>) {
        val worker=Executors.newSingleThreadExecutor()
        val old=StrictMode.getThreadPolicy()
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
            .penaltyListener(Executor{it.run()}) { event("strict",it.javaClass.simpleName) }.build())
        try {
            for((index,row) in rows.withIndex()) {
                val task=worker.submit<Unit> {
                    System.getenv("R1_SYNC")?.let { base->
                        val arm=System.getenv("R1_ARM").toInt()
                        val pos=2*index+(arm xor (index%2))
                        val deadline=System.nanoTime()+120_000_000_000L
                        while(pos>0 && !File(base,(pos-1).toString()).exists()) {
                            check(System.nanoTime()<deadline)
                            Thread.sleep(2)
                        }
                        runBlocking { episode(row) }
                        check(File(base,pos.toString()).createNewFile())
                    } ?: runBlocking { episode(row) }
                }
                val deadline=System.nanoTime()+150_000_000_000L
                while(!task.isDone && System.nanoTime()<deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    Thread.sleep(1)
                }
                try { task.get(1,TimeUnit.SECONDS) }
                catch(e:Exception) { throw AssertionError(row.getString("id"),e) }
            }
        } finally {
            StrictMode.setThreadPolicy(old)
            worker.shutdownNow()
        }
    }
    @Test fun bank()=pump(File(System.getenv("R1_CASES")!!).readLines().map(::JSONObject))
    @Test fun startup()=pump(buildList {
        for(shape in listOf("full","partial")) for(history in listOf(false,true))
            for(who in listOf("active","noop","rotate","ambiguous","claimed","race")) {
                add(JSONObject().put("id","P3-$shape-$history-$who").put("mode",shape)
                    .put("history",history).put("who",who))
            }
    })

    private class Cut: CancellationException("cut at claim")
    private suspend fun resume(app:AsuChatOrchestrator,r:JSONObject) {
        val who=r.getString("who")
        val history=r.getBoolean("history")
        val raw=db.plannerDao()
        val watch=object:PlannerDao by raw {
            override suspend fun commitSearch(expected:PlannerEntity,next:PlannerEntity):Int {
                event("cut","full",expected.status)
                if(who=="claimed") event("committed",raw.commitSearch(expected,next))
                throw Cut()
            }
            override suspend fun compareAndSet(expected:PlannerEntity,next:PlannerEntity):Int {
                if("partialOffered" in next.stageChainState && "partialOffered" !in expected.stageChainState) {
                    event("cut","partial",expected.status)
                    if(who=="claimed") event("committed",raw.compareAndSet(expected,next))
                    throw Cut()
                }
                return raw.compareAndSet(expected,next)
            }
        }
        field(app,"plannerDao").set(app,watch)
        field(app,"stageChainCheckpoints").set(app,StageChainCheckpointRepository(watch))
        if(!history) check(prefs.setChatHistoryContextPermission(false))
        val goal=if(mode=="full") "Cari kenari" else "Cari kenari lalu cari nilam"
        val owner=checkNotNull(prefs.recoveryScope())
        val ticket=ExecutionControl.ticket(ctx)
        try { app.handleMessage(goal,ctx,listener) } catch(_:Cut) { event("interrupted") }
        if(events.none { it.getString(1)=="cut" }) {
            event("fixture","no Chat claim")
            if(raw.getAllTasks().isNotEmpty()) return
            val state=ChainState("r1-a",goal,false,1,0,0,"",requestSequence=23)
            val terms=if(mode=="full") listOf("kenari") else listOf("kenari","nilam")
            val task=PlannerEntity(state.taskId,goal,PlannerStatus.PLANNED,
                PlannerEntity.serializeSteps(terms.map { PlanStep(it,"find","webSearch",it) }),
                stageChainState=StageChainStore.toJson(state).toString())
            check(ManagedPlan.publish(db,ctx,task,owner))
            val engine=field(app,"multiStepPlanner").get(app) as MultiStepPlanner
            val result=engine.executeQueuedPlan(task,ctx,onExecutionEvent={event("execution",it.status)})
            try { app.runStageFollowUp(state.chainId,23,task.taskId,result.status,goal,false,1,0,0,"",
                ctx,listener,result.goalState) } catch(_:Cut) { event("interrupted") }
        }
        suspend fun snapshot() {
            val row=db.plannerDao().getAllTasks().singleOrNull()
            if(row==null) { event("fixture","no row"); return }
            val env=runCatching { JSONObject(row.stageChainState) }.getOrNull()
            val live=StageChainCheckpointRepository(db.plannerDao()).latest(ctx)
            event("row",row.status,env?.optBoolean("closed"),env?.has("partialOffered"),
                ManagedPlan.admitted(ctx,row),live.size,owner==prefs.recoveryScope(),
                ExecutionControl.valid(ctx,ticket),prefs.currentChatHistoryScope()!=null,
                live.firstOrNull()?.requestSequence,live.firstOrNull()?.stage,
                live.firstOrNull()?.let { System.currentTimeMillis()-it.savedAt },
                row.parseSteps().map { it.action+"/"+it.status })
        }
        close()
        reopen()
        phase="before"
        snapshot()
        suspend fun scan(a:AsuChatOrchestrator,target:ChatOrchestratorListener) {
            if(history && target!==NoopChatListener)
                a.withCurrentConversationScope { a.resumePendingWork(ctx,target) }
            else a.resumePendingWork(ctx,target)
            settled(a)
        }
        val a=chat()
        phase="scan"
        ambiguous=who=="ambiguous"
        if(who=="rotate") check(prefs.rotateChatHistorySession())
        if(who=="race") coroutineScope {
            val b=chat()
            listOf(a,b).map { async(Dispatchers.IO) { scan(it,listener) } }.awaitAll()
        } else scan(a,if(who=="noop") NoopChatListener else listener)
        ambiguous=false
        snapshot()
        phase="return"
        scan(a,listener)
        snapshot()
        phase="repeat"
        scan(a,listener)
        snapshot()
    }
}
