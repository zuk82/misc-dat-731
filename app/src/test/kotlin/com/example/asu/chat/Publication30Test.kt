package com.example.asu.chat

import android.os.Handler
import android.os.Looper
import androidx.room.Room
import com.example.asu.executor.WebActionExecutor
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
import java.security.MessageDigest
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger

/** Real Main queue, file Room, planner, checkpoint CAS and Chat. Only web and model are synthetic. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class Publication30Test {
    private val ctx = RuntimeEnvironment.getApplication()
    private val main = Looper.getMainLooper()
    private val prefs = object : UserPrefs(ctx) {
        override var geminiApiKey="synthetic-r2"
        override var groqApiKey=""
    }
    private val writer = Executors.newSingleThreadExecutor()
    private val trace = JSONArray()
    private val start = System.nanoTime()
    @Synchronized private fun mark(k:String, v:String="") {
        trace.put(JSONObject().put("n",trace.length()+1).put("us",(System.nanoTime()-start)/1000)
            .put("k",k).put("v",v).put("main",Looper.myLooper()==main))
    }

    private fun episode(pair:Int, b:Boolean, vararg terms:String) {
        val worker = Executors.newSingleThreadExecutor()
        val looper = Shadows.shadowOf(main)
        try {
            val result = worker.submit<Unit> { runBlocking { measure(pair,b,terms.toList()) } }
            while (!result.isDone && System.nanoTime()-start < 60_000_000_000L) {
                if (!looper.isIdle) looper.runOneTask() else Thread.yield()
            }
            result.get(1,TimeUnit.SECONDS)
        } finally {
            writer.shutdownNow()
            worker.shutdownNow()
            AppDatabase.setInstanceForTest(null)
        }
    }

    private fun hash(s:String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private fun field(o:Any, name:String) = o.javaClass.getDeclaredField(name).apply { isAccessible=true }
    private suspend fun measure(p:Int, b:Boolean, terms:List<String>) {
        val key = "P"+p+(if(b) "B" else "A")
        val name = "r2-$key-${System.nanoTime()}.db"
        val goal = "Cari "+terms.joinToString(" lalu cari ")
        val initial = requireNotNull(prefs.currentChatHistoryScope())
        prefs.activeMemoryEnabled=false
        prefs.remoteReasoning=true
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        val metrics = LocalMetrics.snapshot(ctx).plannerTasksCompleted
        val mainSql = AtomicInteger()
        val selects = AtomicInteger()
        val writes = AtomicInteger()
        val rounds = AtomicInteger()
        val sourceReads = AtomicInteger()
        val maxRead = AtomicInteger()
        val calls = CopyOnWriteArrayList<String>()
        val hits = CopyOnWriteArrayList<String>()
        val model = AtomicInteger()
        val payloads = CopyOnWriteArrayList<String>()
        val data = JSONObject().put("id",key)
        AppDatabase.create(ctx,name).apply { openHelper.writableDatabase; close() }
        fun open() = Room.databaseBuilder(ctx,AppDatabase::class.java,name)
            .setQueryCallback({ q, args ->
                val sql=q.trim().uppercase()
                if (Looper.myLooper()==main) mainSql.incrementAndGet()
                when {
                    sql.startsWith("SELECT") -> {
                        selects.incrementAndGet()
                        if ("PLANNER_TASKS" in sql && args.firstOrNull()=="r2-root") sourceReads.incrementAndGet()
                    }
                    sql.startsWith("BEGIN") || sql.startsWith("END") || sql.startsWith("TRANSACTION") ->
                        mark("tx",sql.substringBefore(' '))
                    listOf("INSERT","DELETE","UPDATE").any { sql.startsWith(it) } &&
                        "ROOM_TABLE_MODIFICATION" !in sql -> {
                        writes.incrementAndGet()
                        mark("write",sql.substringBefore(' ')+"/"+if ("PLANNER_TASKS" in sql) "task" else "other")
                    }
                }
            }, Executor { it.run() }).build()
        val db = open().also { AppDatabase.setInstanceForTest(it) }
        val other = if(p==6) open() else db
        val dao = db.plannerDao()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE j_r2(k TEXT, op TEXT, status TEXT, env TEXT)")
        for(op in listOf("INSERT","UPDATE","DELETE")) {
            val r=if(op=="DELETE") "OLD" else "NEW"
            sql.execSQL("CREATE TRIGGER watch_$op AFTER $op ON planner_tasks BEGIN INSERT INTO j_r2 VALUES($r.taskId,'$op',$r.status,$r.stage_chain_state); END")
        }
        val gate = CountDownLatch(1)
        fun intervene(expected:PlannerEntity) {
            val cross = p != 4
            val id = if(cross) "r2-root" else expected.taskId
            val store = other.openHelper.writableDatabase
            fun read(task:String) = store.query("SELECT status,steps_json,stage_chain_state FROM planner_tasks WHERE taskId=?",arrayOf(task)).use {
                if(it.moveToFirst()) it.getString(0)+"/"+hash(it.getString(1)+it.getString(2)) else "deleted"
            }
            val before=read(id)
            val child=read(expected.taskId)
            check(child==expected.status+"/"+hash(expected.stepsJson+expected.stageChainState))
            mark("before",before)
            if(b) {
                if(p==3) check(prefs.rotateChatHistorySession())
                else {
                    store.beginTransaction()
                    try {
                        if(p==2) store.execSQL("DELETE FROM planner_tasks WHERE taskId=?",arrayOf(id))
                        else store.execSQL("UPDATE planner_tasks SET steps_json='[]' WHERE taskId=?",arrayOf(id))
                        store.setTransactionSuccessful()
                    } finally { store.endTransaction() }
                }
                mark("committed",if(p==3) "session B" else "source")
            }
            val after=read(id)
            data.put("before",before).put("after",after).put("sameChild",child==read(expected.taskId))
                .put("prior",if(cross) 1 else 0)
            mark("observed",after)
            gate.countDown()
        }
        val barrier=CyclicBarrier(if(p==5 && b) 2 else 1)
        fun app():Pair<AsuChatOrchestrator,MultiStepPlanner> {
            val chat=AsuChatOrchestrator(db,prefs)
            val engine=field(chat,"multiStepPlanner").get(chat) as MultiStepPlanner
            val web=WebActionExecutor({_,_,_,_->null},searchWeb={ q ->
                calls+=q
                mark("web",q)
                if(p==2 && q==terms.last()) emptyList() else {
                    hits+=q
                    listOf(WebSearchHit("Atlas","https://example.org/atlas-$q","PRIVATE_SNIPPET"))
                }
            })
            engine.actionDispatchOverride={ action,target,_,_,_,_,_,_ ->
                check(action=="webSearch")
                web.executeWebSearch(target,ctx)
            }
            val provider=object:LlmProvider {
                override suspend fun generateResponse(prompt:String,systemInstruction:String?)=error("stream only")
                override fun streamResponse(prompt:String,systemInstruction:String?)=flow {
                    model.incrementAndGet()
                    mark("model","proposal")
                    val step=PlanStep("r2-1","atlas","webSearch",terms.first())
                    emit("""{"type":"plan","goal":"$goal","steps":[${step.toJson()}]}""")
                }
            }
            val brain=AiBrain(prefs,{provider},{provider},{_,_->provider},{provider})
            field(chat,"aiBrain").set(chat,brain)
            field(chat,"twoBrainRouter").set(chat,TwoBrainRouter(brain,LocalCapabilityAdapter(chat.memoryManager),
                chat.memoryManager,currentScope={prefs.currentChatHistoryScope()}))
            chat.followUpBrainOverride={ model.incrementAndGet(); BrainResponse(BrainSource.ONLINE,"fixture","",false) }
            // Observe the real transaction return. No changes to its arguments, result or SQL.
            val observer=object:PlannerDao by dao {
                var first=true
                override suspend fun getTask(taskId:String):PlannerEntity? {
                    val row=dao.getTask(taskId)
                    if(p==5 && first && row?.status=="SUCCEEDED") {
                        first=false
                        mark("contender",hash(row.toString()))
                        barrier.await(10,TimeUnit.SECONDS)
                    }
                    return row
                }
                override suspend fun searchSnapshot(expected:PlannerEntity,partial:Boolean):List<String>? {
                    val reads=sourceReads.get()
                    val result=dao.searchSnapshot(expected,partial)
                    val n=rounds.incrementAndGet()
                    val count=sourceReads.get()-reads
                    maxRead.updateAndGet { maxOf(it,count) }
                    mark("snapshot","$n/${expected.status}/partial=$partial/reads=$count/size=${result?.size}")
                    if(p!=5 && n==if(p==4) 3 else 2) {
                        checkNotNull(result); check(result.size==hits.size && result.isNotEmpty())
                        mark("readOK",hash(result.joinToString()))
                        if(p==6) {
                            mark("gate","beforeReturn")
                            writer.submit { intervene(expected) }.get(10,TimeUnit.SECONDS)
                        } else {
                            // The paused test driver runs this message before the dispatch continuation.
                            check(Handler(main).post {
                                mark("gate","main")
                                writer.submit { intervene(expected) }.get(10,TimeUnit.SECONDS)
                            })
                        }
                    }
                    return result
                }
            }
            field(chat,"plannerDao").set(chat,observer)
            return chat to engine
        }
        fun listener(who:String) = object:ChatOrchestratorListener {
            override fun onUserMessageAdded(text:String) {}
            override fun onProcessingStateChanged(isProcessing:Boolean) {}
            override fun onAiMessageUpdated(text:String) = onAiMessageAdded(text)
            override fun onAiMessageAdded(text:String) {
                if(text.startsWith("🔄") && "[SUCCEEDED]" in text) mark("success",who)
                if("https://" in text || "Tujuan selesai" in text) {
                    mark("result",who+if(prefs.recoveryScope()==initial) "/A" else "/B")
                    payloads+=text
                }
                mark("chat",text)
            }
            override fun onSpeechRequested(text:String) { mark("speech",text) }
        }
        val (chat,engine)=app()
        if(p==4) chat.handleMessage(goal,ctx,listener("initial"))
        else {
            val state=ChainState("r2-root",goal,false,1,2,2,"",requestSequence=31)
            val row=PlannerEntity(state.taskId,goal,PlannerStatus.PLANNED,
                PlannerEntity.serializeSteps(listOf(PlanStep("r2-1","atlas","webSearch",terms.first()))),
                stageChainState=StageChainStore.toJson(state).toString())
            check(ManagedPlan.publish(db,ctx,row,initial))
            val execution=engine.executeQueuedPlan(row,ctx,onExecutionEvent={
                if (it.status=="SUCCEEDED") mark("success","root")
                mark("event",it.status)
            })
            suspend fun follow(instance:AsuChatOrchestrator, who:String) {
                instance.withCurrentConversationScope {
                    instance.runStageFollowUp(state.chainId,31,row.taskId,execution.status,goal,false,1,2,2,"",ctx,
                        listener(who),execution.goalState)
                }
            }
            if(p==5 && b) coroutineScope {
                val rival=app().first
                listOf(chat,rival).mapIndexed { i,c -> async(Dispatchers.IO) { follow(c,"f$i") } }.awaitAll()
            } else follow(chat,"f0")
        }
        if(p!=5) check(gate.await(10,TimeUnit.SECONDS))
        val selectCount=selects.get()
        val writeCount=writes.get()
        val messages=db.chatDao().getRecentMessages(100)
        messages.forEach { mark("history",it.content) }
        val journal=JSONArray()
        val ids=mutableMapOf<String,Int>()
        var closed=0
        sql.query("SELECT * FROM j_r2 ORDER BY rowid").use {
            while(it.moveToNext()) {
                val id=ids.getOrPut(it.getString(0)) { ids.size+1 }
                val state=it.getString(3)
                val flag=if(state==RETIRED_CHAIN) "retired" else if(state.startsWith("{") && JSONObject(state).optBoolean("closed")) "closed" else "open"
                if(flag=="closed") closed++
                journal.put("$id/${it.getString(1)}/${it.getString(2)}/$flag")
            }
        }
        val projections=sql.query("SELECT (SELECT count(*) FROM d_verified_action_experiences)+(SELECT count(*) FROM memory_facts)")
            .use { check(it.moveToFirst()); it.getInt(0) }
        if(other!==db) other.close()
        db.close()
        if(p==5) {
            StageChainStore.clearAllForTest()
            val fresh=open()
            val read=requireNotNull(fresh.plannerDao().getTask("r2-root"))
            check(JSONObject(read.stageChainState).getBoolean("closed"))
            check(fresh.plannerDao().searchSnapshot(read)?.size==1)
            mark("reopen",read.status+"/closed")
            fresh.close()
        }
        ctx.deleteDatabase(name)
        val end=prefs.recoveryScope()
        data.put("rotated",end!=initial).put("generationDelta",end!!.generation-initial.generation)
            .put("calls",JSONArray(calls)).put("hits",JSONArray(hits)).put("model",model.get())
            .put("mainSql",mainSql.get()).put("select",selectCount).put("writes",writeCount)
            .put("rounds",rounds.get()).put("maxRead",maxRead.get()).put("journal",journal).put("closed",closed)
            .put("projection",projections).put("metric",LocalMetrics.snapshot(ctx).plannerTasksCompleted-metrics)
            .put("ownerOk",messages.all { it.ownerProfileId==initial.profileId && it.conversationSessionId==initial.sessionId })
            .put("trace",trace).put("ms",(System.nanoTime()-start)/1000000)
        println("PUB30\t$data")
        check(payloads.size==if(b && p !in 4..5) 0 else 1)
    }

    @Test fun dev_P1A()=episode(1,false,"sagu","aren")
    @Test fun dev_P1B()=episode(1,true,"sagu","aren")
    @Test fun dev_P2A()=episode(2,false,"kenari","kemiri")
    @Test fun dev_P2B()=episode(2,true,"kenari","kemiri")
    @Test fun dev_P3A()=episode(3,false,"randu","kapuk")
    @Test fun dev_P3B()=episode(3,true,"randu","kapuk")
    @Test fun dev_P4A()=episode(4,false,"cendana")
    @Test fun dev_P4B()=episode(4,true,"cendana")
    @Test fun dev_P5A()=episode(5,false,"kesturi")
    @Test fun dev_P5B()=episode(5,true,"kesturi")
    @Test fun reserved_P6A()=episode(6,false,"teratai","seroja")
    @Test fun reserved_P6B()=episode(6,true,"teratai","seroja")
}
