package com.example.asu.discovery

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import asu.sim.Boundary
import asu.sim.Component
import asu.sim.Offer
import asu.sim.Receipt
import asu.sim.Target
import asu.sim.Task
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
@Suppress("DEPRECATION")
class AndroidObservationTest {
    private val app = RuntimeEnvironment.getApplication()
    private val name = "example.foreground"
    private val target = Target(Task.OPEN_APP, "launcher")
    private val attempt = Receipt(target, Offer(Component(name,"Main"), target.task, target.format, Boundary.OTHER_APP))
    private var windows = emptyList<AccessibilityWindowInfo>()
    private var reads = 0
    private fun observer(authorized: () -> Boolean, classify: (Int, String) -> WindowKind? = { _, _ -> null }) =
        AccessibilityForegroundObserver(app.packageManager, { reads++; windows }, authorized, classify)

    private fun intent() = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName(name, "Main"))

    private fun show(focused: Boolean = true, refreshed: Boolean = true, visible: Boolean = true) {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply { packageName = name; uid = 18300 }
        })
        val window = AccessibilityWindowInfo.obtain()
        val root = AccessibilityNodeInfo.obtain()
        root.packageName = name
        root.isVisibleToUser = visible
        shadowOf(root).setRefreshReturnValue(refreshed)
        shadowOf(root).setAccessibilityWindowInfo(window)
        shadowOf(window).apply {
            setRoot(root)
            setId(42)
            setType(AccessibilityWindowInfo.TYPE_APPLICATION)
            setFocused(focused)
            setActive(true)
        }
        windows = listOf(window)
    }

    @Test fun launchHasNoImplicitProof() {
        val port = AndroidLaunchPort(app)
        port.launch(intent().addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        val sent = shadowOf(app).nextStartedActivity
        check(sent.component == intent().component && sent.action == Intent.ACTION_MAIN)
        check(sent.categories == setOf(Intent.CATEGORY_LAUNCHER))
        check(sent.flags == Intent.FLAG_ACTIVITY_NEW_TASK && sent.extras == null)
        check(port.foreground(attempt) == null)
    }

    @Test fun rejectsPayloadAndOtherActions() {
        val port = AndroidLaunchPort(app)
        for (bad in listOf(intent().putExtra("extra","draft"), intent().setAction(Intent.ACTION_SEND),
            intent().setComponent(null))) {
            check(runCatching { port.launch(bad) }.exceptionOrNull() is IllegalArgumentException)
        }
        check(shadowOf(app).nextStartedActivity == null)
    }

    @Test fun noObservationWithoutAuthorization() {
        var asked = 0
        val observer = observer({ asked++; false })
        check(observer.sample(attempt) == null && asked == 1 && reads == 0)
    }

    @Test fun authorizedWindowIsBoundToAttempt() {
        show()
        val port = AndroidLaunchPort(app, observer({ true }))
        val start = SystemClock.elapsedRealtime()
        val proof = checkNotNull(port.foreground(attempt))
        check(proof.attempt === attempt && proof.focused && proof.pkg == name && proof.uid == 18300)
        check(proof.kind == WindowKind.APPLICATION && proof.sampledAt in start..SystemClock.elapsedRealtime())
    }

    @Test fun noEvidenceIfFocusIsLost() {
        show(focused=false)
        check(observer({ true }).sample(attempt) == null)
    }

    @Test fun noEvidenceIfSnapshotCannotRefresh() {
        show(refreshed=false)
        check(observer({ true }).sample(attempt) == null)
    }

    @Test fun revocationDuringInspection() {
        show()
        var calls = 0
        val observer = observer({ ++calls == 1 })
        check(observer.sample(attempt) == null && calls == 2)
    }

    @Test fun trustedDialogHintDoesNotBecomeAppEvidence() {
        show()
        val observer = observer({ true }) { id, pkg ->
            check(id == 42 && pkg == name)
            WindowKind.PERMISSION_DIALOG
        }
        check(observer.sample(attempt)?.kind == WindowKind.PERMISSION_DIALOG)
    }
}
