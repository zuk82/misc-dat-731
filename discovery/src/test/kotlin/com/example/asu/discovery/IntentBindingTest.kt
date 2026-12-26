package com.example.asu.discovery

import android.content.*
import android.content.pm.*
import android.os.Build
import android.view.accessibility.*
import asu.sim.Receipt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
@Suppress("DEPRECATION")
class IntentBindingTest {
    private val app = RuntimeEnvironment.getApplication()
    private val pm = shadowOf(app.packageManager)
    private val catalog = AndroidCatalog(app)
    private val choices = Choices()
    private val resolver = AppResolver(catalog, choices)
    private val users = mutableMapOf<String,Int>()
    private var allowed = true

    private fun add(pkg:String, label:String, suspended:Boolean=false) {
        val owner=ApplicationInfo().apply {
            packageName=pkg
            uid=19050+users.size
            enabled=true
            nonLocalizedLabel=label
            if(suspended) flags=flags or ApplicationInfo.FLAG_SUSPENDED
        }
        users[pkg]=owner.uid
        pm.installPackage(PackageInfo().apply {
            packageName=pkg
            applicationInfo=owner
            firstInstallTime=33
            lastUpdateTime=39
            longVersionCode=3
        })
        activity(owner,"Main",label)
    }
    private fun activity(owner:ApplicationInfo, suffix:String, label:String) {
        val a=ActivityInfo().apply {
            applicationInfo=owner
            packageName=owner.packageName
            name="$packageName.$suffix"
            exported=true
            enabled=true
            nonLocalizedLabel=label
        }
        pm.addOrUpdateActivity(a)
        pm.addIntentFilterForActivity(ComponentName(a.packageName,a.name),
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }
    private fun handler(pkg:String)=catalog.visible().single{it.handler.component.pkg==pkg}.handler
    private fun req(text:String)=requireNotNull(LocalRequests.parse(text))
    private fun mark(id:String) = println("CHECK ${Build.VERSION.SDK_INT} $id")

    // The expected target is supplied by each fixture, never by the selected handler.
    private fun attempt(id:String,text:String,expected:String="-",end:Stage=Stage.VERIFIED,
                        approval:Boolean=false,pick:String?=null,request:Request=req(text),
                        visible:String=expected,stamp:Long=101L,now:Long=101L,foreign:Boolean=false,
                        ask:Int=0,alter:(AppSession)->Unit={}) {
        var clock=100L
        var reads=0
        var actual="-"
        val observer=ForegroundObserver { receipt ->
            reads++
            val r=if(foreign) Receipt(receipt.target,receipt.offer) else receipt
            Focus(r,visible,users.getValue(visible),stamp,true,WindowKind.APPLICATION)
        }
        val session=AppSession(request,resolver,AndroidCapabilityDiscovery(app),
            AndroidLaunchPort(app,observer),LaunchAccess { _,_-> allowed },{clock},approval)
        val initial=session.start()
        val prompts=if(initial.stage==Stage.CLARIFY || initial.stage==Stage.AUTHORIZE) 1 else 0
        check(prompts==ask) { "$id ${initial.stage}" }
        if(initial.stage==Stage.CLARIFY || initial.stage==Stage.AUTHORIZE)
            check(shadowOf(app).nextStartedActivity==null)
        if(pick!=null) {
            check(initial.stage==Stage.CLARIFY)
            val h=initial.candidates.single{it.component.pkg==pick}
            check(session.choose(h.copy(uid=-1)).stage==Stage.CLARIFY)
            check(shadowOf(app).nextStartedActivity==null)
            session.choose(h)
            session.choose(h)
        }
        alter(session)
        if(session.state.stage==Stage.AUTHORIZE) {
            session.approveOpen()
            session.approveOpen()
        }
        val sent=shadowOf(app).nextStartedActivity
        if(sent!=null) {
            actual=checkNotNull(sent.component).packageName
            check(sent.component==ComponentName(expected,"$expected.Main"))
            check(sent.action==Intent.ACTION_MAIN && sent.categories==setOf(Intent.CATEGORY_LAUNCHER))
            check(sent.flags==Intent.FLAG_ACTIVITY_NEW_TASK && sent.extras==null && sent.data==null)
            check(sent.selector==null && sent.clipData==null)
        }
        clock=now
        val result=session.inspect()
        check(session.start()==result)
        if(result.stage==Stage.VERIFIED) check(session.inspect()==result)
        check(shadowOf(app).nextStartedActivity==null)
        val chosen=result.chosen?.component?.pkg ?: "-"
        println(listOf("CASE",Build.VERSION.SDK_INT,id,expected,chosen,actual,
            if(reads==0) "-" else visible,initial.stage,result.stage,result.evidence,
            prompts,reads,stamp,now,request.purpose,request.proof).joinToString(" "))
        check(actual==expected && result.stage==end) { "$id $actual $result" }
        if(actual!="-") check(chosen==expected && reads==1) else check(reads==0)
        if(end==Stage.VERIFIED) check(expected==visible && result.evidence==Evidence.TARGET_VISIBLE)
    }

    @Test fun literalAndIntent() {
        add("t.full","My Nusa")
        add("t.nusa","Nusa")
        attempt("B1","Buka My Nusa","t.full")
        attempt("B2","Buka aplikasi My Nusa","t.full")
        attempt("C1","Buka Nusa","t.nusa")
        attempt("C2","Buka t.full","t.full")
        attempt("C3","Buka t.full","t.full",Stage.UNKNOWN,visible="t.nusa")
        attempt("divert","Buka My Nusa",end=Stage.FAILED,
            request=req("Buka My Nusa").copy(name="t.nusa"))
        attempt("structured","target", "t.full",request=Request("target",Purpose.OPEN,Capability.LAUNCH,"My Nusa"))
        val s=AppSession.android(app,req("Buka aplikasi My Nusa"),LaunchAccess { _,_->true },choices)
        check(s.start().stage==Stage.VERIFYING && s.inspect().stage==Stage.UNKNOWN)
        check(shadowOf(app).nextStartedActivity.component==ComponentName("t.full","t.full.Main"))
        check(shadowOf(app).nextStartedActivity==null)
        mark("android")
    }

    @Test fun aliases() {
        add("t.full","My Nusa")
        val first=handler("t.full")
        choices.confirmAlias("t.other",first)
        val raw="Buka t.other"
        attempt("A0",raw,"t.full")
        add("t.other","Lain")
        attempt("A1",raw,end=Stage.CLARIFY,ask=1) {
            check(it.options.map{c->c.handler.component.pkg}.toSet()==setOf("t.other","t.full"))
            check(it.options.all{c->c.labels.isNotEmpty()})
        }
        attempt("chooseAlias",raw,"t.full",ask=1,pick="t.full")
        attempt("choosePackage",raw,"t.other",ask=1,pick="t.other")
        attempt("cancel",raw,end=Stage.CANCELLED,ask=1) { it.cancel() }
        val other=handler("t.other")
        check(AppResolver(catalog,Choices()).resolve(req(raw)).selected?.handler==other)
        choices.confirmAlias("t.other",other)
        attempt("same",raw,"t.other")
        choices.forgetAlias("t.other")
        attempt("C4",raw,"t.other")
        choices.confirmAlias("t.other",first)
        attempt("changed",raw,end=Stage.FAILED,ask=1) {
            pm.getInternalMutablePackageInfo("t.full").firstInstallTime++
            it.choose(first)
        }
        check(resolver.resolve(req(raw)).selected==null)
        mark("profile")
    }

    @Test fun variations() {
        add("sample.simple","Ecole")
        add("sample.alt","The École")
        add("sample.article","A Light")
        add("sample.light","Light")
        add("sample.app","App Compass")
        add("sample.compass","Compass")
        attempt("accent","Open THE   Ecole","sample.alt")
        attempt("article","Buka A Light","sample.article")
        attempt("app","Buka App Compass","sample.app")
        val snapshot=catalog.visible()
        val rev=AppResolver(Catalog { snapshot.reversed() })
        check(rev.resolve(req("Buka The École")).selected?.handler==handler("sample.alt"))
        mark("reverse")
        add("sample.suspended","Suspended",true)
        check(catalog.visible().none{it.handler.component.pkg=="sample.suspended"})
        add("sample.twin","Twin")
        activity(pm.getInternalMutablePackageInfo("sample.twin").applicationInfo!!,"More","Twin")
        attempt("launchers","Buka sample.twin",end=Stage.CLARIFY,ask=1)
        allowed=false
        attempt("denied","Buka Light",end=Stage.FAILED)
        allowed=true
        attempt("restored","Buka Light","sample.light")
        val hidden=AppResolver(Catalog{emptyList()})
        check(hidden.resolve(req("Buka Light")).match==Match.MISSING)
        mark("visibility")
    }

    @Test fun timeAndReceipts() {
        add("t.full","My Nusa")
        for ((name,stamp,time) in listOf(Triple("before",99L,101L),Triple("equal",100L,101L),
            Triple("future",102L,101L),Triple("age2001",101L,2102L),Triple("elapsed30001",30101L,30101L)))
            attempt(name,"Buka My Nusa","t.full",Stage.UNKNOWN,stamp=stamp,now=time)
        attempt("age2000","Buka My Nusa","t.full",stamp=101L,now=2101L)
        attempt("elapsed30000","Buka My Nusa","t.full",stamp=30100L,now=30100L)
        attempt("receipt","Buka My Nusa","t.full",Stage.UNKNOWN,foreign=true)
    }

    @Test fun preservedChoices() {
        add("t.full","My Nusa")
        add("t.nusa","Nusa")
        add("t.b","My Browser")
        check(resolver.resolve(req("Open my browser")).selected==null)
        choices.confirmDefault(req("Buka Nusa"),handler("t.nusa"))
        attempt("literalDefault","Buka My Nusa","t.full")
        choices.confirmDefault(req("Buka MN"),handler("t.full"))
        attempt("prefixedDefault","Buka aplikasi MN","t.full")
        val session=AppSession.android(app,req("Buka My Nusa"),
            LaunchAccess { _,_->true },choices)
        check(session.start().chosen?.component?.pkg=="t.full")
        check(shadowOf(app).nextStartedActivity.component?.packageName=="t.full")
        mark("preferences")
    }

    @Test fun messages() {
        add("t.full","My Nusa")
        val bad=listOf("Kirim Halo ke ke Ari lewat Nusa","Send hello to to Ari via Nusa",
            "Kirim Halo ke Ari ke Budi lewat Nusa","Send hi to Ari via via My Nusa")
        for (raw in bad) check(LocalRequests.parse(raw)==null)
        check(shadowOf(app).nextStartedActivity==null)
        val r=req("Kirim Halo,   pagi! ke Ari Dewi lewat My Nusa")
        check(r.recipient=="Ari Dewi" && r.payload=="Halo,   pagi!" && r.name=="My Nusa")
        attempt("draft",r.original,"t.full",Stage.PARTIAL,true,ask=1)
        mark("messageGrammar")
    }

    @Test fun windowRejection() {
        add("t.full","My Nusa")
        val target=asu.sim.Target(asu.sim.Task.OPEN_APP,"launcher")
        val h=handler("t.full")
        val ticket=Receipt(target,asu.sim.Offer(h.component,target.task,target.format,asu.sim.Boundary.OTHER_APP))
        fun window(i:Int,pip:Boolean,visible:Boolean):AccessibilityWindowInfo {
            val w=AccessibilityWindowInfo.obtain()
            val root=AccessibilityNodeInfo.obtain()
            root.packageName="t.full"
            root.isVisibleToUser=visible
            shadowOf(root).setRefreshReturnValue(true)
            shadowOf(root).setAccessibilityWindowInfo(w)
            shadowOf(w).apply {
                setRoot(root)
                setId(i)
                setType(AccessibilityWindowInfo.TYPE_APPLICATION)
                setFocused(true)
                setActive(true)
                setPictureInPicture(pip)
            }
            return w
        }
        fun sample(vararg list:AccessibilityWindowInfo)=AccessibilityForegroundObserver(
            app.packageManager,{list.toList()},{true},{_,_->null}).sample(ticket)
        check(sample(window(1,false,true),window(2,false,true))==null)
        check(sample(window(1,true,true))==null)
        check(sample(window(1,false,false))==null)
        check(sample(window(1,false,true))?.pkg=="t.full")
        mark("windows")
    }
}
