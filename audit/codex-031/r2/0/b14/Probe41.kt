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
import kotlinx.coroutines.flow.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class Probe41 {
 private val ctx get()=RuntimeEnvironment.getApplication()
 @Test fun fallback(){
    val prefs=object:UserPrefs(ctx){
        override var geminiApiKey="test-key-a"
        override var groqApiKey="test-key-b"
    }
    requireNotNull(prefs.currentChatHistoryScope())
    for(stage in listOf("before","revoke","partial","valid","rate")){
        prefs.remoteReasoning=true
        val calls=mutableListOf<String>()
        fun fake(name:String)=object:LlmProvider{
            override suspend fun generateResponse(prompt:String,systemInstruction:String?):String=error("not streaming")
            override fun streamResponse(prompt:String,systemInstruction:String?)=flow {
                calls.add(name)
                if(name=="G"){
                    if(stage=="revoke")prefs.remoteReasoning=false
                    if(stage=="partial")emit("part")
                    throw LlmException("fixture")
                }
                if(stage=="rate" && name!="G2")throw LlmException("429")
                emit("answer")
            }
        }
        val brain=AiBrain(prefs,{fake("G")},{fake("Q")},{_,_->fake("Q2")},{fake("G2")})
        val work=brain.streamThink("Jelaskan arah mata angin")
        if(stage=="before")prefs.remoteReasoning=false
        val result=runCatching{runBlocking{work.toList()}}
        println("B14 model $stage calls="+calls.joinToString(",").ifBlank{"none"}+" complete="+result.isSuccess)
        check(calls==when(stage){
            "before"->emptyList()
            "revoke","partial"->listOf("G")
            "valid"->listOf("G","Q")
            else->listOf("G","Q","Q2","G2")
        })
        check(result.isSuccess==(stage=="valid"||stage=="rate"))
    }
 }
 @Test fun logAndDraft(){
    val logs=org.robolectric.shadows.ShadowLog.getLogsForTag("fixture").size
    com.example.asu.core.StructuredErrorLogger.error("fixture","test",Exception("ZEBRA"))
    val after=org.robolectric.shadows.ShadowLog.getLogsForTag("fixture")
    check(after.size==logs+1 && after.last().throwable.message=="ZEBRA")
    val pkg="com.whatsapp"
    val draft=WhatsAppDraft.parse("Buat pesan untuk Zebra isi sintetis")
    val m=DraftMandate(draft,pkg)
    val d=Destination("Zebra","12025550189",Origin.MANUAL)
    var calls=0
    val launch=WhatsAppDraft.Launcher{action,target,url->
        check(action==Intent.ACTION_VIEW && target==pkg && "sintetis" in url)
        calls++
    }
    check(m.select(d))
    check(!m.open(d,"changed",pkg,launch) && calls==0)
    check(m.open(d,draft.payload,pkg,launch) && calls==1)
    check(!m.open(d,draft.payload,pkg,launch) && calls==1)
    println("B14 log throwable=1 draft changed=0 reviewed=1 replay=0")
 }
 @Test fun buttons(){
    val prefs=UserPrefs(ctx)
    val first=requireNotNull(prefs.currentChatHistoryScope())
    val ctl=Robolectric.buildActivity(AppCompatActivity::class.java)
    val host=ctl.get()
    host.setTheme(R.style.Theme_Asu)
    ctl.setup()
    val f=ChatFragment()
    host.supportFragmentManager.beginTransaction().replace(android.R.id.content,f).commitNow()
    val rv=f.requireView().findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.chatRecyclerView)
    val adapter=rv.adapter as ChatAdapter
    val marker="OLD_SYNTHETIC"
    adapter.submitList(listOf(ChatMessage(marker,false)))
    rv.measure(android.view.View.MeasureSpec.makeMeasureSpec(900,1073741824),android.view.View.MeasureSpec.makeMeasureSpec(1200,1073741824))
    rv.layout(0,0,900,1200)
    val row=rv.findViewHolderForAdapterPosition(0) as ChatAdapter.ViewHolder
    val clip=host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    check(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
    check(requireNotNull(prefs.recoveryScope()).profileId!=first.profileId)
    check(row.itemView.isAttachedToWindow && row.tvMessage.performClick())
    check(row.rowActions!!.visibility==android.view.View.VISIBLE)
    check(row.btnCopy!!.performClick() && clip.primaryClip!!.getItemAt(0).text==marker)
    check(row.btnShare!!.performClick())
    val chooser=shadowOf(host).nextStartedActivity
    check(chooser.action==Intent.ACTION_CHOOSER)
    check(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!.getStringExtra(Intent.EXTRA_TEXT)==marker)
    println("B14 switched bound_row=1 clip=1 chooser=1")
    ctl.pause().stop().destroy()
 }
}
