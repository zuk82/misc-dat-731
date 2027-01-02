from pathlib import Path
import csv,json,hashlib,subprocess,sys
if not __debug__: raise SystemExit('Jangan gunakan -O')
d=Path(__file__).resolve().parent
prefix='ASU-WO031-R2-0-'
data={str(p.relative_to(d)):p.read_bytes() for p in d.rglob('*') if p.is_file() and p!=d/'SHA256SUMS.txt' and '__pycache__' not in p.parts}
hashes={i[2:]:h for h,i in (l.split('  ',1) for l in (d/'SHA256SUMS.txt').read_text().splitlines())}
def check(files):
 assert set(files)==set(hashes)
 for n,b in files.items():assert hashlib.sha256(b).hexdigest()==hashes[n],n
check(data)
sys.path.insert(0,str(d/'closure'))
from semantic import validate
validate(d)
print("Causal order, ACK, claim, return, transport and cross-checks OK",flush=True)
def rows(name):return list(csv.reader(data[name].decode().splitlines(),delimiter='\t'))[1:]
def ids(name):return [r[0] for r in rows(name)]
def series(c,n):return [f'{c}{i:02}' for i in range(1,n+1)]
assert ids('legacy.tsv')==series('F',28)+series('31-',18)+series('D',16)
assert ids('gates.tsv')==series('AC',24) and ids(prefix+'FAILURE-MATRIX.tsv')==series('K',32)
assert len(rows('bank.tsv'))==len(set(ids('bank.tsv')))==28
assert sum(len(rows(x+'.tsv')) for x in ('events','ordered-events','reference','ordered'))==84
if prefix+'ACCEPTANCE.tsv' in data:assert ids(prefix+'ACCEPTANCE.tsv')==series('B',20)+series('AC',3)
matrix=prefix+'AUTHORITY-MATRIX.tsv'
assert len(set(ids(matrix)))==len(rows(matrix))==435 and all(len(r)==17 for r in rows(matrix))
mutations=[]
for n,b in [(prefix+'BASELINE.tsv',b'8b72'),('Boundary20.kt',b'1665'),('methods.tsv.gz',data['methods.tsv.gz'][:6]),(prefix+'ORACLE-DELTA.tsv',b'1665'),('suites.json',b'"tests": 11')]:
 assert b in data[n]
 mutations.append((n,data[n].replace(b,b'0000',1)))
for kind in ('model','UI','log','draft','web'):
 lines=data[matrix].splitlines(True)
 lines.remove(next(l for l in lines if l.split(b'\t')[1]==kind.encode()))
 mutations.append((matrix,b''.join(lines)))
for n,x in mutations:
 try:check({**data,n:x})
 except AssertionError:continue
 raise ValueError(n)
def read(n):return {r['id']:r['events'] for r in map(json.loads,data[n+'.jsonl'].splitlines())}
def pick(r,k):return [a for a in r if a[1]==k]
post=read('post')
for lane in ['activity','fragment']:
 def get(i,k):return pick(post['click-R%02d-'%i+lane],k)
 for i in (1,3):
  a=get(i,'post')
  assert [e[4] for e in a]==['generativelanguage.googleapis.com','api.groq.com'] and all(e[7] for e in a)
 assert len(get(2,'post'))==2 and all(not e[7] for e in get(2,'post')) and '38418' in get(2,'list')[0]
 assert not get(13,'post') and not get(5,'web')
 for i in (4,6):assert len(get(i,'post'))==len(get(i,'web'))==1
 for case,state in [('active',True),('lost',False)]:
  a=read('ui')['P3-full-'+lane+'-'+case]
  assert pick(a,'view')[0][-3:]==[state]*3
  assert not [e for e in pick(a,'chat') if e[2] in ['return','repeat']]
 assert pick(read('web')['click-history-'+lane],'post')[-1][11]
 assert len(pick(read('urlcontrol')['click-backup-'+lane],'url'))==2
assert len(rows('post-compare.tsv'))==23 and all(r[-1]=='True' for r in rows('post-compare.tsv'))
assert pick(post['R09-main'],'post')[-1][8] and not pick(post['R10-main'],'post')[-1][8]
a,b=map(json.loads,data['crash.jsonl'].splitlines())
for r in a,b:
 assert r['pid']!=r['first'].split()[0][4:] and all(pick(r['events'],'row')[0][9:12])
assert len(pick(a['events'],'chat'))==1 and not pick(b['events'],'chat') and pick(b['events'],'row')[0][5]
r={x['case']:x for x in map(json.loads,data['race.jsonl'].splitlines())}
t=pick(r['fullRace']['trace'],'take')
assert len(t)==2 and t[0][2]=='-' and t[1][2]!='-' and t[1][0]-t[0][0]>=1500000
assert all(r[k]['counts']=='000' for k in ['twice','second'])
h={r[0]:r for r in rows('H.tsv')}
assert h['H1'][2:5]==['2','1','false'] and 'acktrue=' in h['H1'][-1]
assert h['twice'][2:8]==['2','0','false','1','2','2']
subprocess.run([sys.executable,str(d/'identity.py')],check=True)
subprocess.run([sys.executable,"-B",str(d/"b14/routes.py")],check=True)
subprocess.run([sys.executable,"-B",str(d/"b14/trace.py")],check=True)
for script in ("link","queue","integrity"):
 subprocess.run([sys.executable,"-B",str(d/("b14/"+script+".py"))],check=True)
index=rows("EVIDENCE_INDEX.tsv")
assert len(index)==len(data)-1 and {r[0] for r in index}==set(data)-{"EVIDENCE_INDEX.tsv"}
for n,size,h,_ in index:assert int(size)==len(data[n]) and h==hashes[n],n
cp=rows("CHECKPOINTS.tsv")
assert [r[0] for r in cp]==[f"CP{i}" for i in range(31,31+len(cp))]
assert cp[-1]==data["STATUS.tsv"].decode().strip().split("\t") and cp[-1][0] in data["NEXT_ACTION.md"].decode().splitlines()[0]

import resolve,matrix
resolve.reconcile()
matrix.verify()
import reach
reach.verify()
if (d/"closure/gates.py").exists():
 from gates import AC,evaluate
 assert (d/AC).read_text()==evaluate(d)
 assert not any("\tPARTIAL\t" in l for l in evaluate(d).splitlines()), "Partial gates"
# The frozen report and immutable data are checked separately, only after semantic validation.
for l in data['closure/cp41/SHA256SUMS.txt'].decode().splitlines():
 h,n=l.split('  ./')
 p='closure/cp41/'+n if 'closure/cp41/'+n in data else n
 assert hashlib.sha256(data[p]).hexdigest()==h,p
for ln in data['lock.txt'].decode().splitlines():
 h,n=ln.split('  audit/codex-031/r2/0/')
 assert hashes[n]==h
subprocess.run([sys.executable,'-B',str(d/'closure/mutate.py')],check=True)
print('Snapshot CP41 dan audit Closure konsisten. Mutasi hash ditolak',len(mutations))
