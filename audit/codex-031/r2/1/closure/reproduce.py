"""Use python3 -B. Only mutate an exported CP59 archive."""
import json, subprocess, sys, tempfile
from pathlib import Path
from copy import deepcopy
CP='a347e25f32d6a17b643895ec507290a81b6e79d3'
root=Path(__file__).resolve().parent
with tempfile.TemporaryDirectory() as tmp:
    path='audit/codex-031/r2/1'
    data=subprocess.check_output(['git','archive',CP,path],cwd=root.parents[4])
    subprocess.run(['tar','xf','-','-C',tmp],input=data,check=True)
    D=Path(tmp)/path
    sys.path.insert(0,str(D))
    import verify
    def check(rows):
        (D/'r3.jsonl').write_text(''.join(json.dumps(d,ensure_ascii=False)+'\n' for d in rows))
        files=sorted(p for p in D.rglob('*') if p.is_file() and p.name!='SHA256SUMS.txt')
        (D/'EVIDENCE_INDEX.tsv').write_text(''.join(f'{p.relative_to(D)}\t{p.stat().st_size}\n' for p in files if p.name!='EVIDENCE_INDEX.tsv'))
        (D/'SHA256SUMS.txt').write_text(''.join(f'{verify.sha(p.read_bytes())}  ./{p.relative_to(D)}\n' for p in files))
        verify.checksums()
    def move(t,src,dst):
        slots=[(e['n'],e['us']) for e in t]
        assert sorted(x[1] for x in slots)==[x[1] for x in slots]
        t.remove(src)
        t.insert(t.index(dst),src)
        for e,(n,us) in zip(t,slots):
            e.update(n=n,us=us)
    def event(t,k):
        return next(e for e in t if e['k']==k and (k not in ('chat','speech','history') or e['v'].startswith('•')))
    original=verify.read('r3.jsonl')
    for case in ['A1chat','D0chat','B1chat','A1speech','A1chat D0chat B1chat']:
        rows=deepcopy(original)
        for change in case.split():
            t=next(d['trace'] for d in rows if d['id']==change[:2])
            channel=change[2:]
            move(t,event(t,channel),event(t,'offer'+channel.title()))
        check(rows)
        verify.evidence()
        print(case,'CP59_ACCEPTED',sep='\t')
    if '--closure' in sys.argv:
        import r3
        def reject(name):
            check(rows)
            try:
                r3.verify(verify.read('r3.jsonl'))
            except (AssertionError,KeyError,IndexError):
                print(name,'REJECT',sep='\t')
            else:
                raise RuntimeError(name)
        reject('A1chat D0chat B1chat')
        r3.verify(original[::-1])
        print('independent cases reversed\tPASS')
        rows=deepcopy(original)
        for e in next(d['trace'] for d in rows if d['id']=='D1'):
            if e['k'] in ('result','offerChat'):
                e['v']=e['v'].replace('f1/','f0/')
        check(rows)
        r3.verify(verify.read('r3.jsonl'))
        print('D1 alternate winner f0\tPASS')
        event(next(d['trace'] for d in rows if d['id']=='D1'),'result')['v']='f1/A'
        reject('D1 split recipient')
        for spec in """A1 chat before offerChat
D0 chat before offerChat
B1 chat before offerChat
A1 speech before offerSpeech
A1 chat before take
A1 speech before take
A1 offerChat drop
B1 chat before returned
A1 chat before speech
A1 chat channel
A1 take double
A1 chat double
A1 speech double
A1 returned drop
A1 returned false
A1 returned before take
A1 result before offerChat
A1 history fake
A1 take fake
A1 result wrongOwner
D0 chat extra
A1 observed drop
D0 take status
A1 late before returned
A1 history before returned
D1 offerChat fake
B1 result before returned
C1 returned true
D0 take worker
D0 web fake""".splitlines():
            rows=deepcopy(original)
            key,k,op,*arg=spec.split()
            d=next(d for d in rows if d['id']==key)
            t=d['trace']
            e=event(t,k)
            if op=='before':
                dst=event(t,arg[0])
                if k=='speech' and arg[0]=='take':
                    dst=[a for a in t if a['k']=='take'][-1]
                move(t,e,dst)
            elif op=='drop':
                t.remove(e)
            elif op=='double':
                t.insert(t.index(e),e.copy())
            elif op=='extra':
                t.insert(t.index(e),dict(e,v='tambahan'))
            elif op=='channel':
                e['k']='speech'
            elif op=='worker':
                e['main']=False
            elif op=='status':
                d['status']='PASS'
                t.remove(e)
            else:
                e['v']=op
            for n,item in enumerate(t,1):
                item['n']=n
            reject(spec)
