package com.example.asu.planner

import android.app.Application
import com.example.asu.chat.*
import com.example.asu.executor.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.observe.*
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class Send005Test {
    private val ctx = RuntimeEnvironment.getApplication()
    private val name = "send005-" + System.nanoTime() + ".db"
    private lateinit var db: AppDatabase
    private val dao get() = db.plannerDao()
    private val pkg = "com.example.chat"
    private val goal = "Kirim pesan halo ke @budi"
    private val send = PlanStep("commit","Kirim pesan",ToolRegistry.CLICK_TEXT,"Kirim")
    private val title = UiElementSnapshot("a",pkg,"TEXT","View",text="@budi",resourceId="chat_title",
        left=0,top=0,right=10,bottom=10)
    private val editor = title.copy(id="b",text="halo",resourceId="message_input",editable=true)
    private val valid = ScreenDigest(pkg,listOf("[$pkg] @budi","[$pkg] halo","[$pkg] Kirim"),listOf(title,editor))
    private var current = valid
    private var calls = 0

    @Before fun start() {
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        db = AppDatabase.create(ctx,name,allowMainThreadQueries=true)
        check(ModeStore(ctx).set(AsuMode.ON))
    }
    @After fun close() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }

    private suspend fun approve(id:String) {
        val opened = PlanStep("open","Buka",ToolRegistry.OPEN_APP,pkg,status="SUCCEEDED")
        val chain = ChainState(id,goal,false,3,1,1,"",chainId=id,draftProven=true,recipientSelected=true,
            evidenceBinding=MandateEvidence.binding(goal,id,1,listOf(opened),ctx)!!,application=pkg)
        val task=PlannerEntity(id,goal,PlannerStatus.WAITING_APPROVAL,PlannerEntity.serializeSteps(listOf(send)),
            stageChainState=StageChainStore.toJson(chain).toString()).ownedFixture(ctx)
        dao.insertOrUpdateTask(task)
        val request=ActionApprovalRequest(action=send.action,target=send.target,packageName=pkg,reason="synthetic",
            details=GoalCoveragePolicy.approvalDetailsFor(goal,send,pkg),taskId=id,stepId=send.stepId,
            status=ApprovalRequestStatus.APPROVED)
        val approved=ApprovalLifecyclePolicy.validate(request,dao,ApprovalRequestStatus.APPROVED)
        assertTrue(approved.reason,approved.valid)
        assertTrue(ApprovalLifecyclePolicy.claimForDispatch(approved,dao))
        assertFalse(ApprovalLifecyclePolicy.claimForDispatch(approved,dao))
    }

    private fun engine(stop:Boolean=false) = MultiStepPlanner(dao,actionExecutor=ActionExecutor().apply {
        screenObserverOverride = { current }
    }).apply {
        observationWaitOverride = { _, _ -> }
        actionDispatchOverride = { action,target,_,_,id,_,_,_ ->
            calls++
            if (stop) runBlocking { assertEquals(StopResult.PENDING,dao.cancelObserved(dao.getTask(id)!!)) }
            ActionResult(ActionStatus.RESULT_UNKNOWN,"Simulasi",action=action,target=target)
        }
    }

    @Test fun approvalChangedAndFreshContinuation() = runBlocking {
        approve("change")
        current = valid.copy(elements=listOf(title.copy(contentDescription="Nomor: +1 202-555-0102"),editor))
        assertFalse(engine().resumeTask("change",ctx).goalVerified)
        assertEquals(0,calls)
        assertTrue(MandateEvidence.ledger(dao.getTask("change")!!,ctx).draftProven)
        current = valid
        assertFalse(engine().resumeTask("change",ctx).goalVerified)
        assertEquals(1,calls)
        println("WO005 changed=0 fresh=${calls}")
    }

    @Test fun uncertainSendAfterDatabaseReopenIsNotRepeated() = runBlocking {
        approve("restart")
        assertFalse(engine().resumeTask("restart",ctx).goalVerified)
        assertEquals(1,calls)
        db.close()
        db = AppDatabase.create(ctx,name,allowMainThreadQueries=true)
        val p = engine()
        p.recoverInterruptedTasks()
        assertFalse(p.resumeTask("restart",ctx).goalVerified)
        val before = dao.getTask("restart")!!
        val callback=ActionResult(ActionStatus.SUCCEEDED,"click",action=send.action,target=send.target)
        repeat(2) { assertNull(p.updateStepFromAsyncResult("restart",0,callback,expectedStepId=send.stepId)) }
        assertEquals(before,dao.getTask("restart"))
        assertEquals(PlannerStatus.RESULT_UNKNOWN,dao.getTask("restart")!!.status)
        assertEquals(1,calls)
        println("WO005 dispatch=$calls replay=0 callbacksAccepted=0")
    }

    @Test fun cancelEitherSideOfFence() = runBlocking {
        approve("before")
        assertEquals(StopResult.CANCELLED,dao.cancelObserved(dao.getTask("before")!!))
        assertFalse(engine().resumeTask("before",ctx).goalVerified)
        assertEquals(0,calls)
        approve("after")
        assertFalse(engine(true).resumeTask("after",ctx).goalVerified)
        assertEquals(1,calls)
        assertFalse(engine().resumeTask("after",ctx).goalVerified)
        assertEquals(1,calls)
        println("WO005 cancelBefore=0 cancelAfter=$calls replay=0")
    }
}
