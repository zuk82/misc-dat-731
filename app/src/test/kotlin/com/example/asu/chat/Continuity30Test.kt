package com.example.asu.chat

import com.example.asu.TaskUiActions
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
class Continuity30Test {
    private val ctx = RuntimeEnvironment.getApplication()
    private val main = Looper.getMainLooper()
    private val prefs = object : UserPrefs(ctx) {
        override var geminiApiKey="synthetic-r3"
        override var groqApiKey=""
    }
    // Serialize and drain Room's query/refresh queue separately from transactions.
    private val refresh = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val transactions = Executors.newFixedThreadPool(3)
    private val accepted = AtomicInteger()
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
            worker.shutdownNow()
            refresh.close()
            transactions.shutdownNow()
            AppDatabase.setInstanceForTest(null)
        }
    }

    private fun hash(s:String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private fun field(o:Any, name:String) = o.javaClass.getDeclaredField(name).apply { isAccessible=true }
    private suspend fun measure(p:Int, b:Boolean, terms:List<String>) {
        val key = "ABCD"[p-1].toString() + if(b) "1" else "0"
        val name = "r3-$key-${System.nanoTime()}.db"
        val goal = "Cari "+terms.joinToString(" lalu cari ")
        val initial = requireNotNull(prefs.currentChatHistoryScope())
        prefs.activeMemoryEnabled=false
        prefs.remoteReasoning=true
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        val metrics = LocalMetrics.snapshot(ctx).plannerTasksCompleted
        val tx = AtomicInteger()
        val mainSql = AtomicInteger()
        val selects = AtomicInteger()
        val writes = AtomicInteger()
        val rounds = AtomicInteger()
        val sourceReads = AtomicInteger()
        // Attribute statements to this suspend transaction, even when another
        // follower reads the same row concurrently on a different connection.
        val roundReads = ThreadLocal<ConcurrentHashMap<String,AtomicInteger>>()
        val maxRead = AtomicInteger()
        val calls = CopyOnWriteArrayList<String>()
        val hits = CopyOnWriteArrayList<String>()
        val model = AtomicInteger()
        val payloads = CopyOnWriteArrayList<String>()
        val data = JSONObject().put("id",key)
        AppDatabase.create(ctx,name).apply { openHelper.writableDatabase; close() }
        fun open() = Room.databaseBuilder(ctx,AppDatabase::class.java,name)
            .setQueryExecutor(refresh.executor)
            .setTransactionExecutor(transactions)
            .setQueryCallback({ q, args ->
                val sql=q.trim().uppercase()
                if (Looper.myLooper()==main) mainSql.incrementAndGet()
                when {
                    sql.startsWith("SELECT") -> {
                        selects.incrementAndGet()
                        if ("PLANNER_TASKS" in sql) {
                            val id = args.firstOrNull() as? String
                            if (id=="r3-root") sourceReads.incrementAndGet()
                            roundReads.get()?.computeIfAbsent(checkNotNull(id)) { AtomicInteger() }?.incrementAndGet()
                        }
                    }
                    sql.startsWith("BEGIN") || sql.startsWith("END") || sql.startsWith("TRANSACTION") ->
                        mark("tx",when {
                            sql.startsWith("BEGIN") -> {
                                val background = Thread.currentThread().stackTrace.any {
                                    it.className.startsWith("androidx.room.InvalidationTracker")
                                }
                                (if(background) "refresh/" else "begin/")+tx.incrementAndGet()
                            }
                            sql.startsWith("END") -> "end/"+tx.decrementAndGet()
                            else -> "success"
                        })
                    listOf("INSERT","DELETE","UPDATE").any { sql.startsWith(it) } &&
                        "ROOM_TABLE_MODIFICATION" !in sql -> {
                        writes.incrementAndGet()
                        mark("write",sql.substringBefore(' ')+"/"+if ("PLANNER_TASKS" in sql) "task" else "other")
                    }
                }
            }, Executor { it.run() }).build()
        val db = open().also { AppDatabase.setInstanceForTest(it) }
        val other = open()
        val dao = db.plannerDao()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE j_r3(k TEXT, op TEXT, status TEXT, env TEXT)")
        for(op in listOf("INSERT","UPDATE","DELETE")) {
            val r=if(op=="DELETE") "OLD" else "NEW"
            sql.execSQL("CREATE TRIGGER watch_$op AFTER $op ON planner_tasks BEGIN INSERT INTO j_r3 VALUES($r.taskId,'$op',$r.status,$r.stage_chain_state); END")
        }
        val barrier=CyclicBarrier(if(p==4 && b) 2 else 1)
        val retained=CopyOnWriteArrayList<() -> String?>()
        val independent=ChainState("r3-other","Cari damar",false,1,2,2,"",requestSequence=20)
        val queued=PlannerEntity(independent.taskId,independent.goal,PlannerStatus.READY,
            PlannerEntity.serializeSteps(listOf(PlanStep("b-1","b","webSearch","damar"))),
            stageChainState=StageChainStore.toJson(independent).toString())
        suspend fun rights() {
            val current=other.plannerDao().getTask(queued.taskId)!!
            check(prefs.recoveryScope()==initial && prefs.remoteReasoning && current.status==PlannerStatus.READY)
            check(ManagedPlan.admitted(ctx,current))
            mark("authorized",current.priority.toString())
        }
        suspend fun priority() {
            rights()
            check(TaskUiActions.reprioritizeQueuedTask(other.plannerDao(),queued,47)!=TaskUiActions.STALE)
            val actual=dao.getTask(queued.taskId)!!
            check(actual.priority==47 && actual.copy(priority=queued.priority,updatedAt=queued.updatedAt)==queued)
            mark("priority",actual.status+"/47")
        }
        suspend fun intervene(expected:PlannerEntity) = withContext(Dispatchers.IO) {
            val store=other.openHelper.writableDatabase
            val source=if(p in 2..3) "r3-root" else expected.taskId
            fun digest()=store.query("SELECT * FROM planner_tasks WHERE taskId=?",arrayOf(source)).use {
                check(it.moveToFirst())
                hash((0 until it.columnCount).joinToString { i -> it.getString(i).orEmpty() })
            }
            val before=digest()
            mark("gate",before)
            if(p!=2 && (p!=1 || b)) priority()
            check(digest()==before)
            if(b && p in 2..3) {
                store.beginTransaction()
                try {
                    store.execSQL("UPDATE planner_tasks SET steps_json='[]' WHERE taskId=?",arrayOf(source))
                    val dirty=digest()
                    check(dirty!=before)
                    mark("dirty",dirty)
                    if(p==3) store.setTransactionSuccessful()
                } finally { store.endTransaction() }
                mark(if(p==2) "rolledBack" else "committed",digest())
            }
            check(dao.getTask(expected.taskId)==expected)
            check(ManagedPlan.admitted(ctx,expected,terminalRead=p!=2) && prefs.recoveryScope()==initial)
            mark("observed",digest())
        }
        fun app():Pair<AsuChatOrchestrator,MultiStepPlanner> {
            val chat=AsuChatOrchestrator(db,prefs)
            val engine=field(chat,"multiStepPlanner").get(chat) as MultiStepPlanner
            val web=WebActionExecutor({_,_,_,_->null},searchWeb={ q ->
                calls+=q
                mark("web",q)
                if(p==2 && q==terms.last()) emptyList() else {
                    hits+=q
                    listOf(WebSearchHit("Atlas","https://example.org/laguna-$q","PRIVATE_SNIPPET"))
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
                    val step=PlanStep("r3-1","laguna","webSearch",terms.first())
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
                    if(p==4 && first && row?.status=="SUCCEEDED") {
                        first=false
                        mark("contender",hash(row.toString()))
                        barrier.await(10,TimeUnit.SECONDS)
                    }
                    return row
                }
                override suspend fun searchSnapshot(expected:PlannerEntity,partial:Boolean):List<String>? {
                    val reads=sourceReads.get()
                    val byId=ConcurrentHashMap<String,AtomicInteger>()
                    val result=withContext(roundReads.asContextElement(byId)) {
                        dao.searchSnapshot(expected,partial)
                    }
                    val all=sourceReads.get()-reads
                    val n=rounds.incrementAndGet()
                    val count=byId["r3-root"]?.get() ?: 0
                    val ids=if (p in 2..3) setOf(expected.taskId,"r3-root") else setOf(expected.taskId)
                    mark("attribution","$n/unique=${byId.size}/reads=${byId.values.sumOf { it.get() }}/root=$count/globalRoot=$all")
                    check(byId.keys==ids && byId.values.all { it.get()==1 } && all>=count)
                    maxRead.updateAndGet { maxOf(it,count) }
                    mark("snapshot","$n/${expected.status}/partial=$partial/reads=$count/size=${result?.size}")
                    if(result!=null) mark("raw",hash(result.joinToString()))
                    if(n<=2) {
                        check(!result.isNullOrEmpty() && result.size==hits.size)
                        withTimeout(10_000) {
                            if(n==1 && p!=2) {
                                check(ManagedPlan.publish(other,ctx,queued,initial))
                                if(p==1 && !b) priority()
                            }
                            if(n==2) intervene(expected)
                        }
                    }
                    // No handoff runs inside history. Drain pending housekeeping
                    // only before public offers. Keep counting EVERY transaction.
                    if (accepted.get() < (if (p==1) 2 else 1)) {
                        withTimeout(10_000) { withContext(refresh) { mark("drain",tx.get().toString()) } }
                    }
                    return result
                }
            }
            field(chat,"plannerDao").set(chat,observer)
            return chat to engine
        }
        fun listener(who:String) = object:ChatOrchestratorListener {
            override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                check(Looper.myLooper()==main)
                mark(if(speech) "offerSpeech" else "offerChat","$who/tx="+tx.get())
                if(p==4) retained.forEach { check(it()==null); mark("late","during") }
                retained+=take
                val ack=super.onSearchReady(speech) {
                    take().also { mark("take",if(it==null) "empty" else hash(it)) }
                }
                if(ack) accepted.incrementAndGet()
                mark("returned",ack.toString())
                return ack
            }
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
        if(p==1) chat.handleMessage(goal,ctx,listener("initial"))
        else {
            val state=ChainState("r3-root",goal,false,1,2,2,"",requestSequence=31)
            val row=PlannerEntity(state.taskId,goal,PlannerStatus.PLANNED,
                PlannerEntity.serializeSteps(listOf(PlanStep("r3-1","laguna","webSearch",terms.first()))),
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
            if(p==4 && b) coroutineScope {
                val rival=app().first
                listOf(chat,rival).mapIndexed { i,c -> async(Dispatchers.IO) { follow(c,"f$i") } }.awaitAll()
            } else follow(chat,"f0")
        }
        withContext(Dispatchers.Main) {
            retained.forEach { check(it()==null); mark("late","after") }
        }
        if(p!=2) rights()
        val selectCount=selects.get()
        val writeCount=writes.get()
        val messages=db.chatDao().getRecentMessages(100)
        messages.forEach { mark("history",it.content) }
        val journal=JSONArray()
        val ids=mutableMapOf<String,Int>()
        var closed=0
        sql.query("SELECT * FROM j_r3 ORDER BY rowid").use {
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
        other.close()
        db.close()
        val fresh=open()
        val persisted=fresh.chatDao().getRecentMessages(100)
        check(persisted==messages)
        mark("reopened",persisted.size.toString())
        fresh.close()
        ctx.deleteDatabase(name)
        val end=prefs.recoveryScope()
        data.put("rotated",end!=initial).put("generationDelta",end!!.generation-initial.generation)
            .put("calls",JSONArray(calls)).put("hits",JSONArray(hits)).put("model",model.get())
            .put("mainSql",mainSql.get()).put("select",selectCount).put("writes",writeCount)
            .put("rounds",rounds.get()).put("maxRead",maxRead.get()).put("journal",journal).put("closed",closed)
            .put("projection",projections).put("metric",LocalMetrics.snapshot(ctx).plannerTasksCompleted-metrics)
            .put("ownerOk",messages.all { it.ownerProfileId==initial.profileId && it.conversationSessionId==initial.sessionId })
            .put("trace",trace).put("ms",(System.nanoTime()-start)/1000000)
        println("CONT30\t$data")
        check(payloads.size==if(p==3 && b) 0 else 1)
    }

    @Test fun dev_A0()=episode(1,false,"meranti")
    @Test fun dev_A1()=episode(1,true,"meranti")
    @Test fun dev_B0()=episode(2,false,"tiram","kerang")
    @Test fun dev_B1()=episode(2,true,"tiram","kerang")
    @Test fun dev_C0()=episode(3,false,"teluk","muara")
    @Test fun dev_C1()=episode(3,true,"teluk","muara")
    @Test fun reserved_D0()=episode(4,false,"bakau")
    @Test fun reserved_D1()=episode(4,true,"bakau")
}
