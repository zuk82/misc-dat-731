"""Offline verification from repository root with full Git history, Python 3.11+."""
from pathlib import Path
from collections import Counter
from tempfile import TemporaryDirectory
from hashlib import sha256
import csv, json, re, subprocess, sys, zipfile
import oracle, report
sys.path.insert(0,'tools')
import ch30

if not __debug__: raise SystemExit("Requires assertions")
a=Path("audit/codex-030/r2")
ci='123223c6522532ccae45b4fb85c83daa9101b109'
def git(*args):
    return subprocess.check_output(['git',*args])
def read(name):
    return (a/name).read_text()
def rows(name):
    return list(csv.DictReader(read(name).splitlines(),delimiter='\t'))
def index(data):
    result={r['id']:r for r in data}
    assert len(result)==len(data)
    return result
for r in rows('trees.tsv'):
    assert git('rev-parse',r['rev']).decode().strip()==r['commit']
    for path in list(r)[2:]:
        assert git('rev-parse',r['commit']+':'+path).decode().strip()==r[path]
assert git('rev-parse',ci+':app/src/main').strip()==b'73d4eaa645894355f5469215b936a306425dd5b3'
for rev in ['HEAD','900e643']:
    assert not git('diff','--name-only',ci,rev,'--','.',':(exclude)audit/codex-030/r2/**')
assert not git('diff','--name-only','d714aac','HEAD','--','audit/codex-030',':(exclude)audit/codex-030/r2/**')
for file,rev in [('FREEZE','51328ec'),('BASE','cb91430'),('FIRST','cdb4d03'),('OBSERVATIONS','900e643'),('TARGETED','0f46658'),('LOCAL',ci)]:
    path=a/(file+'.sha256')
    assert path.read_bytes()==git('show',rev+':'+str(path))
    for line in path.read_text().splitlines():
        digest,p=line.split('  ',1)
        assert sha256(git('show',rev+':'+p)).hexdigest()==digest,p
        if file!='FIRST': assert sha256(Path(p).read_bytes()).hexdigest()==digest,p
print('Git trees and 6 manifests OK (FIRST at cdb4d03)')
for name in ['first','candidate','regression']:
    data=report.observations([name])
    assert all(oracle.score(d)[0]=='PASS' for d in data.values())
with TemporaryDirectory() as tmp:
    old=report.observations(['base-dev','base-reserved'])
    report.root=Path(tmp)
    report.generate(old,index(oracle.read(a/'candidate.jsonl')))
    for f in ['PAIRS.tsv','COST.tsv']:
        assert (Path(tmp)/f).read_bytes()==(a/f).read_bytes()
assert len([s for s in read('controls.txt').splitlines() if s.startswith('R2GUARD|')])==7
target=re.findall(r'tests=(\d+) failures=0 errors=0 skipped=0',read('targeted.txt'))
assert len(target)==7 and sum(map(int,target))==84
spec=index(ch30.cases)
base=index(oracle.read(a/'../CH30-final.jsonl'))
current=index(oracle.read(a/'CH30.jsonl'))
assert len(current)==18 and spec.keys()==current.keys()==base.keys()
for key,v in current.items():
    assert not ch30.assess(spec[key],v)[0]
    assert all(v[k]==base[key][k] for k in v if k not in ('ms','select','journal'))
    assert [s.split('|')[:7] for s in v['journal']]==[s.split('|')[:7] for s in base[key]['journal']]
for data,count in [(base,1039),(current,1030)]:
    assert sum(r['select'] for r in data.values())==count
    assert sum(len(r['journal']) for r in data.values())==221
for row in rows('CH30-cost.tsv'):
    k=row['id']
    assert int(row['SELECT_delta'])==current[k]['select']-base[k]['select']
    assert all(int(row[f])==0 for f in row if f.endswith('_delta') and f not in ('SELECT_delta','ms_delta'))
goals={r['id'] for r in rows('../../codex-029/CH29_FROZEN.tsv') if r['outcome']=='complete'}
c=index(rows('CH29.tsv'))
assert len(goals)==14 and len(c)==27 and all(r['pass']=='true' and int(r['ever_success'])==(k in goals) for k,r in c.items())
assert c['five']['ever_success']==c['eight']['ever_success']=='1'
assert len(rows('CH28.tsv'))==27 and all(r['pass']=='true' for r in rows('CH28.tsv'))
assert [s.split('|')[:7] for s in read('CH23.txt').splitlines()]==[['CH23',str(i),'true','true','true','false','true'] for i in range(1,61)]
print('84 targeted, CH23 60/60, CH28 27/27, CH29 14/14 and 0/13 false success, CH30 18/18')
def suites(file):
    result={}
    for mod,values in json.loads(read(file)).items():
        for s in values:
            key=(mod,s['name'])
            assert key not in result and not any(s[k] for k in ['skipped','errors','failures'])
            result[key]=s['tests']
    return result
s=suites('ci-suites.json')
legacy=suites('../ci-suites.json')
extra=read('new-tests.tsv').splitlines()
assert len(set(extra))==len(extra)==19
assert s==suites('local-suites.json')==legacy|dict(Counter(tuple(x.split('\t')[:2]) for x in extra))
assert sum(s.values())==3081 and sum(legacy.values())==3062
identity=re.search('JUNIT identities (3062 [a-f0-9]{64})',read('../ci-build.txt'))[1]
for log in ['local-tests.txt','ci-build.txt']:
    for marker in ['JUNIT CI83 '+identity,'JUNIT identities 3081 1afe59f19f3bbcba2a27164d713d915cd8bee6ac3995d947e95f4184a46ccb66','CH30-R2 12/12','CH30 internal 18/18','CH29 internal 27/27','CH23 matched 60']:
        assert marker in read(log),marker
def lint(file):
    return Counter(tuple(line.split('\t')[:3]) for line in read(file+'-lint.tsv').splitlines())
assert lint('ci')==lint('../ci')==lint('local')+Counter({('GradleDependency','Warning','app/build.gradle.kts'):11})
assert lint('local')==lint('../local') and lint('ci').total()==279
m=json.loads(read('ci-manifest.json'))
assert (m['id'],m['head_sha'],m['run_number'],m['run_attempt'],m['conclusion'])==(52732478126,ci,84,1,'success')
assert {j['name']:j['conclusion'] for j in m['jobs']}=={'build':'success','restart (29)':'success','restart (33)':'success','historical':'skipped'}
for k in ['appdeath','late','revoke','provider']:
    assert 'PASS H09 start-'+k+' child observed, restart RESULT_UNKNOWN, no replay' in read('ci-api29.txt')
assert 'PASS H09 provider 0.118.3' in read('ci-api29.txt') and 'PASS reboot' in read('ci-api33.txt')
for k in ['assembleDebug','compileDebugAndroidTestKotlin','compileReleaseKotlin','lintDebug']:
    assert '> Task :app:'+k+'\n' in read('ci-build.txt')
for name in ['ci-api29.txt','ci-api33.txt']: assert ':app:assembleDebugAndroidTest' in read(name)
print('CI #84 jobs, suite counts and identity digests, warning multisets, H09 and reboot OK')
art=json.loads(read('ci-verified.json'))
assert len(art)==6 and {i['name'] for i in art}=={'misc-dat-731-debug-apk','device-proof-29','device-proof-33','ch24-candidate','lint-index','test-summary'}
assert len(rows('ci-files.tsv'))==sum(i['entries'] for i in art)
for item in art:
    files=[r for r in rows('ci-files.tsv') if int(r['artifact_id'])==item['id']]
    assert len(files)==item['entries'] and item['crc_sha256']=='PASS'
    if 'apk_sha256' in item:
        assert item['apk_sha256']==files[0]['sha256'] and int(files[0]['bytes'])==item['apk_bytes']
        assert all(t in read('apk-check.txt') and t in read('ci-build.txt') for t in [item['apk_sha256'],'Verified using v2 scheme (APK Signature Scheme v2): true','19fea046e3f8ef8eff4cd0ba1b75c812cc6a90abbce9565084df071603414cfb'])
    if item['name'] in ('test-summary','lint-index'):
        path={'test-summary':'ci-suites.json','lint-index':'ci-lint.tsv'}[item['name']]
        assert sha256((a/path).read_bytes()).hexdigest()==files[0]['sha256']
    if len(sys.argv)==2:
        z=Path(sys.argv[1])/(str(item['id'])+'.zip')
        assert z.stat().st_size==item['size_in_bytes'] and 'sha256:'+sha256(z.read_bytes()).hexdigest()==item['digest']
        with zipfile.ZipFile(z) as archive:
            assert archive.testzip() is None and archive.namelist()==[r['name'] for r in files]
            for r in files:
                info=archive.getinfo(r['name'])
                assert sha256(archive.read(info)).hexdigest()==r['sha256']
                assert info.file_size==int(r['bytes']) and info.CRC==int(r['crc32'],16)
            if item['name']=='device-proof-29':
                for f in ['h09-interrupt.txt','h09.txt']:
                    assert archive.read(f).decode() in read('ci-h09.txt')
print('6 ZIP metadata checked', 'including actual bytes and CRC' if len(sys.argv)==2 else '(no ZIP directory supplied)')
hold=index(oracle.read(a/'hold-traces.jsonl'))
assert set(hold)=={'P1A','P2A','P4A','P5B'}
for key,r in hold.items():
    assert r['rounds']==r['mainSql']==0 and r['closed']==int(key!='P2A')
    assert r['calls']==oracle.terms[int(key[1])] and r['model']==int(key=='P4A')
    assert r['hits']==(r['calls'][:1] if key=='P2A' else r['calls'])
    assert not any(t in e['v'] for e in r['trace'] if e['k'] in ('chat','speech','history') for t in ('https://','Tujuan selesai','Semua hasil'))
assert 'SUCCEEDED/closed' in [e['v'] for e in hold['P5B']['trace'] if e['k']=='reopen']
print('Separate emergency hold 4/4, zero final deliveries')
orig=index(rows('../ACCEPTANCE_030.tsv'))
added={r['ID']:r for r in rows('ACCEPTANCE_R2.tsv')}
matrix=index(rows('ACCEPTANCE_MATRIX.tsv'))
assert len(matrix)==19 and matrix.keys()==orig.keys()|added.keys()
for k,r in matrix.items():
    assert r['prioritas']==(orig[k]['prioritas'] if k in orig else 'R2')
    assert r['kriteria']==(orig[k]['kriteria'] if k in orig else added[k]['Kriteria'])
    assert r['bukti'] and all((a/p).stat().st_size>0 for p in r['bukti'].split())
print('Recorded engineering verdicts',dict(Counter(r['status'] for r in matrix.values())))
