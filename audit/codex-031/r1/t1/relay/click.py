"""Use the real send button in each screen. Reuse the Room/reset/clock observer."""
import sys,json
from pathlib import Path
out=Path(sys.argv[1])
p=out/'Probe.kt'
s=p.read_text()
r=(Path(__file__).resolve().parents[1]/'return.kt.inc').read_text()
s=s[:s.index('    @Test fun startup()')].replace('if(id.startsWith("P3")) resume(app,r) else {','if(id.startsWith("click")) render(r.getString("lane"),r.getString("input")) else {')
s=s.replace('import android.os.Looper','''import android.os.Looper
import com.example.asu.R
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView''')
s+=r[r.index('    private suspend fun render'):r.index('        val url=')].replace('who:String','who:String,input:String')
s+='''
        try {
            delay(200)
            val job=withContext(Dispatchers.Main) {
                check(recipient.readyForResult())
                val root=recycler.rootView
                root.findViewById<android.widget.EditText>(R.id.etMessage).setText(input)
                phase="click"
                event("click",input)
                check(root.findViewById<View>(R.id.btnSend).performClick())
                field(recipient,"activeAiJob").get(recipient) as Job?
            }
            withTimeout(20000) { job?.join() }
            delay(180)
            withContext(Dispatchers.Main) {
                fun exact(v:Int)=View.MeasureSpec.makeMeasureSpec(v,View.MeasureSpec.EXACTLY)
                recycler.measure(exact(1080),exact(1800))
                recycler.layout(0,0,1080,1800)
                val list=(recycler.adapter as ChatAdapter).currentList
                val shown=(0 until recycler.childCount).mapNotNull {
                    recycler.getChildAt(it).findViewById<android.widget.TextView>(R.id.tvMessage)
                }.filter { it.isShown }
                event("list",list.map {it.text},shown.map {it.text.toString()},job?.isCancelled)
                phase="finish"
            }
        } finally { withContext(Dispatchers.Main){ finish() } }
    }
}
'''
p.write_text(s)
for lane in ('activity','fragment'):
    for case,msg in [('local','Hitung 84 kurang 31'),('ordinary','Halo'),('draft','Siapkan pesan WhatsApp untuk +12025550101, isinya Kelopak'),('empty','Jangan kirim dulu, tunjukkan drafnya')]:
        print(json.dumps(dict(id='click-'+lane+'-'+case,lane=lane,mode='off',input=msg)))
