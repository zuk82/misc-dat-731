package com.example.asu

import android.app.*
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.policy.*
import com.example.asu.termux.TermuxJobEntity
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=Application::class,qualifiers="w320dp-h560dp")
@LooperMode(LooperMode.Mode.PAUSED)
class G003DialogTest {
    private val manager = ActionApprovalManager
    private val step = PlanStep("s","Buka","openApp","Atlas", status=PlannerStatus.WAITING_APPROVAL)
    private val task = PlannerEntity("t","Buka Atlas",PlannerStatus.WAITING_APPROVAL,PlannerEntity.serializeSteps(listOf(step)))
    private val fragment = ActivityFragment()
    private val ctrl = Robolectric.buildActivity(FragmentActivity::class.java)
    private lateinit var db: AppDatabase
    private lateinit var req: ActionApprovalRequest
    private fun create() = manager.createRequest(step.action,step.target,"com.example.atlas","test",
        GoalCoveragePolicy.approvalDetailsFor(task.userGoal,step),task.taskId,step.stepId)
    @Before fun setup(){
        val host=ctrl.get()
        host.setTheme(R.style.Theme_Asu)
        db=AppDatabase.create(host,"native.db",allowMainThreadQueries=true)
        AppDatabase.setInstanceForTest(db)
        runBlocking { db.plannerDao().insertOrUpdateTask(task) }
        manager.clearAll()
        req=create()
        ctrl.setup()
        host.supportFragmentManager.beginTransaction().add(android.R.id.content,fragment).commitNow()
    }
    @After fun close(){
        ctrl.pause().stop().destroy()
        manager.clearAll()
        AppDatabase.setInstanceForTest(null)
        db.close()
    }
    private fun open(row:PlannerEntity=task):Dialog {
        ActivityFragment::class.java.getDeclaredMethod("showTaskDetailDialog",PlannerEntity::class.java)
            .apply{isAccessible=true}.invoke(fragment,row)
        return ShadowDialog.getLatestDialog()
    }
    private fun reject(d:Dialog){
        d.findViewById<View>(R.id.btnRejectStep).performClick()
        ShadowLooper.idleMainLooper()
    }
    private fun noSuccess()=check(ShadowToast.getTextOfLatestToast()!="Tindakan ditolak.")
    @Test fun validRejection(){
        reject(open())
        check(req.status==ApprovalRequestStatus.REJECTED)
        check(ShadowToast.getTextOfLatestToast()=="Tindakan ditolak.")
    }
    @Test fun cleared(){val d=open(); manager.clearAll(); reject(d); noSuccess()}
    @Test fun consumed(){
        val d=open()
        check(manager.approve(req.requestId));check(manager.markConsumed(req.requestId))
        check(!manager.reject(req.requestId))
        reject(d);noSuccess()
    }
    @Test fun expiredManagerContract(){
        req.status=ApprovalRequestStatus.EXPIRED
        check(manager.reject(req.requestId))
    }
    @Test fun expiredDialog(){
        val d=open()
        ActionApprovalRequest::class.java.getDeclaredField("expiresAtMs").apply{isAccessible=true}.setLong(req,1L)
        check(req.isExpired)
        reject(d);noSuccess()
        check(req.status==ApprovalRequestStatus.EXPIRED)
    }
    @Test fun repeated(){val d=open();reject(d);reject(d);check(ShadowToast.shownToastCount()==1)}
    @Test fun alreadyApproved(){
        val d=open();check(manager.approve(req.requestId));reject(d);noSuccess()
        check(req.status==ApprovalRequestStatus.APPROVED)
    }
    @Test fun replaced(){
        val d=open();manager.clearAll();val other=create();reject(d)
        check(other.status==ApprovalRequestStatus.PENDING);noSuccess()
    }
    @Test fun dialogSuperseded(){
        val d=open();val newer=open()
        check(!d.isShowing && newer.isShowing)
        reject(d);check(req.status==ApprovalRequestStatus.PENDING)
    }
    @Test fun waitingCannotResume(){check(open().findViewById<View>(R.id.btnResumeTask).visibility==View.GONE)}
    @Test fun runningCannotResume(){check(open(task.copy(status="RUNNING")).findViewById<View>(R.id.btnResumeTask).visibility==View.GONE)}
    @Test fun terminalClose(){
        val d=open(task.copy(status="CANCELLED"))
        check(d.findViewById<View>(R.id.btnResumeTask).visibility==View.GONE)
        check(d.findViewById<TextView>(R.id.btnCancelTask).text=="Tutup")
    }
    @Test fun leaveDismisses(){
        val d=open()
        ctrl.get().supportFragmentManager.beginTransaction().remove(fragment).commitNow()
        check(!d.isShowing)
        reject(d);check(req.status==ApprovalRequestStatus.PENDING)
        fragment.refreshTasks()
    }
    @Test fun controlsScale(){
        val d=open()
        for(id in listOf(R.id.btnApproveStep,R.id.btnRejectStep,R.id.btnCancelTask)){
            val v=d.findViewById<View>(id)
            check(v.minimumHeight>=48*v.resources.displayMetrics.density && v.layoutParams.height==-2)
        }
    }
    @Test fun termuxPrivate(){
        val job=TermuxJobEntity("id","CANARY","echo","TIMED_OUT",stderr="CANARY")
        check(!ActivityTaskItem.Termux(job).checkpointOrSummary.contains("CANARY"))
        ActivityFragment::class.java.getDeclaredMethod("showTermuxDetailDialog",TermuxJobEntity::class.java)
            .apply{isAccessible=true}.invoke(fragment,job)
        val d=ShadowDialog.getLatestDialog()
        check(!d.findViewById<TextView>(R.id.tvDetailCheckpoint).text.contains("CANARY"))
        check("echo" !in d.findViewById<TextView>(R.id.tvDetailGoal).text)
        check("sesi" in d.findViewById<TextView>(R.id.tvDetailStatus).text)
        check(d.findViewById<TextView>(R.id.btnCancelTask).text == "Tutup")
    }
    @Test fun historyClearBarrier(){
        val h=HistoryFragment()
        ctrl.get().supportFragmentManager.beginTransaction().replace(android.R.id.content,h).commitNow()
        val old=h.requireView().findViewById<TextView>(R.id.historyResultView)
        h.requireView().findViewById<View>(R.id.btnClearHistory).performClick()
        h.updateResult("CANARY")
        check(!old.text.contains("CANARY"))
    }
    @Test fun historyDetached(){
        val h=HistoryFragment()
        val fm=ctrl.get().supportFragmentManager
        fm.beginTransaction().replace(android.R.id.content,h).commitNow()
        fm.beginTransaction().detach(h).commitNow()
        h.updateResult("CANARY")
        fm.beginTransaction().attach(h).commitNow()
        check(!h.requireView().findViewById<TextView>(R.id.historyResultView).text.contains("CANARY"))
    }
}
