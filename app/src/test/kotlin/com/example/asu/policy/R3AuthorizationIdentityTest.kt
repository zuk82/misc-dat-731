package com.example.asu.policy

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.core.ActionStatus
import com.example.asu.core.AsuMode
import com.example.asu.discovery.AndroidCatalog
import com.example.asu.discovery.Handler
import com.example.asu.executor.ActionExecutor
import com.example.asu.monitor.ModeStore
import com.example.asu.observe.ScreenDigest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.lang.reflect.Field
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class R3AuthorizationIdentityTest {
    private val app = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)
    private val service by lazy { Robolectric.buildService(ASuAccessibilityService::class.java).create().get() }
    private val pkg = "sample.open"
    private val other = "sample.other"

    @Before
    fun setup() {
        check(ModeStore(app).set(AsuMode.ON))
        ActionApprovalManager.clearAll()
        PackageRulesStore(app).resetToDefault()
        packages.removePackage(pkg)
        packages.removePackage(other)
    }

    private fun install(
        label: String = "Nila 47",
        id: String = pkg,
        uid: Int = 15321,
        firstInstall: Long = 100,
        lastUpdate: Long = 101,
        version: Long = 3,
        activityEnabled: Boolean = true
    ): ComponentName {
        val owner = ApplicationInfo().apply {
            packageName = id
            this.uid = uid
            enabled = true
            nonLocalizedLabel = label
        }
        packages.installPackage(PackageInfo().apply {
            packageName = id
            applicationInfo = owner
            firstInstallTime = firstInstall
            lastUpdateTime = lastUpdate
            longVersionCode = version
        })
        val info = ActivityInfo().apply {
            applicationInfo = owner
            packageName = id
            name = "$id.Home"
            nonLocalizedLabel = label
            exported = true
            enabled = activityEnabled
        }
        val component = ComponentName(id, info.name)
        packages.addOrUpdateActivity(info)
        packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
        return component
    }

    private fun executor(
        policy: ((String?, android.content.Context) -> Policy.Decision)? = null,
        serviceAvailable: Boolean = true,
        screen: (() -> Unit)? = null
    ) = ActionExecutor(
        serviceProvider = { if (serviceAvailable) service else null },
        policyChecker = policy ?: { id, ctx -> Policy.decide(id, ApprovalStore(ctx), PackageRulesStore(ctx)) }
    ).apply {
        screenObserverOverride = {
            screen?.invoke()
            ScreenDigest("sample.home", listOf("Beranda"))
        }
    }

    private fun handler(id: String = pkg): Handler =
        AndroidCatalog(app).visible().single { it.handler.component.pkg == id }.handler

    private fun pendingApproval(details: String, id: String = pkg): ActionApprovalRequest {
        PackageRulesStore(app).setTier(id, PackageRulesStore.Tier.SOFT_BLOCK)
        val host = executor()
        val pending = host.openLocal(app, "Buka Nila 47", id, details) { true }
        check(pending.status == ActionStatus.NEED_APPROVAL) { "expected approval, got ${pending.status}: ${pending.message}" }
        val request = ActionApprovalManager.getPendingRequests().single()
        check(ActionApprovalManager.approve(request.requestId))
        return request
    }

    private fun sentCount(): Int = generateSequence { shadowOf(app).nextStartedActivity }.count()

    private fun expire(request: ActionApprovalRequest) {
        val field: Field = ActionApprovalRequest::class.java.getDeclaredField("expiresAtMs")
        field.isAccessible = true
        field.setLong(request, System.currentTimeMillis() - 1)
    }

    private fun record(
        label: String,
        admission: Int?,
        approval: Int?,
        last: Int?,
        result: com.example.asu.core.ActionResult,
        request: ActionApprovalRequest? = null
    ) {
        println(
            "R3GRID|$label|admission=$admission|approval=$approval|last=$last|" +
                "status=${result.status}|success=${result.isSuccess}|" +
                "approvalStatus=${request?.status}"
        )
    }

    @Test
    fun validationFailureDoesNotConsumeClaim() {
        val expected = OpenClaim.snapshot()
        var consumed = false
        val claimed = OpenClaim.acquire(expected, { false }) {
            consumed = true
            true
        }
        check(!claimed)
        check(!consumed)
    }

    @Test
    fun revocationDuringValidationPreventsConsume() {
        val expected = OpenClaim.snapshot()
        var consumeCalls = 0
        val claimed = OpenClaim.acquire(expected, {
            OpenClaim.change { true }
            true
        }) {
            consumeCalls++
            true
        }
        check(!claimed)
        check(consumeCalls == 0)
    }

    @Test
    fun validUnchangedTargetDispatchesExactlyOnceWithoutUnsupportedSuccess() {
        install()
        PackageRulesStore(app).setTier(pkg, PackageRulesStore.Tier.ALLOW)
        val before = handler().uid
        val result = executor().openLocal(app, "Buka Nila 47", "Nila 47", "") { true }
        record("valid", before, null, handler().uid, result)
        check(sentCount() == 1)
        check(!result.isSuccess) { "dispatch acknowledgement must not be published as verified success" }
    }

    @Test
    fun preClaimUidReplacementDispatchesZeroAndDoesNotConsumeApproval() {
        install()
        val request = pendingApproval("pre-claim")
        val admission = handler().uid
        val approval = request.installation?.uid
        val calls = AtomicInteger()
        var replaced = false
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") })
            .openLocal(app, "Buka Nila 47", "Nila 47", "pre-claim") {
                val n = calls.incrementAndGet()
                if (n == 10 && !replaced) {
                    replaced = true
                    install(uid = 18222)
                }
                true
            }
        val last = handler().uid
        record("pre-claim", admission, approval, last, result, request)
        check(replaced)
        check(sentCount() == 0)
        check(request.status == ApprovalRequestStatus.APPROVED)
        check(!result.isSuccess)
    }

    @Test
    fun replacementBeforePolicyEvaluationDispatchesZero() {
        install()
        val request = pendingApproval("before-policy")
        val admission = handler().uid
        var first = true
        val result = executor(policy = { _, _ ->
            if (first) {
                first = false
                install(uid = 18222)
            }
            Policy.Decision.Allowed("fixture")
        }).resumeOpen(app, request)
        record("before-policy", admission, request.installation?.uid, handler().uid, result, request)
        check(!first)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun replacementDuringPolicyEvaluationDispatchesZero() {
        install()
        val request = pendingApproval("during-policy")
        val admission = handler().uid
        val reads = AtomicInteger()
        val result = executor(policy = { _, _ ->
            if (reads.incrementAndGet() == 2) install(uid = 18222)
            Policy.Decision.Allowed("fixture")
        }).resumeOpen(app, request)
        record("during-policy", admission, request.installation?.uid, handler().uid, result, request)
        check(reads.get() >= 2)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun replacementImmediatelyBeforeClaimDispatchesZero() {
        install()
        val request = pendingApproval("before-claim")
        val admission = handler().uid
        val calls = AtomicInteger()
        var replaced = false
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") })
            .openLocal(app, "Buka Nila 47", "Nila 47", "before-claim") {
                if (calls.incrementAndGet() == 10 && !replaced) {
                    replaced = true
                    install(uid = 18222)
                }
                true
            }
        record("before-claim", admission, request.installation?.uid, handler().uid, result, request)
        check(replaced)
        check(sentCount() == 0)
        check(request.status == ApprovalRequestStatus.APPROVED)
        check(!result.isSuccess)
    }

    @Test
    fun updateWithSameUidButNewVersionDispatchesZero() {
        install()
        val request = pendingApproval("update")
        val admission = handler().uid
        install(version = 4, lastUpdate = 202)
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request)
        record("update", admission, request.installation?.uid, handler().uid, result, request)
        check(sentCount() == 0)
        check(request.status == ApprovalRequestStatus.APPROVED)
        check(!result.isSuccess)
    }

    @Test
    fun uninstallReinstallDispatchesZero() {
        install()
        val request = pendingApproval("reinstall")
        val admission = handler().uid
        packages.removePackage(pkg)
        install(uid = 18222, firstInstall = 500, lastUpdate = 501, version = 7)
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request)
        record("reinstall", admission, request.installation?.uid, handler().uid, result, request)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun samePackageChangedUidDispatchesZero() {
        install()
        val request = pendingApproval("uid-change")
        val admission = handler().uid
        install(uid = 18222)
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request)
        record("uid-change", admission, request.installation?.uid, handler().uid, result, request)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun sameUidChangedInstallationTimeDispatchesZero() {
        install()
        val request = pendingApproval("install-time-change")
        val admission = handler().uid
        install(firstInstall = 900, lastUpdate = 901, version = 3)
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request)
        record("install-time-change", admission, request.installation?.uid, handler().uid, result, request)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun disabledComponentDispatchesZero() {
        val component = install()
        val request = pendingApproval("disabled")
        val admission = handler().uid
        app.packageManager.setComponentEnabledSetting(
            component, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
        )
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request)
        record("disabled", admission, request.installation?.uid, null, result, request)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun changedSelectedTargetDispatchesZero() {
        install()
        install("Lain", other, 15555)
        val request = pendingApproval("target-change")
        val changed = request.copy(target = other, packageName = other)
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, changed)
        record("target-change", handler().uid, request.installation?.uid, handler(other).uid, result, changed)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun staleApprovalAfterReplacementDispatchesZero() {
        install()
        val request = pendingApproval("stale")
        install(uid = 18222)
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request)
        record("stale", request.installation?.uid, request.installation?.uid, handler().uid, result, request)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun expiredApprovalDispatchesZero() {
        install()
        val request = pendingApproval("expired")
        expire(request)
        val result = executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request)
        record("expired", handler().uid, request.installation?.uid, handler().uid, result, request)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun concurrentApprovalsDispatchExactlyOne() {
        install()
        val request = pendingApproval("concurrent")
        val gate = CountDownLatch(1)
        val done = CountDownLatch(2)
        val statuses = java.util.Collections.synchronizedList(mutableListOf<ActionStatus>())
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(2) {
                pool.submit {
                    gate.await()
                    statuses.add(executor(policy = { _, _ -> Policy.Decision.Allowed("fixture") }).resumeOpen(app, request).status)
                    done.countDown()
                }
            }
            gate.countDown()
            check(done.await(10, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }
        record("concurrent", handler().uid, request.installation?.uid, handler().uid, com.example.asu.core.ActionResult(ActionStatus.RESULT_UNKNOWN, "concurrent"), request)
        check(sentCount() == 1)
        check(statuses.count { it == ActionStatus.SUCCEEDED } == 0)
    }

    @Test
    fun cancellationDispatchesZero() {
        install()
        PackageRulesStore(app).setTier(pkg, PackageRulesStore.Tier.ALLOW)
        val calls = AtomicInteger()
        val result = executor().openLocal(app, "Buka Nila 47", "Nila 47", "") {
            calls.incrementAndGet() < 2
        }
        record("cancel", handler().uid, null, handler().uid, result)
        check(calls.get() >= 2)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun offModeDispatchesZero() {
        install()
        PackageRulesStore(app).setTier(pkg, PackageRulesStore.Tier.ALLOW)
        check(ModeStore(app).set(AsuMode.OFF))
        val result = executor().openLocal(app, "Buka Nila 47", "Nila 47", "") { true }
        record("off", handler().uid, null, handler().uid, result)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun monitorModeWithoutSessionDispatchesZero() {
        install()
        PackageRulesStore(app).setTier(pkg, PackageRulesStore.Tier.ALLOW)
        check(ModeStore(app).set(AsuMode.MONITOR))
        val result = executor().openLocal(app, "Buka Nila 47", "Nila 47", "") { true }
        record("monitor", handler().uid, null, handler().uid, result)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun hardBlockDispatchesZero() {
        install()
        PackageRulesStore(app).setTier(pkg, PackageRulesStore.Tier.HARD_BLOCK)
        val result = executor().openLocal(app, "Buka Nila 47", "Nila 47", "") { true }
        record("hard-block", handler().uid, null, handler().uid, result)
        check(sentCount() == 0)
        check(!result.isSuccess)
    }

    @Test
    fun serviceDisconnectedStillAllowsAccessibilityIndependentOpenButNotSuccess() {
        install()
        PackageRulesStore(app).setTier(pkg, PackageRulesStore.Tier.ALLOW)
        val result = executor(serviceAvailable = false).openLocal(app, "Buka Nila 47", "Nila 47", "") { true }
        record("service-disconnected", handler().uid, null, handler().uid, result)
        check(sentCount() == 1)
        check(!result.isSuccess)
    }

    @Test
    fun legacyApprovalWithoutInstallationStillDispatchesOnce() {
        install()
        PackageRulesStore(app).setTier(pkg, PackageRulesStore.Tier.SOFT_BLOCK)
        val request = ActionApprovalManager.createRequest("openApp", pkg, pkg, "fixture", "legacy")
        check(ActionApprovalManager.approve(request.requestId))
        val result = executor().openLocal(app, "Buka Nila 47", "Nila 47", "legacy") { true }
        record("legacy-approval", handler().uid, null, handler().uid, result, request)
        check(sentCount() == 1)
        check(request.status == ApprovalRequestStatus.CONSUMED)
        check(!result.isSuccess)
    }
}
