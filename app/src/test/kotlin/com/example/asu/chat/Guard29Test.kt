package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.core.FailureSignal
import com.example.asu.executor.*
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class Guard29Test {
    private val ctx=RuntimeEnvironment.getApplication()
    private val prefs=UserPrefs(ctx)
    private val name="guard29-${System.nanoTime()}.db"
    private lateinit var db: AppDatabase
    private val dao get()=db.plannerDao()
    private val goal="Cari lumut atau paku lalu cari akar"
    private val first=PlanStep("one","first","webSearch","lumut")
    private val tail=PlanStep("two","second","webSearch","akar")
    private val io=AtomicInteger()
    private val callbacks=AtomicInteger()

    @Before fun setup() {
        check(prefs.currentChatHistoryScope()!=null)
        prefs.activeMemoryEnabled=false
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        db=AppDatabase.create(ctx,name,true)
    }
    @After fun end() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }
    private fun chain(id:String="root",text:String=goal)=ChainState(id,text,false,1,2,2,"",requestSequence=9,
        obligations=SearchObligations.start(text,id,9,prefs.recoveryScope()))
    private fun row(state:ChainState=chain(),steps:List<PlanStep> = listOf(first,tail)) =
        PlannerEntity(state.taskId,state.goal,PlannerStatus.PLANNED,PlannerEntity.serializeSteps(steps),
            stageChainState=StageChainStore.toJson(state).toString())
    private fun planner(chat:AsuChatOrchestrator):MultiStepPlanner =
        (chat.javaClass.getDeclaredField("multiStepPlanner").apply { isAccessible=true }.get(chat) as MultiStepPlanner)
            .apply {
                actionDispatchOverride={ _,target,_,_,_,_,_,_ ->
                    io.incrementAndGet()
                    WebActionExecutor({_,_,_,_->null},searchWeb={
                        listOf(WebSearchHit(target,"https://example.org/$target","source"))
                    }).executeWebSearch(target,ctx)
                }
            }
    private suspend fun publish(task:PlannerEntity) {
        check(ManagedPlan.publish(db,ctx,task,prefs.recoveryScope()))
    }
    private fun listener(crash:Boolean=false) = object:ChatOrchestratorListener {
        override fun onUserMessageAdded(text:String) {}
        override fun onAiMessageUpdated(text:String) {}
        override fun onSpeechRequested(text:String) {}
        override fun onProcessingStateChanged(isProcessing:Boolean) {}
        override fun onAiMessageAdded(text:String) {
            if("Tujuan selesai" in text) {
                callbacks.incrementAndGet()
                if(crash) throw CancellationException("after callback")
            }
        }
    }

    @Test fun prematureSuccessAndRollback()=runBlocking {
        val root=row()
        publish(root)
        val app=AsuChatOrchestrator(db,prefs)
        val engine=planner(app)
        check(engine.executeQueuedPlan(root,ctx).goalVerified)
        val saved=dao.getTask("root")!!
        check(dao.compareAndSet(root,root)==0)
        val json=JSONObject(saved.stageChainState)
        val steps=saved.parseSteps()
        fun invalid(candidate:PlannerEntity) {
            check(!ManagedPlan.admitted(ctx,candidate,true))
            check(PlannerCompletionPolicy.pending(ctx,candidate,candidate.parseSteps()))
        }
        invalid(saved.copy(stageChainState=root.stageChainState))
        invalid(saved.copy(stepsJson=PlannerEntity.serializeSteps(steps.take(1))))
        invalid(saved.copy(stepsJson=PlannerEntity.serializeSteps(steps.map { it.copy(result="old") })))
        invalid(saved.copy(stepsJson=PlannerEntity.serializeSteps(steps.map { it.copy(stepId="x"+it.stepId) })))
        for (key in listOf("obligationVersion","obligations","obligationSeal","recoverySeal")) {
            val bad=JSONObject(json.toString()).apply { remove(key) }
            check(runCatching { StageChainStore.fromJson(bad) }.isFailure)
        }
        val legacy=JSONObject(json.toString())
        listOf("obligations","obligationVersion","obligationSeal").forEach { legacy.remove(it) }
        invalid(saved.copy(stageChainState=legacy.toString()))
        val wrong=JSONObject(json.toString()).put("obligationVersion",92)
        check(runCatching { StageChainStore.fromJson(wrong) }.isFailure)
        val changed=JSONObject(json.toString())
        changed.getJSONObject("obligations").getJSONArray("items").getJSONArray(1).put(1,"PLANNED")
        check(runCatching { StageChainStore.fromJson(changed) }.isFailure)
        check(dao.getTask("root")==saved && io.get()==2)
    }

    @Test fun deliveryAndLateCallback()=runBlocking {
        val app=AsuChatOrchestrator(db,prefs)
        val engine=planner(app)
        val root=row()
        publish(root)
        check(engine.executeQueuedPlan(root,ctx).goalVerified)
        suspend fun deliver(crash:Boolean)=app.withCurrentConversationScope {
            app.runStageFollowUp("root",9,"root",PlannerStatus.SUCCEEDED,goal,false,1,2,2,"",ctx,listener(crash))
        }
        check(runCatching { deliver(true) }.exceptionOrNull()?.message=="after callback")
        deliver(false)
        val row=dao.getTask("root")!!
        check(JSONObject(row.stageChainState).getBoolean("closed"))
        check(callbacks.get()==1 && db.chatDao().getRecentMessages().none { "Tujuan selesai" in it.content })
        check(engine.resumeTask("root",ctx).goalVerified && io.get()==2)
        check(prefs.rotateChatHistorySession())
        check(!engine.resumeTask("root",ctx).goalVerified && io.get()==2)
        println("GUARD29|delivered=1|history=0|readable=1|afterRotation=0|io=2")
    }

    @Test fun staleSessionAndStopAtQueue()=runBlocking {
        val engine=planner(AsuChatOrchestrator(db,prefs))
        val root=row()
        publish(root)
        check(prefs.rotateChatHistorySession())
        check(!engine.executeQueuedPlan(root,ctx).goalVerified && io.get()==0)
        val next=row(chain("other"))
        publish(next)
        check(!engine.executeQueuedPlan(next,ctx,shouldStopBeforeNextStep={ true }).goalVerified)
        check(io.get()==0 && LocalMetrics.snapshot(ctx).plannerTasksCompleted==0)
    }

    @Test fun publicationRaceAndCache()=runBlocking {
        val app=AsuChatOrchestrator(db,prefs)
        val engine=planner(app)
        val root=row()
        publish(root)
        check(engine.executeQueuedPlan(root,ctx).goalVerified)
        StageChainStore.save(ctx,chain())
        val actual=dao.getTask("root")!!
        val repo=StageChainCheckpointRepository(dao)
        check(repo.latest(ctx).single().obligations!!.complete)
        val contenders=coroutineScope {
            List(2) { async(Dispatchers.IO) { repo.clear(ctx,"root",actual) } }.awaitAll()
        }
        check(contenders.count { it }==1 && repo.latest(ctx).isEmpty() && StageChainStore.all(ctx).isEmpty())
        check(engine.resumeTask("root",ctx).goalVerified && io.get()==2)
        println("GUARD29|cas=1/2|cache=0|io=2")
    }

    @Test fun budgetAndCapacity() {
        val state=chain()
        val root=row(state)
        val example=first.copy(status=PlannerStatus.FAILED,failureSignal=FailureSignal.EMPTY_SEARCH)
        val history=RecoveryPolicy.collect(RecoveryLog(),root,(1..8).map {
            example.copy(stepId="p$it",target=if(it==8) "lumut" else "q$it")
        },false)!!
        val full=state.copy(recovery=history,repairsLeft=1,checksLeft=0)
        val data=StageChainStore.toJson(full)
        val restored=StageChainStore.fromJson(data)
        check(restored==full && restored.obligations!!.items.size==2)
        check(SearchObligations.remaining(root,restored.obligations!!,history,listOf(example,tail))==null)
        check(RecoveryPolicy.collect(history,root,listOf(tail.copy(status=PlannerStatus.RESULT_UNKNOWN)),false)==null)
        check(runCatching { StageChainStore.fromJson(JSONObject(data.toString()).put("repairsLeft",2)) }.isFailure)
        val size=data.toString().toByteArray().size
        listOf("obligations","obligationVersion","obligationSeal").forEach { data.remove(it) }
        val log=data.toString().toByteArray().size
        listOf("recovery","recoveryVersion","recoverySeal").forEach { data.remove(it) }
        val added=log-data.toString().toByteArray().size
        check(size-log<=2048 && added<=4096)
        println("GUARD29|full=8|recovery=$added|obligations=${size-log}|repairs=1|checks=0|io=0")
    }

    @Test fun blockedConditionsAndStaleAdapter() {
        check(SearchObligations.ambiguous("Cari aren lalu cari sagu jika murah"))
        check(SearchObligations.ambiguous("Cari aren atau nira lalu cari aren"))
        val step=first.copy(target="lumut")
        val result=WebActionExecutor({_,_,_,_->null},searchWeb={
            listOf(WebSearchHit("lumut","https://example.org/x","sample"))
        }).executeWebSearch(step.target,ctx)
        check(SearchObligations.matches(result,step,0))
        check(!SearchObligations.matches(result,step,result.searchObservation!!.started+1))
        check(!SearchObligations.matches(result.copy(message="stale"),step,0))
        check(!SearchObligations.matches(result,tail,0))
        val wrong=first.copy(action="webOpen",target="https://example.org/x")
        val state=chain()
        check(!SearchObligations.permits(row(),state.obligations!!,RecoveryLog(),wrong))
        check(!SearchObligations.permits(row(),state.obligations!!,RecoveryLog(),tail))
    }
    @Test fun checksPreserveParentAndOpenSlots()=runBlocking {
        val initial=row(steps=listOf(first))
        publish(initial)
        val engine=planner(AsuChatOrchestrator(db,prefs))
        check(!engine.executeQueuedPlan(initial,ctx).goalVerified)
        var parent=dao.getTask("root")!!
        val state=StageChainStore.fromJson(JSONObject(parent.stageChainState))
        val saved=state.obligations!!
        check(saved.items.map { it.state }==listOf(SearchState.VERIFIED,SearchState.PLANNED))
        val read=PlanStep("read","observe","readFile","/tmp/synthetic")
        val unknown=read.copy(stepId="unknown",action="appendFile",status=PlannerStatus.RESULT_UNKNOWN)
        val verified=RecoveryPolicy.collect(state.recovery,parent,parent.parseSteps(),false)!!
        var log=RecoveryPolicy.collect(verified,parent,listOf(unknown),false)!!
        val key=log.entries.single { it.proof==Proof.OPEN }.origin
        for (mode in listOf("INSPECT","VERIFY")) {
            val current=StageChainStore.fromJson(JSONObject(parent.stageChainState))
            val debit=current.copy(checksLeft=current.checksLeft-1,recovery=log.copy(reserved=true))
            val spent=parent.copy(stageChainState=StageChainStore.toJson(debit).toString())
            check(dao.compareAndSet(parent,spent)==1)
            val next=debit.copy(taskId=mode,stage=debit.stage+1,wantsContinue=true,recovery=log)
            val child=row(next,listOf(read))
            val forged=next.copy(obligations=SearchObligations.start(goal,"root",9,prefs.recoveryScope()))
            check(!ManagedPlan.publish(db,ctx,row(forged,listOf(read)),prefs.recoveryScope(),spent))
            check(ManagedPlan.publish(db,ctx,child,prefs.recoveryScope(),spent))
            val inspected=child.copy(status=PlannerStatus.FAILED,stepsJson=PlannerEntity.serializeSteps(
                listOf(read.copy(status=PlannerStatus.FAILED))))
            check(dao.compareAndSet(child,inspected)==1)
            parent=dao.getTask(mode)!!
            val snapshot=StageChainStore.fromJson(JSONObject(parent.stageChainState))
            check(snapshot.obligations==saved && snapshot.recovery.pending)
            log=RecoveryPolicy.collect(snapshot.recovery,parent,parent.parseSteps(),true)!!
            check(log.entries.any { it.origin==key && it.proof==Proof.OPEN })
            check(!RecoveryPolicy.permits(ctx,goal,log,tail))
            check(!SearchObligations.permits(parent,saved,log,tail))
            check(PlannerCompletionPolicy.pending(ctx,parent,parent.parseSteps()))
            println("GUARD29|$mode|stage=${snapshot.stage}|sequence=${snapshot.requestSequence}|slots=VP|unknown=1|checks=${snapshot.checksLeft}")
        }
        check(io.get()==1)
    }

    @Test fun retiredSourceMustMatch() = runBlocking {
        val initial = row(steps=listOf(first))
        publish(initial)
        val app = AsuChatOrchestrator(db,prefs)
        val engine = planner(app)
        val result = engine.executeQueuedPlan(initial,ctx)
        check(!result.goalVerified)
        app.withCurrentConversationScope {
            app.runStageFollowUp("root",9,"root",result.status,goal,false,1,2,2,"",ctx,listener(),result.goalState)
        }
        val final = dao.getAllTasks().single { it.status == PlannerStatus.SUCCEEDED }
        val prior = dao.getTask("root")!!
        val sources = SearchObligations.verifiedFindings(final,dao)!!
        check(sources.size == 2 && "lumut" in sources[0] && "akar" in sources[1])
        check(engine.resumeTask(final.taskId,ctx).goalVerified && io.get()==2)
        dao.insertOrUpdateTask(prior.copy(stepsJson=PlannerEntity.serializeSteps(
            prior.parseSteps().map { it.copy(result="changed") })))
        check(SearchObligations.verifiedFindings(final,dao)==null)
        check(!engine.resumeTask(final.taskId,ctx).goalVerified && io.get()==2)
        println("GUARD29|sources=2|modifiedAccepted=0|io=2")
    }

    @Test fun stopBetweenTargets()=runBlocking {
        val root=row()
        publish(root)
        val engine=planner(AsuChatOrchestrator(db,prefs))
        val result=engine.executeQueuedPlan(root,ctx,shouldStopBeforeNextStep={ io.get()>0 })
        check(!result.goalVerified && io.get()==1 && LocalMetrics.snapshot(ctx).plannerTasksCompleted==0)
        check(dao.getTask("root")!!.status!=PlannerStatus.SUCCEEDED)
    }
}
