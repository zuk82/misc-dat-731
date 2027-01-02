"""Keep CP47 tools, transport and IPC. Recheck both copies and the original message ticket."""
from pathlib import Path
import sys
p=Path(sys.argv[1])
s=Path('audit/codex-031/r2/0/b14/Probe39.kt').read_text()
s=s.replace('check(files.all{it.readText().contains(canary)})','check(files.all{it.length()>0 && !it.readText().contains(canary)})').replace('after=2','after=0')
s=s.replace('    for (phase in listOf("same","switched")){','''    val binding=MessageBinding()
    val voice=android.speech.tts.Voice("offline",java.util.Locale.ROOT,300,300,false,emptySet())
    engine.voice=voice
    check(engine.voice?.isNetworkConnectionRequired==false)
    for (phase in listOf("same","network","switched")){
        if (phase=="network") engine.voice=android.speech.tts.Voice("online",java.util.Locale.ROOT,300,300,true,emptySet())
        if (phase=="switched") engine.voice=voice''')
s=s.replace('n,String::class.java).apply{isAccessible=true}.invoke(f,marker)','n,String::class.java,MessageBinding::class.java).apply{isAccessible=true}.invoke(f,marker,binding)')
i=s.index('        check(clip.primaryClip!!')
j=s.index('    }\n    ctl.pause',i)
s=s[:i]+'''        val copied=clip.primaryClip?.getItemAt(0)?.text==marker
        call("shareMessage")
        val chooser=shadowOf(host).nextStartedActivity
        val active=phase!="switched"
        check(copied==active && (chooser!=null)==active)
        if(active){
            check(chooser.action==Intent.ACTION_CHOOSER)
            val inner=chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            check(inner.action==Intent.ACTION_SEND && inner.getStringExtra(Intent.EXTRA_TEXT)==marker)
        }
        f.onSpeechRequested(marker)
        check(shadowOf(engine).lastSpokenText!=marker)
        call("toggleSpeak")
        val spoken=shadowOf(engine).lastSpokenText==marker
        check(spoken==(phase=="same"))
        engine.stop()
        println("B14 UI $phase clip=$copied chooser="+(chooser!=null)+" auto=false manual=$spoken")
''' + s[j:]
p.write_text(s)
