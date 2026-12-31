"""Supplement the locked P3 observer with real Chat views and competing Room connections."""
from pathlib import Path
import sys
root=Path(__file__).resolve().parent
out=Path(sys.argv[1])
src=out/'Probe.kt'
s=src.read_text()
def change(a,b):
    global s
    assert s.count(a)==1, a
    s=s.replace(a,b)
change('class Probe31 {','class Return31 {')
change('import android.os.Looper','''import android.os.Looper
import com.example.asu.R
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.lifecycle.lifecycleScope''')
change('for(who in listOf("active","noop","rotate","ambiguous","claimed","race"))',
       'for(who in listOf("activity","fragment","connections","profile","session","unavailable","claimed","ack","tamper"))')
change('try { app.handleMessage(goal,ctx,listener) } catch(_:Cut) { event("interrupted") }',
       '''if(mode=="full") try { app.handleMessage(goal,ctx,listener) } catch(_:Cut) { event("interrupted") }
        else event("producer","managed")''')
change('event("fixture","no Chat claim")','if(mode=="full") error("Chat did not reach cut")')
change('private fun chat():AsuChatOrchestrator {','private fun chat(database:AppDatabase=db):AsuChatOrchestrator {')
change('val app=AsuChatOrchestrator(db,prefs,action)','val app=AsuChatOrchestrator(database,prefs,action)')
s=s[:s.index('        ambiguous=who=="ambiguous"')]+(root/'return.kt.inc').read_text()
src.write_text(s)
