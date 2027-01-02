package com.example.asu.planner

import com.example.asu.core.ActionEvidence
import com.example.asu.core.TermuxProbeSnapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** No shell invocation. Project synthetic target observations through publication and restart. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class GoalProbe {
    @Test fun checkpoints() {
        val now=System.currentTimeMillis()
        val start=now-500
        val goal="Hapus file ~/fixture.bin"
        val step=PlanStep("s",goal,"runTermux","rm ~/fixture.bin")
        val before=TermuxProbeSnapshot(true,"",0,start-100)
        val after=TermuxProbeSnapshot(false,"",1,now-50)
        val state=ActionEvidence.TermuxTargetState(taskId="t",stepId="s",targetIdentity="~/fixture.bin",
            probeKind="DELETE_FILE",before=before,after=after,actionAt=start,observedAt=now-50)
        fun project(label:String, observation:ActionEvidence.TermuxTargetState?, expected:Boolean, mandate:String=goal) {
            val evidence=requireNotNull(OutcomeEvidencePolicy.assess(taskId="t",goal=goal,step=step,
                actionEvidence=observation,actionStartedAt=start,observedAt=now))
            val done=step.copy(status=PlannerStatus.SUCCEEDED,result="exit 0",outcomeEvidence=evidence.toJson().toString())
            val read=PlanStep("read","cek","readFile","~/other.bin",status=PlannerStatus.SUCCEEDED)
            val steps=listOf(done,read)
            val task=PlannerEntity("t",mandate,PlannerStatus.RUNNING,PlannerEntity.serializeSteps(steps))
            val publication = !PlannerCompletionPolicy.needsVerification(steps,mandate,"t")
            val recovered=requireNotNull(PlannerRecoveryPolicy.recoverInterruptedTask(task,now))
            println("H09 goal $label publish=$publication recovery=${recovered.status}")
            check(publication==expected)
            check(recovered.status==if(expected) PlannerStatus.SUCCEEDED else PlannerStatus.RESULT_UNKNOWN)
        }
        project("target",state,true)
        project("exit_only",null,false)
        project("different",state.copy(targetIdentity="~/other.bin"),false)
        project("stale",state.copy(after=after.copy(observedAt=start-1),observedAt=start-1),false)
        project("unchanged",state.copy(after=before.copy(observedAt=now-50)),false)
        project("wrong_step",state.copy(stepId="other"),false)
        project("changed_goal",state,false,"Hapus file ~/other.bin")
    }
}
