package com.example.asu.discovery

import android.content.*
import android.content.pm.*
import android.os.Build
import asu.sim.Receipt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29,34])
@Suppress("DEPRECATION")
class AppSessionTest {
    private val app=RuntimeEnvironment.getApplication()
    private val pm=shadowOf(app.packageManager)
    private val pkg="fixture.chat"
    private val uid=18122
    private var reads=0
    private var launches=0
    private val choices=Choices()
    private var clock=100L
    private var allowed=true
    private var kind=WindowKind.APPLICATION
    private var observed=pkg
    private var sampleUid=uid
    private var sampled=101L
    private var focused=true
    private var absent=false
    private var lost=false
    private val observer=ForegroundObserver { receipt ->
        reads++
        if(absent) null else Focus(receipt,observed,sampleUid,sampled,focused,kind)
    }
    private val real=AndroidLaunchPort(app,observer)
    private val port=object:AndroidPort {
        override fun launch(intent:Intent) {
            launches++
            real.launch(intent)
            if(lost) error("lost acknowledgement")
        }
        override fun foreground(attempt:Receipt)=real.foreground(attempt)
    }
    private fun install(id:String=pkg,title:String="WhatsApp",cap:IntentFilter?=null) {
        val owner=ApplicationInfo().apply {
            packageName=id; uid=if(id==pkg) sampleUid else 18881; enabled=true; nonLocalizedLabel=title
        }
        pm.installPackage(PackageInfo().apply {
            packageName=id; applicationInfo=owner; firstInstallTime=42; lastUpdateTime=43; longVersionCode=1
        })
        val a=ActivityInfo().apply {
            applicationInfo=owner; packageName=id; name="$id.Home"; exported=true; enabled=true
            nonLocalizedLabel=title
        }
        val component=ComponentName(id,a.name)
        pm.addOrUpdateActivity(a)
        pm.addIntentFilterForActivity(component,IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
        if(cap!=null) pm.addIntentFilterForActivity(component,cap)
    }
    private fun session(text:String="Buka WhatsApp",ask:Boolean=false):AppSession {
        val r=LocalRequests.parse(text)!!
        return AppSession(r,AppResolver(AndroidCatalog(app),choices),AndroidCapabilityDiscovery(app),
            port,LaunchAccess { _,_ -> allowed },{clock},ask || r.purpose in setOf(Purpose.CAPTURE,Purpose.MESSAGE))
    }
    private fun primary()=AndroidCatalog(app).visible().single { it.handler.component.pkg==pkg }.handler
    private fun record(id:String,s:AppSession,stage:Stage,count:Int,evidence:Evidence) {
        val out=s.state
        val intent=shadowOf(app).nextStartedActivity
        val actual=if(intent==null) 0 else 1
        println(listOf("MEASURE",Build.VERSION.SDK_INT,id,s.request.purpose,out.stage,out.dispatch,out.evidence,
            launches,actual,reads,out.chosen?.component?.pkg ?: "-",s.request.proof).joinToString(" "))
        check(out.stage==stage && out.evidence==evidence && launches==count && actual==count)
        check(shadowOf(app).nextStartedActivity==null)
        if(intent!=null) {
            check(intent.action==Intent.ACTION_MAIN && intent.categories==setOf(Intent.CATEGORY_LAUNCHER))
            check(intent.component==ComponentName(pkg,"$pkg.Home") && out.chosen?.component?.pkg==pkg)
            check(intent.extras==null && intent.data==null && intent.clipData==null)
        }
    }
    private fun success(id:String,text:String,partial:Boolean=false) {
        val s=session(text)
        val r=s.request
        val result=s.start()
        if(r.purpose==Purpose.MESSAGE || r.purpose==Purpose.CAPTURE) {
            check(result.stage==Stage.AUTHORIZE && launches==0)
            s.approveOpen()
        }
        check(s.state.stage==Stage.VERIFYING && reads==0 && launches==1)
        check(s.state.dispatch==Dispatch.DISPATCHED)
        clock++
        val completed=s.inspect()
        check(completed==s.inspect() && completed==s.start() && s.request===r && r.original==text)
        if(r.purpose==Purpose.MESSAGE) {
            val g=s.goal as Goal.Message
            check(g.recipient=="Ari" && g.draft=="Halo" && g.pkg==pkg && r.proof==ProofNeeded.MESSAGE_DELIVERED)
        }
        record(id,s,if(partial) Stage.PARTIAL else Stage.VERIFIED,1,Evidence.TARGET_VISIBLE)
    }
    private fun unknown(id:String,reason:Evidence) {
        val s=session()
        s.start()
        clock=105L
        s.inspect()
        record(id,s,Stage.UNKNOWN,1,reason)
    }
    private fun audio()=install(title="Musicolet",cap=IntentFilter(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_APP_MUSIC)
    })
    private fun camera()=install(title="Lensa",cap=IntentFilter(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
    })

    @Test fun open(){install();success("open","Buka WhatsApp")}
    @Test fun short(){
        install()
        val first=session("Bukain WA dong")
        check(first.start().stage==Stage.CLARIFY && first.options.single().handler==primary() && launches==0)
        first.cancel()
        choices.confirmDefault(first.request,primary())
        success("short","Bukain WA dong")
    }
    @Test fun unrelatedInitialsCannotAutoLaunch(){
        install(title="Weather App")
        val s=session("Bukain WA dong")
        check(s.start().stage==Stage.CLARIFY && launches==0)
    }
    @Test fun expiredAttemptCannotClaimNewObservation(){
        install()
        val s=session();s.start()
        clock=40_000;sampled=clock
        check(s.inspect().evidence==Evidence.STALE && launches==1)
    }
    @Test fun cancellationDoesNotBecomeLateSuccess(){
        install()
        val s=session();s.start();s.cancel();clock++
        check(s.inspect().stage==Stage.UNKNOWN && reads==0 && launches==1)
    }
    @Test fun alternative(){install();success("alternative","Open Whats App")}
    @Test fun alias(){
        install()
        choices.confirmAlias("Kantor",primary())
        success("alias","Bukakan Kantor")
    }
    @Test fun preference(){
        install();install("second.chat")
        choices.confirmDefault(LocalRequests.parse("Buka WhatsApp")!!,primary())
        success("preference","open WhatsApp")
    }
    @Test fun selected(){
        install();install("second.chat")
        val s=session()
        check(s.start().stage==Stage.CLARIFY && launches==0)
        val h=primary()
        check(s.choose(h.copy(uid=44)).stage==Stage.CLARIFY)
        s.choose(h); clock++; s.inspect()
        record("selected",s,Stage.VERIFIED,1,Evidence.TARGET_VISIBLE)
    }
    @Test fun musicApp(){audio();success("musicApp","Tolong buka pemutar musik")}
    @Test fun cameraApp(){camera();success("cameraApp","Buka aplikasi kamera")}
    @Test fun browser(){
        install(title="Jelajah",cap=IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_BROWSABLE);addCategory(Intent.CATEGORY_DEFAULT);addDataScheme("https")
        })
        success("browser","Open my browser")
    }
    @Test fun message(){install();success("message","Kirim Halo ke Ari lewat WhatsApp",true)}
    @Test fun music(){audio();success("music","Aku mau dengar musik",true)}
    @Test fun capture(){camera();success("capture","Take a photo",true)}
    @Test fun wrong(){install();observed="fixture.chat.other";unknown("wrong",Evidence.WRONG_APP)}
    @Test fun chooser(){install();kind=WindowKind.CHOOSER;unknown("chooser",Evidence.SYSTEM_CHOOSER)}
    @Test fun dialog(){install();kind=WindowKind.PERMISSION_DIALOG;unknown("dialog",Evidence.PERMISSION_DIALOG)}
    @Test fun stale(){install();sampled=100L;unknown("stale",Evidence.STALE)}
    @Test fun noEvidence(){install();absent=true;unknown("noEvidence",Evidence.UNAVAILABLE)}
    @Test fun noFocus(){install();focused=false;unknown("noFocus",Evidence.UNCERTAIN)}
    @Test fun wrongUid(){install();sampleUid++;unknown("wrongUid",Evidence.INVALID_IDENTITY)}
    @Test fun lateCancel(){
        install();val s=session();s.start();s.cancel();s.start();s.approveOpen()
        record("lateCancel",s,Stage.UNKNOWN,1,Evidence.UNCERTAIN)
    }
    @Test fun uncertain(){
        install();lost=true;val s=session();s.start();s.start();s.approveOpen()
        record("uncertain",s,Stage.UNKNOWN,1,Evidence.UNCERTAIN)
    }
    @Test fun ambiguous(){
        install();install("second.chat");val s=session();s.start()
        check(s.options.size==2)
        record("ambiguous",s,Stage.CLARIFY,0,Evidence.NONE)
    }
    @Test fun typo(){
        install();val s=session("Open WhatsApo");s.start()
        check(s.options.size==1)
        record("typo",s,Stage.CLARIFY,0,Evidence.NONE)
    }
    @Test fun missing(){
        val s=session();s.start();record("missing",s,Stage.FAILED,0,Evidence.NONE)
    }
    @Test fun denied(){
        install();val s=session(ask=true);check(s.start().stage==Stage.AUTHORIZE)
        allowed=false;s.approveOpen();record("denied",s,Stage.FAILED,0,Evidence.NONE)
    }
    @Test fun replaced(){
        install();val s=session(ask=true);check(s.start().stage==Stage.AUTHORIZE)
        pm.getInternalMutablePackageInfo(pkg).firstInstallTime++
        s.approveOpen();record("replaced",s,Stage.FAILED,0,Evidence.NONE)
    }
    @Test fun preCancel(){
        install();val s=session(ask=true);s.start();s.cancel();s.approveOpen()
        record("preCancel",s,Stage.CANCELLED,0,Evidence.NONE)
    }
    @Test fun newConflict(){
        install();val s=session(ask=true);check(s.start().stage==Stage.AUTHORIZE)
        install("second.chat");s.approveOpen()
        record("newConflict",s,Stage.FAILED,0,Evidence.NONE)
    }
    @Test fun removed(){
        install();val s=session(ask=true);check(s.start().stage==Stage.AUTHORIZE)
        pm.removePackage(pkg);s.approveOpen()
        record("removed",s,Stage.FAILED,0,Evidence.NONE)
    }
    @Test fun permission(){
        install();val s=session(ask=true);s.start()
        record("permission",s,Stage.AUTHORIZE,0,Evidence.NONE)
    }
    @Test fun concurrentApproval(){
        install();val s=session(ask=true);check(s.start().stage==Stage.AUTHORIZE)
        val pool=Executors.newFixedThreadPool(3)
        try {
            val gate=CyclicBarrier(3)
            val jobs=List(3){pool.submit(Callable { gate.await(5,TimeUnit.SECONDS);s.approveOpen() })}
            check(jobs.all { it.get(15,TimeUnit.SECONDS).stage==Stage.VERIFYING })
            check(launches==1)
        } finally {pool.shutdownNow()}
    }
    @Test fun noProviderOrObserverRequiredToLaunch(){
        install()
        val s=AppSession.android(app,LocalRequests.parse("open WhatsApp")!!,LaunchAccess { _,_->true },choices)
        check(s.start().stage==Stage.VERIFYING && s.inspect().evidence==Evidence.UNAVAILABLE)
        check(shadowOf(app).nextStartedActivity!!.component!!.packageName==pkg)
    }
}
