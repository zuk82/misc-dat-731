package com.example.asu.chat

import com.example.asu.core.FailureSignal
import com.example.asu.planner.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
class RetryGuard28Test {
    private val context=RuntimeEnvironment.getApplication()
    private val goal="Cari meranti dan cari jati"
    private val row=PlannerEntity("a",goal,PlannerStatus.FAILED,"[]")
    private val first=PlanStep("1","","webSearch","meranti",status=PlannerStatus.FAILED,
        failureSignal=FailureSignal.SEARCH_TRANSIENT)
    private val second=PlanStep("2","","webSearch","jati")
    private fun history(vararg steps:PlanStep) =
        RecoveryPolicy.collect(RecoveryLog(),row,steps.toList(),false)!!

    @Test fun noNewTargetOrAuthority() {
        val log=history(first)
        fun allowed(step:PlanStep, text:String=goal, saved:RecoveryLog=log) =
            RecoveryPolicy.retainedRetry(text,saved,listOf(first,step))!=null
        check(allowed(second) && !allowed(second.copy(target="pinus")))
        check(!allowed(second.copy(action="openApp")) && !allowed(second.copy(action="runTermux")))
        check(!allowed(second.copy(dispatchStarted=true)) && !allowed(second.copy(stopAfterResult=true)))
        check(!allowed(second,"Jangan $goal") && !allowed(second,"Cari meranti atau cari jati"))
        check(!allowed(second,"Cari meranti dan cari jati jika berhasil"))
        check(!allowed(second,saved=log.copy(reserved=true)) && !allowed(second,saved=log.copy(legacy=true)))
        check(!allowed(second,saved=history(first.copy(status=PlannerStatus.RESULT_UNKNOWN))))
    }

    @Test fun completedPrefixAndDispatchCheck() {
        val all="Cari damar kemudian cari meranti dan cari jati"
        val done=PlanStep("0","","webSearch","damar",status=PlannerStatus.SUCCEEDED,result="hit")
        val log=history(done,first)
        val repair=RecoveryPolicy.retainedRetry(all,log,listOf(done,first,second))!!
        check(repair.map { it.target }==listOf("meranti","jati"))
        fun allowed()=RecoveryPolicy.permits(context,all,log,repair.last(),repair)
        check(!allowed())
        repair.first().status=PlannerStatus.SUCCEEDED
        check(!allowed())
        repair.first().result="hit"
        check(allowed())
        repair.last().target="lain"
        check(!allowed())
    }

    @Test fun partialSnapshotIsNotTerminalEvidence() {
        val log=history(first)
        val ok=first.copy(status=PlannerStatus.SUCCEEDED,result="hit",failureSignal=FailureSignal.UNSPECIFIED)
        val next=second.copy(status=PlannerStatus.SUCCEEDED,result="hit")
        fun pending(vararg steps:PlanStep)=RecoveryPolicy.incompleteSearch(goal,log,steps.toList())
        check(pending(ok) && pending(ok,second) && pending(ok,next.copy(target="lain")))
        check(pending(ok,next.copy(result="")) && !pending(ok,next))
    }
}
