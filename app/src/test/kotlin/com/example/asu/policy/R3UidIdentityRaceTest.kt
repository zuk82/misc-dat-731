package com.example.asu.policy

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.core.ActionStatus
import com.example.asu.core.AsuMode
import com.example.asu.executor.ActionExecutor
import com.example.asu.monitor.ModeStore
import com.example.asu.observe.ScreenDigest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class R3UidIdentityRaceTest {
    private val app = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)
    private val service by lazy { Robolectric.buildService(ASuAccessibilityService::class.java).create().get() }
    private val pkg = "sample.open"
    private var version = 3L
    private var uid = 15321

    private fun install(label: String, id: String = pkg, uidNumber: Int = uid): ComponentName {
        val owner = ApplicationInfo().apply {
            packageName = id
            uid = uidNumber
            enabled = true
            nonLocalizedLabel = label
        }
        packages.installPackage(PackageInfo().apply {
            packageName = id
            applicationInfo = owner
            firstInstallTime = 100
            lastUpdateTime = 101
            longVersionCode = version
        })
        val info = ActivityInfo().apply {
            applicationInfo = owner
            packageName = id
            name = "$id.Home"
            nonLocalizedLabel = label
            exported = true
            enabled = true
        }
        val component = ComponentName(id, info.name)
        packages.addOrUpdateActivity(info)
        packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
        return component
    }

    @Test
    fun acquireReplacement() {
        check(ModeStore(app).set(AsuMode.ON))
        install("Nila 47")
        val mgr = ActionApprovalManager
        mgr.clearAll()
        val request = mgr.createRequest("openApp", pkg, pkg, "fixture", "race")
        check(mgr.approve(request.requestId))
        val calls = AtomicInteger()
        var replaced = false
        val executor = ActionExecutor(serviceProvider = { service }, policyChecker = { _, _ ->
            Policy.Decision.Allowed("fixture")
        }).apply { screenObserverOverride = { ScreenDigest("sample.home", listOf("Beranda")) } }
        val visibleBefore = com.example.asu.discovery.AndroidCatalog(app).visible().map { it.handler.component.pkg to it.handler.uid }
        val result = executor.openLocal(app, "Buka Nila 47", "Nila 47", "race") {
            val n = calls.incrementAndGet()
            if (n == 10 && !replaced) {
                replaced = true
                install("Nila 47", pkg, 18222)
            }
            true
        }
        val sent = generateSequence { shadowOf(app).nextStartedActivity }.toList()
        val retry = executor.openLocal(app, "Buka Nila 47", "Nila 47", "race") { true }
        val retrySent = generateSequence { shadowOf(app).nextStartedActivity }.toList()
        println("R3UID|visible=$visibleBefore|liveCalls=${calls.get()}|replaced=$replaced|status=${result.status}|msg=${result.message}|sent=${sent.size}|approval=${request.status}|retry=${retry.status}|retrySent=${retrySent.size}")
        check(replaced)
        check(sent.isEmpty()) { "stale authorization must not dispatch after UID replacement" }
        check(request.status == ApprovalRequestStatus.APPROVED) { "approval must not be consumed by a rejected identity" }
        check(!result.isSuccess)
        check(retrySent.isEmpty())
        check(!retry.isSuccess)
    }
}
