package com.example.asu.discovery

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import asu.sim.DocId
import asu.sim.Gate
import asu.sim.Registry
import asu.sim.Target
import asu.sim.Task
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
class RevocableAccessTest {
    private val app = RuntimeEnvironment.getApplication()
    private val pm = shadowOf(app.packageManager)
    private val scanner = AndroidCapabilityDiscovery(app)
    private val target = Target(Task.VIEW_PDF,"application/pdf",DocId())
    private val pkg = "fixture.access"
    private fun select(): SimulationSelection {
        val scan = scanner.scan(target)
        return SimulationSelection(scan,scan.handlers.single { it.component.pkg == pkg })
    }
    @Before @Suppress("DEPRECATION") fun install() {
        val ai = ApplicationInfo().apply { packageName=pkg; uid=13579; enabled=true }
        val activity = ActivityInfo().apply {
            applicationInfo=ai; packageName=pkg; name="$pkg.Read"; exported=true; enabled=true
        }
        pm.installPackage(PackageInfo().apply {
            applicationInfo=ai; packageName=pkg; activities=arrayOf(activity); firstInstallTime=10
        })
        pm.addResolveInfoForIntent(scanner.probeFor(target)!!, ResolveInfo().apply {
            activityInfo=activity; isDefault=true
        })
    }

    @Test fun cachedStaticSelectionCannotReplaceLiveGrant() {
        val selection = select()
        val cached = scanner.inventory(target,StaticAccess.ALLOWED,selection)
        var granted = true
        var calls = 0
        val dynamic = scanner.inventory(target,{ calls++; granted },selection)
        val registry = Registry(target)
        val r = registry.plan(dynamic)
        assertTrue(registry.approve(r))
        granted = false
        assertNull(registry.simulate(r,cached))
        assertEquals(Gate.PERMISSION,registry.plan(scanner.inventory(target,StaticAccess.ALLOWED,select())).gate)
        val other = Registry(target)
        val old = other.plan(cached)
        assertTrue(other.approve(old))
        assertNull(other.simulate(old,cached))
        assertEquals(1,calls)
        val next = registry.plan(dynamic)
        assertTrue(registry.approve(next))
        assertNull(registry.simulate(next,dynamic))
        assertEquals(2,calls)
        granted = true
        val fresh = registry.plan(dynamic)
        assertTrue(registry.approve(fresh))
        assertNotNull(registry.simulate(fresh,dynamic))
        assertEquals(3,calls)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun deniedDynamicSelectionCannotFallBackToStatic() {
        val selected = select()
        val registry = Registry(target)
        assertEquals(Gate.PERMISSION,registry.plan(scanner.inventory(target,{ false },selected)).gate)
        assertFalse(scanner.inventory(target,StaticAccess.ALLOWED,selected).accessible)
        assertEquals(Gate.PERMISSION,registry.plan(scanner.inventory(target,StaticAccess.ALLOWED,select())).gate)
        val fresh = scanner.inventory(target,{ true },select())
        val r = registry.plan(fresh)
        assertTrue(registry.approve(r))
        assertNotNull(registry.simulate(r,fresh))
    }

    @Test fun explicitStaticGrantStillRechecksInstallation() {
        val selected = select()
        val inventory = scanner.inventory(target,StaticAccess.ALLOWED,selected)
        val registry = Registry(target)
        val plan = registry.plan(inventory)
        assertTrue(registry.approve(plan))
        pm.getInternalMutablePackageInfo(pkg).firstInstallTime = 20
        assertNull(registry.simulate(plan,inventory))
        val fresh = scanner.inventory(target,StaticAccess.ALLOWED,select())
        val next = registry.plan(fresh)
        assertTrue(registry.approve(next))
        assertNotNull(registry.simulate(next,fresh))
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
