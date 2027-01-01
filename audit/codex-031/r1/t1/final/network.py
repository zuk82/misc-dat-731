"""Add inter-provider and inter-endpoint barriers to the public synthetic harness."""
import sys,gzip,json
from pathlib import Path
modes=['stop','rotate','regrant']
tests=[arm+'-'+mode for arm in ('provider','endpoint') for mode in modes]
assert __debug__
if sys.argv[1]=='prepare':
    out=Path(sys.argv[2])
    file=out/'Transport.kt'
    s=file.read_text()
    def insert(k,v):
        global s
        assert s.count(k)==1
        s=s.replace(k,k+v)
    insert('private var mode=""','''
    private fun revokeBetween(arm:String) {
        if(!mode.startsWith(arm+"-")) return
        val old=phase
        phase="writer"
        when(mode.substringAfter("-")) {
            "stop"->ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.STOPPED)
            "rotate"->check(prefs.rotateChatHistorySession())
            "regrant"->{prefs.remoteReasoning=false; prefs.remoteReasoning=true}
            else->error("fixture")
        }
        event("barrier",mode)
        phase=old
    }''')
    insert('event("http",url)','\n            revokeBetween("endpoint")')
    insert('if(mode=="limit") throw LlmException("rate limit 429")','''
                if(mode.startsWith("provider-")) {
                    revokeBetween("provider")
                    throw LlmException("offline")
                }''')
    file.write_text(s)
    row=json.loads((out/'transport.cases').read_text().splitlines()[0])
    with (out/'extra.cases').open('x') as fd:
        for case in tests:print(json.dumps(dict(row,id=case,mode=case)),file=fd)
else:
    rows=list(map(json.loads,gzip.open(sys.argv[2])))
    assert [r['id'] for r in rows]==tests
    print('case','provider','adapter','http','post','result',sep='\t')
    failures=0
    for row in rows:
        ev=row['events']
        name=row['id']
        net=[e for e in ev if e[1] in ('http','model','adapter','web','effect')]
        gate,=[e for e in ev if e[1]=='barrier']
        assert gate[5]==name
        expected=['model']+(['adapter','http'] if name.startswith('endpoint') else [])
        post=[e for e in net if ev.index(e)>ev.index(gate)]
        ok=not post and [e[1] for e in net]==expected and net[0][5:7]==['gemini','Cari batu']
        ok &= not any(x in str([e[5:] for e in net]) for x in ['Rahasia993','91 tambah 2'])
        ok &= not any('https://' in e[5] for e in ev if e[1] in ('chat','update'))
        print(name,*[sum(e[1]==k for e in net) for k in ('model','adapter','http')],len(post),'PASS' if ok else 'FAIL',sep='\t')
        failures+=not ok
    assert not failures
