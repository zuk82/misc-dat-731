package com.example.asu.chat
import com.example.asu.llm.*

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
class AuditIndependentTest {
    @Test fun providers() {
        for(k in listOf("empty","offline","timeout","model")){
            var count=0
            val prefs=object:UserPrefs(app){
                override var geminiApiKey:String=if(k=="empty") "" else "synthetic"
                override var groqApiKey:String=""
            }
            val provider=object:LlmProvider{
                override suspend fun generateResponse(prompt:String,systemInstruction:String?):String=error("stub")
                override fun streamResponse(prompt:String,systemInstruction:String?)=kotlinx.coroutines.flow.flow<String>{
                    count++
                    when(k){
                        "offline"->throw java.net.UnknownHostException("offline")
                        "timeout"->throw java.net.SocketTimeoutException("timeout")
                        else->throw LlmException("model unavailable")
                    }
                }
            }
            val router=TwoBrainRouter(AiBrain(prefs,{provider},{provider},{_,_->provider},{provider}),LocalCapabilityAdapter())
            runBlocking {
                val local=router.routeAndExecute("Buka Nila 47",app)
                check(count==0 && local.source==BrainSource.LOCAL && local.singleActionJson!=null)
                val remote=runCatching{router.routeAndExecute("Rangkum teori pasang surut samudra",app)} 
                println("FAKE|$k|local=0|control=$count|${remote.getOrNull()?.source}|${remote.exceptionOrNull()?.javaClass?.simpleName}")
                check(if(k=="empty")count==0 else count>0)
            }
        }
    }
    @Test @Config(application=com.example.asu.AsuApplication::class,sdk=[33]) fun startup(){
        val host=RuntimeEnvironment.getApplication() as com.example.asu.AsuApplication
        check(host.chatOrchestrator===host.chatOrchestrator)
    }
    @get:Rule val scenario = org.junit.rules.TestName()
    private val app = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)
    private val service by lazy { Robolectric.buildService(ASuAccessibilityService::class.java).create().get() }
    private val pkg = "sample.open"
    private var calls = 0
    private var permit = true
    private var screen = listOf("Beranda")
    private var absent=false
    private val executor = ActionExecutor(serviceProvider = { if(absent)null else service }, policyChecker = { id, _ ->
        calls++
        println("policyTarget="+id)
        if (permit) Policy.Decision.Allowed("fixture") else Policy.Decision.HardBlock(pkg, "fixture")
    }).apply { screenObserverOverride = { ScreenDigest("sample.home", screen) } }

    @Before fun setup() { service; check(ModeStore(app).set(AsuMode.ON)) }

    private var ver=3L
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
            longVersionCode = ver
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

    private fun checkChat(command: String, expect: ComponentName? = null) {
        val name = "open-${System.nanoTime()}.db"
        val db = AppDatabase.create(app, name, allowMainThreadQueries = true)
        val answers = mutableListOf<String>()
        val spoken = mutableListOf<String>()
        try {
            val chat = AsuChatOrchestrator(db, UserPrefs(app), executor)
            val listener = object : ChatOrchestratorListener {
                override fun onUserMessageAdded(text: String) {}
                override fun onAiMessageAdded(text: String) { if (text.isNotBlank()) answers.add(text) }
                override fun onAiMessageUpdated(text: String) { answers.add(text) }
                override fun onSpeechRequested(text: String) { spoken.add(text) }
                override fun onProcessingStateChanged(isProcessing: Boolean) {}
            }
            val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
            try {
                val result = worker.submit<Unit> {
                    runBlocking { chat.handleMessage(command, app, listener) }
                }
                val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(60)
                while (!result.isDone && System.nanoTime() < deadline) {
                    shadowOf(android.os.Looper.getMainLooper()).idle()
                    Thread.sleep(5)
                }
                result.get(1, java.util.concurrent.TimeUnit.SECONDS)
            } finally {
                worker.shutdownNow()
            }
            val sent = generateSequence { shadowOf(app).nextStartedActivity }.toList()
            val stored=runBlocking { db.chatDao().getRecentMessages().filter { it.role=="ai" } }
            println("PUBLICATION|${scenario.methodName}|chat=${answers.size}|speech=${spoken.size}|history=${stored.size}|spoken=$spoken|stored=${stored.map{it.content}}")
            if(scenario.methodName in listOf("c01","c03","c06","c36","c31","c52"))check(sent.size==1 && answers.isNotEmpty())
            if(scenario.methodName in listOf("c49","c50","c17","c19","c21"))check(sent.isEmpty() && answers.isNotEmpty())
            println("AUDIT|${scenario.methodName}|$command|policy=$calls|sent=${sent.map { it.component }}|feedback=$answers")
        } finally { db.close(); app.deleteDatabase(name) }
    }
    @Test fun c01() {
val comp=install("WhatsApp")
checkChat("Silakan buka WhatsApp")
}
    @Test fun c02() {
val comp=install("WhatsApp")
checkChat("BUKA WHATSAPP!")
}
    @Test fun c03() {
val comp=install("WhatsApp")
checkChat("Bukain WhatsApp ya")
}
    @Test fun c04() {
val comp=install("WhatsApp")
checkChat("Tolong buka WA")
}
    @Test fun c05() {
val comp=install("My Music")
checkChat("Buka aplikasi My Music")
}
    @Test fun c06() {
val comp=install("My Music")
checkChat("Bukain My Music dong")
}
    @Test fun c07() {
val comp=install("My Nusa")
checkChat("Buka \"My Nusa\"")
}
    @Test fun c08() {
val comp=install("My Nusa")
checkChat("open MY NUSA")
}
    @Test fun c09() {
val comp=install("My Nusa")
checkChat("Mohon buka My Nusa")
}
    @Test fun c10() {
val comp=install("Café Senja")
checkChat("Buka \"Cafe\u0301 Senja\"")
}
    @Test fun c11() {
val comp=install("Café Senja")
checkChat("Buka Caf\u00e9 Senja")
}
    @Test fun c12() {
val comp=install("Nila 47")
checkChat("Buka Nila 47")
}
    @Test fun c13() {
val comp=install("Nila 47")
checkChat("Buka sample.open")
}
    @Test fun c14() {
val comp=install("Nila 47")
checkChat("Buka   Nila 47")
}
    @Test fun c15() {
val comp=install("Nila 47")
checkChat("Jalankan aplikasi Nila 47")
}
    @Test fun c16() {
val comp=install("Nila 47")
checkChat("Please open Nila 47")
}
    @Test fun c17() {
val comp=install("WhatsApp")
checkChat("Jangan bukain WA dulu")
}
    @Test fun c18() {
val comp=install("My Nusa")
checkChat("Apa fungsi buka My Nusa?")
}
    @Test fun c19() {
val comp=install("My Music")
checkChat("Kalau hujan buka My Music")
}
    @Test fun c20() {
val comp=install("My Nusa")
checkChat("Buka My Nusa jika saya setuju")
}
    @Test fun c21() {
val comp=install("WhatsApp")
checkChat("Buka WhatsApp?")
}
    @Test fun c22() {
val comp=install("WhatsApp")
checkChat("Tidak usah buka WhatsApp")
}
    @Test fun c23() {
val comp=install("My Music")
checkChat("Buka My Music atau My Nusa")
}
    @Test fun c24() {
val comp=install("My Music")
checkChat("Buka aplikasi itu dong")
}
    @Test fun c25() {
val comp=install("My Music")
checkChat("Buka My Music lalu cari Senja")
}
    @Test fun c26() {
val comp=install("My Music")
checkChat("Putar Senja di My Music")
}
    @Test fun c27() {
val comp=install("WhatsApp")
checkChat("Kirim pesan halo lewat WhatsApp")
}
    @Test fun c28() {
val comp=install("Kamera")
checkChat("Ambil foto di kamera")
}
    @Test fun c29() {
val comp=install("My Nusa")
checkChat("Cari informasi tentang My Nusa")
}
    @Test fun c30() {
val comp=install("My Nusa")
checkChat("Buka My Nusa dan kirim pesan")
}
    @Test fun c31() {
val comp=install("Kamera")
packages.addIntentFilterForActivity(comp,IntentFilter(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply{addCategory(Intent.CATEGORY_DEFAULT)})
checkChat("Buka kamera saja, jangan memotret")
}
    @Test fun c32() {
val comp=install("Lensa")
packages.addIntentFilterForActivity(comp,IntentFilter(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply{addCategory(Intent.CATEGORY_DEFAULT)})
checkChat("Tolong buka kamera")
}
    @Test fun c33() {
val comp=install("Nila 47")
checkChat("Buka Nila 48")
}
    @Test fun c34() {
val comp=install("Nila 47")
install("Nila 47","sample.second",15444)
checkChat("Buka Nila 47")
}
    @Test fun c35() {
val comp=install("Nila 47")
permit=false
checkChat("Buka Nila 47")
}
    @Test fun c36() {
val comp=install("Nila 47")
absent=true
checkChat("Buka Nila 47")
}
    @Test fun c37() {
val comp=install("Nila 47")
val h=AndroidCatalog(app).visible().single{it.handler.component.pkg==pkg}.handler
executor.launchChoices.confirmAlias("Langit",h)
checkChat("Buka Langit")
}
    @Test fun c38() {
val comp=install("Nila 47")
val h=AndroidCatalog(app).visible().single{it.handler.component.pkg==pkg}.handler
executor.launchChoices.confirmAlias("Langit",h)
packages.removePackage(pkg);ver=4L;install("Nila 47")
checkChat("Buka Langit")
}
    @Test fun c39() {
val comp=install("Nila 47")
val h=AndroidCatalog(app).visible().single{it.handler.component.pkg==pkg}.handler
executor.launchChoices.confirmAlias("Langit",h)
install("Langit","sample.second",15444)
checkChat("Buka Langit")
}
    @Test fun c40() {
val comp=install("Nila 47")
app.packageManager.setComponentEnabledSetting(comp,2,0)
checkChat("Buka Nila 47")
}
    @Test fun c41() {
val comp=install("Nila 47")
install("Nila 47","sample.second",15444)
val h=AndroidCatalog(app).visible().single{it.handler.component.pkg==pkg}.handler
executor.launchChoices.confirmDefault(com.example.asu.discovery.LocalRequests.parse("Buka Nila 47")!!,h)
checkChat("Buka Nila 47")
}
    @Test fun c42() {
install("Nila 47","sample.second",15444)
val comp=install("Nila 47")
checkChat("Buka Nila 47")
}
    private fun race(k:Int){
        install("Nila 47")
        var live=true
        var count=0
        var deny=false
        val ex=ActionExecutor(serviceProvider={service}, policyChecker={id,_ ->
            count++
            if(count==2) when(k){
                43 -> live=false
                44 -> ModeStore(app).set(AsuMode.OFF)
                45 -> error("synthetic")
            }
            if(deny) Policy.Decision.HardBlock(requireNotNull(id),"test") else Policy.Decision.Allowed("test")
        }).apply { screenObserverOverride={deny=k==46;ScreenDigest("sample.home",listOf("Beranda"))} }
        val result=ex.openLocal(app,"Buka Nila 47","Nila 47",""){live}
        val sent=generateSequence { shadowOf(app).nextStartedActivity }.toList()
        println("RACE|$k|$count|$live|${result.status}|${sent.map{it.component}}")
    }
    @Test fun c43()=race(43)
    @Test fun c44()=race(44)
    @Test fun c45()=race(45)
    @Test fun c46()=race(46)
    @Test fun c47()=race(47)
    @Test fun c48(){
        listOf(install("Pita"),install("Nada","sample.second",15444)).forEach {
            packages.addIntentFilterForActivity(it,IntentFilter(Intent.ACTION_MAIN).apply{ addCategory(Intent.CATEGORY_APP_MUSIC) })
        }
        checkChat("Bukain pemutar musik")
    }
    @Test fun legacy(){
        install("Nila 47")
        val result=executor.executeAction("openApp",pkg,app)
        println("LEGACY|${result.status}|$calls|${shadowOf(app).nextStartedActivity?.component}")
    }
    @Test fun finalMode(){
        install("Nila 47")
        val ex=ActionExecutor(serviceProvider={service},policyChecker={_,_->
            calls++
            if(calls==2)check(ModeStore(app).set(AsuMode.OFF))
            Policy.Decision.Allowed("test")
        }).apply{screenObserverOverride={ ScreenDigest("sample.home",screen) }}
        val result=ex.openLocal(app,"Buka Nila 47","Nila 47",""){true}
        println("FINALMODE|${result.status}|$calls|${shadowOf(app).nextStartedActivity?.component}")
        check(calls==2)
    }
    @Test fun c49(){install("My Nusa jika saya setuju");checkChat("Buka My Nusa jika saya setuju")}
    @Test fun c50(){install("My Music atau My Nusa");checkChat("Buka My Music atau My Nusa")}
    @Test fun c51(){install("Peta Murni");checkChat("Bagaimana cara membuka Peta Murni?")}
    @Test fun c52(){install("Peta Murni");checkChat("Buka Peta Murni sekarang")}
    @Test fun c53(){install("Peta Murni");checkChat("Tolong bukakan Peta Murni")}
    @Test fun c54(){install("Peta Murni");checkChat("Jangan buka Peta Murni ya")}
    @Test fun finalChanges() {
        install("Nila 47")
        val store=com.example.asu.policy.PackageRulesStore(app)
        for (change in listOf("off","monitor","block","cancel","disconnect","failure","uid","allow")) {
            ModeStore(app).set(AsuMode.ON)
            store.setTier(pkg,com.example.asu.policy.PackageRulesStore.Tier.ALLOW)
            val active=java.util.concurrent.atomic.AtomicBoolean(true)
            val connected=java.util.concurrent.atomic.AtomicBoolean(true)
            var reads=0
            val ex=ActionExecutor(serviceProvider={if(connected.get()) service else null},policyChecker={_,_->
                if (++reads==2) {
                    val t=Thread {
                        when(change){
                            "off" -> ModeStore(app).set(AsuMode.OFF)
                            "monitor" -> ModeStore(app).set(AsuMode.MONITOR)
                            "block" -> store.setTier(pkg,com.example.asu.policy.PackageRulesStore.Tier.HARD_BLOCK)
                            "cancel" -> active.set(false)
                            "disconnect" -> connected.set(false)
                            "uid" -> install("Nila 47",pkg,15698)
                        }
                    }
                    t.start()
                    t.join(5000)
                    check(!t.isAlive)
                    if(change=="failure") error("policy unavailable")
                }
                Policy.Decision.Allowed("fixture")
            }).apply{screenObserverOverride={ScreenDigest("sample.home",screen)}}
            val result=ex.openLocal(app,"Buka Nila 47","Nila 47",""){active.get()}
            val sent=generateSequence{shadowOf(app).nextStartedActivity}.count()
            check(sent==if(change=="allow")1 else 0)
            println("FINAL|$change|reads=$reads|sent=$sent|status=${result.status}")
        }
    }
    @Test fun standalone() {
        val store=com.example.asu.policy.PackageRulesStore(app)
        val approvals=com.example.asu.policy.ActionApprovalManager
        for (change in listOf("lateBlock","replacement","allowed")) {
            install("Nila 47")
            store.setTier(pkg,com.example.asu.policy.PackageRulesStore.Tier.SOFT_BLOCK)
            val req=approvals.createRequest("openApp",pkg,pkg,"test",change)
            check(approvals.approve(req.requestId))
            val ex=ActionExecutor(serviceProvider={service}).apply{
                screenObserverOverride={
                    if(change=="lateBlock")store.setTier(pkg,com.example.asu.policy.PackageRulesStore.Tier.HARD_BLOCK)
                    if(change=="replacement")install("Nila 47",pkg,16777)
                    ScreenDigest("sample.home",screen)
                }
            }
            val result=ex.executeAction("openApp",pkg,app,change)
            val sent=generateSequence{shadowOf(app).nextStartedActivity}.count()
            check(!result.isSuccess && sent==if(change=="allowed")1 else 0)
            println("RESUME|$change|sent=$sent|status=${result.status}|feedback="+ChatExecutionFeedback.approvalResult("openApp",pkg,result))
        }
    }
    @Test fun generalization() {
        val names=listOf("Teras Biru","Ruang Élan","Kaca 77","Bintang Pagi","Neue Straße","新月")
        val patterns=listOf("Silakan buka %s","Bukain %s ya","Mohon bukakan %s","Please launch %s","Open %s please","Buka \"%s atau lain\"","Buka %s jika disetujui","Kalau hujan buka %s","Jangan bukain %s dulu","Buka %s atau lainnya","Buka %s lalu kirim pesan","Open %s unless cancelled")
        for (name in names) for ((index,pattern) in patterns.withIndex()) {
            val text=pattern.format(name)
            val direct=com.example.asu.llm.LocalAppCommandParser.parseTarget(text)
            val parsed=com.example.asu.discovery.LocalRequests.parse(text)
            val expected=if(index==5) "$name atau lain" else name
            val admitted=direct!=null && parsed?.purpose==com.example.asu.discovery.Purpose.OPEN
            println("GENERAL|$text|expected=${index<6}|direct=$direct|parsed=${parsed?.name}|admitted=$admitted")
            check(admitted==(index<6))
            if(admitted)check(parsed?.name==expected)
        }
    }
    @Test fun approvalOwnership() {
        val mgr=com.example.asu.policy.ActionApprovalManager
        val store=com.example.asu.policy.PackageRulesStore(app)
        for (case in listOf("reject","concurrent","replacement","restore")) {
            mgr.clearAll()
            install("Nila 47")
            store.setTier(pkg,com.example.asu.policy.PackageRulesStore.Tier.SOFT_BLOCK)
            val host=ActionExecutor(serviceProvider={service}).apply {
                screenObserverOverride={ScreenDigest("sample.home",screen)}
            }
            val pending=host.openLocal(app,"Buka Nila 47","Nila 47",case){true}
            check(pending.status==ActionStatus.NEED_APPROVAL)
            val request=mgr.getPendingRequests().single()
            check(request.installation!=null && mgr.approve(request.requestId))
            if(case=="replacement")install("Nila 47",pkg,16888)
            var competing:ActionStatus?=null
            host.screenObserverOverride={
                val rival=Thread {
                    if(case=="reject")check(mgr.reject(request.requestId))
                    if(case=="concurrent")competing=executor.resumeOpen(app,request).status
                }
                rival.start()
                rival.join(5000)
                check(!rival.isAlive)
                ScreenDigest("sample.home",screen)
            }
            val result=host.resumeOpen(app,request)
            val retry=host.resumeOpen(app,request)
            val count=generateSequence{shadowOf(app).nextStartedActivity}.count()
            println("OWNERSHIP|$case|sent=$count|status=${result.status}|other=$competing|retry=${retry.status}")
            check(count==if(case in listOf("concurrent","restore"))1 else 0)
            if(case=="concurrent")check(competing==ActionStatus.REJECTED)
            check(!retry.isSuccess && !result.isSuccess)
        }
    }
}
