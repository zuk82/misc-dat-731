import pathlib,sys,json
p=pathlib.Path(sys.argv[1])
r=pathlib.Path('audit/codex-031/r1/t1/return.kt.inc').read_text()
r=r[r.index('        lateinit var recipient'):r.index('        val url=')]
r=r.replace('withContext(Dispatchers.Main) {','run {').replace('again={controller.pause().resume();Unit}','again={controller.pause();Unit}').replace('finish={controller.pause().stop().destroy();Unit}','finish={controller.resume().pause().stop().destroy();Unit}')
s=p.read_text().replace('sdk=[33]','sdk=[35]').replace('import android.os.Looper','''import android.os.Looper
import com.example.asu.R
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView''')
s=s.replace('private var ambiguous=false','private var uiCase=""; private var ambiguous=false').replace('ambiguous=who=="ambiguous"','uiCase=who; ambiguous=who=="ambiguous"')
s=s.replace('val text=take() ?: return false','''if(phase=="scan" && uiCase.contains("-")){
        val who=uiCase.substringBefore("-")
'''+r+'''
        check(recipient.readyForResult())
        if(uiCase.endsWith("-lost")) again()
        var taken=false
        val ack=recipient.onSearchReady(speech){ take()?.also{taken=true} }
        event("view",who,recipient.readyForResult(),taken,ack)
        if(!uiCase.endsWith("-lost")) again()
        finish()
        return ack
        }
        val text=take() ?: return false''')
s=s.replace('phase="return"\n        scan(a,listener)','phase="return"\n        scan(chat(),listener)')
p.write_text(s)
for lane in ('activity','fragment'):
 for case in ('active','lost'):
  print(json.dumps(dict(id='P3-full-'+lane+'-'+case,mode='full',history=True,who=lane+'-'+case)))
