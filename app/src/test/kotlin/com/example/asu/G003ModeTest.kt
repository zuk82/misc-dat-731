package com.example.asu

import android.app.Application
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.LayoutInflater
import android.view.ContextThemeWrapper
import android.widget.RadioButton
import android.widget.TextView
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.MonitorLiveness
import com.example.asu.monitor.MonitorLivenessStore
import com.example.asu.monitor.MonitorService
import com.example.asu.monitor.MONITOR_LIVENESS_HEARTBEAT_TIMEOUT_MS
import com.example.asu.monitor.MONITOR_LIVENESS_REQUEST_TIMEOUT_MS
import com.example.asu.monitor.resolveMonitorLivenessSnapshot
import com.example.asu.monitor.stopMonitorTransition
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerStatus
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=Application::class,qualifiers="w320dp-h480dp-land")
@LooperMode(LooperMode.Mode.PAUSED)
class G003ModeTest {
    @Test fun livenessDoesNotConflateRequestWithActive() {
        MonitorLivenessStore.resetForTests()
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.UNKNOWN)
        MonitorLivenessStore.mark(MonitorLiveness.START_REQUESTED)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.START_REQUESTED)
        check(MonitorLivenessStore.snapshot().state != MonitorLiveness.ACTIVE)
        MonitorLivenessStore.mark(MonitorLiveness.ACTIVE)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.ACTIVE)
        MonitorLivenessStore.mark(MonitorLiveness.DISCONNECTED)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.DISCONNECTED)
        MonitorLivenessStore.mark(MonitorLiveness.STOP_REQUESTED)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.STOP_REQUESTED)
        MonitorLivenessStore.mark(MonitorLiveness.STOPPED)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.STOPPED)
    }

    @Test fun staleLivenessNeverClaimsActiveOrCompletedTransition() {
        val activeAt = 1_000L
        check(
            resolveMonitorLivenessSnapshot(
                MonitorLiveness.ACTIVE,
                activeAt,
                activeAt,
                activeAt + MONITOR_LIVENESS_HEARTBEAT_TIMEOUT_MS,
            ) == MonitorLiveness.ACTIVE
        )
        check(
            resolveMonitorLivenessSnapshot(
                MonitorLiveness.ACTIVE,
                activeAt,
                activeAt,
                activeAt + MONITOR_LIVENESS_HEARTBEAT_TIMEOUT_MS + 1L,
            ) == MonitorLiveness.UNKNOWN
        )
        val requestAt = 2_000L
        check(
            resolveMonitorLivenessSnapshot(
                MonitorLiveness.START_REQUESTED,
                requestAt,
                null,
                requestAt + MONITOR_LIVENESS_REQUEST_TIMEOUT_MS + 1L,
            ) == MonitorLiveness.UNKNOWN
        )
        check(
            resolveMonitorLivenessSnapshot(
                MonitorLiveness.STOP_REQUESTED,
                requestAt,
                null,
                requestAt + MONITOR_LIVENESS_REQUEST_TIMEOUT_MS + 1L,
            ) == MonitorLiveness.UNKNOWN
        )
    }

    @Test fun staleHomeModeSheetCannotOverwriteAnyExternalModeChange() {
        check(isModeSheetSelectionCurrent(AsuMode.ON, AsuMode.ON))
        check(!isModeSheetSelectionCurrent(AsuMode.ON, AsuMode.OFF))
        check(!isModeSheetSelectionCurrent(AsuMode.OFF, AsuMode.MONITOR))
        check(!isModeSheetSelectionCurrent(AsuMode.MONITOR, AsuMode.ON))
    }

    @Test fun taskDependencyUiUsesPersistedStatusesWithoutInventingCompletion() {
        val succeeded = PlanStep(
            stepId = "step-a", description = "A", action = "tap", target = "button",
            status = PlannerStatus.SUCCEEDED
        )
        val unknown = PlanStep(
            stepId = "step-b", description = "B", action = "tap", target = "button",
            status = PlannerStatus.RESULT_UNKNOWN
        )
        val failed = PlanStep(
            stepId = "step-c", description = "C", action = "tap", target = "button",
            status = PlannerStatus.FAILED
        )
        val independent = PlanStep(
            stepId = "step-d", description = "D", action = "tap", target = "button"
        )
        check(taskDependencySummary(independent, listOf(independent)) == "Dependensi: mandiri (tidak ada)")

        val dependent = PlanStep(
            stepId = "step-e", description = "E", action = "tap", target = "button",
            dependencies = listOf("step-a", "step-b", "step-c", "missing")
        )
        val summary = taskDependencySummary(
            dependent,
            listOf(succeeded, unknown, failed, independent, dependent)
        )
        check(summary.contains("langkah #1 terpenuhi"))
        check(summary.contains("langkah #2 hasil belum diketahui"))
        check(summary.contains("langkah #3 tidak terpenuhi"))
        check(summary.contains("ID missing tidak ditemukan"))
    }

    @Test fun accessibleStaticTargetsMeetFortyEightDpMinimum() {
        val context = RuntimeEnvironment.getApplication()
        val themedContext = ContextThemeWrapper(context, R.style.Theme_Asu)
        val minimumPx = (48f * context.resources.displayMetrics.density + 0.5f).toInt()
        val inflater = LayoutInflater.from(themedContext)

        val settings = inflater.inflate(R.layout.activity_settings, null, false)
        val settingsBack = settings.findViewById<View>(R.id.btnBackSettings)
        check(settingsBack.layoutParams.width >= minimumPx)
        check(settingsBack.layoutParams.height >= minimumPx)
        check(!settingsBack.contentDescription.isNullOrBlank())

        val history = inflater.inflate(R.layout.activity_history, null, false)
        for (id in listOf(R.id.btnBackHistory, R.id.btnClearArchive)) {
            val target = history.findViewById<View>(id)
            check(target.layoutParams.width >= minimumPx)
            check(target.layoutParams.height >= minimumPx)
            check(!target.contentDescription.isNullOrBlank())
        }
        for (id in listOf(
            R.id.chipPeriodAll, R.id.chipPeriodToday, R.id.chipPeriodWeek, R.id.chipPeriodMonth,
            R.id.chipStatusAll, R.id.chipStatusSucceeded, R.id.chipStatusFailed, R.id.chipStatusCancelled
        )) {
            check(history.findViewById<View>(id).minimumHeight >= minimumPx)
        }

        val modeSheet = inflater.inflate(R.layout.sheet_mode_selection, null, false)
        val closeSheet = modeSheet.findViewById<TextView>(R.id.btnCloseModeSheet)
        check(closeSheet.layoutParams.height >= minimumPx)
        check(closeSheet.text.isNotBlank())

        val home = inflater.inflate(R.layout.fragment_home, null, false)
        val viewAll = home.findViewById<TextView>(R.id.btnViewAllTasks)
        check(viewAll.minimumHeight >= minimumPx && viewAll.text.isNotBlank())
    }

    @Test fun monitorServiceLifecycleConfirmsActiveThenDisconnects() {
        val context = RuntimeEnvironment.getApplication()
        MonitorLivenessStore.resetForTests()
        check(ModeStore(context).set(AsuMode.MONITOR))
        val controller = Robolectric.buildService(MonitorService::class.java).create()
        controller.startCommand(1, 0)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.ACTIVE)
        controller.destroy()
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.DISCONNECTED)
    }

    @Test fun monitorServiceStopRequestIsNotReportedAsDisconnect() {
        val context = RuntimeEnvironment.getApplication()
        MonitorLivenessStore.resetForTests()
        check(ModeStore(context).set(AsuMode.MONITOR))
        val controller = Robolectric.buildService(MonitorService::class.java).create()
        controller.startCommand(1, 0)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.ACTIVE)
        MonitorLivenessStore.mark(MonitorLiveness.STOP_REQUESTED)
        controller.destroy()
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.STOPPED)
    }

    @Test fun monitorServiceDoesNotReportActiveWhenModeIsOff() {
        val context = RuntimeEnvironment.getApplication()
        MonitorLivenessStore.resetForTests()
        check(ModeStore(context).set(AsuMode.OFF))
        val controller = Robolectric.buildService(MonitorService::class.java).create()
        controller.startCommand(1, 0)
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.STOPPED)
        controller.destroy()
        check(MonitorLivenessStore.snapshot().state == MonitorLiveness.STOPPED)
    }
    private fun nodes(root: View): List<View> = listOf(root) +
        if (root is ViewGroup) (0 until root.childCount).flatMap { nodes(root.getChildAt(it)) } else emptyList()
    @Test fun pageTracksExternalChange() {
        val ctx=RuntimeEnvironment.getApplication()
        val intent=Intent(ctx,SettingsPageActivity::class.java).putExtra(SettingsPageActivity.EXTRA_PAGE,SettingsPageActivity.PAGE_MODE)
        val ctrl=Robolectric.buildActivity(SettingsPageActivity::class.java,intent).setup()
        fun current()=nodes(ctrl.get().window.decorView).filterIsInstance<RadioButton>().single { it.isChecked }.tag
        val minimumPx = (48f * ctx.resources.displayMetrics.density + 0.5f).toInt()
        val back = nodes(ctrl.get().window.decorView).filterIsInstance<TextView>().single { it.text == "‹" }
        check(back.minimumWidth >= minimumPx && back.minimumHeight >= minimumPx)
        check(back.contentDescription == "Kembali")
        val store=ModeStore(ctx)
        val stale=nodes(ctrl.get().window.decorView).filterIsInstance<RadioButton>().first{it.tag=="ON"}
        check(store.set(AsuMode.MONITOR))
        ShadowLooper.idleMainLooper()
        check(current()=="MONITOR")
        stale.performClick()
        check(store.get()==AsuMode.MONITOR)
        ctrl.pause().stop()
        check(store.set(AsuMode.OFF))
        ctrl.restart().start().resume().visible()
        check(current()=="OFF")
        ctrl.pause().stop().destroy()
    }
    @Test fun settingsSummary() {
        val ctrl=Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val store=ModeStore(ctrl.get())
        ctrl.pause()
        check(store.set(AsuMode.ON))
        ctrl.resume()
        val row=ctrl.get().findViewById<View>(R.id.catMode)
        check(row.findViewById<TextView>(R.id.rowSubtitle).text=="Tersimpan: ON")
        ctrl.pause().stop().destroy()
    }
    @Test fun stopPersistedDoesNotProveServiceStopped() {
        var failed=false
        check(stopMonitorTransition({true},{error("synthetic")},{},{},{failed=true}))
        check(failed)
        check(!stopMonitorTransition({false},{},{},{}))
    }
}
