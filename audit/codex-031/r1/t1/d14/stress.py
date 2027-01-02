"""Additional delays, no change to D14 bank, official timings or timeouts."""
import gzip,itertools,json,sys
from pathlib import Path
modes=['marker','revision','preference','sql','writer','during','queued']
cases=list(itertools.product(['main','worker'],modes))
if len(sys.argv)==3:
    p=Path(sys.argv[1])/'Probe.kt'
    s=p.read_text()
    def edit(k,v):
        global s
        assert s.count(k)==1,k
        s=s.replace(k,v)
    edit('private var mode=""','''private var mode=""
    @Volatile private var stress=false
    @Volatile private var sentUser=false
    private val once=java.util.concurrent.atomic.AtomicBoolean()
    private fun gate(k:String) {
        if(!stress || phase!="send") return
        val expected=when(mode) {
            "s-marker"->"marker(c).exists()"
            "s-revision"->"file.readText()"
            "s-preference"->"scope"
            "s-sql"->"sql"
            "s-writer","s-during"->if(sentUser) "validation" else ""
            else->return
        }
        if(k!=expected || !once.compareAndSet(false,true)) return
        check(!main())
        event("gate",mode,k)
        when(mode) {
            "s-writer"->{
                val t=kotlin.concurrent.thread {
                    com.example.asu.core.ControlWrite.changing {
                        event("writerStart")
                        Thread.sleep(15)
                        ExecutionControl.change(ctx,ExecutionControl.State.ACTIVE,ExecutionControl.State.PAUSED)
                        event("writerEnd",ExecutionControl.state(ctx).name)
                    }
                }
                t.join()
            }
            "s-during"->{ Thread.sleep(15); turn.cancel() }
            else->Thread.sleep(15)
        }
        event("released")
    }''')
    edit('event("user",text)','event("user",text); sentUser=true')
    edit('event("sql",op)','{ gate("sql"); event("sql",op) }')
    edit('Recorder31.sink={k,n->event("io",k,n)}','''once.set(false); sentUser=false; stress=true
        Recorder31.sink={k,n->event("io",k,n); gate(k)}''')
    edit('phase="readback"','stress=false; phase="readback"')
    edit('        turn=launch(if(lane=="main") Dispatchers.Main else Dispatchers.Default,start=CoroutineStart.LAZY) {','''        val dispatcher=if(lane=="main") Dispatchers.Main else Dispatchers.Default
        if(mode=="s-queued") {
            // Occupy this serial dispatcher only until the new job has been cancelled.
            val single=if(lane=="main") null else Executors.newSingleThreadExecutor().asCoroutineDispatcher()
            try {
                val serial=single ?: Dispatchers.Main
                withContext(serial) {
                    turn=launch(serial) { event("entry"); app.handleMessage(text,ctx,listener) }
                    event("queued")
                    turn.cancel()
                }
                turn.join()
                event("settled",turn.isCancelled)
            } finally { single?.close() }
            return@coroutineScope
        }
        turn=launch(dispatcher,start=CoroutineStart.LAZY) {''')
    p.write_text(s)
    with open(sys.argv[2],'x') as f:
        for lane,m in cases:
            print(json.dumps(dict(id=lane+'-'+m,mode='s-'+m,lane=lane,answer='',
                input='Hitung 43 kurang 6 dan cari di web migrasi kupu kupu' if m=='sql' else 'Hitung 84 kurang 31')),file=f)
else:
    assert __debug__
    with gzip.open(sys.argv[1],'rt') as f: rows=list(map(json.loads,f))
    assert [r['id'] for r in rows]==[l+'-'+m for l,m in cases]
    print('case','gate_us','user','chat','model','adapter','web','cancel','result',sep='\t')
    bad=[]
    for r,(_,m) in zip(rows,cases):
        ev=[e for e in r['events'] if e[2]=='send']
        def get(k):return [e for e in ev if e[1]==k]
        settle,=get('settled')
        ok=not any(e[3] and e[1] in ('sql','gate','writerStart','writerEnd','released','strict') or
                   e[3] and e[1]=='io' and ('(' in e[5] or e[5] in ('validation','scope','mode','recovery')) for e in ev)
        if m=='queued':
            ok &= not get('entry') and len(get('queued'))==1
            gap='NA'
        else:
            a,=get('gate')
            b,=get('released')
            gap=b[0]-a[0]
            ok &= gap>=14000
        if m=='writer':ok &= [e[5] for e in get('writerEnd')]==['PAUSED']
        calls=[len(get(k)) for k in ('model','adapter','web')]
        chat=[e[5] for e in get('chat')]
        ok &= calls==[int(m=='sql')]*3 and not get('effect')
        ok &= len(get('user'))==int(m!='queued') and settle[5]==(m in ('during','queued'))
        if m in ('during','queued','writer'):ok &= not chat and not get('tts') and not get('update')
        elif m=='sql':ok &= sum(' = 37' in t for t in chat)==1 and sum('https://example.org/' in t for t in chat)==1
        else:ok &= len(chat)==1 and ' = 53' in chat[0]
        ok &= not any(e[7] for e in get('localTake'))
        print(r['id'],gap,len(get('user')),len(chat),*calls,settle[5],'ok' if ok else 'FAIL',sep='\t')
        if not ok:bad.append(r['id'])
    assert not bad,bad
