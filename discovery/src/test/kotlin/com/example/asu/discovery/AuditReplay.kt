package com.example.asu.discovery

import android.content.*
import android.content.pm.*
import android.os.Build
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Identical external fixture, compiled against each unmodified and corrected tree. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
@Suppress("DEPRECATION")
class AuditReplay {
    private val app=RuntimeEnvironment.getApplication()
    private val pm=shadowOf(app.packageManager)
    private val catalog=AndroidCatalog(app)
    private val choices=Choices()
    private val resolver=AppResolver(catalog,choices)
    private val uids=mutableMapOf<String,Int>()

    private fun install(id:String,label:String,audio:Boolean=false) {
        val owner=ApplicationInfo().apply {
            packageName=id; uid=18250+uids.size; enabled=true; nonLocalizedLabel=label
        }
        uids[id]=owner.uid
        pm.installPackage(PackageInfo().apply {
            applicationInfo=owner; packageName=id; firstInstallTime=51; lastUpdateTime=52; longVersionCode=3
        })
        val activity=ActivityInfo().apply {
            applicationInfo=owner; packageName=id; name="$id.Main"
            enabled=true; exported=true; nonLocalizedLabel=label
        }
        pm.addOrUpdateActivity(activity)
        fun filter(category:String)=pm.addIntentFilterForActivity(ComponentName(id,activity.name),
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category) })
        filter(Intent.CATEGORY_LAUNCHER)
        if(audio) filter(Intent.CATEGORY_APP_MUSIC)
    }
    private fun probe(key:String,text:String) {
        val request=checkNotNull(LocalRequests.parse(text))
        val result=resolver.resolve(request)
        var now=100L
        var sent="-"
        var reads=0
        val observer=ForegroundObserver { token ->
            reads++
            Focus(token,sent,uids.getValue(sent),now,true,WindowKind.APPLICATION)
        }
        val s=AppSession(request,resolver,AndroidCapabilityDiscovery(app),AndroidLaunchPort(app,observer),
            LaunchAccess { _,_->true },{now})
        val first=s.start()
        val actual=shadowOf(app).nextStartedActivity
        sent=actual?.component?.packageName ?: "-"
        now++
        val last=s.inspect()
        s.start(); s.inspect()
        check(shadowOf(app).nextStartedActivity==null)
        println(listOf("AUDIT",Build.VERSION.SDK_INT,key,request.name ?: "-",request.capability,
            result.match,result.selected?.handler?.component?.pkg ?: "-",first.stage,sent,
            reads,last.evidence,last.stage).joinToString("\t"))
    }
    @Test fun witness() {
        install("t.full","My Music")
        install("t.other","Radio",true)
        install("t.x","My Nusa")
        install("t.y","Nusa")
        val apps=catalog.visible()
        check(apps.filter{it.handler.component.pkg in uids}.size==4)
        for (x in apps.filter{it.handler.component.pkg in uids}) {
            check(x.capabilities==if(x.handler.component.pkg=="t.other") setOf(Capability.LAUNCH,Capability.MUSIC)
                else setOf(Capability.LAUNCH))
        }
        probe("nusa","Buka My Nusa")
        probe("nusaPrefix","Buka aplikasi My Nusa")
        probe("literal","Buka My Music")
        probe("prefix","Buka aplikasi My Music")
        probe("category","Buka musik")
        val full=apps.single{it.handler.component.pkg=="t.full"}.handler
        choices.confirmAlias("My Music",full)
        probe("confirmed","Buka My Music")
        choices.confirmAlias("t.other",full)
        probe("lower","Buka t.other")
        probe("upper","Buka T.OTHER")
        probe("mixed","Buka t.OtHeR")
    }
}
