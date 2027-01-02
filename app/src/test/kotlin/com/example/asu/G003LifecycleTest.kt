package com.example.asu

import com.example.asu.core.AsuMode
import android.app.Application
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.*
import com.example.asu.planner.*
import com.example.asu.policy.ActionApprovalManager
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=Application::class,qualifiers="w480dp-h320dp-land")
@LooperMode(LooperMode.Mode.PAUSED)
class G003LifecycleTest {
    @Test fun bubbleTapDragAndAccessibleClick(){
        var calls=0
        val bubble=com.example.asu.glow.FloatingBubble(ctrl.get()){calls++}
        bubble.show()
        try {
            check(bubble.isVisible())
            val button=bubble.javaClass.getDeclaredField("bubbleView").apply{isAccessible=true}.get(bubble) as View
            check(button.performClick() && calls==1)
            fun send(action:Int,x:Float){
                val event=android.view.MotionEvent.obtain(0,1,action,x,4f,0)
                try { button.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(android.view.MotionEvent.ACTION_DOWN,4f)
            send(android.view.MotionEvent.ACTION_UP,4f)
            check(calls==2)
            send(android.view.MotionEvent.ACTION_DOWN,4f)
            send(android.view.MotionEvent.ACTION_MOVE,80f)
            send(android.view.MotionEvent.ACTION_UP,80f)
            check(calls==2)
            bubble.hide()
            check(!button.performClick() && calls==2)
        } finally { bubble.hide() }
    }
    @Test fun decorativeIconHasAdjacentLabel(){
        val v=ctrl.get().layoutInflater.inflate(R.layout.item_app,null)
        check(v.findViewById<View>(R.id.appIcon).importantForAccessibility==View.IMPORTANT_FOR_ACCESSIBILITY_NO)
        check(v.findViewById<TextView>(R.id.appLabel).visibility==View.VISIBLE)
    }
    @Test fun archiveClearStopsAtTerminalRows(){
        val dao=db.plannerDao()
        runBlocking {
            dao.insertOrUpdateTask(row.copy(taskId="old",status=PlannerStatus.CANCELLED))
            dao.insertOrUpdateTask(row.copy(taskId="unknown",status=PlannerStatus.RESULT_UNKNOWN))
        }
        val screen=Robolectric.buildActivity(HistoryActivity::class.java).setup()
        val clear=screen.get().findViewById<View>(R.id.btnClearArchive)
        clear.performClick()
        val dialog=ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        for(i in 0..200) {
            ShadowLooper.idleMainLooper()
            if(clear.isEnabled && runBlocking { dao.getTask("old")==null }) break
            Thread.sleep(10)
        }
        runBlocking {
            check(dao.getTask("old")==null)
            check(dao.getTask("unknown")?.status==PlannerStatus.RESULT_UNKNOWN)
            check(dao.getTask("t")?.status==PlannerStatus.WAITING_APPROVAL)
        }
        screen.pause().stop()
        val list=screen.get().findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvHistoryList)
        check(list.adapter!!.itemCount==0)
        screen.destroy()
    }
    @Test fun lateSuccessCannotReviveStoppedTask(){
        val inflight = row.copy(status=PlannerStatus.RUNNING,stepsJson=PlannerEntity.serializeSteps(
            listOf(step.copy(status=PlannerStatus.RUNNING,dispatchStarted=true))))
        runBlocking {
            val dao=db.plannerDao()
            dao.insertOrUpdateTask(inflight)
            check(dao.cancelObserved(inflight)==StopResult.PENDING)
            val stopped=dao.getTask(row.taskId)!!
            val late=inflight.copy(status=PlannerStatus.SUCCEEDED)
            check(dao.compareAndSet(inflight,late)==0)
            check(late.honorStop(stopped).status==PlannerStatus.CANCELLED)
            check(late.copy(status=PlannerStatus.RESULT_UNKNOWN).honorStop(stopped).status==PlannerStatus.RESULT_UNKNOWN)
        }
    }
    private val ctx=RuntimeEnvironment.getApplication()
    private val ctrl=Robolectric.buildActivity(FragmentActivity::class.java)
    private lateinit var db:AppDatabase
    private val step=PlanStep("s","Buka","openApp","Atlas",status=PlannerStatus.WAITING_APPROVAL)
    private val row=PlannerEntity("t","Buka Atlas",PlannerStatus.WAITING_APPROVAL,PlannerEntity.serializeSteps(listOf(step)))
    @Before fun setup(){
        RuntimeEnvironment.setFontScale(1.5f)
        ctrl.get().setTheme(R.style.Theme_Asu)
        db=AppDatabase.create(ctx,"cycle.db",true)
        AppDatabase.setInstanceForTest(db)
        runBlocking {db.plannerDao().insertOrUpdateTask(row)}
        ctrl.setup()
    }
    @After fun close(){
        ctrl.pause().stop().destroy()
        ActionApprovalManager.clearAll()
        AppDatabase.setInstanceForTest(null)
        db.close()
    }
    private fun attach(): ActivityFragment {
        val f=ActivityFragment()
        ctrl.get().supportFragmentManager.beginTransaction().add(android.R.id.content,f).commitNow()
        return f
    }
    @Test fun dispatchControlsSurviveBackgroundAndRecreation() {
        val f = attach()
        fun button(id: Int) = ctrl.get().findViewById<TextView>(id)
        val pause = button(R.id.pauseDispatch)
        check(pause.isFocusable && pause.text.isNotBlank() && pause.minHeight >= 48 * pause.resources.displayMetrics.density)
        check(pause.performClick())
        check(ExecutionControl.state(ctx) == ExecutionControl.State.PAUSED)
        ctrl.pause().stop().restart().start().resume().visible()
        check(button(R.id.pauseDispatch).performClick())
        check(ExecutionControl.state(ctx) == ExecutionControl.State.ACTIVE)
        check(f.requireView().findViewById<View>(R.id.stopDispatch).performClick())
        ctrl.recreate()
        check(!button(R.id.stopDispatch).isEnabled)
        check(button(R.id.dispatchNotice).text.contains("Stop darurat"))
        check(button(R.id.pauseDispatch).performClick())
        check(ModeStore(ctx).get() == AsuMode.OFF)
        check(!ExecutionControl.allowedTask(ctx, row.taskId))
    }

    @Test fun stopWithDialog(){
        val mode=ModeStore(ctx)
        check(mode.set(AsuMode.ON))
        val f=attach()
        val req=ActionApprovalManager.createRequest(step.action,step.target,"com.example.atlas","test",
            GoalCoveragePolicy.approvalDetailsFor(row.userGoal,step),row.taskId,step.stepId)
        f.javaClass.getDeclaredMethod("showTaskDetailDialog",PlannerEntity::class.java).apply {
            isAccessible=true
        }.invoke(f,row)
        val d=ShadowDialog.getLatestDialog()
        check(d.isShowing)
        check(mode.set(AsuMode.OFF))
        ShadowLooper.idleMainLooper()
        check(!d.isShowing)
        d.findViewById<View>(R.id.btnApproveStep).performClick()
        check(ActionApprovalManager.getPendingRequestById(req.requestId)===req)
    }
    @Test fun rotateAndRefresh(){
        val first=attach()
        val rv=first.requireView().findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvTaskList)
        first.refreshTasks()
        ctrl.recreate()
        first.refreshTasks()
        check(rv.adapter==null)
        val current=ctrl.get().supportFragmentManager.fragments.filterIsInstance<ActivityFragment>().single()
        current.refreshTasks()
        check(current.requireView().findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvTaskList).adapter!=null)
    }
    @Test fun monitorPromotionFailure(){
        var shutdown=0
        var refresh=0
        val store=ModeStore(ctx)
        check(store.set(AsuMode.MONITOR))
        recoverFromForegroundPromotionFailure({store.setIfCurrent(AsuMode.MONITOR,AsuMode.OFF)==true},
            {shutdown++},{refresh++},{error("persist")},{})
        check(shutdown==1 && refresh==1 && store.get()==AsuMode.OFF)
    }
    @Test fun runningLastStepNotComplete(){
        val f=HomeFragment()
        ctrl.get().supportFragmentManager.beginTransaction().add(android.R.id.content,f).commitNow()
        val view=f.javaClass.getDeclaredMethod("buildTaskRow",android.content.Context::class.java,PlannerEntity::class.java)
            .apply {isAccessible=true}.invoke(f,ctrl.get(),row.copy(status="RUNNING")) as android.view.ViewGroup
        check((view.getChildAt(view.childCount-1) as TextView).text!="100%")
    }
    @Test fun cancelledCannotClaimOldApproval(){
        val req=ActionApprovalManager.createRequest(step.action,step.target,"com.example.atlas","test",
            GoalCoveragePolicy.approvalDetailsFor(row.userGoal,step),row.taskId,step.stepId)
        runBlocking {
            val dao=db.plannerDao()
            check(dao.cancelObserved(row)==StopResult.CANCELLED)
            check(!TaskUiActions.claim(dao,row,req){false})
            check(dao.getTask("t")!!.status==PlannerStatus.CANCELLED)
        }
    }
}
