package com.example.asu.discovery

import android.content.Intent
import android.content.pm.*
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
class LaunchTest: AndroidPort {
    private val app=RuntimeEnvironment.getApplication()
    private val pm=shadowOf(app.packageManager)
    private val scanner=AndroidCapabilityDiscovery(app)
    private val pkg="fixture.chat"
    private var allowed=true
    private var launches=0
    private var clock=100L
    private var fail=false
    private var sample:(Receipt)->Focus?={null}
    override fun foreground(attempt:Receipt)=sample(attempt)
    override fun launch(intent:Intent) {
        launches++
        app.startActivity(intent)
        if(fail) error("lost acknowledgement")
    }
    private fun install(name:String=pkg,extra:Boolean=false) {
        val info=ApplicationInfo().apply { packageName=name; uid=18282; enabled=true }
        val acts=(if(extra) listOf("Main","Other") else listOf("Main")).map { suffix ->
            ActivityInfo().apply {
                applicationInfo=info;packageName=name;this.name="$name.$suffix";enabled=true;exported=true
            }
        }
        pm.installPackage(PackageInfo().apply {
            applicationInfo=info;packageName=name;activities=acts.toTypedArray();firstInstallTime=123
        })
        for(a in acts) pm.addResolveInfoForIntent(scanner.probeFor(Target(Task.OPEN_APP,"launcher"))!!,
            ResolveInfo().apply {activityInfo=a; isDefault=false})
    }
    private fun plan(g:Goal=Goal.Open(pkg),ask:Boolean=false)=LaunchPlanner(g,scanner,this,{allowed},{clock},ask)
    private fun good(){clock++;sample={Focus(it,pkg,18282,clock,true)}}
    private fun single(){
        val i=shadowOf(app).nextStartedActivity!!
        check(i.action==Intent.ACTION_MAIN && i.hasCategory(Intent.CATEGORY_LAUNCHER))
        check(i.component!!.packageName==pkg && i.component!!.className=="$pkg.Main")
        check(i.extras==null && i.data==null && i.clipData==null)
        check(launches==1 && shadowOf(app).nextStartedActivity==null)
    }
    @Test fun open(){
        install();val p=plan()
        check(p.start()==Phase.PROCESSING && p.inspect()==Phase.UNPROVEN)
        good();check(p.inspect()==Phase.VERIFIED && p.start()==Phase.VERIFIED);single()
    }
    @Test fun message(){
        install();val goal=Goal.Message(pkg,"Ari","Halo")
        val p=plan(goal,true)
        check(p.start()==Phase.APPROVAL && launches==0)
        check(p.approve()==Phase.PROCESSING);good()
        check(p.inspect()==Phase.OPENED_ONLY && p.goal===goal);single()
    }
    @Test fun cancelBefore(){
        install();val p=plan(ask=true);check(p.start()==Phase.APPROVAL)
        check(p.cancel()==Phase.CANCELLED && p.approve()==Phase.CANCELLED && launches==0)
    }
    @Test fun cancelAfter(){
        install();val p=plan();p.start();check(p.cancel()==Phase.UNPROVEN)
        repeat(3){p.approve();p.start();check(p.inspect()==Phase.UNPROVEN)};single()
    }
    @Test fun mismatch(){install("$pkg.clone");check(plan().start()==Phase.UNAVAILABLE && launches==0)}
    @Test fun ambiguous(){install(extra=true);check(plan().start()==Phase.UNAVAILABLE && launches==0)}
    @Test fun revoked(){
        install();val p=plan(ask=true);check(p.start()==Phase.APPROVAL)
        allowed=false;check(p.approve()==Phase.UNAVAILABLE && launches==0)
        allowed=true;check(p.start()==Phase.APPROVAL);p.approve();single()
    }
    @Test fun changed(){
        install();val p=plan(ask=true);check(p.start()==Phase.APPROVAL)
        pm.getInternalMutablePackageInfo(pkg).firstInstallTime++
        check(p.approve()==Phase.UNAVAILABLE && launches==0)
    }
    @Test fun afterIssue(){
        install();val p=plan();p.start();good();allowed=false
        check(p.inspect()==Phase.UNPROVEN);allowed=true
        pm.getInternalMutablePackageInfo(pkg).firstInstallTime++
        check(p.inspect()==Phase.UNPROVEN);single()
    }
    @Test fun uncertainty(){
        install();fail=true;val p=plan();check(p.start()==Phase.UNPROVEN)
        sample={error("no observer")};check(p.inspect()==Phase.UNPROVEN)
        good();check(p.inspect()==Phase.VERIFIED);single()
    }
    @Test fun invalidSamples(){
        install();val p=plan();p.start();clock=5000
        for(t in listOf(100L,2999L,5001L)){
            sample={Focus(it,pkg,18282,t,true)};check(p.inspect()==Phase.UNPROVEN)
        }
        sample={Focus(it,pkg,18282,clock,false)};check(p.inspect()==Phase.UNPROVEN)
        sample={Focus(it,pkg,42,clock,true)};check(p.inspect()==Phase.UNPROVEN)
        sample={Focus(it,"$pkg.clone",18282,clock,true)};check(p.inspect()==Phase.UNPROVEN);single()
    }
    @Test fun crossAttempt(){
        install();val first=plan();first.start();lateinit var old:Receipt
        sample={old=it;null};first.inspect()
        val next=plan();next.start();clock++;sample={Focus(old,pkg,18282,clock,true)}
        check(next.inspect()==Phase.UNPROVEN && launches==2)
    }
}
