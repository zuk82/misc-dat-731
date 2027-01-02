package com.example.asu.chat

import android.os.Looper
import androidx.room.Room
import androidx.room.withTransaction
import com.example.asu.ExecutionControl
import com.example.asu.TaskUiActions
import com.example.asu.core.SearchPublication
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
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=android.app.Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class Outer30Test {
    private val ctx=RuntimeEnvironment.getApplication()
    private val prefs=object:UserPrefs(ctx) {
        override var geminiApiKey="synthetic-r4"
        override var groqApiKey=""
    }
    private fun field(o:Any,k:String)=o.javaClass.getDeclaredField(k).apply { isAccessible=true }
    private class Undo:RuntimeException()
    private fun runCase(k:String, expected:String) {
        val s=OuterSql30(k)
        val queue=Shadows.shadowOf(Looper.getMainLooper())
        val runner=Executors.newSingleThreadExecutor()
        val workers=Executors.newFixedThreadPool(4)
        val result=JSONObject().put("case",k).put("trace",s.trace)
        try {
            val f=runner.submit<Unit> { runBlocking { exercise(k,s,workers,result,expected) } }
            while(!f.isDone && s.time()<55_000_000) {
                if(!queue.isIdle) queue.runOneTask() else Thread.yield()
            }
            f.get(1,TimeUnit.SECONDS)
        } finally {
            s.release.countDown()
            runner.shutdownNow()
            workers.shutdownNow()
            AppDatabase.setInstanceForTest(null)
            println("OUTER30\t"+result.put("ms",s.time()/1000))
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun exercise(k:String,s:OuterSql30,workers:ExecutorService,d:JSONObject,expected:String) {
        val hold=k.startsWith("hold")
        val voiced=k in setOf("voice","commit1","commit2","rollback1","rollback2","speechGap",
            "voiceStale","speechUnknown","holdVoice")
        val partial=k.startsWith("partial") || k in setOf("sourceRollback","removePrior","holdPartial")
        val shared=k in setOf("sharedChange","sharedDelete","removePrior","sourceRollback")
        val race=k.endsWith("Race") || k=="unknown"
        val dual=k.endsWith("2") || k=="overlap"
        val gap=k.startsWith("nested") || k.lowercase().contains("commit") && k!="commitUnknown" ||
            k.lowercase().startsWith("rollback") || k.startsWith("partialRollback") ||
            k in setOf("speechGap","noHistory","fullRace","partialRace","longWriter","cancelWaiter",
                "endFailure","neutral","overlap")
        val rollback=k.lowercase().contains("rollback") || k.startsWith("nestedOuter") || k.startsWith("nestedChild")
        val blocked=k in setOf("sharedChange","sharedDelete","regrant","profile","session","export","stop",
            "cancelSecond","expire","retained","twice","lateRead","lateTake","second")
        val terms=if(partial || shared) listOf("kenari","nilam") else listOf("kenari")
        val goal="Cari "+terms.joinToString(" lalu cari ")
        val name="outer-$k-"+System.nanoTime()
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        prefs.activeMemoryEnabled=false
        checkNotNull(prefs.currentChatHistoryScope())
        if(k=="noHistory") check(prefs.setChatHistoryContextPermission(false))
        prefs.remoteReasoning=true
        val owner=checkNotNull(prefs.recoveryScope())
        val metric=LocalMetrics.snapshot(ctx).plannerTasksCompleted
        val actions=CopyOnWriteArrayList<String>()
        val calls=CopyOnWriteArrayList<String>()
        val model=AtomicInteger()
        val retained=CopyOnWriteArrayList<() -> String?>()
        val chats=CopyOnWriteArrayList<String>()
        val voices=CopyOnWriteArrayList<String>()
        val original=SearchPublication.originalAuthority()
        fun rights()=listOf(original(),prefs.recoveryScope()==owner,prefs.recoveryScope()?.generation,
            prefs.remoteReasoning,prefs.currentChatHistoryScope()!=null,ExecutionControl.state(ctx)).joinToString("/")
        s.log("rights",rights())
        AppDatabase.create(ctx,name).apply { openHelper.writableDatabase; close() }
        fun open(handle:Int)=Room.databaseBuilder(ctx,AppDatabase::class.java,name)
            .openHelperFactory(s.factory(handle)).setTransactionExecutor(workers)
            .setQueryCallback({ q,args -> s.query(handle,q,args) },Executor { it.run() }).build()
        var db=open(1)
        AppDatabase.setInstanceForTest(db)
        val other=if(dual) open(2) else db
        val dao=db.plannerDao()
        val b=other.plannerDao()
        fun task(state:ChainState,items:List<String>,status:String=PlannerStatus.PLANNED)=PlannerEntity(
            state.taskId,state.goal,status,
            PlannerEntity.serializeSteps(items.map { PlanStep(it,"find","webSearch",it) }),
            stageChainState=StageChainStore.toJson(state).toString())
        val first=ChainState("r4-b","Catat angka tujuh",false,1,0,0,"",requestSequence=17)
        val parent=task(first,listOf("tujuh"),PlannerStatus.READY)
        val child=task(first.copy(taskId="r4-c",stage=2,dAttestationOperationIds=setOf("r4-b","r4-c")),listOf("delapan"))
        s.ids.putAll(mapOf("r4-b" to "B","r4-c" to "C","r4-a" to "root"))
        val store=db.openHelper.writableDatabase
        store.execSQL("CREATE TABLE r4j(k TEXT, st TEXT, env TEXT)")
        for(op in listOf("INSERT","UPDATE")) store.execSQL("CREATE TRIGGER r4_$op AFTER $op ON planner_tasks BEGIN INSERT INTO r4j VALUES(NEW.taskId,NEW.status,NEW.stage_chain_state); END")
        suspend fun queueB() {
            check(ManagedPlan.publish(other,ctx,parent,owner))
            check(b.getTask(parent.taskId)==parent && ManagedPlan.admitted(ctx,parent))
            s.log("ready")
        }
        val scope=CoroutineScope(Dispatchers.IO+SupervisorJob())
        var writing:Deferred<Unit>?=null
        var waiting:Deferred<Unit>?=null
        var rootBefore:PlannerEntity?=null
        var acceptedRow:PlannerEntity?=null
        var firstConflict=0L
        val gate=CyclicBarrier(2)
        val loser=CompletableDeferred<Unit>()
        val counts=ConcurrentHashMap<String,AtomicInteger>()
        val historyWrites=AtomicInteger()
        var resuming=false
        fun count(channel:String)=counts.computeIfAbsent(channel){AtomicInteger()}.incrementAndGet()
        suspend fun writer() {
            writing=scope.async(s.writer.asContextElement(true)) {
                try {
                    suspend fun advance() {
                        check(ManagedPlan.publish(other,ctx,child,owner,parent))
                        check(b.getTask(child.taskId)==child && b.getTask(parent.taskId)?.stageChainState==RETIRED_CHAIN)
                        s.log("tentative","child+retired")
                    }
                    other.withTransaction {
                        advance()
                        if(k.startsWith("nested")) {
                            other.beginTransaction()
                            try {
                                other.openHelper.writableDatabase.execSQL("UPDATE planner_tasks SET priority=priority WHERE taskId='r4-c'")
                                if(!k.startsWith("nestedChild")) other.setTransactionSuccessful()
                            } finally { other.endTransaction() }
                            s.log("childEnd",other.inTransaction())
                        }
                        if(rollback && !k.startsWith("nestedChild")) throw Undo()
                    }
                } catch(_:Undo) { s.log("abort") }
                catch(_:OuterSql30.LostEnd) { check(k=="endFailure"); s.log("lost") }
                s.log("writerReturn")
            }
            s.inGap.get(12,TimeUnit.SECONDS)
            s.log("observeIdle",SearchPublication.observe()())
            waiting=scope.async(start=CoroutineStart.UNDISPATCHED) {
                SearchPublication.awaitWriters()
                s.log("notified",SearchPublication.observe()())
            }
            s.log("waiting",!waiting!!.isCompleted)
            if(k=="cancelWaiter") {
                val rival=scope.async(start=CoroutineStart.UNDISPATCHED) {
                    SearchPublication.awaitWriters()
                    s.log("rivalReady")
                }
                s.log("cancelWaiter",!rival.isCompleted)
                rival.cancelAndJoin()
            }
        }
        suspend fun neutral(priority:Int) {
            val old=b.getTask(parent.taskId)!!
            check(ManagedPlan.admitted(ctx,old) && old.status==PlannerStatus.READY)
            check(TaskUiActions.reprioritizeQueuedTask(b,old,priority)!=TaskUiActions.STALE)
            val actual=dao.getTask(parent.taskId)!!
            check(actual.priority==priority && actual.copy(priority=parent.priority,updatedAt=parent.updatedAt)==parent)
            s.log("priority",priority)
            // R2: the typed write is now provably disjoint. Preserve the
            // historical second-offer barriers using an unclassified write.
            // The independent control below has no extra invalidation.
            if (blocked) other.openHelper.writableDatabase.execSQL(
                "UPDATE planner_tasks SET priority=priority WHERE taskId=?", arrayOf(parent.taskId))
        }
        suspend fun change(row:PlannerEntity) {
            val source=if(shared) "r4-a" else row.taskId
            val before=checkNotNull(b.getTask(source))
            check(before.parseSteps().any { it.result.contains("example.org/") })
            try {
                other.withTransaction {
                    if(k in setOf("removePrior","sharedDelete")) b.deleteTask(source)
                    else other.openHelper.writableDatabase.execSQL("UPDATE planner_tasks SET steps_json='[]' WHERE taskId=?",arrayOf(source))
                    check(b.getTask(source)!=before)
                    s.log("changed",if(shared) "prior" else "A")
                    if(k=="sourceRollback") throw Undo()
                }
            } catch(_:Undo) { s.log("abort") }
            check((dao.getTask(source)==before)==(k=="sourceRollback"))
            if(shared) check(dao.getTask(row.taskId)==row && source!=row.taskId)
            s.log("reread",if(k=="sourceRollback") "restored" else "changed")
        }
        val afterChat=AtomicBoolean()
        val afterVoice=AtomicBoolean()
        val claimCheck=AtomicBoolean()
        val armed=AtomicBoolean()
        val expiresAt=System.currentTimeMillis()+5500
        fun untilWall(deadline:Long) {
            val timer=Executors.newSingleThreadScheduledExecutor()
            try { timer.schedule({ Unit },deadline-System.currentTimeMillis(),TimeUnit.MILLISECONDS).get() }
            finally { timer.shutdownNow() }
        }
        suspend fun intervene(row:PlannerEntity, channel:String, n:Int) {
            if(channel=="history" || resuming) return
            if(n==1) {
                if(channel=="chat") {
                    if(k=="expire") {
                        untilWall(expiresAt-600)
                        check(System.currentTimeMillis()<expiresAt)
                        s.log("remaining",expiresAt-System.currentTimeMillis())
                    }
                    acceptedRow=row
                    rootBefore=dao.getTask("r4-a")
                    s.log("claim",row.status+"/"+if(partial) "partial" else "closed")
                    check(if(partial) JSONObject(row.stageChainState).has("partialOffered")
                        else JSONObject(row.stageChainState).getBoolean("closed"))
                }
                if(channel==if(k in setOf("speechGap","voiceStale")) "voice" else "chat") {
                    when {
                        gap -> writer()
                        k=="typedPriorities" -> { neutral(41); neutral(52) }
                        blocked || k=="priority" -> neutral(41)
                        k in setOf("sourceRollback","removePrior","replace","replace2","voiceStale") -> change(row)
                    }
                }
            } else if(n==2 && blocked) {
                s.log("interrupt",k)
                when(k) {
                    "sharedChange","sharedDelete" -> change(row)
                    "twice","second" -> neutral(52)
                    "regrant" -> { prefs.remoteReasoning=false; check(!prefs.remoteReasoning); prefs.remoteReasoning=true }
                    "profile" -> check(prefs.selectChatHistoryProfile("00000000-0000-4000-8000-000000000004"))
                    "session" -> check(prefs.rotateChatHistorySession())
                    "export" -> check(prefs.storeLimit(owner,true,emptySet()))
                    "stop" -> {
                        ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.STOPPED)
                        check(ExecutionControl.state(ctx)==ExecutionControl.State.STOPPED)
                    }
                    "cancelSecond" -> coroutineContext.job.cancel()
                    "expire" -> {
                        untilWall(expiresAt+5)
                        check(System.currentTimeMillis()>expiresAt)
                        s.log("expired",System.currentTimeMillis()-expiresAt)
                    }

                }
                s.log("afterInterrupt",rights())
            }
        }
        fun app(who:String): Pair<AsuChatOrchestrator,MultiStepPlanner> {
            val chat=AsuChatOrchestrator(db,prefs)
            val access=db.plannerDao()
            val engine=field(chat,"multiStepPlanner").get(chat) as MultiStepPlanner
            val web=WebActionExecutor({_,_,_,_->null},searchWeb={ q ->
                calls+=q
                s.log("web",q)
                if(partial && q=="nilam") emptyList()
                else listOf(WebSearchHit("r4","https://example.org/r4-$q","synthetic-snippet"))
            })
            engine.actionDispatchOverride={ action,target,_,_,_,_,_,_ ->
                actions+=action
                s.log("action",action)
                check(action=="webSearch")
                web.executeWebSearch(target,ctx)
            }
            val provider=object:LlmProvider {
                override suspend fun generateResponse(prompt:String,systemInstruction:String?)=error("stream only")
                override fun streamResponse(prompt:String,systemInstruction:String?)=flow {
                    model.incrementAndGet()
                    s.log("model")
                    val step=PlanStep("kenari","find","webSearch","kenari")
                    emit("""{"type":"plan","goal":"$goal","steps":[${step.toJson()}]}""")
                }
            }
            val brain=AiBrain(prefs,{provider},{provider},{_,_->provider},{provider})
            field(chat,"aiBrain").set(chat,brain)
            field(chat,"twoBrainRouter").set(chat,TwoBrainRouter(brain,LocalCapabilityAdapter(chat.memoryManager),
                chat.memoryManager,currentScope={prefs.currentChatHistoryScope()}))
            chat.followUpBrainOverride={ model.incrementAndGet(); BrainResponse(BrainSource.ONLINE,"fixture","",false) }
            val observer=object:PlannerDao by access {
                var firstRead=true
                override suspend fun getTask(taskId:String):PlannerEntity? {
                    val row=access.getTask(taskId)
                    if(race && !resuming && firstRead && row!=null) {
                        firstRead=false
                        s.log("initial","$who/"+row.hashCode())
                        gate.await(10,TimeUnit.SECONDS)
                    }
                    return row
                }
                private suspend fun compete(old:PlannerEntity,next:PlannerEntity,cas:suspend ()->Int):Int {
                    val claim=next.stageChainState.contains("partialOffered") && !old.stageChainState.contains("partialOffered") ||
                        next.status==PlannerStatus.SUCCEEDED && next.stageChainState.contains("\"closed\":true")
                    if(claim && race && !resuming) {
                        s.log("beforeCas","$who/"+old.hashCode())
                        gate.await(10,TimeUnit.SECONDS)
                    }
                    val result=cas()
                    if(claim) {
                        s.log("cas","$who/$result/"+next.hashCode())
                        if(race && !resuming) {
                            if(result==1) {
                                withTimeout(10_000) { loser.await() }
                                check(access.getTask(old.taskId)==next)
                                s.log("owner",who)
                            } else lost.add(who)
                        }
                        if(k=="holdStale" && result==1) change(next)
                    }
                    return result
                }
                override suspend fun compareAndSet(expected:PlannerEntity,next:PlannerEntity)=
                    compete(expected,next) { access.compareAndSet(expected,next) }
                override suspend fun commitSearch(expected:PlannerEntity,next:PlannerEntity)=
                    compete(expected,next) { access.commitSearch(expected,next) }
                override suspend fun searchSnapshot(expected:PlannerEntity,partial:Boolean):List<String>? {
                    val channel=when {
                        !partial && claimCheck.compareAndSet(false,true) -> "close"
                        !partial && armed.compareAndSet(false,true) -> "prepare"
                        partial && !JSONObject(expected.stageChainState).has("partialOffered") -> "prepare"
                        !afterChat.get() -> "chat"
                        voiced && !afterVoice.get() -> "voice"
                        else -> "history"
                    }
                    val n=count(channel)
                    if(n==2 && channel=="chat" && k in setOf("lateRead","lateTake","cancelSecond")) {
                        @OptIn(InternalCoroutinesApi::class)
                        coroutineContext.job.invokeOnCompletion(onCancelling=true,invokeImmediately=true) {
                            if(it!=null) s.log("cancelSignal")
                        }
                    }
                    val seq=s.number.incrementAndGet()
                    s.log("enter","$seq/$channel/$n")
                    if(channel=="chat" && n==2 && k=="lateRead") s.delayed={ blockThroughDeadline(firstConflict,s) }
                    val concurrent=if(k=="overlap" && channel=="chat" && n==2) {
                        scope.async(s.outside.asContextElement(true)) {
                            other.openHelper.readableDatabase.query(
                                "SELECT steps_json FROM planner_tasks WHERE taskId=?",arrayOf(expected.taskId)
                            ).use { check(it.moveToFirst() && it.getString(0)==expected.stepsJson) }
                            s.log("outsideExit")
                        }.also { check(s.reading.await(5,TimeUnit.SECONDS)) }
                    } else null
                    val raw=try {
                        withContext(s.round.asContextElement(seq)) { access.searchSnapshot(expected,partial) }
                    } finally {
                        if(concurrent!=null) {
                            s.readDone.countDown()
                            concurrent.await()
                        }
                    }
                    val read=s.reads.getValue(seq)
                    s.log("snapshot","$seq/"+read.keys.sorted().joinToString()+"/"+(raw?.size ?: -1))
                    check(read.values.all { it.get()==1 })
                    if(channel=="prepare" && n==1 && (gap || blocked || k=="typedPriorities" || k=="priority" || k=="quiet" || k=="voice" || k=="partial")) queueB()
                    if(raw!=null && channel in setOf("chat","voice")) intervene(expected,channel,n)
                    s.log("daoExit",seq)
                    return raw
                }
            }
            field(chat,"plannerDao").set(chat,observer)
            field(chat,"stageChainCheckpoints").set(chat,StageChainCheckpointRepository(observer))
            if(k=="historyConflict") {
                val historyDao=db.chatDao()
                field(chat,"chatDao").set(chat,object:com.example.asu.memory.ChatDao by historyDao {
                    override suspend fun insertMessage(message:com.example.asu.memory.MessageEntity):Long {
                        val id=historyDao.insertMessage(message)
                        if("https://" in message.content && historyWrites.incrementAndGet()==1) {
                            s.log("tentativeHistory",id)
                            db.openHelper.writableDatabase.execSQL("UPDATE planner_tasks SET priority=priority WHERE taskId='r4-a'")
                        }
                        return id
                    }
                    override suspend fun deleteMessageById(messageId:Long):Int {
                        val id=messageId
                        val n=historyDao.deleteMessageById(id)
                        check(historyDao.getRecentMessages(20).none { it.id==id })
                        s.log("removed",id)
                        return n
                    }
                })
            }
            return chat to engine
        }
        fun isResult(text:String)="https://" in text || "Tujuan selesai" in text || "Bagian yang belum tersedia" in text
        fun listener(who:String)=object:ChatOrchestratorListener {
            override fun onUserMessageAdded(text:String) {}
            override fun onProcessingStateChanged(isProcessing:Boolean) {}
            override fun onAiMessageAdded(text:String) { if(isResult(text)) s.log("render",text) }
            override fun onAiMessageUpdated(text:String)=onAiMessageAdded(text)
            override fun onSpeechRequested(text:String) { if(isResult(text)) s.log("speak",text) }
            override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                s.atOffer()
                val c=if(speech) "voice" else "chat"
                s.log("offer","$who/$c")
                retained.forEach { check(it()==null); s.log("old") }
                retained+=take
                if(k=="absent" || k=="hollow") {
                    s.log("untaken",k)
                    return k=="hollow"
                }
                if(k=="retained") {
                    check(workers.submit<Boolean> { take()==null }.get(2,TimeUnit.SECONDS))
                    s.log("foreign")
                }
                if(k=="lateTake" && firstConflict!=0L) blockThroughDeadline(firstConflict,s)
                val text=take()
                s.log("take",text ?: "-")
                check(take()==null)
                if(text==null) {
                    if(firstConflict==0L) firstConflict=s.time()
                    s.log("ack",false)
                    s.conflictOwner.compareAndSet(null,who)
                    s.empty.set(true)
                    return false
                }
                if(speech) { voices+=text; afterVoice.set(true) } else { chats+=text; afterChat.set(true) }
                if(k=="negative" || speech && k=="speechUnknown") { s.log("ack",false); return false }
                if(k=="thrown") { s.log("throw"); throw CallbackFailure() }
                if(k=="cancelled") { s.log("cancel"); throw CancellationException("after take") }
                if(speech) onSpeechRequested(text) else onAiMessageAdded(text)
                if(k=="historyOff") { check(prefs.setChatHistoryContextPermission(false)); s.log("revoked") }
                s.log("ack",true)
                return true
            }
        }
        val state=ChainState("r4-a",goal,false,1,if(shared) 2 else 0,if(shared) 2 else 0,"",requestSequence=23,
            savedAt=if(k=="expire") expiresAt-StageChainStore.MAX_AGE_MS else System.currentTimeMillis())
        val row=task(state,if(shared) terms.take(1) else terms)
        val (chat,engine)=app("A")
        var status=""
        var outcome:GoalExecutionState?=null
        suspend fun follow(c:AsuChatOrchestrator,who:String) {
            suspend fun invoke()=c.runStageFollowUp(state.chainId,23,row.taskId,status,goal,false,1,
                state.repairsLeft,state.checksLeft,"",ctx,listener(who),outcome)
            if(k=="noHistory") invoke() else c.withCurrentConversationScope { invoke() }
            s.log("finished",who)
            if(who in lost) loser.complete(Unit)
        }
        suspend fun run() {
            if(voiced) { chat.handleMessage(goal,ctx,listener("A")); return }
            if(k=="unknown") {
                val frozen=state.copy(obligations=SearchObligations.start(goal,state.chainId,23,owner),
                    recovery=RecoveryLog(reserved=true))
                val unknown=row.copy(status=PlannerStatus.RESULT_UNKNOWN,checkpoint="uncertain-r4",
                    stepsJson=PlannerEntity.serializeSteps(row.parseSteps().map { it.copy(status=PlannerStatus.RESULT_UNKNOWN) }),
                    stageChainState=StageChainStore.toJson(frozen).toString())
                check(ManagedPlan.publish(db,ctx,unknown,owner))
                status=unknown.status
            } else {
                check(ManagedPlan.publish(db,ctx,row,owner))
                val execution=engine.executeQueuedPlan(row,ctx,onExecutionEvent={ s.log("event",it.status) })
                status=execution.status
                outcome=execution.goalState
            }
            if(race) coroutineScope {
                val rival=app("B").first
                listOf(
                    async(Dispatchers.IO + CoroutineName("A")) { follow(chat,"A") },
                    async(Dispatchers.IO + CoroutineName("B")) { follow(rival,"B") }
                ).awaitAll()
            } else follow(chat,"A")
        }
        try {
            supervisorScope {
                try { async(s.turn) { run() }.await() }
                catch(_:CancellationException) { check(k in setOf("cancelSecond","cancelled")); s.log("cancelReturn") }
                catch(_:CallbackFailure) { check(k=="thrown"); s.log("throwReturn") }
                catch(_:OuterSql30.LostEnd) { check(k=="commitUnknown"); s.log("historyUnknown") }
            }
            s.log("return")
            if(k in setOf("longWriter","lateRead","lateTake")) {
                check(firstConflict>0 && s.time()-firstConflict>=1_490_000)
            }
            if(k=="longWriter") s.release.countDown()
            writing?.await()
            withTimeout(3000) { waiting?.await() }
            if(gap) {
                check(s.updated.get() && s.inserted.get())
                for(view in setOf(b,dao)) {
                    val p=view.getTask(parent.taskId)
                    val c=view.getTask(child.taskId)
                    check(if(rollback) p==parent && c==null else p==parent.copy(stageChainState=RETIRED_CHAIN) && c==child)
                    s.log("readB",if(rollback) "original" else "child+retired")
                    val a=checkNotNull(acceptedRow)
                    val persisted=checkNotNull(view.getTask(a.taskId))
                    check(persisted==a || partial && persisted.stageChainState==RETIRED_CHAIN &&
                        persisted.copy(stageChainState=a.stageChainState,updatedAt=a.updatedAt)==a)
                    if(a.taskId!="r4-a") check(view.getTask("r4-a")==rootBefore)
                    s.log("readA",persisted.status)
                }
            }
            if(k=="endFailure") {
                val fresh=SearchHandoff { true }
                check(fresh.send { test -> if(test()) SearchHandoff.Outcome.ACCEPTED else SearchHandoff.Outcome.STOP })
                b.getTask(parent.taskId)!!
                s.log("healthy")
            }
            s.log("rights",rights())
            val sel=s.selects.get()
            val wr=s.writes.get()
            fun matches(messages:List<com.example.asu.memory.MessageEntity>)=messages.filter { isResult(it.content) }
            val before=matches(db.chatDao().getRecentMessages(100))
            val last=dao.getTask("r4-a")
            s.log("beforeReopen",listOf(chats.size,voices.size,before.size).joinToString())
            if(dual) other.close()
            db.close()
            db=open(3)
            AppDatabase.setInstanceForTest(db)
            check(matches(db.chatDao().getRecentMessages(100))==before)
            s.log("reopen")
            if(race) {
                resuming=true
                check(db.plannerDao().getTask("r4-a")==last)
                s.log("resume",last!!.status)
                follow(app("resume").first,"resume")
                check(db.plannerDao().getTask("r4-a")==last)
                if(k=="unknown") check(last.status=="RESULT_UNKNOWN" && last.checkpoint=="uncertain-r4")
            }
            val persisted=matches(db.chatDao().getRecentMessages(100))
            check(persisted.all { it.ownerProfileId==owner.profileId && it.conversationSessionId==owner.sessionId && it.role=="ai" })
            s.log("ownerOk",persisted.size)
            withContext(Dispatchers.Main) { retained.forEach { check(it()==null); s.log("late") } }
            var closed=0
            var claimed=0
            val journal=JSONArray()
            val previous=mutableMapOf<String,String>()
            val sql=db.openHelper.writableDatabase
            sql.query("SELECT * FROM r4j ORDER BY rowid").use { cur ->
                while(cur.moveToNext()) {
                    val id=cur.getString(0)
                    val env=cur.getString(2)
                    val json=if(env.startsWith("{")) JSONObject(env) else JSONObject()
                    val flag=when {
                        json.optBoolean("closed") -> when {
                            cur.getString(1)!=PlannerStatus.SUCCEEDED -> "cleanup"
                            previous[id]==env -> "unchangedClosed"
                            else -> { closed++; "closed" }
                        }
                        json.has("partialOffered") -> { claimed++; "partial" }
                        env==RETIRED_CHAIN -> "retired"
                        else -> "open"
                    }
                    previous[id]=env
                    journal.put((s.ids[id] ?: "A")+"/"+cur.getString(1)+"/"+flag)
                }
            }
            val effects=sql.query("SELECT (SELECT count(*) FROM d_verified_action_experiences)+(SELECT count(*) FROM memory_facts)")
                .use { check(it.moveToFirst()); it.getInt(0) }
            val body=buildList {
                for(q in (if(partial) terms.take(1) else terms)) add("• $q — https://example.org/r4-$q")
                if(partial) {
                    add("Bagian yang belum tersedia — nilam")
                    add("Pencarian tidak menemukan hasil. Coba kueri alternatif.")
                } else add("✅ Tujuan selesai dan bukti hasil terverifikasi: Semua hasil pencarian terverifikasi.")
            }.joinToString("\n")
            val metricDelta=LocalMetrics.snapshot(ctx).plannerTasksCompleted-metric
            val actual="${chats.size}${voices.size}${persisted.size}"
            d.put("chat",JSONArray(chats)).put("voice",JSONArray(voices)).put("history",JSONArray(persisted.map { it.content }))
                .put("counts",actual).put("closed",closed).put("partial",claimed).put("journal",journal)
                .put("select",sel).put("writes",wr).put("mainSql",s.mainSql.get()).put("metric",metricDelta)
                .put("effects",effects).put("model",model.get()).put("actions",JSONArray(actions)).put("web",JSONArray(calls))
                .put("rounds",JSONObject(counts.mapValues { it.value.get() }))
            if(k=="expire") check(System.currentTimeMillis()>expiresAt)
            if(k=="overlap") check(s.reading.count==0L && s.readDone.count==0L)
            if(k in setOf("endFailure","commitUnknown")) check(s.lostEnd.get())
            if(k=="historyConflict") check(historyWrites.get()==2)
            check(s.mainSql.get()==0 && effects==0)
            check(counts.filterKeys { it!="prepare" }.values.all { it.get()<=2 })
            check(calls.toList()==if(k=="unknown") emptyList() else terms)
            check(actions.size==calls.size && model.get()==if(voiced) 1 else 0)
            val full=if(partial || k=="unknown") 0 else 1
            check(closed==full && metricDelta.toInt()==full && claimed==if(partial) 1 else 0)
            check((chats+voices+persisted.map { it.content }).all { it==body })
            check(persisted==before)
            if(hold) check(retained.isEmpty())
            d.put("fixture",true)
            if (k=="typedPriorities") check(counts["chat"]?.get()==1)
            check(actual==expected) { "$k received $actual expected $expected" }
        } finally {
            s.release.countDown()
            scope.cancel()
            if(dual && other.isOpen) other.close()
            db.close()
            ctx.deleteDatabase(name)
        }
    }

    private val lost=ConcurrentHashMap.newKeySet<String>()
    private class CallbackFailure:IllegalStateException()
    private fun blockThroughDeadline(start:Long,s:OuterSql30) {
        check(start>0)
        val due=start+1_600_000
        val timer=Executors.newSingleThreadScheduledExecutor()
        try {
            timer.schedule({ Unit },due-s.time(),TimeUnit.MICROSECONDS).get()
            check(s.time()>=due)
            // PAUSED does not advance Android elapsed time during the real wait.
            org.robolectric.shadows.ShadowSystemClock.simulateDeepSleep(java.time.Duration.ofMillis(1600))
            s.log("nativeReturn")
        } finally { timer.shutdownNow() }
    }

    @Test fun voice()=runCase("voice","111")
    @Test fun commit1()=runCase("commit1","111")
    @Test fun commit2()=runCase("commit2","111")
    @Test fun rollback1()=runCase("rollback1","111")
    @Test fun rollback2()=runCase("rollback2","111")
    @Test fun partial()=runCase("partial","101")
    @Test fun partialCommit1()=runCase("partialCommit1","101")
    @Test fun partialCommit2()=runCase("partialCommit2","101")
    @Test fun partialRollback1()=runCase("partialRollback1","101")
    @Test fun partialRollback2()=runCase("partialRollback2","101")
    @Test fun typedPriorities()=runCase("typedPriorities","101")
    @Test fun priority()=runCase("priority","101")
    @Test fun sourceRollback()=runCase("sourceRollback","101")
    @Test fun speechGap()=runCase("speechGap","111")
    @Test fun historyConflict()=runCase("historyConflict","101")
    @Test fun noHistory()=runCase("noHistory","100")
    @Test fun replace()=runCase("replace","000")
    @Test fun removePrior()=runCase("removePrior","000")
    @Test fun replace2()=runCase("replace2","000")
    @Test fun sharedChange()=runCase("sharedChange","000")
    @Test fun sharedDelete()=runCase("sharedDelete","000")
    @Test fun regrant()=runCase("regrant","000")
    @Test fun profile()=runCase("profile","000")
    @Test fun session()=runCase("session","000")
    @Test fun export()=runCase("export","000")
    @Test fun stop()=runCase("stop","000")
    @Test fun cancelSecond()=runCase("cancelSecond","000")
    @Test fun expire()=runCase("expire","000")
    @Test fun voiceStale()=runCase("voiceStale","100")
    @Test fun historyOff()=runCase("historyOff","100")
    @Test fun negative()=runCase("negative","100")
    @Test fun thrown()=runCase("thrown","100")
    @Test fun cancelled()=runCase("cancelled","100")
    @Test fun absent()=runCase("absent","000")
    @Test fun hollow()=runCase("hollow","000")
    @Test fun retained()=runCase("retained","101")
    @Test fun speechUnknown()=runCase("speechUnknown","111")
    @Test fun commitUnknown()=runCase("commitUnknown","101")
    @Test fun fullRace()=runCase("fullRace","101")
    @Test fun partialRace()=runCase("partialRace","101")
    @Test fun unknown()=runCase("unknown","000")
    @Test fun nestedCommit1()=runCase("nestedCommit1","101")
    @Test fun nestedCommit2()=runCase("nestedCommit2","101")
    @Test fun nestedOuter1()=runCase("nestedOuter1","101")
    @Test fun nestedOuter2()=runCase("nestedOuter2","101")
    @Test fun nestedChild1()=runCase("nestedChild1","101")
    @Test fun nestedChild2()=runCase("nestedChild2","101")
    @Test fun twice()=runCase("twice","000")
    @Test fun longWriter()=runCase("longWriter","000")
    @Test fun lateRead()=runCase("lateRead","000")
    @Test fun lateTake()=runCase("lateTake","000")
    @Test fun cancelWaiter()=runCase("cancelWaiter","101")
    @Test fun endFailure()=runCase("endFailure","000")
    @Test fun quiet()=runCase("quiet","101")
    @Test fun neutral()=runCase("neutral","101")
    @Test fun overlap()=runCase("overlap","101")
    @Test fun second()=runCase("second","000")
}
