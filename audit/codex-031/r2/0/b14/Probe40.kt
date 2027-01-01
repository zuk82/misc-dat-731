package com.example.asu.chat
import android.app.Application
import android.content.*
import android.speech.tts.TextToSpeech
import androidx.appcompat.app.AppCompatActivity
import com.example.asu.*
import com.example.asu.core.AsuMode
import com.example.asu.executor.*
import com.example.asu.monitor.ModeGate
import com.example.asu.prefs.UserPrefs
import com.example.asu.llm.*
import java.io.*
import java.net.*
import java.util.concurrent.FutureTask
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class Probe40 {
 private val ctx get()=RuntimeEnvironment.getApplication()
 @Test fun web(){
    val client=com.example.asu.web.WebSearchClient
    val old=client.fetcher
    try {
        for(stage in listOf("before","fallback","valid")){
            val calls=mutableListOf<String>()
            client.fetcher={url->calls.add(URL(url).host);""}
            val r=runCatching{client.search("fixture"){stage=="valid" || stage=="fallback" && calls.isEmpty()}}
            val n=listOf("before","fallback","valid").indexOf(stage)
            check(calls==listOf("html.duckduckgo.com","www.bing.com").take(n))
            check(r.isSuccess==(n==2))
            println("B14 webSearch $stage requests=$n")
        }
    } finally {client.fetcher=old}
    var reads=0
    val w=WebActionExecutor({_,_,_,_->null},readPage={reads++;com.example.asu.web.WebPageContent("fixture",it,"fixture")})
    w.executeWebOpen("",ctx)
    check(reads==0)
    check(w.executeWebOpen("https://example.invalid/",ctx).isSuccess && reads==1)
    println("B14 webOpen empty=0 fixture=1")
 }
 @Test fun adapters(){
    val deny=ActionResult(ActionStatus.REJECTED,"fixture")
    var count=0
    val developer=DeveloperWorkspaceActionExecutor({AsuMode.ON}){_,script,_,_,_,_->check(script.isNotEmpty());count++;deny}
    val root="~/projects/fixture"
    developer.executeWrite("/bad","text",ctx)
    developer.executeGit(root,"fetch",ctx)
    developer.executeTests(root,"pytest",ctx)
    check(count==0)
    developer.executeWrite("$root/test.txt","text",ctx)
    check(count==1)
    developer.executeGit(root,"status",ctx)
    check(count==2)
    developer.executeTests(root,"confirm: pytest",ctx)
    check(count==3)
    val main=ActionExecutor(modeProvider={AsuMode.ON})
    check(main.executeAction("appendFile","$root/test.txt",ctx,"text").message.contains("belum didukung"))
    developer.executeAppend("$root/test.txt","text",ctx)
    check(count==4)
    println("B14 writeFile git runTests invalid=0 valid=3 appendFile registry=reject direct_helper=1")
    val reader=ReadPathActionExecutor({_,_,_->null}){_,_,_,_,_,_->count++;deny}
    for(a in listOf("listDir","readFile")){
        val prior=count
        reader.executeReadPath(a,"",ctx)
        check(prior==count)
        reader.executeReadPath(a,root,ctx)
        check(count==prior+1)
        println("B14 $a invalid=0 valid=1")
    }
    var ok=false
    val term=TermuxActionExecutor({AsuMode.ON},{false},{_,_,_->null},{_,_,_,_,_,_,_->if(ok)null else deny},java.util.concurrent.locks.ReentrantLock()){_,_,_,_,_,_->
        count++
        com.example.asu.core.TermuxJobDispatchResult("DISPATCH_FAILED","synthetic")
    }
    for(a in listOf("runTermux","runTermuxScript")){
        val prior=count
        for(allow in listOf(false,true)){
            ok=allow
            if(a=="runTermux")term.executeRunTermux(ctx,"fixture") else term.executeRunTermuxScript(ctx,"fixture")
            check(count==prior+if(allow)1 else 0)
        }
        println("B14 $a denied=0 admitted=1")
    }
 }
 @Test fun observe(){
    val ex=ActionExecutor(modeProvider={AsuMode.ON})
    ex.screenObserverOverride={null}
    check(!ex.executeObserveScreen(ctx).isSuccess)
    ex.screenObserverOverride={com.example.asu.observe.ScreenDigest("example.invalid",listOf("fixture"))}
    check(ex.executeObserveScreen(ctx).isSuccess)
    var calls=0
    for(grant in listOf(false,true)){
        val result=NotificationObservationExecutor().execute("1",grant,true){calls++;"fixture"}
        check(result.isSuccess==grant && calls==if(grant)1 else 0)
    }
    println("B14 observeScreen absent=deny digest=allow observeNotifications denied=0 granted=1")
 }
 @Test fun local(){
    val req=com.example.asu.discovery.LocalRequests
    check(req.parse("Buka Chrome")!=null && req.parse("")==null)
    check(IntentUriPolicy.normalize("https://example.org")!=null && IntentUriPolicy.normalize("")==null)
    check(GestureRequestParser.parseTap("1,1",10,10)!=null && GestureRequestParser.parseTap("10,1",10,10)==null)
    check(GestureRequestParser.parseSwipe("up","",100,100)!=null && GestureRequestParser.parseSwipe("none","",100,100)==null)
    val candidate=AccessibilityClickCandidate("fixture",null,false,"android.widget.Button",true,true,true)
    check(AccessibilityClickPolicy.score(candidate,"fixture")!=null && AccessibilityClickPolicy.score(candidate.copy(enabled=false),"fixture")==null)
    val node=android.view.accessibility.AccessibilityNodeInfo.obtain()
    for(active in listOf(false,true)){
        node.isEditable=active
        node.isScrollable=active
        check((AccessibilityNodeActions.findEditableNodeBounded(node,2,2)!=null)==active)
        check((AccessibilityNodeActions.findScrollableNodeBounded(node,2,2)!=null)==active)
    }
    val ex=ActionExecutor(modeProvider={AsuMode.ON},serviceProvider={null})
    check(!ex.executeGlobalBack().isSuccess)
    println("B14 openApp openUri tapAt swipe clickText typeText scroll validators=paired globalBack missing_service=deny")
 }
}
