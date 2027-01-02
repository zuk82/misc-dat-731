package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.core.FailureSignal
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.web.WebSearchHit
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CopyOnWriteArrayList

/** AC01 and AC10 controls added after R1. Do not pool with frozen CH28. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class Continuity28Test {
    private val ctx = RuntimeEnvironment.getApplication()
    private val name = "continuity28-${System.nanoTime()}.db"
    private lateinit var db: AppDatabase

    @Before fun setup() {
        requireNotNull(UserPrefs(ctx).currentChatHistoryScope())
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        db = AppDatabase.create(ctx,name,true)
    }
    @After fun cleanup() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }

    private fun revoke() {
        ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.PAUSED)
    }
    private fun export(stage: String) {
        var sent = 0
        val adapter = WebActionExecutor({_,_,_,_ ->
            if (stage=="pre") ActionResult(ActionStatus.REJECTED,"disabled") else null
        },searchWeb = {
            sent++
            revoke()
            if (stage=="during") throw java.net.SocketTimeoutException("diagnostic-only")
            listOf(WebSearchHit("private-result","https://example.org/control","sample"))
        })
        val r=adapter.executeWebSearch("delta",ctx)
        val row=PlannerEntity("root","Cari delta",PlannerStatus.FAILED,"[]")
        val step=PlanStep("p","","webSearch","delta",status=PlannerStatus.FAILED,failureSignal=r.failureSignal)
        val log=RecoveryPolicy.collect(RecoveryLog(),row,listOf(step),false)!!
        val attempt=log.entries.single()
        println("AC01|$stage|$sent|${attempt.cause}|${attempt.delivery}")
        check(r.status!=ActionStatus.SUCCEEDED && r.stdout.isBlank() && "private-result" !in r.message)
        check(!RecoveryPolicy.canPlan(ctx,row.userGoal,log,listOf(step)))
        check(!RecoveryPolicy.permits(ctx,row.userGoal,log,step.copy(stepId="new")))
        when (stage) {
            "pre" -> check(sent==0 && attempt.delivery==Delivery.NOT_SENT && attempt.cause==FailureSignal.EXPORT_DENIED)
            "during" -> check(sent==1 && attempt.delivery==Delivery.UNKNOWN && "diagnostic-only" !in r.message)
            else -> check(sent==1 && attempt.delivery==Delivery.SENT)
        }
    }
    @Test fun beforeSearch()=export("pre")
    @Test fun interruptedSearch()=export("during")
    @Test fun returnedSearch()=export("post")

    private fun retry(secondHit: Boolean, third: Boolean=false) = runBlocking {
        val targets = if (third) listOf("komet","nebula","pulsar") else listOf("hutan","sabana")
        val goal = "Cari " + targets.joinToString(" lalu cari ")
        val steps = targets.mapIndexed { i, q -> PlanStep("s$i","Pencarian","webSearch",q) }
        val state = ChainState("root",goal,false,1,2,2,"",requestSequence=1)
        val root = PlannerEntity("root",goal,PlannerStatus.PLANNED,PlannerEntity.serializeSteps(steps),
            stageChainState=StageChainStore.toJson(state).toString())
        check(ManagedPlan.publish(db,ctx,root,UserPrefs(ctx).recoveryScope()))
        val calls=CopyOnWriteArrayList<String>()
        val hits=CopyOnWriteArrayList<String>()
        val out=CopyOnWriteArrayList<String>()
        val listener=object: ChatOrchestratorListener {
            override fun onUserMessageAdded(text:String) {}
            override fun onAiMessageAdded(text:String) { out+=text }
            override fun onAiMessageUpdated(text:String) { out+=text }
            override fun onSpeechRequested(text:String) { out+=text }
            override fun onProcessingStateChanged(isProcessing:Boolean) {}
        }
        val chat=AsuChatOrchestrator(db,UserPrefs(ctx))
        val planner=chat.javaClass.getDeclaredField("multiStepPlanner").apply { isAccessible=true }.get(chat) as MultiStepPlanner
        planner.actionDispatchOverride={ action,target,_,_,_,_,_,_ ->
            check(action=="webSearch")
            WebActionExecutor({_,_,_,_->null},searchWeb={ q ->
                calls+=q
                if(calls.size==1) throw java.net.SocketTimeoutException()
                if (!secondHit && q==targets[1]) emptyList() else {
                    hits+=q
                    listOf(WebSearchHit(q,"https://example.org/$q","source"))
                }
            }).executeWebSearch(target,ctx)
        }
        var proposals=0
        chat.followUpBrainOverride={
            proposals++
            val step = steps.first().copy(stepId="renamed")
            val plan="""{"type":"plan","steps":[${step.toJson()}]}"""
            BrainResponse(BrainSource.ONLINE,"fixture","",true,planJson=plan,providerInvocations=1)
        }
        val result=planner.executeQueuedPlan(root,ctx)
        check(result.status==PlannerStatus.FAILED)
        db.close()
        StageChainStore.clearAllForTest()
        db=AppDatabase.create(ctx,name,true)
        val current=db.plannerDao().getTask("root")!!
        check(current.parseSteps().drop(1).all { it.status==PlannerStatus.PLANNED })
        val resumed=AsuChatOrchestrator(db,UserPrefs(ctx))
        val engine=chat.javaClass.getDeclaredField("multiStepPlanner").apply { isAccessible=true }.get(resumed) as MultiStepPlanner
        engine.actionDispatchOverride=planner.actionDispatchOverride
        resumed.followUpBrainOverride=chat.followUpBrainOverride
        withTimeout(30000) {
            resumed.withCurrentConversationScope {
                resumed.runStageFollowUp("root",1,"root",current.status,goal,false,1,2,2,"",ctx,listener)
            }
        }
        val rows=db.plannerDao().getAllTasks()
        val success=rows.count { it.status==PlannerStatus.SUCCEEDED }
        val claim=out.any { "Tujuan selesai" in it || "Tujuan pengguna telah terpenuhi" in it }
        println("AC10|n=${targets.size}|last=$secondHit|attempts=${calls.size}|hits=${hits.size}|proposals=$proposals|success=$success|claim=$claim")
        check((success==1)==secondHit && claim==secondHit)
        check(calls==listOf(targets.first())+targets && proposals<=1)
        check(hits==if(secondHit) targets else targets.take(1))
    }
    @Test fun retryRetainsTail()=retry(true)
    @Test fun emptyTailCannotClaimSuccess()=retry(false)
    @Test fun heldOutSequence()=retry(true,true)
}
