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
class DiscoveryTest {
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

    @Test fun realIntentFilterMatchesPdfOnly() {
        install(filter=true)
        assertTrue(pkg in found())
        assertFalse(pkg in found(Target(Task.PLAY_VIDEO,"video/mp4")))
    }
    @Test fun visibleButNotAutomaticallyAuthorized() {
        install()
        val snap=scanner.scan(pdf)
        assertEquals(Visibility.MATCHES,snap.status)
        assertEquals(Gate.PERMISSION,gate(pdf,null))
        assertEquals(Gate.PERMISSION,gate(pdf,selected(),false))
        assertEquals(Gate.APPROVAL,gate(pdf,selected()))
        assertNull(shadowOf(app).nextStartedActivity)
    }
    @Test fun freshTargetCannotInheritSelectionEvenWithSameId() {
        install()
        val selection=selected()
        assertEquals(Gate.PERMISSION,gate(Target(pdf.task,pdf.format,DocId(),pdf.revision),selection))
        assertEquals(Gate.PERMISSION,gate(Target(pdf.task,pdf.format,DocId()),selection))
    }
    @Test fun deterministicDistinctComponents() {
        install(other);val info=install()
        packages.addResolveInfoForIntent(scanner.probeFor(pdf)!!,ResolveInfo().apply {activityInfo=info;isDefault=true})
        assertEquals(listOf(pkg,other),found().filter { it.startsWith("fixture.") })
    }
    @Test fun exportAndPermissionAndEnabledChecks() {
        install("fixture.private",exposed=false)
        install("fixture.protected",permissionName="fixture.special")
        install("fixture.disabled",enabledApp=false)
        install("fixture.activity",enabledActivity=false)
        install("fixture.suspended",flagsValue=ApplicationInfo.FLAG_SUSPENDED)
        install()
        assertEquals(listOf(pkg),found().filter { it.startsWith("fixture.") })
    }
    @Test fun packageRemovalCannotSilentlySwitch() {
        install()
        val selection=selected()
        packages.removePackage(pkg)
        install(other)
        assertTrue(other in found())
        assertEquals(Gate.PERMISSION,gate(pdf,selection))
    }
    @Test fun updateInvalidatesSelection() {
        install()
        val prior=selected()
        packages.removePackage(pkg)
        install(version=2)
        assertEquals(Gate.PERMISSION,gate(pdf,prior))
        assertEquals(Gate.APPROVAL,gate(pdf,selected()))
    }
    @Test fun disabledComponentCannotRetainSelection() {
        val x=install()
        val prior=selected()
        app.packageManager.setComponentEnabledSetting(ComponentName(pkg,x.name),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP)
        assertEquals(Gate.PERMISSION,gate(pdf,prior))
    }
    @Test fun unsupportedMimeFailsClosed() {
        val t=Target(Task.PLAY_AUDIO,"audio/.")
        assertEquals(Visibility.UNSUPPORTED,scanner.scan(t).status)
    }
    @Test fun safeProbeShapes() {
        val targets=listOf(pdf,Target(Task.PLAY_AUDIO,"audio/mpeg"),Target(Task.PLAY_VIDEO,"video/mp4"),
            Target(Task.SHOW_MAP,"place"),Target(Task.DRAFT_MESSAGE,"draft"),Target(Task.OPEN_WEB,"https"),
            Target(Task.SEARCH_WEB,"query"),Target(Task.SHOW_SETTINGS,"panel"),Target(Task.OPEN_APP,"launcher"))
        assertEquals(Task.values().toSet(),targets.map{it.task}.toSet())
        val probes=targets.map { scanner.probeFor(it)!! }
        assertEquals(listOf("content","content","content","geo","smsto","https",null,null,null),probes.map{it.scheme})
        assertEquals(listOf("application/pdf","audio/mpeg","video/mp4"),probes.take(3).map{it.type})
        for (probe in probes) {
            assertNull(probe.extras);assertNull(probe.clipData);assertNull(probe.component)
            assertNull(probe.getPackage());assertEquals(0,probe.flags)
        }
        assertTrue(probes[5].hasCategory(Intent.CATEGORY_BROWSABLE))
        assertTrue(probes.last().hasCategory(Intent.CATEGORY_LAUNCHER))
        assertEquals("smsto:",probes[4].dataString)
        assertEquals(Intent.ACTION_SENDTO,probes[4].action)
        assertNull(shadowOf(app).nextStartedActivity)
    }
    @Test fun settingsRejectsUserApp() {
        val t=Target(Task.SHOW_SETTINGS,"panel")
        install(t=t)
        assertFalse(pkg in found(t))
    }
    @Test fun handlerIsNotProofOfSuccess() {
        install()
        val sel=selected()
        val registry=Registry(pdf)
        val inv=scanner.inventory(pdf,true,sel)
        val route=registry.plan(inv)
        assertEquals(Outcome.SENT_ONLY,route.options.single().proof)
        assertNull(registry.simulate(route,inv))
        assertTrue(registry.approve(route))
        val r=registry.simulate(route,inv)!!
        assertFalse(registry.observe(Observation(r,pdf,sel.handler.component,Outcome.DOCUMENT_VISIBLE)))
        assertFalse(registry.observe(Observation(r,pdf,sel.handler.component,Outcome.SENT_ONLY)))
        assertEquals(Gate.CHECK_RESULT,registry.plan(inv).gate)
        assertNull(shadowOf(app).nextStartedActivity)
    }
    @Test fun recheckBeforePreparing() {
        install()
        val sel=selected()
        DurableSession.create(sessionDir,UUID.randomUUID(),listOf(Step("open",pdf))).use { s ->
            val d=s.tick(c){scanner.inventory(it,true,sel)}.decision
            assertEquals(Action.REQUEST_APPROVAL,d.action)
            packages.removePackage(pkg);install(other)
            assertNull(s.approveAndPrepare(d,c){scanner.inventory(it,true,sel)})
            assertEquals(0,s.attempts("open"))
        }
    }
    @Test fun invalidTargetCannotTriggerDiscoveryEvenAfterRestart() {
        install()
        val sel=selected()
        val id=UUID.randomUUID()
        fun env(t:Target)=scanner.inventory(t,true,sel)
        DurableSession.create(sessionDir,id,listOf(Step("open",pdf))).use { s ->
            val request=s.tick(c,::env).decision
            val p=s.approveAndPrepare(request,c,::env)!!
            assertTrue(s.failed(p,Cause.INVALID_TARGET,11))
        }
        packages.removePackage(pkg);install(other)
        assertTrue(other in found())
        DurableSession.open(sessionDir,id,mapOf(pdf.revision to pdf)).use { s ->
            s.changed(pdf.revision,sel.handler.component)
            val result=s.tick(c){ error("held target reached PackageManager") }
            assertEquals(Action.ASK_USER,result.decision.action)
            assertEquals(Cause.INVALID_TARGET,result.decision.reason)
            assertNull(result.issued)
            assertEquals(1,s.attempts("open"))
        }
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun independentFiltersAcrossAllTasks() {
        // Register filter shapes independently of the production probe builder.
        val cases=listOf(
            Triple(pdf,Intent.ACTION_VIEW,"content"),
            Triple(Target(Task.PLAY_AUDIO,"audio/ogg"),Intent.ACTION_VIEW,"content"),
            Triple(Target(Task.PLAY_VIDEO,"video/mp4"),Intent.ACTION_VIEW,"content"),
            Triple(Target(Task.SHOW_MAP,"place"),Intent.ACTION_VIEW,"geo"),
            Triple(Target(Task.OPEN_WEB,"https"),Intent.ACTION_VIEW,"https"),
            Triple(Target(Task.DRAFT_MESSAGE,"draft"),Intent.ACTION_SENDTO,"smsto"),
            Triple(Target(Task.SEARCH_WEB,"query"),Intent.ACTION_WEB_SEARCH,null),
            Triple(Target(Task.SHOW_SETTINGS,"panel"),"android.settings.SETTINGS",null)
        )
        for ((index,row) in cases.withIndex()) {
            val (target,action,scheme)=row
            val name="sample.handler$index"
            val ai=ApplicationInfo().apply {
                packageName=name; uid=34000+index; enabled=true
                flags=if(target.task==Task.SHOW_SETTINGS) ApplicationInfo.FLAG_SYSTEM else 0
            }
            packages.installPackage(PackageInfo().apply {
                packageName=name;applicationInfo=ai;longVersionCode=1L;lastUpdateTime=2000
            })
            val activity=ActivityInfo().apply {
                applicationInfo=ai;packageName=name;this.name="$name.Handle";exported=true;enabled=true
            }
            packages.addOrUpdateActivity(activity)
            packages.addIntentFilterForActivity(ComponentName(name,activity.name),IntentFilter(action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                if(scheme=="https") addCategory(Intent.CATEGORY_BROWSABLE)
                if(scheme!=null) addDataScheme(scheme)
                if(scheme=="content") addDataType(target.format)
            })
        }
        cases.forEachIndexed { index,(target,_,_) ->
            val snapshot=scanner.scan(target)
            val handler=snapshot.handlers.single { it.component.pkg.startsWith("sample.handler") }
            assertEquals("sample.handler$index",handler.component.pkg)
            val gate=Registry(target).plan(scanner.inventory(target,true,SimulationSelection(snapshot,handler)))
            assertEquals(Gate.APPROVAL,gate.gate)
            assertEquals(Outcome.SENT_ONLY,gate.options.single().proof)
        }
        assertNull(shadowOf(app).nextStartedActivity)
    }
    @Test fun removedPermissionBeforeApprovalCannotIssue() {
        install()
        val sel=selected()
        DurableSession.create(sessionDir,UUID.randomUUID(),listOf(Step("open",pdf))).use { s ->
            val d=s.tick(c){scanner.inventory(it,true,sel)}.decision
            assertEquals(Action.REQUEST_APPROVAL,d.action)
            assertNull(s.approveAndPrepare(d,c){ scanner.inventory(it,false,sel) })
            assertEquals(0,s.attempts("open"))
            assertFalse(s.complete())
        }
    }
    @Test fun noMatchDoesNotInventFallback() {
        val t=Target(Task.PLAY_AUDIO,"audio/x-ucb-nomatch")
        val snap=scanner.scan(t)
        assertEquals(Visibility.NO_VISIBLE_MATCH,snap.status)
        assertTrue(snap.handlers.isEmpty())
        assertEquals(Gate.PERMISSION,gate(t,null))
    }
    @Test fun cannotSelectHandlerFromAnotherSnapshot() {
        install()
        val old=selected()
        packages.removePackage(pkg)
        install(other)
        assertTrue(runCatching { SimulationSelection(scanner.scan(pdf),old.handler) }
            .exceptionOrNull() is IllegalArgumentException)
    }
    @Test fun reinstallationWithDifferentUidRequiresSelection() {
        install()
        val old=selected()
        packages.removePackage(pkg)
        install(uidValue=29961)
        assertEquals(Gate.PERMISSION,gate(pdf,old))
        assertEquals(Gate.APPROVAL,gate(pdf,selected()))
    }
    @Test fun grantedRouteStillNeedsIndependentEvidence() {
        install()
        val sel=selected()
        val id=UUID.randomUUID()
        fun env(t:Target)=scanner.inventory(t,true,sel)
        DurableSession.create(sessionDir,id,listOf(Step("open",pdf))).use { s ->
            val d=s.tick(c,::env).decision
            val receipt=s.approveAndPrepare(d,c,::env)!!
            assertFalse(s.observe(receipt,Outcome.DOCUMENT_VISIBLE))
            assertFalse(s.observe(receipt,Outcome.SENT_ONLY))
            assertEquals(Action.RECONCILE,s.tick(c,::env).decision.action)
            assertEquals(1,s.attempts("open"))
        }
        DurableSession.open(sessionDir,id,mapOf(pdf.revision to pdf)).use { s ->
            assertEquals(Action.RECONCILE,s.tick(c){error("pending effect retried")}.decision.action)
            assertFalse(s.complete())
        }
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
