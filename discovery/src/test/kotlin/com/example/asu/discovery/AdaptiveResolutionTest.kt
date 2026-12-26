package com.example.asu.discovery

import android.content.*
import android.content.pm.*
import android.os.Build
import android.provider.MediaStore
import asu.sim.Receipt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
@Suppress("DEPRECATION")
class AdaptiveResolutionTest {
    private val app=RuntimeEnvironment.getApplication()
    private val pm=shadowOf(app.packageManager)
    private val full="t.full"
    private val other="t.other"
    private val identities=mutableMapOf<String,Int>()
    private val android=AndroidCatalog(app)
    private val api=Build.VERSION.SDK_INT

    private fun install(pkg:String,label:String,role:String="-",newUid:Int=18500+identities.size) {
        val owner=ApplicationInfo().apply {
            packageName=pkg; uid=newUid; enabled=true; nonLocalizedLabel=label
        }
        identities[pkg]=owner.uid
        pm.installPackage(PackageInfo().apply {
            packageName=pkg; applicationInfo=owner; firstInstallTime=20; lastUpdateTime=35; longVersionCode=3
        })
        val activity=ActivityInfo().apply {
            applicationInfo=owner; packageName=pkg; name="$pkg.Main"
            enabled=true; exported=true; nonLocalizedLabel=label
        }
        pm.addOrUpdateActivity(activity)
        fun filter(action:String,vararg tags:String) {
            val intent=IntentFilter(action)
            tags.forEach { intent.addCategory(it) }
            if(action==Intent.ACTION_VIEW) intent.addDataScheme("https")
            pm.addIntentFilterForActivity(ComponentName(pkg,activity.name),intent)
        }
        filter(Intent.ACTION_MAIN,Intent.CATEGORY_LAUNCHER)
        when(role) {
            "M" -> filter(Intent.ACTION_MAIN,Intent.CATEGORY_APP_MUSIC)
            "B" -> filter(Intent.ACTION_VIEW,Intent.CATEGORY_DEFAULT,Intent.CATEGORY_BROWSABLE)
            "C" -> filter(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,Intent.CATEGORY_DEFAULT)
        }
    }
    private fun uninstall(pkg:String) {
        val component=ComponentName(pkg,"$pkg.Main")
        pm.clearIntentFilterForActivity(component)
        pm.removeActivity(component)
        pm.removePackage(pkg)
        identities.remove(pkg)
    }
    private fun request(text:String)=checkNotNull(LocalRequests.parse(text)) { text }
    private fun handler(pkg:String)=android.visible().single { it.handler.component.pkg==pkg }.handler
    private fun String?.dash()=this ?: "-"
    private fun exercise(stimulus:List<String>) {
        val (key,_,text,label,alt)=stimulus
        val (role,action,arg)=stimulus.drop(5)
        val reverse=action=="reverse"
        val first=if(role=="F" || role=="MM") "M" else "-"
        val second=when(role) { "MM" -> "M"; "F" -> "-"; else -> role }
        if(reverse) install(other,alt,second,18501)
        install(full,label,first,18500)
        if(!reverse) install(other,alt,second,18501)
        val choices=Choices()
        val catalog=Catalog { android.visible().let { if(reverse) it.reversed() else it } }
        val resolver=AppResolver(catalog,choices)
        val req=request(text)
        val original=handler(full)
        val caps=mapOf("M" to Capability.MUSIC,"B" to Capability.BROWSER,"C" to Capability.CAMERA)
        for((pkg,code) in listOf(full to first,other to second)) {
            val visible=catalog.visible().single { it.handler.component.pkg==pkg }
            check(visible.capabilities==setOfNotNull(Capability.LAUNCH,caps[code])) { "$key $visible vs $code" }
            check((if(pkg==full) label else alt) in visible.labels)
        }
        if(arg!="-") choices.confirmAlias(arg,original)
        when(action) {
            "default" -> choices.confirmDefault(req,handler(other))
            "genericDefault" -> choices.confirmDefault(request("Buka musik"),handler(other))
            "remove","rename" -> {
                uninstall(full)
                if(action=="rename") install("t.new",label,newUid=18503)
                check(catalog.visible().none { it.handler.component.pkg==full })
            }
            "reinstall" -> {
                pm.getInternalMutablePackageInfo(full).firstInstallTime++
                check(handler(full).firstInstalledAt!=original.firstInstalledAt)
            }
            "uid" -> {
                uninstall(full)
                install(full,label,first,20007)
                check(handler(full).uid!=original.uid)
            }
        }
        val live=catalog.visible().filter { it.handler.component.pkg in identities }
        check(live.map { it.handler.component.pkg }.toSet()==identities.keys)
        val snapshot=live.joinToString("|") {
            val h=it.handler
            listOf(h.component.pkg,h.uid,h.firstInstalledAt,it.labels.sorted().joinToString(","),
                it.capabilities.map { c->c.name }.sorted().joinToString(",")).joinToString("/")
        }
        val resolution=resolver.resolve(req)
        var now=200L
        var reads=0
        var observed="-"
        var granted=true
        var count=0
        var actual="-"
        var via="-"
        val checks=mutableListOf<String>()
        val observer=ForegroundObserver { receipt ->
            reads++
            if(action=="absent" || action=="lost") null else {
                observed=if(action=="wrong") other else actual
                Focus(receipt,observed,identities.getValue(observed),now,true,WindowKind.APPLICATION)
            }
        }
        val androidPort=AndroidLaunchPort(app,observer)
        val port=object:AndroidPort {
            override fun launch(intent:Intent) {
                count++
                via=checkNotNull(intent.component).flattenToString()
                androidPort.launch(intent)
                val sent=checkNotNull(shadowOf(app).nextStartedActivity)
                val id=checkNotNull(sent.component)
                actual=id.packageName
                check(id==intent.component && id.className=="$actual.Main")
                check(sent.action==Intent.ACTION_MAIN && sent.categories==setOf(Intent.CATEGORY_LAUNCHER))
                check(sent.flags==Intent.FLAG_ACTIVITY_NEW_TASK && sent.data==null && sent.extras==null)
                check(sent.selector==null && sent.clipData==null)
                if(action=="lost") error("lost acknowledgement")
            }
            override fun foreground(attempt:Receipt)=androidPort.foreground(attempt)
        }
        val access=LaunchAccess { r,h ->
            check(r==req)
            checks.add(h.component.pkg+if(granted) "+" else "-")
            granted
        }
        val gated=action in setOf("approve","cancel","newConflict","revoke")
        val session=AppSession(req,resolver,AndroidCapabilityDiscovery(app),port,access,{now},gated)
        val start=session.start()
        val early=count
        check(start==session.state && start.candidates==resolution.candidates.map { it.handler })
        if(start.stage in setOf(Stage.AUTHORIZE,Stage.CLARIFY)) check(early==0)
        when(action) {
            "chooseAlias","chooseID" -> {
                val chosen=if(action=="chooseAlias") full else other
                val option=start.candidates.single { it.component.pkg==chosen }
                check(session.choose(option.copy(uid=-1))==start && count==0)
                session.choose(option)
                session.choose(option)
            }
            "late","cancel" -> session.cancel()
            "approve","newConflict","revoke" -> {
                if(action=="newConflict") install("t.third",label)
                if(action=="revoke") granted=false
                session.approveOpen()
                session.approveOpen()
            }
        }
        val pre=session.state
        val gate=checks.toList()
        val goal=session.goal
        val content=when(goal) { is Goal.Play -> goal.query; is Goal.Search -> goal.query; else -> null }
        now++
        val last=session.inspect()
        check(last==session.state)
        val samples=reads
        session.start(); session.approveOpen(); session.inspect()
        check(shadowOf(app).nextStartedActivity==null && count<=1)
        check(last==session.state)
        fun List<String>.field()=joinToString("|").ifEmpty { "-" }
        println(listOf("ADAPT",api,key,req.original,snapshot,req.name.dash(),req.purpose,req.capability,
            req.query.dash(),req.proof,resolution.match,start.candidates.map { it.component.pkg }.field(),
            resolution.selected?.handler?.component?.pkg.dash(),start.stage,early,gate.field(),
            pre.chosen?.component?.pkg.dash(),goal?.javaClass?.simpleName.dash(),goal?.pkg.dash(),content.dash(),
            via,actual,count,pre.dispatch,pre.stage,observed,samples,last.evidence,last.stage,last.message
        ).joinToString("\t"))
        identities.keys.toList().forEach(::uninstall)
        identities.clear()
    }
    @Test fun matrix() {
        val rows=System.getProperty("asu.plan")?.let { File(it).readLines() }
            ?: checkNotNull(javaClass.getResourceAsStream("/adaptive-input.tsv")).bufferedReader().use { it.readLines() }
        rows.drop(1).forEach { line ->
            // The module contains stimuli only. Python scores the trace separately.
            val values=line.split('\t')
            check(values.size==8)
            try { exercise(values) } catch(ex:Throwable) { throw AssertionError(values.first(),ex) }
        }
    }

    @Test fun distinctPackagesAndShorterAlias() {
        install("a.one","Vista")
        install("A.One","Jendela")
        install(full,"Lain")
        val r=AppResolver(android)
        for(pkg in listOf("a.one","A.One"))
            check(r.resolve(request("Buka $pkg")).selected?.handler==handler(pkg))
        r.choices.confirmAlias("a.one",handler(full))
        for(pkg in listOf("a.one","A.One","A.ONE")) {
            val result=r.resolve(request("Buka $pkg"))
            check(result.selected==null && result.match==Match.CONFLICT && result.candidates.size==3)
        }
        r.choices.confirmAlias("aplikasi a.one",handler(full))
        r.choices.confirmAlias("a.one dong",handler(full))
        r.choices.confirmAlias("aplikasi Vista",handler(full))
        for(t in listOf("Buka aplikasi a.one","Buka a.one dong","Buka aplikasi Vista")) {
            val res=r.resolve(request(t))
            check(res.match==Match.CONFLICT && res.selected==null)
        }
        r.choices.confirmAlias("Vista",handler(full))
        check(r.resolve(request("Buka My Vista")).selected==null)
        check(LocalRequests.parse("Buka Vista lalu hapus pesan")==null)
        check(LocalRequests.parse("Buka Vista lalu cari bunga lalu putar musik")==null)
        val modified=request("Buka Vista lalu cari bunga").copy(query="lain")
        val s=AppSession(modified,AppResolver(android),AndroidCapabilityDiscovery(app),
            AndroidLaunchPort(app,null),LaunchAccess { _,_->true },{1L})
        check(s.start().stage==Stage.FAILED && shadowOf(app).nextStartedActivity==null)
        println("GUARDS $api case-distinct shorter-alias unsupported-chain query-change")
    }
}
