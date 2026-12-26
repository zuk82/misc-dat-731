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
class InstallationApprovalTest {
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

    private fun changed(field: String, mode: String, manual: Boolean) {
        install()
        val old=selected()
        DurableSession.create(sessionDir,UUID.randomUUID(),listOf(Step("open",pdf))).use { s ->
            val plan=s.tick(c){scanner.inventory(it,true,old)}.decision
            assertEquals(Action.REQUEST_APPROVAL,plan.action)
            if (manual) assertTrue(s.approve(plan.work!!))
            packages.removePackage(pkg)
            if(field=="permission") shadowOf(app).grantPermissions("fixture.read")
            install(version=if(field=="version") 2 else 1, uidValue=if(field=="uid") 15601 else 15600,
                    permissionName=if(field=="permission") "fixture.read" else null)
            packages.getInternalMutablePackageInfo(pkg).lastUpdateTime=if(field=="time") 9000L else 1000L
            val live=selected()
            assertNotEquals(old.handler,live.handler)
            val sel=if(mode=="retain") old else live
            fun inv(t:Target)=scanner.inventory(t,true,sel)
            val fresh=if(mode=="replan") s.tick(c,::inv).decision else null
            val rejected = if (manual) s.prepare(plan.work!!, ::inv)
                else s.approveAndPrepare(plan, c, ::inv)
            assertNull("stale ticket: $field $mode manual=$manual", rejected)
            assertNull(s.pending("open"))
            assertFalse(s.complete())
            // Rejection cannot spend the old approval, block a new one, or imply completion.
            fun refreshed(t: Target) = scanner.inventory(t, true, live)
            val replacement = fresh ?: s.tick(c, ::refreshed).decision
            assertEquals(Action.REQUEST_APPROVAL, replacement.action)
            val issued = if (manual) {
                assertTrue(s.approve(replacement.work!!))
                s.prepare(replacement.work!!, ::refreshed)
            } else s.approveAndPrepare(replacement, c, ::refreshed)
            assertNotNull(issued)
            assertEquals(issued, s.pending("open"))
            assertFalse(s.complete())
            assertNull(s.approveAndPrepare(replacement, c, ::refreshed))
        }
    }
    @Test fun manual_uid_retain() = changed("uid", "retain", manual = true)
    @Test fun combined_uid_retain() = changed("uid", "retain", manual = false)
    @Test fun manual_version_retain() = changed("version", "retain", manual = true)
    @Test fun combined_version_retain() = changed("version", "retain", manual = false)
    @Test fun manual_permission_retain() = changed("permission", "retain", manual = true)
    @Test fun combined_permission_retain() = changed("permission", "retain", manual = false)
    @Test fun manual_time_retain() = changed("time", "retain", manual = true)
    @Test fun combined_time_retain() = changed("time", "retain", manual = false)
    @Test fun manual_uid_refresh() = changed("uid", "refresh", manual = true)
    @Test fun combined_uid_refresh() = changed("uid", "refresh", manual = false)
    @Test fun manual_version_refresh() = changed("version", "refresh", manual = true)
    @Test fun combined_version_refresh() = changed("version", "refresh", manual = false)
    @Test fun manual_permission_refresh() = changed("permission", "refresh", manual = true)
    @Test fun combined_permission_refresh() = changed("permission", "refresh", manual = false)
    @Test fun manual_time_refresh() = changed("time", "refresh", manual = true)
    @Test fun combined_time_refresh() = changed("time", "refresh", manual = false)
    @Test fun manual_uid_replan() = changed("uid", "replan", manual = true)
    @Test fun combined_uid_replan() = changed("uid", "replan", manual = false)
    @Test fun manual_version_replan() = changed("version", "replan", manual = true)
    @Test fun combined_version_replan() = changed("version", "replan", manual = false)
    @Test fun manual_permission_replan() = changed("permission", "replan", manual = true)
    @Test fun combined_permission_replan() = changed("permission", "replan", manual = false)
    @Test fun manual_time_replan() = changed("time", "replan", manual = true)
    @Test fun combined_time_replan() = changed("time", "replan", manual = false)
}
