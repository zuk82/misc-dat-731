package com.example.asu.planner

import android.app.Application
import com.example.asu.executor.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class ApprovalOwnershipTest {
    @Test fun singleAuthorizationThenDirectResume() = runBlocking {
        val ctx=RuntimeEnvironment.getApplication()
        val name="approval.db"
        val db=AppDatabase.create(ctx,name,allowMainThreadQueries=true)
        val dao=db.plannerDao()
        try {
            check(ModeStore(ctx).set(AsuMode.ON))
            ActionApprovalManager.clearAll()
            val step=PlanStep("one","Buka",ToolRegistry.OPEN_APP,"WhatsApp",status="WAITING_APPROVAL")
            val task=PlannerEntity("approved","Buka WhatsApp","WAITING_APPROVAL",PlannerEntity.serializeSteps(listOf(step)))
            dao.insertOrUpdateTask(task)
            val details=GoalCoveragePolicy.approvalDetailsFor(task.userGoal,step)
            val request=ActionApprovalManager.createRequest(step.action,step.target,"com.whatsapp","test",
                details,task.taskId,step.stepId)
            val approved=ActionApprovalManager.approve(request.requestId)
            val valid=ApprovalLifecyclePolicy.validate(request,dao,ApprovalRequestStatus.APPROVED)
            val claimed=ApprovalLifecyclePolicy.claimForDispatch(valid,dao)
            val duplicate=ApprovalLifecyclePolicy.claimForDispatch(valid,dao)
            var consumed=0
            var hits=0
            var events=0
            val planner=MultiStepPlanner(dao).apply {
                observationWaitOverride = { _, _ -> }
                actionDispatchOverride = { a,t,_,d,id,s,_,_ ->
                    hits++
                    val allowed=ActionApprovalManager.consumeApproval(a,t,"com.whatsapp",d,id,s)
                    if (allowed) consumed++
                    ActionResult(if (allowed) ActionStatus.SUCCEEDED else ActionStatus.REJECTED,"fake",action=a,target=t)
                }
            }
            val result=if (claimed) planner.resumeTask(task.taskId,ctx,
                onExecutionEvent={ if (it.status=="SUCCEEDED") events++ }) else null
            println("WO003 "+JSONObject().put("case","approval-resume").put("before",task.status)
                .put("after",dao.getTask(task.taskId)!!.status).put("approved",approved)
                .put("valid",valid.valid).put("claimed",claimed).put("duplicate",duplicate)
                .put("dispatch",hits).put("consumed",consumed).put("successEvents",events)
                .put("verified",result?.goalVerified ?: JSONObject.NULL))
            check(approved && valid.valid && claimed && !duplicate)
            check(hits == 1 && consumed == 1 && events == 1 && result?.goalVerified == true)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
            ActionApprovalManager.clearAll()
        }
    }
}
