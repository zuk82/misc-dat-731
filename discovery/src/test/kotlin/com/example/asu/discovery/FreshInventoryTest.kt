package com.example.asu.discovery

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import asu.sim.*
import asu.sim.Target
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
class FreshInventoryTest {
    private val app:Application=RuntimeEnvironment.getApplication()
    private val packages=shadowOf(app.packageManager)
    private val scanner=AndroidCapabilityDiscovery(app)
    private val pdf=Target(Task.VIEW_PDF,"application/pdf",DocId())
    private val pkg="fixture.alpha"
    private val other="fixture.beta"
    private val sessionDir=Files.createTempDirectory("ucb10-")
    private val c=Conditions(10,true,100)
    private fun install(name:String=pkg, t:Target=pdf, version:Long=1, uidValue:Int=15600,
                        exposed:Boolean=true, permissionName:String?=null,
                        enabledApp:Boolean=true, enabledActivity:Boolean=true,
                        flagsValue:Int=0, activity:String="Reader", filter:Boolean=false):ActivityInfo {
        val ai=ApplicationInfo().apply {
            packageName=name; uid=uidValue; enabled=enabledApp; flags=flagsValue
        }
        val info=ActivityInfo().apply {
            packageName=name; this.name="$name.$activity"; applicationInfo=ai
            exported=exposed; enabled=enabledActivity; permission=permissionName
        }
        packages.installPackage(PackageInfo().apply {
            packageName=name; applicationInfo=ai; activities=if(filter) emptyArray() else arrayOf(info)
            longVersionCode=version; lastUpdateTime=version*1000
        })
        if (filter) {
            packages.addOrUpdateActivity(info)
            packages.addIntentFilterForActivity(ComponentName(name,info.name),IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT);addDataScheme("content");addDataType("application/pdf")
            })
        } else {
            packages.addResolveInfoForIntent(scanner.probeFor(t)!!, ResolveInfo().apply {
                activityInfo=info;isDefault=true
            })
        }
        return info
    }
    private fun selected():SimulationSelection {
        val scan=scanner.scan(pdf)
        return SimulationSelection(scan,scan.handlers.single { it.component.pkg==pkg })
    }
    private fun found(t:Target=pdf)=scanner.scan(t).handlers.map { it.component.pkg }
    private fun gate(t:Target, permit:SimulationSelection?, read:Boolean=true)=
        Registry(t).plan(scanner.inventory(t,read,permit)).gate


    private fun stale(manual: Boolean, mode: String) {
        install()
        val info = packages.getInternalMutablePackageInfo(pkg)
        info.firstInstallTime = 10
        val first = selected()
        var grant = true
        val cached = scanner.inventory(pdf, { grant }, first)
        DurableSession.create(sessionDir, UUID.randomUUID(), listOf(Step("open", pdf))).use { s ->
            val d = s.tick(c) { cached }.decision
            val w = requireNotNull(d.work)
            assertEquals(Action.REQUEST_APPROVAL, d.action)
            if (manual) assertTrue(s.approve(w))
            when (mode) {
                "install", "refresh" -> info.firstInstallTime = 20
                "update" -> info.lastUpdateTime++
                "grant" -> grant = false
                else -> error("Unknown test case")
            }
            val fresh = selected()
            if (mode != "grant") assertNotEquals(first.handler, fresh.handler)
            fun env(t: Target) = if (mode == "refresh") scanner.inventory(t, true, fresh) else cached
            assertNull(if (manual) s.prepare(w, c, ::env) else s.approveAndPrepare(d, c, ::env))
            assertEquals(0, s.attempts("open"))
            assertNull(s.pending("open"))
            grant = true
            fun latest(t: Target) = scanner.inventory(t, { grant }, fresh)
            val next = s.tick(c, ::latest).decision
            assertNotNull(s.approveAndPrepare(next, c, ::latest))
            assertFalse(s.complete())
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }
    @Test fun manual_install() = stale(true, "install")
    @Test fun manual_update() = stale(true, "update")
    @Test fun manual_grant() = stale(true, "grant")
    @Test fun manual_refresh() = stale(true, "refresh")
    @Test fun combined_install() = stale(false, "install")
    @Test fun combined_update() = stale(false, "update")
    @Test fun combined_grant() = stale(false, "grant")
    @Test fun combined_refresh() = stale(false, "refresh")
}
