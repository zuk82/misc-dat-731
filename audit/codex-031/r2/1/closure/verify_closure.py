"""Run with -B from the Closure directory inside the Git checkout."""
import csv,json,sys,subprocess
from pathlib import Path
import r3
sys.path.insert(0,'..')
import race
if not __debug__: raise RuntimeError('Assertions required')
cp='a347e25f32d6a17b643895ec507290a81b6e79d3'
def git(*args):
    return subprocess.check_output(['git',*args])
for f in ('r3_candidate.py','r3.jsonl','race.py','baseline/r3_old.py','verify.py','mutations.py'):
    assert git('show',cp+':audit/codex-031/r2/1/'+f)==Path('..',f).read_bytes()
for source in ('../r3.jsonl','r3.jsonl'):
    r3.verify(r3.prior.read(Path(source)))
assert race.render(map(json.loads,Path('dl02.jsonl').read_text().splitlines()))==Path('race.tsv').read_text()
def rows(name):
    return list(csv.reader(Path(name).read_text().splitlines(),delimiter='\t',quoting=csv.QUOTE_NONE))
assert rows('take.tsv')==rows('../take.tsv')
assert [x[:8] for x in rows('schedules.tsv')]==[x[:8] for x in rows('../schedules57.tsv')]
assert len(rows('schedules.tsv'))==34
assert all('duplicate=false afterPartial=false' in x for _,x in rows('budget.tsv')[2:])
out={k:json.loads(m) for k,m,model,web,sql,io in rows('order.tsv') if sql==io=='0'}
assert len(out)==7 and 'tidak menemukan' in out['P1b'][0] and '= 45' in out['P1b'][1]
assert '= 37' in out['P2b'][0] and 'ditahan' in out['P2b'][0]
for k,answer in [('reverse','832725'),('fresh','68')]:
    assert 'https://' in out[k][0] and out[k][1].endswith('= '+answer)
assert '= 83' in out['forward'][0] and 'https://' in out['forward'][1]
assert 'ditahan' in out['offline'][0] and '= 64' in out['offline'][0]
assert 'menunggu' in out['dependent'][0]
assert subprocess.check_output([sys.executable,'-B','reproduce.py','--closure'])==Path('ASU-WO031-R2-1-CLOSURE-MUTATIONS.tsv').read_bytes()
print('R3, mutasi, race, take, jadwal, proyeksi dan urutan konsisten')
for program,table in [('intelligence','INTELLIGENCE'),('compare','R3-DELTA')]:
    assert subprocess.check_output([sys.executable,'-B',program+'.py'])==Path('ASU-WO031-R2-1-CLOSURE-'+table+'.tsv').read_bytes()
wire=list(map(json.loads,Path('transport.jsonl').read_text().splitlines()))
assert len(wire)==44 and sum(len(d['packets']) for d in wire)==36 and sum(len(d['urls']) for d in wire)==14
for d in wire:
    assert len(d['packets'])<=2 and len(d['urls'])<=2 and not any(p['markers'] for p in d['packets'])
    assert len(set(p['host'] for p in d['packets']))==len(d['packets'])
    assert d['mainSql']==0
assert subprocess.check_output([sys.executable,'-B','historical.py'])==Path('historical.txt').read_bytes()
assert subprocess.check_output([sys.executable,'-B','stats.py'])==Path('ASU-WO031-R2-1-CLOSURE-PERFORMANCE.tsv').read_bytes()
for record in map(json.loads,Path('dl02.jsonl').read_text().splitlines()):
    trace=record['trace']
    labels=[e[1] for e in trace]
    assert labels.count('claim')==labels.count('resume')==labels.count('reopen')==1
    assert labels.index('claim')<labels.index('attempt')<labels.index('settle')<labels.index('reopen')<labels.index('resume')
    assert labels.count('attempt')==labels.count('repeatDenied')==(1 if record['delay'] else 2)
    assert not set(labels[labels.index('resume'):]).intersection({'attempt','take','claim','web','action'})
    assert record['fixture'] and record['mainSql']==0
samples=list(map(json.loads,Path('samples.jsonl').read_text().splitlines()))
assert len(samples)==1332
for s in samples:
    assert s['main']==0 and s['calc'] and s['link']==('mix' in s['id'])
    assert s['web']==s['model']==int(s['link']) and s['http']==0
print('32 mutasi historis, 16 resume, 1.332 sampel dan 44 kasus transport konsisten')
r3.verify(r3.prior.read(Path('exact-r3.jsonl')))
old_case,=r3.prior.read(Path('collision-before.jsonl'))
new_case,=r3.prior.read(Path('collision-after.jsonl'))
for d in [old_case,new_case]:
    assert d['id']=='D0'
    assert len({e['v'] for e in d['trace'] if e['k'] in ('gate','observed')})==1
assert [e['v'] for e in old_case['trace'] if e['k']=='returned']==['false','true']
assert r3.score(new_case)[0]=='PASS'
assert [x[:8] for x in rows('schedules.tsv')]==[x[:8] for x in rows('exact-schedules.tsv')]
assert race.render(map(json.loads,Path('exact-dl02.jsonl').read_text().splitlines()))==Path('exact-race.tsv').read_text()
assert subprocess.check_output([sys.executable,'-B','regression.py'])==Path('ASU-WO031-R2-1-CLOSURE-REGRESSION.tsv').read_bytes()
assert Path('STATUS.tsv').read_bytes()==Path('ASU-WO031-R2-1-CLOSURE-ACCEPTANCE.tsv').read_bytes()
assert all(s['sha']=='96ef1bf413cfea779e490b069dab9a8a64804d50' for s in samples if s['arm']=='Closure')
print('Digest 3193 dan 3172 serta matriks CP70 konsisten')
