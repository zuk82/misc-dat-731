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
