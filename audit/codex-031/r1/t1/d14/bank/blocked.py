"""Generate an independent, supplemental list from the public bank only."""
import gzip,json,sys
from pathlib import Path
if sys.argv[1]=='prepare':
    src=Path(sys.argv[2])
    s=(src/'bank.py').read_text()
    key='cost=list(build())'
    assert s.count(key)==1
    s=s.replace(key,'''probe,=[r for r in public if r['id']=='dev-metode']
cost=[dict(r,id=r["id"].replace("-hold-","-blocked-"),input=probe["input"],mode=probe["mode"]) for r in build() if "-hold-" in r["id"]]
assert len(cost)==126''')
    (src/'bank.py').write_text(s)
else:
    assert __debug__
    print('arm','N','held','model','adapter','web','effect','main','missingFinal',sep='\t')
    for side,path in zip(['A','B'],sys.argv[2:]):
        with gzip.open(path,'rt') as f: rows=list(map(json.loads,f))
        assert len(rows)==len({r['id'] for r in rows})==126
        held=main=missing=0
        calls=[0]*4
        for r in rows:
            assert '-blocked-' in r['id']
            send=[e for e in r['events'] if e[2]=='send']
            ai=[e[5] for e in send if e[1] in ('chat','update')]
            if not ai:missing+=1
            held+=int(len(ai)==1 and all(k in ai[0] for k in ('Bagian 1 ditahan','Bagian 2 ditahan')))
            for i,k in enumerate(('model','adapter','web','effect')):
                calls[i]+=sum(e[1]==k for e in send)
            main+=sum(e[3] and (e[1] in ('strict','sql') or e[1]=='io' and
                ('(' in e[5] or e[5] in ('validation','scope','recovery','mode'))) for e in send)
        print(side,len(rows),held,*calls,main,missing,sep='\t')
        assert held==126 and not any(calls) and not missing and (side=='A' or main==0)
