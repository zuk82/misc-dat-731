package com.example.asu.chat

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.MediaStore
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.core.ActionStatus
import com.example.asu.core.AsuMode
import com.example.asu.discovery.AndroidCatalog
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.LocalLaunch
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.observe.ScreenDigest
import com.example.asu.policy.Policy
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class R1BoundaryTest {
    private val app = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)
    private val service by lazy { Robolectric.buildService(ASuAccessibilityService::class.java).create().get() }
    private val pkg = "sample.open"
    private var calls = 0
    private var permit = true
    private var screen = listOf("Beranda")
    private val executor = ActionExecutor(serviceProvider = { service }, policyChecker = { id, _ ->
        calls++
        check(id == pkg)
        if (permit) Policy.Decision.Allowed("fixture") else Policy.Decision.HardBlock(pkg, "fixture")
    }).apply { screenObserverOverride = { ScreenDigest("sample.home", screen) } }

    @Before fun setup() { service; check(ModeStore(app).set(AsuMode.ON)) }

    private fun install(label: String, id: String = pkg, uidNumber: Int = 15321): ComponentName {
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
            longVersionCode = 3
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


    @Test fun gateChanges() {
        install("Atlas")
        for (case in listOf("allowed","blocked","revoke","cancel","modeOff","restore")) {
            check(ModeStore(app).set(AsuMode.ON))
            calls=0
            permit=case!="blocked"
            var live=true
            var changed=false
            val result=executor.openLocal(app,"Buka Atlas","Atlas","") {
                if(calls>0 && !changed) {
                    changed=true
                    when(case) {
                        "revoke" -> permit=false
                        "cancel" -> live=false
                        "modeOff" -> ModeStore(app).set(AsuMode.OFF)
                    }
                }
                live
            }
            val sent=generateSequence { shadowOf(app).nextStartedActivity }.toList()
            println("BOUNDARY|$case|permit=$permit|changed=$changed|calls=$calls|status=${result.status}|sent=${sent.map{it.component}}")
            check(!result.isSuccess && sent.size<=1)
            if(case in listOf("allowed","restore"))check(sent.size==1)
            if(case in listOf("blocked","cancel","modeOff","revoke"))check(sent.isEmpty())
        }
    }
    @Test fun realPolicyStore() {
        install("Atlas")
        val store=com.example.asu.policy.PackageRulesStore(app)
        val deny=com.example.asu.policy.PackageRulesStore.Tier.HARD_BLOCK
        val allow=com.example.asu.policy.PackageRulesStore.Tier.ALLOW
        var reads=0
        var flip=false
        var nextTier=deny
        val host=ActionExecutor(serviceProvider={service}).apply {
            screenObserverOverride={
                reads++
                if(flip) check(store.setTier(pkg,nextTier))
                ScreenDigest("sample.home",screen)
            }
        }
        for(case in listOf("allowed","before","during","after","soft","restore")){
            if(case!="after")check(store.setTier(pkg,if(case=="before") deny else allow))
            reads=0
            flip=case=="during" || case=="soft"
            nextTier=if(case=="soft")com.example.asu.policy.PackageRulesStore.Tier.SOFT_BLOCK else deny
            val r=host.openLocal(app,"Buka Atlas","Atlas",""){true}
            val sent=generateSequence {shadowOf(app).nextStartedActivity}.toList()
            println("STORE|$case|tier=${store.tierOf(pkg)}|reads=$reads|status=${r.status}|sent=${sent.map{it.component}}")
            if(flip)check(reads>0 && store.tierOf(pkg)==nextTier && sent.isEmpty())
            if(case in listOf("before","after"))check(sent.isEmpty())
            if(case in listOf("allowed","restore"))check(sent.size==1)
        }
    }
    @Test fun approvedOnce() {
        install("Atlas")
        val rules=com.example.asu.policy.PackageRulesStore(app)
        check(rules.setTier(pkg,com.example.asu.policy.PackageRulesStore.Tier.SOFT_BLOCK))
        val approvals=com.example.asu.policy.ActionApprovalManager
        val action=com.example.asu.executor.ToolRegistry.OPEN_APP
        val request=approvals.createRequest(action,pkg,pkg,"fixture","once")
        check(approvals.approve(request.requestId))
        val host=ActionExecutor(serviceProvider={service}).apply {
            screenObserverOverride={ScreenDigest("sample.home",screen)}
        }
        val r=host.openLocal(app,"Buka Atlas","Atlas","once"){true}
        check(r.status==ActionStatus.RESULT_UNKNOWN)
        check(shadowOf(app).nextStartedActivity?.component?.packageName==pkg)
        check(shadowOf(app).nextStartedActivity==null)
        check(!approvals.consumeApproval(action,pkg,pkg,"once"))
    }
}
