"""Read-only repository/evidence verification. Does not run Gradle or access GitHub."""
from pathlib import Path
import csv,gzip,hashlib,sys,subprocess,runpy,json,tempfile
from collections import Counter
from score import A,load,score,plan,normal
assert __debug__ and Path.cwd().resolve()==A.parents[2]
def digest(b):return hashlib.sha256(b).hexdigest()
def run(*args):return subprocess.check_output(['python3','-B',*map(str,args)],text=True)
def git(*args):return subprocess.check_output(['git',*args],text=True).strip()
def rows(name):return list(csv.DictReader((A/name).open(),delimiter='\t'))
def read(name):return (A/name).read_text()
def manifest(f,root=A):
    for line in read(f).splitlines():
        h,name=line.split('  ',1)
        assert digest((root/name).read_bytes())==h,name
for name in ('FREEZE','BASE','PROBE','CANDIDATE','HOLD','REGRESSION','LOCAL'):
    manifest(name+'.sha256')
for name in ('FIRST','FIXTURE'):manifest(name+'.sha256',Path.cwd())
assert len(rows('PLAN.tsv'))==len(plan)==60
assert [(r['ID'],r['Prioritas']) for r in rows('ACCEPTANCE_CRITERIA.tsv')]==[
    (f'R4-{i:02}','WAJIB') for i in range(1,35)]+[('BL-01','BACKLOG'),('BL-02','BACKLOG')]
assert digest((A/'ACCEPTANCE_CRITERIA.tsv').read_bytes())=='5c37676a335f6680ca1e9670786aedaa84730b5a7f528c3f885275b39bacba13'
base='ecf371ee47a27104df3fed9cba1087b235de3a39'
source='c2861fe74298dedac8a835b9328d5506ff947ad5'
if (Path.cwd()/'.git').exists():
    assert git('rev-parse','HEAD:app/src/main')==git('rev-parse',source+':app/src/main')=='d6546f2071cad478b4cc4860604f6540dc20a4d1'
    assert git('rev-parse',base+':app/src/main')==git('rev-parse','eb790a4:app/src/main')=='023d34c200776e2365707e83a37c9e15f65685c3'
    assert not git('diff','--name-only',source,'HEAD','--','app','discovery','tools','.github')
    assert not git('diff','--name-only',base,'HEAD','--','discovery','.github')
    assert git('diff','--name-only',base,'HEAD','--','app/src/main').splitlines()==[r.split('  ')[1] for r in read('FIRST.sha256').splitlines()]
    assert not git('diff','--name-only','d03e180','HEAD','--','audit/codex-030',':(exclude)audit/codex-030/r4/**')
    print('Git lineage verified. #85 production preserved at fixture, three production files changed.')
print('Manifests, 34 required criteria, two backlogs, 60 unique variations verified')
results=run(A/'score.py')
print(results,end='')
assert results.count('negative rejected')==8
assert [x.rstrip() for x in results.splitlines()]==read('score.txt').splitlines()
assert run(A/'inspect-check.py')==read('inspected.txt')
for d in load('hold-gradle'):assert score(d)
assert Counter(d['case'] for d in load('hold-gradle'))==Counter(set(plan)-normal)
with tempfile.TemporaryDirectory(dir=Path.cwd()) as tmp:
    out=Path(tmp)
    assert run(A/'measure.py',out)==read('cost.txt')
    run(A/'matrix.py',out)
    for name in ('COST','TIMING','READS','ACCEPTANCE_MATRIX','VARIATIONS','BACKLOG','LEGACY'):
        assert (out/(name+'.tsv')).read_bytes()==(A/(name+'.tsv')).read_bytes(),name
for group,n in [('R3',8),('R2',12)]:
    check=run(A.parent/group.lower()/'oracle.py',A/(group+'.jsonl'))
    assert check.count(' PASS ')==n and check==read(group+'.txt')
assert [s.split('|')[:7] for s in read('CH23.txt').splitlines()]==[['CH23',str(i),'true','true','true','false','true'] for i in range(1,61)]
for group in ('CH28','CH29'):
    data=rows(group+'.tsv')
    assert len(data)==len({r['id'] for r in data})==27 and all(r['pass']=='true' for r in data)
assert sum(int(r['room_success']) for r in data)==14
ch=runpy.run_path('tools/ch30.py')
data={d['id']:d for d in map(json.loads,read('CH30.jsonl').splitlines())}
assert len(data)==len(ch['cases'])==18
for c in ch['cases']:assert not ch['assess'](c,data[c['id']])[0]
assert read('controls.txt').count('R3GUARD|')==13 and read('controls.txt').count('R2GUARD|')==7
def normalize_control(line):
    return line.split('|ms=')[0] if line.startswith('R3GUARD|writer|') else line
prior=read('../r3/controls.txt').splitlines()
observed=[r for r in read('controls.txt').splitlines() if not r.startswith('FENCE30|')]
assert len(prior)==52 and list(map(normalize_control,prior))==list(map(normalize_control,observed))
assert {r for r in read('controls.txt').splitlines() if r.startswith('FENCE30|')}=={
    r for r in read('fence.txt').splitlines() if r.startswith('FENCE30|')}
assert sum(int(r['passed']) for r in rows('targeted-suites.tsv'))==166
methods=gzip.decompress((A/'methods.tsv.gz').read_bytes())
names=methods.decode().splitlines()
added=read('new-tests.tsv').splitlines()
new={'app\tcom.example.asu.chat.Outer30Test\t'+k for k in normal}
new.update('app\tcom.example.asu.chat.WriterFence30Test\t'+k for k in (
    'twoHelpersOneThread','finalizerThrowsBeforeAndAfter','failureBetweenConflictAndAwait'))
assert sorted(set(names))==names and len(names)==3161
assert sorted(new)==added and len(added)==59 and new.issubset(names)
legacy=sorted(set(names)-new)
h=digest('\n'.join(legacy).encode())
assert len(legacy)==3102 and h=='3a1d7f319322a69bb28832cf67103e60ba0fd1251b5c93d15570775dd819e862'
assert f'3102 {h} R4 59 '+digest('\n'.join(added).encode()) in read('identities.txt')
assert f'3161 {digest(methods)} failed=0 errors=0 skipped=0' in read('identities.txt')
assert Counter(tuple(n.split('\t')[:2]) for n in names)=={
    (r['module'],r['suite']):int(r['passed']) for r in rows('regression-suites.tsv')}
partitions=rows('partitions.tsv')
assert sum(int(r['passed']) for r in partitions)==3161
assert all(int(r[k])==0 for r in partitions for k in ('failures','errors','skips'))
assert [int(r['passed']) for r in partitions if r['partition']=='isolated']==[10]
print('Verified sorted method names against #85 and 59 new methods, zero failed, errored or skipped.')
assert not any(r.split('\t')[1] in ('Error','Fatal') for r in read('lint.tsv').splitlines())
assert read('lint.tsv')==read('../r3/local-lint.tsv') and len(read('lint.tsv').splitlines())==268
build=read('build.txt')
for task in ('app:compileReleaseKotlin','app:compileDebugAndroidTestKotlin','app:assembleDebugAndroidTest',
             'app:lintDebug','app:assembleDebug','testboard:assembleDebug','secondboard:assembleDebug','thirdboard:assembleDebug'):
    assert any(line.split()[2]==':'+task for line in build.splitlines() if line.startswith('> Task '))
assert 'BUILD SUCCESSFUL' in build and 'FAILED' not in build
assert set(('Number of signers: 1','zipalign 4 PASS','CRC PASS'))<=set(read('apk.txt').splitlines())
assert 'Verified using v2 scheme (APK Signature Scheme v2): true' in read('apk.txt')
print('Semantics CH23 60, CH28 27, CH29 27, CH30 18, R2 12, R3 8. Local methods 3102+59.')
for table,field,n in [('ACCEPTANCE_MATRIX','verdict',34),('VARIATIONS','verdict',60),('LEGACY','status_R4_local',23),('BACKLOG','verdict',2)]:
    verdicts=Counter(r[field] for r in rows(table+'.tsv'))
    assert verdicts=={'NOT_VERIFIED' if table=='BACKLOG' else 'PASS':n}
    print(table,dict(verdicts))
