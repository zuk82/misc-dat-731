package com.example.asu

import android.app.Application
import androidx.fragment.app.FragmentActivity
import android.widget.TextView
import android.view.View
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.policy.*
import com.example.asu.monitor.ModeStore
import com.example.asu.core.AsuMode
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class G003GuardTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private lateinit var db: AppDatabase
    private val dao get() = db.plannerDao()
    private val step = PlanStep("a","Buka","openApp","Atlas",status=PlannerStatus.WAITING_APPROVAL)
    private val row = PlannerEntity("g","Buka Atlas",PlannerStatus.WAITING_APPROVAL,PlannerEntity.serializeSteps(listOf(step)))
    private lateinit var req: ActionApprovalRequest
    @Before fun setup() {
        db=AppDatabase.create(ctx,"guard.db",true)
        AppDatabase.setInstanceForTest(db)
        runBlocking { dao.insertOrUpdateTask(row) }
        ActionApprovalManager.clearAll()
        req=ActionApprovalManager.createRequest(step.action,step.target,"com.example.atlas","test",
            GoalCoveragePolicy.approvalDetailsFor(row.userGoal,step),row.taskId,step.stepId)
    }
    @After fun close() {
        AppDatabase.setInstanceForTest(null)
        db.close()
        ActionApprovalManager.clearAll()
    }
    @Test fun validClaimNoReplay()=runBlocking {
        check(TaskUiActions.claim(dao,row,req){false})
        check(!TaskUiActions.claim(dao,row,req){false})
        check(dao.getTask("g")!!.status==PlannerStatus.READY)
    }
    @Test fun stopBeforeClaim()=runBlocking {
        check(!TaskUiActions.claim(dao,row,req){true})
        check(req.status==ApprovalRequestStatus.PENDING)
    }
    @Test fun stopAfterApprove()=runBlocking {
        check(!TaskUiActions.claim(dao,row,req){ req.status==ApprovalRequestStatus.APPROVED })
        check(req.status==ApprovalRequestStatus.REJECTED && dao.getTask("g")==row)
    }
    @Test fun changedRow()=runBlocking {
        dao.insertOrUpdateTask(row.copy(checkpoint="new"))
        check(!TaskUiActions.claim(dao,row,req){false})
        check(req.status==ApprovalRequestStatus.PENDING)
    }
    @Test fun cancelWins()=runBlocking {
        val gate=CompletableDeferred<Unit>()
        val approval=async { gate.await();TaskUiActions.claim(dao,row,req){false} }
        check(dao.cancelObserved(row)==StopResult.CANCELLED)
        gate.complete(Unit)
        check(!approval.await() && dao.getTask("g")!!.status==PlannerStatus.CANCELLED)
    }
    @Test fun approvalWins()=runBlocking {
        check(TaskUiActions.claim(dao,row,req){false})
        check(dao.cancelObserved(row)==StopResult.UNCHANGED)
        check(dao.cancelObserved(dao.getTask("g")!!)==StopResult.CANCELLED)
    }
    @Test fun terminalWinsCancel()=runBlocking {
        dao.insertOrUpdateTask(row.copy(status=PlannerStatus.SUCCEEDED))
        check(dao.cancelObserved(row)==StopResult.UNCHANGED)
    }
    @Test fun inFlightCancel()=runBlocking {
        val running=row.copy(status=PlannerStatus.RUNNING,stepsJson=PlannerEntity.serializeSteps(listOf(
            step.copy(status=PlannerStatus.RUNNING,dispatchStarted=true))))
        dao.insertOrUpdateTask(running)
        check(dao.cancelObserved(running)==StopResult.PENDING)
        val stopped=dao.getTask("g")!!
        check(stopped.parseSteps().single().stopAfterResult)
        check(!TaskUiActions.resumable(stopped))
        check(dao.cancelObserved(running)==StopResult.UNCHANGED)
    }
    @Test fun admissionRace()=runBlocking {
        val gate=CompletableDeferred<Unit>()
        val results=List(12){async(Dispatchers.Default){gate.await();TaskUiActions.acquire("unique")}}
        gate.complete(Unit)
        try {
            check(results.awaitAll().count{it}==1)
            check(TaskUiActions.acquire("cancel:unique"))
        } finally {TaskUiActions.release("unique");TaskUiActions.release("cancel:unique")}
    }
    @Test fun readyOnly(){
        val ready=row.copy(status=PlannerStatus.READY,stepsJson=PlannerEntity.serializeSteps(listOf(step.copy(status=PlannerStatus.PLANNED))))
        check(TaskUiActions.resumable(ready))
        check(!TaskUiActions.resumable(ready.copy(stepsJson="[]")))
        for (s in listOf("WAITING_RESULT","WAITING_APPROVAL","RUNNING","CANCELLED","RESULT_UNKNOWN","SUCCEEDED"))
            check(!TaskUiActions.resumable(ready.copy(status=s)))
    }
    @Test fun historyTicketRevoked(){
        val c=Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_Asu)
        c.setup()
        val h=HistoryFragment()
        c.get().supportFragmentManager.beginTransaction().add(android.R.id.content,h).commitNow()
        val old=h.beginDisplay()
        h.requireView().findViewById<View>(R.id.btnClearHistory).performClick()
        check(!h.displayResult(old,"CANARY"))
        check(!h.displayResult(h.beginDisplay(),"CANARY"))
        c.pause().stop().destroy()
    }
    @Test fun modeChanges(){
        val c=Robolectric.buildActivity(FragmentActivity::class.java)
        c.get().setTheme(R.style.Theme_Asu)
        c.setup()
        val h=HomeFragment()
        val fm=c.get().supportFragmentManager
        fm.beginTransaction().add(android.R.id.content,h).commitNow()
        val modes=ModeStore(ctx)
        for(m in listOf(AsuMode.MONITOR,AsuMode.ON,AsuMode.OFF)){
            check(modes.set(m))
            ShadowLooper.idleMainLooper()
            check(h.requireView().findViewById<TextView>(R.id.tvStatusMode).text==m.name)
            check(!h.requireView().findViewById<TextView>(R.id.tvStatusReady).text.contains("Memantau"))
        }
        fm.beginTransaction().detach(h).commitNow()
        h.refresh()
        fm.beginTransaction().attach(h).commitNow()
        check(h.requireView().findViewById<TextView>(R.id.tvStatusMode).text=="OFF")
        c.pause().stop().destroy()
    }
    @Test fun uncertainNotComplete(){
        for(s in listOf("RESULT_UNKNOWN","WAITING_RESULT","CANCELLED","FAILED","SUCCEEDED")){
            val item=ActivityTaskItem.Planner(row.copy(status=s,checkpoint="CANARY"))
            check("CANARY" !in item.checkpointOrSummary && "terverifikasi" !in item.checkpointOrSummary)
        }
    }
}
