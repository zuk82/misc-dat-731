"""Independent inventory and outcomes for T1. Run from repository or extracted root."""
import collections, csv, gzip, hashlib, json, sys
from pathlib import Path
assert __debug__
a=Path('audit/codex-031')
sys.path.insert(0,str(a))
import check
here=Path(__file__).resolve().parent
d=here.parent/'d14'
reg=here/'reg'
def rows(p):
    return list(csv.DictReader(p.open(),delimiter='\t'))
def ids(p):
    t=gzip.decompress((p/'methods.tsv.gz').read_bytes()).decode().splitlines()
    assert len(set(t))==len(t)
    return set(t)
def count(p,n):
    m=ids(p)
    s=rows(p/'suites.tsv')
    assert len(m)==n and len(s)==len({(r['module'],r['suite']) for r in s})
    assert all([int(r[k]) for k in ('failures','errors','skipped')]==[0,0,0] for r in s)
    assert collections.Counter(tuple(i.split('\t')[:2]) for i in m)=={(r['module'],r['suite']):int(r['tests']) for r in s}
    print(p.name,len(s),len(m),hashlib.sha256('\n'.join(sorted(m)).encode()).hexdigest())
    return m
base=ids(a/'results/regression')
prior=ids(a.parent/'codex-030/r4')
actual=count(reg,3172)
saved=count(d/'reg/isolated',10)
assert len(prior)==3161 and prior<base==actual and saved<actual
assert count(d/'target',85)<=actual
assert {x[2:] for x in (reg/'delta.tsv').read_text().splitlines()}==actual-prior
assert rows(d/'reg/isolated/suites.tsv')==[r for r in rows(reg/'suites.tsv') if r['partition']=='isolated']
assert (reg/'gradle.exit').read_text().strip()=='0'
assert (reg/'exit.txt').read_text().splitlines()==[k+' 0' for k in 'junit ch31 traces r4 ch23 ch28 ch29 ch30 r2 r3'.split()]
markers=gzip.decompress((reg/'markers.txt.gz').read_bytes()).decode().splitlines()
fence=[m for m in markers if m.startswith('FENCE30|')]
assert len(fence)==6 and len([i for i in actual if '.WriterFence30Test\t' in i])==3
status=(here/'disabled/status.txt').read_text().splitlines()
assert sorted(fence)==sorted(s for s in status if s.startswith('FENCE30|'))
assert [s for s in status if s.startswith('STATUS ')]==['STATUS 1 0 0','STATUS 56 0 0','STATUS 3 0 0']
assert 'DISABLED31 extra=4 held=4 history=0 afterResume=6' in status
assert 'DISABLED31 mixed=held ambiguous=held planner=0 model=0 web=0' in status
old=check.collect([a/'results/regression/CH31.jsonl.gz'])
new=check.collect([reg/'CH31.jsonl.gz'])
assert new.keys()==old.keys()==check.oracle.keys()
assert sum(x['turns'] for x in new.values())==75
cols=['id','split','category','status','turns','accepted','questions','model','adapter','web','effects']
print(*cols,sep='\t')
for key in sorted(new):
    row=new[key]
    assert row['status']=='PASS'
    assert all(row[c]==old[key][c] for c in cols+['actual']),key
    print(*(row[c] for c in cols),sep='\t')
assert collections.Counter(x['split'] for x in new.values())==dict(dev=18,reserve=6,control=45)
assert collections.Counter(x['category'] for x in new.values() if x['split']!='control')==dict(full=16,partial=7,clarify=1)
for p in ['official','blocked']:
    series=[r for r in rows(d/p/'pair.tsv') if not r['series'].startswith('warmup')]
    assert len(series)==(24 if p=='official' else 4)
    assert all((r['N'],r['diff'],r['main'],r['final'])==('30','0','0','ok') for r in series)
    assert sum(r['local']=='NA' for r in series)==4 and all(r['local'] in ['NA','ok'] for r in series)
for file,n in [('rights',22),('click',8),('net',9),('stress',14),('views',36)]:
    group=rows(d/'gates'/(file+'.tsv'))
    assert len(group)==n
    rejected=[next(iter(r.values())) for r in group if r['result']!='ok']
    assert rejected==(['P3-full-false-claimed','P3-full-true-claimed'] if file=='views' else []),file
