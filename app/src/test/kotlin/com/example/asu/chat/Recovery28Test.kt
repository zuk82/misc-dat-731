package com.example.asu.chat

import com.example.asu.core.FailureSignal
import com.example.asu.executor.*
import com.example.asu.llm.*
import com.example.asu.planner.*
import com.example.asu.web.WebSearchHit
import com.example.asu.web.WebPageContent
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
class Recovery28Test {
    private val context = RuntimeEnvironment.getApplication()
    private val root=PlannerEntity("origin","evidence",PlannerStatus.FAILED,"[]")
    private val search=PlanStep("a","","webSearch","atlas",status=PlannerStatus.FAILED)
    private val parent=PlanStep("p","","appendFile","/tmp/private",status=PlannerStatus.RESULT_UNKNOWN)

    @Test fun signalProvenance() {
        fun probe(block:(String)->List<WebSearchHit>) =
            WebActionExecutor({_,_,_,_->null},searchWeb=block).executeWebSearch("atlas",context).failureSignal
        check(probe { emptyList() }==FailureSignal.EMPTY_SEARCH)
        check(probe { throw java.net.SocketTimeoutException() }==FailureSignal.SEARCH_TRANSIENT)
        check(probe { error("Antrean eksekusi sibuk (timeout lock)") }==FailureSignal.SEARCH_EXCEPTION)
        val gate=WebActionExecutor({_,_,_,_->ActionResult(ActionStatus.REJECTED,"")},searchWeb={ error("export") })
        check(gate.executeWebSearch("atlas",context).failureSignal==FailureSignal.EXPORT_DENIED)
        val spoof=search.copy(failureSignal=FailureSignal.SEARCH_TRANSIENT)
        val parsed=PlannerPlanParser.parsePlan("""{"steps":[${spoof.toJson()}]}""")!!
        check(parsed.parseSteps().single().failureSignal==FailureSignal.UNSPECIFIED)
        val result=RecoveryPolicy.describe(root,parent.copy(status=PlannerStatus.FAILED,result="not sent"),false)
        check(result.delivery==Delivery.UNKNOWN && result.effect==Effect.UNKNOWN && result.proof==Proof.OPEN)
        val missing=RecoveryPolicy.describe(root,parent.copy(action="openApp",status=PlannerStatus.FAILED,
            failureSignal=FailureSignal.MISSING_HANDLER),false)
        check(missing.delivery==Delivery.NOT_SENT && missing.effect==Effect.NONE)
    }

    @Test fun boundsAndIntegrity() {
        val steps=(1..8).map { parent.copy(stepId="s$it",target="/tmp/private$it") }
        val history=RecoveryPolicy.collect(RecoveryLog(),root,steps,false)!!
        val chain=ChainState("origin","evidence",false,1,2,2,"",recovery=history)
        val json=StageChainStore.toJson(chain)
        val encoded=json.toString()
        check(!encoded.contains("private") && StageChainStore.fromJson(JSONObject(encoded))==chain)
        for (k in listOf("recovery","recoveryVersion","recoverySeal")) {
            val corrupt=JSONObject(encoded).apply { remove(k) }
            check(runCatching { StageChainStore.fromJson(corrupt) }.isFailure)
            json.remove(k)
        }
        val size=encoded.toByteArray().size-json.toString().toByteArray().size
        check(size<=4096 && StageChainStore.fromJson(json).recovery.legacy)
        check(RecoveryPolicy.collect(history,root,listOf(parent),false)==null && history.entries.size==8)
        check(runCatching { StageChainStore.fromJson(JSONObject(encoded).put("checksLeft",3)) }.isFailure)
        println("HISTORY28|8|$size")
    }

    @Test fun linkedObservation() {
        val history=RecoveryPolicy.collect(RecoveryLog(),root,listOf(parent),false)!!
        val next=parent.copy(stepId="new",action="readFile",status=PlannerStatus.PLANNED)
        fun may(step:PlanStep)=RecoveryPolicy.permits(context,root.userGoal,history,step)
        check(may(next) && !may(next.copy(target="/tmp/other")) && !may(parent) &&
            !may(next.copy(action="runTermux",target="echo x >> /tmp/private")))
        val child=RecoveryPolicy.collect(history,root,listOf(next.copy(status=PlannerStatus.FAILED)),false)!!
        check(child.pending && child.entries.first()==history.entries.single())
        check(!RecoveryPolicy.permits(context,root.userGoal,child,next))
        check(RecoveryPolicy.permits(context,root.userGoal,RecoveryLog(),parent))
        val chain=ChainState("child","evidence",true,2,2,1,"",chainId=root.taskId,recovery=child)
        val row=root.copy(taskId="child",stageChainState=StageChainStore.toJson(chain).toString())
        check(PlannerCompletionPolicy.pending(context,row,listOf(next.copy(status=PlannerStatus.SUCCEEDED))))
    }

    @Test fun queryAndLocality() {
        val failed=search.copy(failureSignal=FailureSignal.EMPTY_SEARCH)
        val log=RecoveryPolicy.collect(RecoveryLog(),root,listOf(failed),false)!!
        val alternate=search.copy(stepId="b",target="map")
        fun eligible(goal:String, step:PlanStep)=RecoveryPolicy.permits(context,goal,log,step)
        check(eligible("Cari atlas atau map",alternate))
        check(!eligible("Cari atlas atau map",alternate.copy(target=" ATLAS ")))
        check(!eligible("Hanya cari atlas",alternate))
        check(!eligible("Cari atlas atau map tanpa internet",alternate))
        check(!RecoveryPolicy.permits(context,"Jangan gunakan internet",RecoveryLog(),search))
        val transient=failed.copy(failureSignal=FailureSignal.SEARCH_TRANSIENT)
        val first=RecoveryPolicy.collect(RecoveryLog(),root,listOf(transient),false)!!
        check(RecoveryPolicy.permits(context,root.userGoal,first,search))
        val again=RecoveryPolicy.collect(first,root.copy(taskId="second"),listOf(transient),false)!!
        check(!RecoveryPolicy.permits(context,root.userGoal,again,search))
    }

    @Test fun explicitMethodSwitch() {
        val failed=search.copy(failureSignal=FailureSignal.EMPTY_SEARCH)
        val log=RecoveryPolicy.collect(RecoveryLog(),root,listOf(failed),false)!!
        val url="https://example.org/map"
        val goal="Cari atlas atau baca $url"
        var visits=0
        val web=WebActionExecutor({_,_,_,_->null},readPage={
            check(it==url)
            visits++
            WebPageContent("atlas",it,"map fixture")
        })
        fun tryPage(mandate:String,address:String):String? {
            val proposal=PlanStep("p","","webOpen",address)
            if(!RecoveryPolicy.permits(context,mandate,log,proposal)) return null
            return web.executeWebOpen(address,context).stdout
        }
        check(tryPage("Cari hanya atlas",url)==null && tryPage(goal,"$url/other")==null && visits==0)
        check("map fixture" in requireNotNull(tryPage(goal,url)) && visits==1)
    }

    @Test fun packageIdentity() {
        val pkg="com.test.launch"
        check(RequestIntentClassifier.classify("Buka $pkg").targetApplication==pkg)
        check(IntentConstraintPolicy.violations(RequestIntentClassifier.classify("Buka $pkg"),
            listOf(PlanStep("r","","openApp","com.test.other"))).isNotEmpty())
    }
    @Test fun noStaleSuccessOrFreeRetry() {
        val log=RecoveryPolicy.collect(RecoveryLog(),root,listOf(search.copy(status=PlannerStatus.SUCCEEDED)),false)!!
        check(!RecoveryPolicy.permits(context,root.userGoal,log,search.copy(stepId="repeat")))
        check(!RecoveryPolicy.permits(context,root.userGoal,log.copy(reserved=true),parent))
        val generic=RecoveryPolicy.collect(RecoveryLog(),root,listOf(search),false)!!
        check(!RecoveryPolicy.canPlan(context,"Cari atlas atau peta",generic,listOf(search)))
        val forged=JSONObject(StageChainStore.toJson(ChainState("root","goal",false,1,2,2,"")).toString())
        forged.getJSONObject("recovery").put("spent","false")
        check(runCatching { StageChainStore.fromJson(forged) }.isFailure)
    }

    @Test fun typedAndConditional() {
        fun last(text:String)=GoalFrame.parse(text).tasks.last()
        check(last("Hitung 7+3 dan cek baterai dan catat persentase").dependency==2)
        check(last("Hitung 2*3 dan hitung 7+8 dan catat hasil perkalian").dependency==1)
        check(last("Catat biru dan hitung 6+7 dan catat hasil langkah pertama").missing.isNotBlank())
        val ticket=com.example.asu.ExecutionControl.ticket(context)
        for (text in listOf("Lipat kain jika kering. Hitung 1+2","Cuci baju lalu hitung 1+2",
                "Jangan lipat baju. Hitung 1+2","Cuci baju. Hitung 1+2 lalu catat hasilnya",
                "Gunakan kalkulator online. Hitung 1+2","Cuci baju dari layar. Hitung 1+2")) {
            val out=Countdown().run(ticket,GoalFrame.parse(text)) { true }
            check(out.size>=2 && out.none { it.state==Countdown.State.VERIFIED })
        }
        val frame=GoalFrame.parse("Siram tanaman. Hitung 44-2")
        check(Countdown().run(ticket,frame) { false }.none { it.attempted })
        check(Countdown().run(ticket,frame) { true }.last().value=="42")
    }

    @Test fun debitSurvivesReconstruction() {
        val state=ChainState(root.taskId,root.userGoal,false,1,2,2,"",requestSequence=7)
        val row=root.copy(stageChainState=StageChainStore.toJson(state).toString())
        val step=PlanStep("nav","","clickText","first")
        check(RecoveryPolicy.debitNavigation(row,step)==null)
        val missing=step.copy(failureSignal=FailureSignal.MISSING_LABEL)
        val next=RecoveryPolicy.debitNavigation(row,missing)!!
        check(RecoveryPolicy.debitNavigation(next,missing.copy(stepId="alias",target=" FIRST "))==null)
        val parsed=StageChainStore.fromJson(JSONObject(next.stageChainState))
        check(parsed.repairsLeft==1 && parsed.checksLeft==2 && parsed.requestSequence==7L)
        val last=RecoveryPolicy.debitNavigation(next,missing.copy(target="second"))!!
        check(RecoveryPolicy.debitNavigation(last,missing.copy(target="third"))==null)
        check(RecoveryPolicy.history(last).entries.size==2)
    }
}
