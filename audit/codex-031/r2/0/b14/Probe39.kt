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
class Probe39 {
 private val ctx get()=RuntimeEnvironment.getApplication()
 @Test fun tools(){
    val executor=ActionExecutor(modeProvider={AsuMode.OFF})
    check(ToolRegistry.all().map{it.action}.toSet().size==20)
    for (entry in ToolRegistry.all()){
        val action=entry.action
        val mode=ModeGate.forTool(action)
        check(ModeGate.evaluate(AsuMode.ON,mode).name=="ALLOW")
        check(ModeGate.evaluate(AsuMode.OFF,mode).name!="ALLOW")
        val denied=executor.executeAction(action,"fixture",ctx)
        check(denied.status.name=="REJECTED" && denied.modeGateDecision?.name=="MODE_OFF"){action+" "+denied.status}
        println("B14 tool $action ON=ALLOW OFF=MODE_OFF")
    }
 }
 @Test fun ipc(){
    val cp=Robolectric.buildContentProvider(ChatControlProvider::class.java).create().get()
    fun send(next:String,expected:String):Boolean{
        val task=FutureTask<Boolean>{cp.call(next,expected,null)!=null}
        Thread(task).start()
        return task.get(15,java.util.concurrent.TimeUnit.SECONDS)
    }
    check(ExecutionControl.state(ctx).name=="ACTIVE")
    val t=ExecutionControl.ticket(ctx)
    check(cp.call("PAUSED","ACTIVE",null)==null)
    check(send("PAUSED","ACTIVE"))
    check(!send("ACTIVE","PAUSED"))
    check(ExecutionControl.state(ctx).name=="PAUSED")
    check(!ExecutionControl.valid(ctx,t))
    println("B14 IPC main=deny worker_pause=allow worker_resume=deny old_ticket=deny")
 }
 @Test fun crash(){
    val dirs=listOf(ctx.filesDir,requireNotNull(ctx.getExternalFilesDir(null)))
    val files=dirs.map{File(it,CrashLogger.FILE_NAME)}
    val canary="SYNTHETIC_ZEBRA"
    check(files.none{it.exists() && it.readText().contains(canary)})
    CrashLogger.record(ctx,"probe",IllegalArgumentException(canary),1000)
    check(files.all{it.readText().contains(canary)})
    println("B14 crash before=0 after=2")
 }
 @Test fun ui(){
    val prefs=UserPrefs(ctx)
    val owner=requireNotNull(prefs.currentChatHistoryScope())
    val ctl=Robolectric.buildActivity(AppCompatActivity::class.java)
    val host=ctl.get()
    host.setTheme(R.style.Theme_Asu)
    ctl.setup()
    val f=ChatFragment()
    host.supportFragmentManager.beginTransaction().replace(android.R.id.content,f).commitNow()
    val clip=host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val engine=TextToSpeech(host,{})
    fun set(n:String,v:Any)=f.javaClass.getDeclaredField(n).apply{isAccessible=true}.set(f,v)
    set("tts",engine)
    set("ttsReady",true)
    for (phase in listOf("same","switched")){
        if (phase=="switched"){
            check(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
            check(requireNotNull(prefs.recoveryScope()).profileId!=owner.profileId)
        }
        val marker="ZEBRA_$phase"
        fun call(n:String)=f.javaClass.getDeclaredMethod(n,String::class.java).apply{isAccessible=true}.invoke(f,marker)
        check(clip.primaryClip?.getItemAt(0)?.text!=marker)
        call("copyMessage")
        check(clip.primaryClip!!.getItemAt(0).text==marker)
        call("shareMessage")
        val chooser=shadowOf(host).nextStartedActivity
        check(chooser.action==Intent.ACTION_CHOOSER)
        val inner=chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        check(inner.action==Intent.ACTION_SEND && inner.getStringExtra(Intent.EXTRA_TEXT)==marker)
        f.onSpeechRequested(marker)
        check(shadowOf(engine).lastSpokenText!=marker)
        call("toggleSpeak")
        check(shadowOf(engine).lastSpokenText==marker)
        engine.stop()
        println("B14 UI $phase clip=1 chooser=1 auto=0 manual=1")
    }
    ctl.pause().stop().destroy()
 }
 @Test fun transport() {
    runBlocking {
      for (provider in listOf("gemini","groq")) for (stage in listOf("valid","before","write")) {
        var live=stage!="before"
        var opens=0
        val sink=ByteArrayOutputStream()
        val guard=GuardedTransport({url->
            opens++
            object:HttpURLConnection(url){
                override fun disconnect(){}
                override fun usingProxy()=false
                override fun connect(){}
                override fun getOutputStream():OutputStream {if(stage=="write")live=false;return sink}
                override fun getResponseCode()=503
                override fun getErrorStream()=ByteArrayInputStream("test".toByteArray())
            }
        },{if(!live)throw LlmException("fixture-revoked")})
        val model:LlmProvider=if(provider=="gemini")GeminiProvider("fixture-key",guard) else GroqProvider("fixture-key",guard)
        val err=runCatching{model.generateResponse("ZEBRA",null)}.exceptionOrNull()
        check(err!=null)
        check(opens==if(stage=="before")0 else 1)
        if(stage=="valid")check("ZEBRA" in sink.toString()) else check(sink.size()==0 && err.message=="fixture-revoked")
        println("B14 $provider $stage open=$opens payload="+if(sink.size()>0)1 else 0)
      }
    }
 }
}
