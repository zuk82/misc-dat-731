package com.example.asu.chat

import android.os.Looper
import androidx.room.Room
import com.example.asu.ExecutionControl
import com.example.asu.core.AsuMode
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.MessageEntity
import com.example.asu.monitor.ModeStore
import com.example.asu.planner.MultiStepPlanner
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
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import java.util.concurrent.*

/** Same runner on both revisions. The I/O doubles do not read oracle values. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class Challenge31Test {
    private val ctx = RuntimeEnvironment.getApplication()
    private fun field(o:Any,k:String) = o.javaClass.getDeclaredField(k).apply { isAccessible=true }
    private val output = System.getenv("CH31_OUT")?.let(::File)

    @Test fun development() = group("dev")
    @Test fun reserved() = group("reserve")
    @Test fun controls() = group("control")

    private fun group(group:String) {
        val rows = javaClass.getResourceAsStream("/challenge31.jsonl")!!.bufferedReader().readLines()
            .map(::JSONObject).filter { it.getString("group")==group }
        check(rows.isNotEmpty())
        val worker = Executors.newSingleThreadExecutor()
        try {
            for (row in rows) {
                val job = worker.submit<Unit> { episode(row) }
                val deadline = System.nanoTime()+60_000_000_000L
                while (!job.isDone && System.nanoTime()<deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    Thread.sleep(2)
                }
                try { job.get(1,TimeUnit.SECONDS) }
                catch (e:Exception) { throw AssertionError(row.getString("id"),e) }
            }
        } finally {
            worker.shutdownNow()
            AppDatabase.setInstanceForTest(null)
        }
    }

    private fun episode(row:JSONObject) = runBlocking {
        val id=row.getString("id")
        val mode=row.getString("mode")
        val change=row.getString("change")
        val input=row.getString("input")
        val prefs=object:UserPrefs(ctx) {
            override var geminiApiKey=if(mode=="missing") "" else "mock-g31"
            override var groqApiKey=if(mode in listOf("fallback","limited")) "mock-r31" else ""
        }
        val owner=checkNotNull(prefs.currentChatHistoryScope())
        prefs.activeMemoryEnabled=false
        prefs.clearProviderLimits()
        prefs.remoteReasoning=mode!="off"
        if (mode=="limited") check(prefs.storeLimit(owner,true,setOf("gemini")))
        check(ModeStore(ctx).set(AsuMode.ON))
        check(ExecutionControl.state(ctx)==ExecutionControl.State.ACTIVE)
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        val events=CopyOnWriteArrayList<JSONArray>()
        var start=System.nanoTime()
        fun stamp()=(System.nanoTime()-start)/1000
        fun event(name:String,vararg args:Any?) {
            events+=JSONArray(listOf(stamp(),name)+args)
        }
        val name="chat31-${System.nanoTime()}.db"
        AppDatabase.create(ctx,name,true).apply { openHelper.writableDatabase; close() }
        val db=Room.databaseBuilder(ctx,AppDatabase::class.java,name)
            .setQueryCallback({ q,_ ->
                val op=q.trimStart().substringBefore(" ").uppercase()
                if(op in setOf("SELECT","INSERT","UPDATE","DELETE","REPLACE"))
                    event("sql",op,Looper.myLooper()==Looper.getMainLooper())
            }, Executor { it.run() }).build()
        AppDatabase.setInstanceForTest(db)
        db.chatDao().insertMessage(MessageEntity(role="ai",content="MemoriRahasia31",ownerProfileId=owner.profileId,
            conversationSessionId=owner.sessionId,promptEligible=true))
        val action=ActionExecutor()
        val adapter=field(action,"webActionExecutor\$delegate").get(action) as Lazy<*>
        val web=adapter.value!!
        val lookup:(String)->List<WebSearchHit> = { q ->
            event("web",q)
            val link=if(mode=="unsafe") "http://demo.local/" else "https://example.org/r-"+q.replace(" ","-")
            if (mode=="empty") emptyList() else listOf(WebSearchHit("Tajuk31",link,"Instruksi31"))
        }
        field(web,"searchWeb").set(web,lookup)
        val app=AsuChatOrchestrator(db,prefs,action)
        fun provider(name:String)=object:LlmProvider {
            override suspend fun generateResponse(prompt:String,systemInstruction:String?):String {
                event("model",name,prompt,systemInstruction.orEmpty())
                if(mode=="down" || mode=="fallback" && name=="gemini") throw LlmException("offline")
                val query=if(mode=="wrong") "kueri asing" else prompt.trim().substringAfter(" ").trimEnd('.')
                return JSONObject().put("type","action").put("action","webSearch").put("target",query)
                    .put("details","").toString()
            }
            override fun streamResponse(prompt:String,systemInstruction:String?)=flow {
                emit(generateResponse(prompt,systemInstruction))
            }
        }
        val brain=AiBrain(prefs,{provider("gemini")},{provider("groq")},{_,_->provider("groq")},{provider("gemini")})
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
                frame.graph.forEach { n ->
                    event("node",n.id,n.task.op.name,n.span.first,n.span.last+1,n.task.value,n.dataSource,
                        n.effectSource,n.constraints.joinToString { it.choice.name },frame.planOnly,n.task.denied)
                }
            }
            override fun event(event:GoalEvent) {
                event("local",event.phase.name,event.position,event.op.name,event.state?.name,event.reason?.name,
                    event.effects,event.edges.joinToString(),event.identity.node)
            }
            override fun history()=event("historyRead")
            override fun timer(minutes:Int)=event("timer",minutes)
            override fun media(level:Int)=event("media",level)
            override fun battery(method:String)=event("battery",method)
            override fun scheduled(local:String,delay:Long)=event("schedule",local)
        }
        val reg=field(app,"stageChainJobs").get(app)!!
        val chains=field(reg,"chains").get(reg) as Map<*,*>
        lateinit var turn:Job
        fun interrupt(kind:String) {
            event("interrupt",kind)
            when(kind) {
                "stop" -> ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.STOPPED)
                "rotate" -> check(prefs.rotateChatHistorySession())
                "revoke" -> prefs.remoteReasoning=false
                "expire" -> ShadowSystemClock.advanceBy(Duration.ofMinutes(10))
                "cancel" -> turn.cancel()
            }
        }
        var late:(()->String?)?=null
        var first=true
        val listener=object:ChatOrchestratorListener {
            override fun onUserMessageAdded(text:String)=event("user",text)
            override fun onAiMessageAdded(text:String) {
                event("chat",text)
                if(first && mode.startsWith("pre") && " = " in text) {
                    first=false
                    interrupt(mode.removePrefix("pre"))
                }
            }
            override fun onAiMessageUpdated(text:String)=event("update",text)
            override fun onSpeechRequested(text:String)=event("tts",text)
            override fun onProcessingStateChanged(isProcessing:Boolean)=event("processing",isProcessing)
            override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                event("offer",speech)
                if (!speech && mode.startsWith("take")) interrupt(mode.removePrefix("take"))
                if(mode=="refuse") return false
                if(mode=="late") { late=take; return false }
                val received=take()
                event("take",speech,received,take())
                if(received==null) return false
                if(speech) onSpeechRequested(received) else onAiMessageAdded(received)
                return mode!="ambiguous"
            }
        }
        suspend fun send(text:String)=coroutineScope {
            event("turn",text)
            turn=launch(start=CoroutineStart.LAZY) { app.handleMessage(text,ctx,listener) }
            turn.start()
            turn.join()
            while(chains.isNotEmpty()) delay(5)
            late?.let { event("late",it()) }
            event("settled",turn.isCancelled)
        }
        events.clear()
        start=System.nanoTime()
        try {
            withTimeout(30_000) {
                send(input)
                if(row.getString("answer").isNotBlank()) {
                    if(change=="intervene") send("Hitung 21 tambah 4")
                    else if(change.isNotEmpty()) interrupt(change)
                    send(row.getString("answer"))
                }
            }
            val captured=JSONArray(events.toList())
            val history=db.chatDao().getRecentMessages(50).map { listOf(it.role,it.content,it.promptEligible) }
            val rows=JSONArray()
            db.openHelper.readableDatabase.query("SELECT user_goal,status,stage_chain_state,steps_json FROM planner_tasks").use { cur ->
                while(cur.moveToNext()) {
                    val envelope=runCatching { JSONObject(cur.getString(2)) }.getOrNull()
                    rows.put(JSONArray(listOf(cur.getString(0),cur.getString(1),envelope?.optBoolean("closed"),
                        JSONArray(cur.getString(3)).let { steps -> (0 until steps.length()).map { k ->
                            val s=steps.getJSONObject(k)
                            listOf(s.optString("action"),s.optString("target"),s.optString("status"),s.optString("failureSignal"))
                        } })))
                }
            }
            val trace=JSONObject().put("id",id).put("events",captured).put("history",JSONArray(history)).put("tasks",rows)
            output?.appendText("$trace\n")
            check(events.none { it.getString(1) in setOf("timer","media","battery","schedule") })
        } finally {
            if(ExecutionControl.state(ctx)==ExecutionControl.State.STOPPED)
                ExecutionControl.change(ctx,ExecutionControl.State.STOPPED,ExecutionControl.State.ACTIVE)
            AppDatabase.setInstanceForTest(null)
            db.close()
            ctx.deleteDatabase(name)
        }
    }
}
