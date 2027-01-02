"""Independent trace checks for the relay. Keep failed rows and the original scores."""
import sys,json,csv,gzip
from pathlib import Path
assert __debug__
f=Path(__file__).resolve().parent
v=f/'v4'
sys.path.insert(0,'audit/codex-030/r4')
import score as r4
del sys.modules['score']
sys.path.insert(0,str(f.parents[1]))
import score,pair
def read(p):
    return list(map(json.loads,gzip.open(p)))
def tab(p):
    return list(csv.DictReader(p.open(),delimiter='\t'))
def summary(r):
    return {k:sum(e[1]==k for e in r['events']) for k in ('model','web','adapter','effect')}
for i in [3,4]:
    p=f/('v'+str(i))
    for name,n in [('preview',32),('bounds',12),('fallback',19),('edges',8)]:
        rows=read(p/(name+'.jsonl.gz'))
        results=tab(p/(name+'.tsv'))
        assert len(rows)==len(results)==n and [r['id'] for r in results]==[r['id'] for r in rows]
        assert len(set(r['sha'] for r in rows))==1
        bad=[r['id'] for r in results if r['result']!='PASS']
        print(i,name,rows[0]['sha'],len(rows)-len(bad),n,'failed',bad)
        if name=='fallback':
            guards=rows[:13]
            assert all(r['id'].startswith(('guard-','trailing-')) for r in guards)
            print('guard+trailing', {k:sum(summary(r)[k] for r in guards) for k in summary(guards[0])})
            if i==4:
                assert all(not any(summary(r).values()) and not r['history'] for r in guards)
                assert all(r['id']=='reverse' for r in results if r['result']=='FAIL')
    for arm,file in [('official','t1'),('equivalent','B')]:
        def bank(p):return read(p/arm/(file+'.jsonl.gz'))
        x,y=bank(f/'v2'),bank(p)
        assert len(x)==len(y) and all(a['id']==b['id'] and pair.shape(a)==pair.shape(b) and
              a['history']==b['history'] for a,b in zip(x,y))
        print(i,arm,len(y),'outputs, histories, calls equal to v2')
    nested=read(p/'nested.jsonl.gz')
    assert len(nested)==2
    for row in nested:
        assert row['case']=='nestedCommit2' and r4.score(row) and row['counts']=='101'
        assert [e[2] for e in row['trace'] if e[1]=='budgetEnd']==['ACCEPTED']
    print(i,'nestedCommit2 both schedules 101')
t=read(v/'timing.jsonl.gz')
assert len(t)==2
for i,r in enumerate(t):
    assert r4.score(r) and r['case']=='partialRace' and r['counts']=='101'
    def times(k):return [e[0] for e in r['trace'] if e[1]==k]
    a,b=times('take')
    assert a<=min(times('dispatchReturn'))<=min(times('budgetStart'))<=min(times('awaitStart'))
    assert a<=min(times('afterNegativeAck' if i else 'yield'))<=min(times('released'))<b<a+1500000
    assert sorted(e[2].split('/')[1] for e in r['trace'] if e[1]=='cas')==['0','1']
    assert [e[2] for e in r['trace'] if e[1]=='budgetEnd']==['ACCEPTED']
    print('partialRace',i,'retry_us',b-a,'CAS 0+1, 101')
for k in ['target/target','off/rollback']:
    rows=read(v/(k+'.jsonl.gz'))
    assert len(rows)==56 and all(r4.score(r) for r in rows)
    print(k,'56','max rounds',max(max(r['rounds'].values(),default=0) for r in rows),
          'SQL Main',sum(r['mainSql'] for r in rows),'effects',sum(r['effects'] for r in rows))
    for r in rows:
        if r['case'] in ('longWriter','partialRace','unknown','nestedCommit2','partialRollback1','partialRollback2'):
            print(r['case'],r['counts'],r['web'])
for n in [1,56,3]:
    assert 'STATUS %s 0 0'%n in (v/'off/status.txt').read_text().splitlines()
assert 'newCalls=0 newDelivery=0 newHistory=0' in (v/'chain.txt').read_text()
assert gzip.decompress((v/'target/methods.tsv.gz').read_bytes())==gzip.decompress((f/'v2/target/methods.tsv.gz').read_bytes())
for p in [f/'v2',v]:
    rows=read(p/'gates/open.jsonl.gz')
    assert len(rows)==len(score.public)
    for r in rows:
        if r['id']=='dev-harga':
            print(p.name,r['id'],summary(r),len(r['history']))
            if p==v:assert not any(summary(r).values()) and not r['history']
    assert sum(r['id']=='dev-harga' for r in rows)==1
for name,n in [('net',9),('rights',22),('click',8),('stress',14),('extra',6),('bytes',9),('p4',2)]:
    rows=read(v/'gates'/(name+'.jsonl.gz'))
    assert len(rows)==n and len({r['id'] for r in rows})==n and len({r['sha'] for r in rows})==1
    print(name,n,rows[0]['sha'])
    if name=='p4':
        for row,case in zip(rows,[x for x in score.public if x['id'] in ('P4a','P4b')]):
            assert row['id']==case['id'] and score.check(row,case)=='ok'
a,b=({r['id']:r for r in read(p/'gates/open.jsonl.gz')} for p in (f/'v2',v))
assert a.keys()==b.keys() and len(a)==31
changed=[k for k in a if pair.shape(a[k])!=pair.shape(b[k]) or a[k]['history']!=b[k]['history']]
assert changed==['dev-harga']
print('open bank 31, changed only',*changed)
numbers=tab(v/'gates/bytes.tsv')
print('transport', {key:sum(int(row[key]) for row in numbers) for key in numbers[0] if key!='case'})
