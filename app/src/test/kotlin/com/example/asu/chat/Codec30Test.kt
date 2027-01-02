package com.example.asu.chat

import com.example.asu.executor.*
import com.example.asu.memory.AppDatabase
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
class Codec30Test {
    private val ctx=RuntimeEnvironment.getApplication()
    private val prefs=UserPrefs(ctx)
    private val name="codec30-${System.nanoTime()}.db"
    private lateinit var db: AppDatabase
    private val dao get()=db.plannerDao()
    private val goal="Cari lumut atau paku lalu cari akar"
    private val first=PlanStep("one","first","webSearch","lumut")
    private val tail=PlanStep("two","second","webSearch","akar")
    private val io=AtomicInteger()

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

    private fun inspect(rows:List<String>,direction:String) {
        check(rows.size==4)
        for ((index,wire) in rows.withIndex()) {
            val source=JSONObject(wire)
            val state=StageChainStore.fromJson(source)
            val decoded=StageChainStore.toJson(state)
            for (key in listOf("obligations","obligationVersion","obligationSeal","recovery","recoverySeal",
                "recoveryVersion","repairsLeft","checksLeft","requestSequence","stage","savedAt","dAttestationOperationIds"))
                check(source.get(key).toString()==decoded.get(key).toString()) { key }
            check(state.obligations!!.complete==(index>=2))
            check(state.recovery.reserved==(index==1))
            check(source.optBoolean("closed")==(index==3))
            val legacy=JSONObject(wire)
            listOf("obligations","obligationSeal","obligationVersion").forEach { legacy.remove(it) }
            check(StageChainStore.fromJson(legacy).obligations==null)
            for (bad in listOf(JSONObject(wire).put("obligationVersion",18),
                JSONObject(wire).put("obligationSeal","broken"))) {
                check(runCatching { StageChainStore.fromJson(bad) }.isFailure)
            }
            val states=state.obligations!!.items.joinToString { it.state.name }
            println("CODEC30|$direction|index=$index|$states|reserved=${state.recovery.reserved}|closed=${source.optBoolean("closed")}|wire=equal")
        }
    }

    @Test fun wireRoundTrip()=runBlocking {
        val app=AsuChatOrchestrator(db,prefs)
        val engine=planner(app)
        engine.actionDispatchOverride={ action,target,_,_,_,_,_,_ ->
            io.incrementAndGet()
            if(action=="observeScreen") ActionResult(ActionStatus.SUCCEEDED,"neutral",action,target)
            else WebActionExecutor({_,_,_,_->null},searchWeb={
                listOf(WebSearchHit(target,"https://example.org/$target","source"))
            }).executeWebSearch(target,ctx)
        }
        val prep=PlanStep("probe","technical","observeScreen","")
        val partial=row(steps=listOf(prep,first))
        publish(partial)
        check(!engine.executeQueuedPlan(partial,ctx).goalVerified)
        val observed=dao.getTask("root")!!
        val state=StageChainStore.fromJson(JSONObject(observed.stageChainState))
        val log=RecoveryPolicy.collect(state.recovery,observed,observed.parseStepsStrict()!!,false)!!
        val spent=observed.copy(stageChainState=StageChainStore.toJson(state.copy(recovery=log.copy(reserved=true))).toString())
        check(dao.compareAndSet(observed,spent)==1)
        val complete=row(chain("other"),listOf(prep,first,tail))
        publish(complete)
        check(engine.executeQueuedPlan(complete,ctx).goalVerified)
        val terminal=dao.getTask("other")!!
        check(StageChainCheckpointRepository(dao).clear(ctx,"other",terminal))
        db.close()
        StageChainStore.clearAllForTest()
        db=AppDatabase.create(ctx,name,true)
        val closed=dao.getTask("other")!!
        check(dao.getTask("root")==spent && io.get()==5)
        check(planner(AsuChatOrchestrator(db,prefs)).resumeTask("other",ctx).goalVerified && io.get()==5)
        val rows=listOf(observed,spent,terminal,closed).map { it.stageChainState }
        inspect(rows,"self")
        val directory=java.io.File("build/codec30").apply { mkdirs() }
        java.io.File(directory,"export.jsonl").writeText(rows.joinToString("\n"))
        val opposite=java.io.File(directory,"import.jsonl")
        if (opposite.isFile) inspect(opposite.readLines(),"cross")
        println("CODEC30|reopen=ok|reservedRetained=true|dispatch=5|replay=0")
    }
}
