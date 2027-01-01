"""One row per file of FINAL except for this generated index. ZIP manifest covers all paths."""
from pathlib import Path
import gzip,csv,hashlib,json,subprocess
f=Path("audit/codex-031/r1/t1/final")
def git(*args): return subprocess.check_output(['git',*args],text=True).strip()
def top(p):return p.read_text().splitlines()[0]
def ref(s):return git('rev-parse',s)
candidates={k:top(f/('CANDIDATE'+('' if k==1 else str(k))+'.txt')) for k in range(1,5)}
def label(key):
    parts=key.split('/')
    a=parts[0]
    if a=='ci':
        if key=='ci/first.txt':return 'Actions #87 dan pembanding #86',candidates[1]
        n=parts[1][:2]
        if n.isnumeric():
            if n=='86':return 'Actions #86',ref('edcd4fc')
            if parts[1].startswith('89-2'):n='89-2'
            run,num,attempt,sha,*_=top(f/'ci'/(n+'.tsv')).split('\t')
            return f'Actions #{num} run {run} attempt {attempt}',sha
    if a in ('android','android.txt'):return 'AVD API 34 R1 historis + fixture',ref('5deb91b')
    if a in ('before','after','v2','v3','v4','official','equivalent'):
        # Use the SHA in a trace also for its derived score table.
        p=f/key
        stem={'legacy':'corrected','result':'timing'}.get(p.stem,p.name.split('.')[0])
        trace=p.parent/(stem+'.jsonl.gz')
        if trace.exists() and a in ('v3','v4','before','after','v2'):
            with gzip.open(trace) as data:
                first=json.loads(next(data))
            if isinstance(first,dict) and 'sha' in first:return 'JVM '+a,first['sha']
        if parts[-1]=='A.jsonl.gz':return 'JVM A',ref('2831849')
        if a=='equivalent':return 'JVM v1',top(f/'official/t1.source')
        if a=='v4' and parts[-1] in ('timing.jsonl.gz','nested.jsonl.gz','chain.txt','preserve.tsv'):
            return 'JVM v4',top(f/'v4/target/source')
        if a=='v4' and 'equivalent' in parts:return 'JVM v4',top(f/'v4/official/t1.source')
        if a=='v3' and 'equivalent' in parts:return 'JVM v3',top(f/'v3/official/t1.source')
        if parts[-1]=='costs.tsv' and (f/a/'official/t1.source').exists():return 'JVM '+a,top(f/a/'official/t1.source')
        if 'official' in parts and parts[-1].startswith('base.'):return 'JVM A',ref('2831849')
        if a=='v3' and parts[-1].startswith('edges.'):return 'JVM v3',ref('cf90b9d')
        if a=='v3' and parts[-1]=='ch.txt':return 'JVM v3',ref('d45f952')
        for parent in (Path(key).parent,Path(a)):
            for name in ('source','t1.source'):
                if (f/parent/name).is_file():return 'JVM '+a,top(f/parent/name)
        if a=='before':return 'JVM pra-perubahan',ref('5deb91b')
        return 'JVM '+a,candidates.get(int(a[1:]) if a.startswith('v') else 1)
    if key in ('history.txt','freeze-public.txt'):return 'Git historis',ref('4690d9d')
    if key=='reverse.tsv':return 'JVM C, V3, V4 per baris',candidates[4]
    if key=='race.tsv':return 'JVM sebelum/sesudah fixture R4',candidates[1]
    if key=='compare.tsv':return 'JVM C dan V1',candidates[1]
    if key=='costs.tsv':return 'JVM A, C dan V1',top(f/'official/t1.source')
    if key=='candidate.patch.gz':return 'Git patch',candidates[3]
    if key.startswith('CANDIDATE'):return 'Git kandidat',top(f/key)
    return 'Protokol atau rekonsiliasi',candidates[4]
def create():
    with (f/'EVIDENCE_INDEX.tsv').open('w') as stream:
        out=csv.writer(stream,delimiter='\t',lineterminator='\n')
        out.writerow(['path','sumber','SHA_referensi','bytes','sha256'])
        for p in sorted(f.rglob('*')):
            if '__pycache__' in p.parts or not p.is_file() or p.name=='EVIDENCE_INDEX.tsv':continue
            key=str(p.relative_to(f))
            source,sha=label(key)
            assert len(sha)==40,key
            data=p.read_bytes()
            out.writerow([key,source,sha,len(data),hashlib.sha256(data).hexdigest()])
if __name__=='__main__':create()
