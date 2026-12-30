"""Offline checks. Use --local before dispatch. Otherwise supply optional artifact ZIP directory."""
from collections import Counter
from pathlib import Path
from tempfile import TemporaryDirectory
import csv,hashlib,json,re,subprocess,sys,zipfile
import measure, oracle
sys.path.insert(0,'tools')
import ch30
if not __debug__:raise SystemExit('Do not use -O')
a=measure.A
baseline='123223c6522532ccae45b4fb85c83daa9101b109'
impl='08a238ce310e19afc0f2eabe14cf38dea1222f6f'
checkpoint='480df7e8ea27563e7cc995f2c636471355eef525'
def git(*args):return subprocess.check_output(['git',*args])
def read(name):return (a/name).read_text()
def rows(name):return list(csv.DictReader(read(name).splitlines(),delimiter='\t'))
def sha(data):return hashlib.sha256(data).hexdigest()
def index(seq):
    d={r['id']:r for r in seq}
    assert len(d)==len(seq)
    return d
def same(start,end,*paths):
    assert not git('diff','--name-only',start,end,'--',*paths),(start,end,paths)
same(baseline,'89261af','app','discovery','tools','.github')
same('89261af','HEAD','audit/codex-030',':(exclude)audit/codex-030/r3/**')
same(impl,'HEAD','app/src/main','discovery','.github')
same(checkpoint,'HEAD','.',':(exclude)audit/codex-030/r3/**')
same(baseline,'HEAD','.github','discovery')
assert git('rev-parse','HEAD:app/src/main').strip()==b'023d34c200776e2365707e83a37c9e15f65685c3'
assert git('diff','--name-only',impl,checkpoint,'--', 'app','tools').decode().splitlines()==['app/src/test/kotlin/com/example/asu/chat/Continuity30Test.kt','tools/ci-summary.py']
for n,v in [('FREEZE','347f262'),('BASE','93adcb0'),('FIRST','9139660'),('FIXTURE','0466175'),('OBSERVATIONS','0466175'),('CANDIDATE','816a4eb'),('SOURCE',impl),('TARGETED','9779b96'),('FINAL',checkpoint),('FIXTURE2',checkpoint)]:
    file=a/(n+'.sha256')
    assert file.read_bytes()==git('show',v+':'+str(file))
    for s in file.read_text().splitlines():
        h,p=s.split('  ',1)
        assert sha(git('show',v+':'+p))==h,p
        if n in ('FINAL','FIXTURE2','TARGETED'):assert sha(Path(p).read_bytes())==h,p
same('347f262','HEAD',str(a/'oracle.py'),str(a/'FREEZE.md'),str(a/'ACCEPTANCE_030_R3.tsv'))
print('10 manifests at original revisions, frozen oracle and production lineage OK')
reg=measure.traces('regression.jsonl')
oracle.verify(list(measure.traces('final-targeted.jsonl').values()))
first=measure.traces('first-regression.jsonl')['D1']
assert first['maxRead']==2
try:oracle.score(first)
except AssertionError:pass
else:raise AssertionError('D1 first measurement incorrectly credited')
with TemporaryDirectory() as tmp:
    out=Path(tmp)
    measure.generate(measure.traces('base-fixture2.jsonl'),reg,out)
    for f in ['COST.tsv','PAIRS.tsv']:assert (out/f).read_bytes()==(a/f).read_bytes()
    assert measure.check_oracle(reg)==read('negative.txt').splitlines()
overlap,=oracle.read(a/'D1-overlap.jsonl')
assert oracle.score(overlap)[0]=='PASS' and measure.attribution(overlap)[0]==[1,1,1,2]
window=next(e['n'] for e in overlap['trace'] if e['k']=='window')
end=next(e['n'] for e in overlap['trace'] if e['k']=='attribution')
assert sorted(e['v'] for e in overlap['trace'] if e['k']=='rootSQL' and window<e['n']<end)==['outside','snapshot']
assert any(e['k']=='rivalRead' and window<e['n']<end for e in overlap['trace'])
print('Forced D1 overlap, global 2 = snapshot 1 + outside 1, one delivery and one persisted result')
repeat=oracle.read(a/'D1-repeat.jsonl')
assert len(repeat)==24
for r in repeat:
    assert r['id']=='D1' and oracle.score(r)[0]=='PASS'
    measure.attribution(r)
print('FIXTURE2 baseline 3/8, R3 8/8, 10 negative checks, D1 repetitions',len(repeat),
      'with global overcount',sum(any(v[3]>v[2] for v in measure.attribution(r)) for r in repeat))
assert sum(map(int,re.findall('tests=(\\d+) failures=0 skipped=0 errors=0',read('targeted.txt'))))==107
assert sum(int(r['cases']) for r in rows('partitions.tsv'))==3102
assert all(not any(int(r[k]) for k in ['failures','skipped','errors']) for r in rows('partitions.tsv'))
assert [r.split('|')[:7] for r in read('CH23.txt').splitlines()]==[['CH23',str(i),'true','true','true','false','true'] for i in range(1,61)]
assert len(rows('CH28.tsv'))==27 and all(r['pass']=='true' for r in rows('CH28.tsv'))
goals={r['id'] for r in rows('../../codex-029/CH29_FROZEN.tsv') if r['outcome']=='complete'}
m=index(rows('CH29.tsv'))
assert len(goals)==14 and len(m)==27 and all(r['pass']=='true' and int(r['ever_success'])==(k in goals) for k,r in m.items())
assert m['five']['ever_success']==m['eight']['ever_success']=='1'
spec=index(ch30.cases)
prior=index(oracle.read(a/'../r2/CH30.jsonl'))
ch=index(oracle.read(a/'CH30.jsonl'))
assert spec.keys()==ch.keys()==prior.keys() and len(ch)==18
for k,r in ch.items():
    assert not ch30.assess(spec[k],r)[0],k
    for f in ['claims','metric','projection','terminal','events','direct','resume','calls','hits','speech','history','leak','chat']:
        assert prior[k][f]==r[f],(k,f)
r2=subprocess.check_output([sys.executable,'-B',str(a/'../r2/oracle.py'),str(a/'R2.jsonl')],text=True)
assert r2==read('R2.txt') and r2.count(' PASS ')==12
controls=read('controls.txt')
assert controls.count('R3GUARD|')==13 and controls.count('R2GUARD|')==7
for s in ['partial=true|calls=2|claims=2|offers=1|rounds=4|history=1','partial=false|calls=1|claims=0|offers=1|rounds=4|history=1',
          'repeated|attempts=2|taken=0','held=true|rounds=1|accepted=false','voice|attempts=2|taken=2|chat=1|speech=1',
          'stop|offers=1|delivery=0|history=0','export|offers=1|delivery=0|history=0','owner|offers=1|delivery=0|history=0']:
    assert s in controls,s
hold=index(oracle.read(a/'hold-traces.jsonl'))
assert set(hold)=={'P1A','P2A','P4A','P5B'}
for k,r in hold.items():
    assert r['closed']==int(k!='P2A') and r['rounds']==int(k=='P2A')
    assert r['calls']=={'P1A':['sagu','aren'],'P2A':['kenari','kemiri'],'P4A':['cendana'],'P5B':['kesturi']}[k]
    assert not any(t in e['v'] for e in r['trace'] if e['k'] in ('chat','speech','history') for t in ['https://','Tujuan selesai','Semua hasil'])
assert 'SUCCEEDED/closed' in measure.events(hold['P5B'],'reopen')
print('107 targeted at 08a238c, CH23 60/60, CH28 27/27, CH29 14/14 and 0/13, CH30 18/18, R2 12/12, 13 R3 controls and 4 hold probes')
def suites(file):
    result={}
    for mod,seq in json.loads(read(file)).items():
        for suite in seq:
            key=(mod,suite['name'])
            assert key not in result and not any(suite[k] for k in ['skipped','errors','failures'])
            result[key]=suite['tests']
    return result
def lint(name):
    return Counter(tuple(line.split('\t')[:3]) for line in read(name+'-lint.tsv').splitlines())
extra=read('new-tests.tsv').splitlines()
assert len(extra)==len(set(extra))==21
old=suites('../r2/ci-suites.json')
new=suites('local-suites.json')
assert new==old|dict(Counter(tuple(x.split('\t')[:2]) for x in extra))
assert sum(old.values())==3081 and sum(new.values())==3102
original='3081 1afe59f19f3bbcba2a27164d713d915cd8bee6ac3995d947e95f4184a46ccb66'
total='3102 3a1d7f319322a69bb28832cf67103e60ba0fd1251b5c93d15570775dd819e862'
assert read('identities.txt').strip()==' '.join([original,'21',sha('\n'.join(sorted(extra)).encode()),total])
def counts(file):
    for marker in ['JUNIT CI84 '+original,'JUNIT identities '+total,'CH23 matched 60','CH29 internal 27/27','CH30 internal 18/18','CH30-R2 12/12','CH30-R3 8/8']:
        assert marker in read(file),marker
counts('local-tests.txt')
for task in ['assembleDebug','compileReleaseKotlin','compileDebugAndroidTestKotlin','assembleDebugAndroidTest','lintDebug']:
    assert ':app:'+task in read('local-build.txt')
assert lint('local')==lint('../r2/local') and lint('local').total()==268
print('Local identities, partition counters and builds OK. 268 warnings, same rules and files as local R2')
if '--local' in sys.argv:sys.exit(0)
manifest=json.loads(read('ci-manifest.json'))
assert manifest['head_branch']=='codex/asu-takeover-001' and manifest['conclusion']=='success'
assert manifest['run_attempt']==1 and manifest['event']=='workflow_dispatch'
same(manifest['head_sha'],'HEAD','.',':(exclude)audit/codex-030/r3/**')
assert {j['name']:j['conclusion'] for j in manifest['jobs']}=={'build':'success','restart (29)':'success','restart (33)':'success','historical':'skipped'}
counts('ci-build.txt')
assert suites('ci-suites.json')==new and lint('ci')==lint('../r2/ci')
for task in ['assembleDebug','compileReleaseKotlin','compileDebugAndroidTestKotlin','lintDebug']:
    assert ':app:'+task in read('ci-build.txt')
for name in ['ci-api29.txt','ci-api33.txt']:
    assert ':app:assembleDebugAndroidTest' in read(name)
for tag in ['appdeath','late','revoke','provider']:
    assert 'PASS H09 start-'+tag+' child observed, restart RESULT_UNKNOWN, no replay' in read('ci-api29.txt')
assert 'PASS H09 provider 0.118.3' in read('ci-api29.txt')
assert 'PASS reboot' in read('ci-api33.txt') and 'PASS T40 reupgrade' in read('ci-api29.txt')
assert all('PASS restart '+s+' ' in read('ci-api33.txt') for s in ('bound','before','intent','between','sealed','committed'))
art=json.loads(read('ci-verified.json'))
assert len(art)==6 and {i['name'] for i in art}=={'misc-dat-731-debug-apk','device-proof-29','device-proof-33','ch24-candidate','test-summary','lint-index'}
for item in art:
    files=[r for r in rows('ci-files.tsv') if int(r['artifact_id'])==item['id']]
    assert len(files)==item['entries'] and item['crc_sha256']=='PASS'
    if item['name']=='misc-dat-731-debug-apk':
        assert files[0]['sha256']==item['apk_sha256'] and item['apk_bytes']==int(files[0]['bytes'])
        cert=re.search(r'Signer #1 certificate SHA-256 digest: [0-9a-f]{64}',read('apk-check.txt'))[0]
        for value in [cert,item['apk_sha256'],'Verified using v2 scheme (APK Signature Scheme v2): true']:
            assert value in read('apk-check.txt') and value in read('ci-build.txt')
        assert 'zipalign -c 4 PASS' in read('apk-check.txt')
    if item['name'] in ('test-summary','lint-index'):
        path={'test-summary':'ci-suites.json','lint-index':'ci-lint.tsv'}[item['name']]
        assert sha((a/path).read_bytes())==files[0]['sha256']
    if len(sys.argv)==2:
        path=Path(sys.argv[1])/(str(item['id'])+'.zip')
        assert 'sha256:'+sha(path.read_bytes())==item['digest'] and path.stat().st_size==item['size_in_bytes']
        with zipfile.ZipFile(path) as z:
            assert z.testzip() is None and z.namelist()==[r['name'] for r in files]
            for r in files:
                i=z.getinfo(r['name'])
                assert sha(z.read(i))==r['sha256'] and i.file_size==int(r['bytes']) and i.CRC==int(r['crc32'],16)
            if item['name']=='device-proof-29':
                for f in ['h09-interrupt.txt','h09.txt']:assert z.read(f).decode() in read('ci-h09.txt')
print('CI',manifest['run_number'],manifest['head_sha'],'jobs and logs OK. Six artifact records', 'with actual ZIPs' if len(sys.argv)==2 else '(metadata only)')
original=rows('ACCEPTANCE_030_R3.tsv')
matrix=rows('ACCEPTANCE_MATRIX.tsv')
assert len(matrix)==len(original)==23
for x,y in zip(original,matrix):
    assert all(x[k]==y[k] for k in ['ID','Kelompok','Syarat'])
    assert manifest['head_sha'] in y['Bukti_SHA'] and y['Catatan']
    assert all((a/p).stat().st_size>0 for p in y['Bukti_SHA'].split(' / ')[-1].split())
print('Recorded internal decisions',dict(Counter(r['Status_R3'] for r in matrix)))
