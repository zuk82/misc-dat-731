package com.example.asu.chat

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.example.asu.core.SearchPublication
import com.example.asu.executor.WebActionExecutor
import com.example.asu.memory.AppDatabase
import com.example.asu.metrics.LocalMetrics
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.web.WebSearchHit
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.atomic.AtomicInteger

/** Additional diagnostics only. Never included in the six paired contrasts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class PublicationGuard30Test {
    private val ctx=RuntimeEnvironment.getApplication()
    private val prefs=UserPrefs(ctx)
    private val name="pub-guard-${System.nanoTime()}.db"
    private lateinit var db:AppDatabase
    private val dao get()=db.plannerDao()
    private val goal="Cari samudra"
    private val calls=AtomicInteger()
    private val id="guard-r2"

    @Before fun setup() {
        check(prefs.currentChatHistoryScope()!=null)
        prefs.activeMemoryEnabled=true
        prefs.remoteReasoning=true
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        db=AppDatabase.create(ctx,name,true)
    }

    @After fun close() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }

    private suspend fun run(backend:PlannerDao=dao, event:(PlannerExecutionEvent)->Unit = {}):PlanExecutionResult {
        val chain=ChainState(id,goal,false,1,2,2,"",requestSequence=32)
        val row=PlannerEntity(id,goal,PlannerStatus.PLANNED,
            PlannerEntity.serializeSteps(listOf(PlanStep("lookup","atlas","webSearch","samudra"))),
            stageChainState=StageChainStore.toJson(chain).toString())
        check(ManagedPlan.publish(db,ctx,row,prefs.recoveryScope()))
        val planner=MultiStepPlanner(backend, AsuChatOrchestrator(db,prefs).memoryManager)
        planner.actionDispatchOverride={ _,target,_,_,_,_,_,_ ->
            calls.incrementAndGet()
            WebActionExecutor({_,_,_,_->null},searchWeb={
                listOf(WebSearchHit("Atlas","https://example.org/atlas-samudra","PRIVATE_SNIPPET"))
            }).executeWebSearch(target,ctx)
        }
        return planner.executeQueuedPlan(row,ctx,onExecutionEvent=event)
    }

    private fun receive(mode:String)=runBlocking {
        val chat=AsuChatOrchestrator(db,prefs)
        val result=run()
        check(result.goalVerified)
        val jobs=chat.javaClass.getDeclaredField("stageChainJobs").apply { isAccessible=true }.get(chat) as StageChainJobRegistry
        check(jobs.register(id))
        val outputs=mutableListOf<String>()
        var offers=0
        var retained:(()->String?)?=null
        var second:String?="not attempted"
        val listener=object:ChatOrchestratorListener {
            override fun onUserMessageAdded(text:String) {}
            override fun onAiMessageAdded(text:String) { outputs+=text }
            override fun onAiMessageUpdated(text:String) { outputs+=text }
            override fun onSpeechRequested(text:String) { outputs+=text }
            override fun onProcessingStateChanged(isProcessing:Boolean) {}
            override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                offers++
                retained=take
                when(mode) {
                    "stop" -> check(jobs.requestStopIfActive(id))
                    "export" -> { prefs.remoteReasoning=false; prefs.remoteReasoning=true }
                    "owner" -> check(prefs.selectChatHistoryProfile("00000000-0000-4000-8000-000000000032"))
                    "cancel" -> throw CancellationException("lost")
                }
                val sent=super.onSearchReady(speech,take)
                second=take()
                return sent
            }
        }
        val stopped=runCatching {
            chat.withCurrentConversationScope {
                chat.runStageFollowUp(id,32,id,result.status,goal,false,1,2,2,"",ctx,listener,result.goalState)
            }
        }.exceptionOrNull()
        check(offers==1 && retained!=null && retained!!()==null)
        check(if(mode=="cancel") stopped is CancellationException else stopped==null && second==null)
        val expected=if(mode=="positive") 1 else 0
        check(outputs.size==expected && db.chatDao().getRecentMessages(5).map { it.content }==outputs)
        if(expected==1) check("atlas-samudra" in outputs.single() && "Tujuan selesai" in outputs.single())
        val projected = db.openHelper.writableDatabase.query(
            "SELECT (SELECT count(*) FROM d_verified_action_experiences)+(SELECT count(*) FROM memory_facts)"
        ).use { check(it.moveToFirst()); it.getInt(0) }
        check(projected==0)
        db.close()
        StageChainStore.clearAllForTest()
        db=AppDatabase.create(ctx,name,true)
        val row=requireNotNull(dao.getTask(id))
        check(JSONObject(row.stageChainState).getBoolean("closed"))
        check(dao.searchSnapshot(row)?.size==1)
        if(mode=="cancel") {
            val fresh=AsuChatOrchestrator(db,prefs)
            fresh.withCurrentConversationScope {
                fresh.runStageFollowUp(id,32,id,result.status,goal,false,1,2,2,"",ctx,listener,result.goalState)
            }
            check(offers==1 && outputs.isEmpty() && db.chatDao().getRecentMessages(5).isEmpty())
        }
        check(calls.get()==1)
        println("R2GUARD|$mode|offers=$offers|delivery=$expected|history=$expected|memory=on|projection=$projected|reopened=closed|web=1")
    }

    @Test fun singleUse()=receive("positive")
    @Test fun stopAtReceiver()=receive("stop")
    @Test fun exportOffOn()=receive("export")
    @Test fun ownerAtReceiver()=receive("owner")
    @Test fun cancelledReceiver()=receive("cancel")

    @Test fun invalidateBeforeMetric()=runBlocking {
        val before=LocalMetrics.snapshot(ctx).plannerTasksCompleted
        var rounds=0
        var successEvents=0
        val observing=object:PlannerDao by dao {
            override suspend fun searchSnapshot(expected:PlannerEntity,partial:Boolean):List<String>? {
                val read=dao.searchSnapshot(expected,partial)
                if(expected.status=="SUCCEEDED" && ++rounds==2) {
                    check(read?.size==1)
                    dao.deleteTask(id)
                }
                return read
            }
        }
        val execution=run(observing) { if(it.status=="SUCCEEDED") successEvents++ }
        check(rounds==2 && dao.getTask(id)==null && !execution.goalVerified && calls.get()==1)
        check(LocalMetrics.snapshot(ctx).plannerTasksCompleted==before && successEvents==0)
        println("R2GUARD|beforeMetric|successEvents=0|metric=0|web=1|priorCommit=true")
    }

    @Test fun writersRollbackAndFailure()=runBlocking {
        val sql=db.openHelper.writableDatabase
        val row=PlannerEntity(id,goal,PlannerStatus.PLANNED,"[]")
        val first=SearchPublication.observe()
        dao.insertOrUpdateTask(row)
        check(!first())
        val before=SearchPublication.observe()
        val compiled=sql.compileStatement("UPDATE planner_tasks SET priority=priority+1 WHERE taskId=?")
        compiled.bindString(1,id)
        check(before())
        sql.beginTransaction()
        try { check(compiled.executeUpdateDelete()==1) }
        finally { sql.endTransaction(); compiled.close() }
        check(!before() && dao.getTask(id)==row)
        val write=SearchPublication.observe()
        check(sql.update("planner_tasks",SQLiteDatabase.CONFLICT_ABORT, ContentValues().apply { put("priority",2) },
            "taskId=?",arrayOf(id))==1 && !write())
        val failed=SearchPublication.observe()
        check(runCatching { sql.execSQL("UPDATE planner_tasks SET no_such_column=1") }.isFailure)
        check(!failed() && SearchPublication.observe()())
        val cleanup=SearchPublication.observe()
        dao.clearAllTasks()
        check(!cleanup() && dao.getTask(id)==null)
        val started=CompletableDeferred<Unit>()
        val release=java.util.concurrent.CountDownLatch(1)
        val old=SearchPublication.observe()
        val other=launch(Dispatchers.IO) {
            SearchPublication.changing {
                started.complete(Unit)
                check(release.await(10,java.util.concurrent.TimeUnit.SECONDS))
            }
        }
        withTimeout(10000) { started.await() }
        val during=SearchPublication.observe()
        try { check(!old() && !during()) } finally { release.countDown() }
        other.join()
        check(!during() && SearchPublication.observe()())
        println("R2GUARD|insert|compiledRollback|directUpdate|error|clear|overlap|released")
    }
}
