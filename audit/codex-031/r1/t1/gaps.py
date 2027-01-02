"""Additional T1-only interventions. Never change the frozen bank or its scorer."""
from pathlib import Path
import sys,json
d=Path(sys.argv[1])
p=d/'Probe.kt'
s=p.read_text()
def change(a,b):
    global s
    assert s.count(a)==1, a
    s=s.replace(a,b)
change('"pause","rotate","mode"', '"profile","grant","limits","authority","pause","rotate","mode"')
change('"cancel"->turn.cancel()', '''"profile"->check(prefs.selectChatHistoryProfile(java.util.UUID.randomUUID().toString()))
            "grant"->{ check(prefs.setChatHistoryContextPermission(false));check(prefs.setChatHistoryContextPermission(true)) }
            "limits"->check(prefs.storeLimit(prefs.recoveryScope(),true,setOf("groq")))
            "authority"->com.example.asu.policy.AuthorizationGeneration.advance()
            "cancel"->turn.cancel()''')
change('if(channel==LocalChannel.CHAT && mode!="voice") disturb()', '''if(channel==LocalChannel.CHAT && mode!="voice" && (!reply || answer)) disturb()''')
change('private var disturbed=false', '''private var disturbed=false
    private var reply=false
    private var answer=false''')
change('val lane=r.getString("lane")','''val lane=r.getString("lane")
                reply=r.getString("answer").isNotEmpty()
                answer=false''')
change('if(r.getString("answer")!="") send(app,r.getString("answer"),lane)','''if(reply) {
                    answer=true
                    send(app,r.getString("answer"),lane)
                }''')
p.write_text(s)
with open(sys.argv[2],'x') as f:
    for k in ['reply','local']:
        for m in ['stable','profile','pause','stop','cancel','regrant','mode','grant','rotate','limits','authority']:
            print(json.dumps(dict(id=k+'-'+m,mode=m,lane='main',input='Hitung 33 kurang 6 serta 5 ditambah 11 lalu catat hasilnya' if k=='reply' else 'Hitung 84 kurang 31',answer='yang pertama' if k=='reply' else '')),file=f)
