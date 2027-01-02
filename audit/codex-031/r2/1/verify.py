"""Python 3.10+, run with -B. Re-evaluate evidence, separately from transport checksums."""
import runpy,sys
from reconcile import *
import r3_candidate as r3
from scan import scan

def checksums():
 index={str(p.relative_to(D)):p for p in D.rglob('*') if p.is_file() and '__pycache__' not in p.parts}
 assert scan((k,p.read_bytes()) for k,p in index.items())==len(index)
 index.pop('SHA256SUMS.txt')
 lines=content('SHA256SUMS.txt').splitlines()
 assert len(lines)==len(index)
 assert {v[68:]:v[:64] for v in lines}=={k:sha(p.read_bytes())for k,p in index.items()}
 index.pop('EVIDENCE_INDEX.tsv')
 assert content('EVIDENCE_INDEX.tsv').splitlines()==sorted(k+'\t'+str(p.stat().st_size)for k,p in index.items())

def continuity():
 assert sha((D/'baseline/r3_old.py').read_bytes())=='fc02bd7022a2a6328a088e074c8decac1cb58f22729072d4e59c6a323563af54'
 old=runpy.run_path(str(D/'baseline/r3_old.py'))['score']
 rows=read('r3.jsonl')
 r3.verify(rows)
 mismatch=set()
 for row in rows:
  try:
   result=old(row)
  except AssertionError as exc:
   assert exc.__traceback__.tb_next.tb_lineno==67
   mismatch.add(row['id'])
  else:assert result[1]==result[2] and result[0]=='PASS'
 assert mismatch=={'A1','C0','D0','D1'}
 assert content('r3-xml.txt').splitlines()==sorted(' '.join(map(str,[r['id'],*r3.score(r)])) for r in rows)
def take():
 cases=tsv('take.tsv')
 assert len(cases)==18 and {(int(x['run']),x['channel'],int(x['delta_ns'])) for x in cases}=={(i,c,1500000000+j)for i in range(3)for c in ('chat','voice')for j in (-1,0,1)}
 for x in cases:
  ok=int(x['delta_ns'])<1500000000
  assert int(x['takes'])==int(ok) and x['ack']==str(ok).lower()
  assert x['old_during']==x['old_after']=='0' and x['arms']=='2' and x['third']=='STOP'
def integration():
 ledger=tsv('CI_LEDGER.tsv')
 assert [x['run']for x in ledger]==['53112299879','53187374085','53216428121','53218476331']
 assert [(x['attempt'],x['dipakai'],x['sisa'])for x in ledger]==[('2' if i==0 else '1',str(i),str(3-i))for i in range(4)]
 assert [x['status'] for x in ledger[1:]]==['failure']*3 and ledger[-1]['sha']==CI
 assert 'CH24 candidate 48 of 48' in content('ci92.txt') and 'line 67, in score' in content('ci92.txt')
 assert 'Verified using v2 scheme (APK Signature Scheme v2): true' in content('build-local.txt')
 for n in (89,90,91,92):
  items=[x for x in tsv('artifacts.tsv') if int(x['run'])==n]
  meta=obj(f'ci{n}-artifacts.json')
  if n!=89:assert len(meta)==len(items)
  for x in items:
   m,=[v for v in meta if str(v['id'])==x['id']]
   assert x['zip_valid']=='1' and m['digest']=='sha256:'+x['sha256'] and m['size_in_bytes']==int(x['bytes']) and m['name']==x['artifact']
 l,f=[collections.Counter(tuple(x.split('\t')[:3]) for x in content(n).splitlines())for n in ('lint89.tsv','lint57.tsv')]
 assert sum(l.values())==279 and sum(f.values())==268 and all(k[1]=='Warning' for k in f)
 assert not f-l and l-f=={('GradleDependency','Warning','app/build.gradle.kts'):11}
 w,z=[collections.Counter((x['path'],x['warning'])for x in tsv('compile-warnings.tsv') if x['job']==j)for j in ('164474699583','164803289107')]
 assert not w-z and z-w=={('app/src/main/kotlin/com/example/asu/llm/TwoBrainRouter.kt',"Parameter 'history' is never used"):1}
 rows=read('wire57.jsonl')
 assert [(x['id'],answer(x).count('?'))for x in rows if '?' in answer(x)]==[('dependency',1),('v1-guard',1),('hold',1)]
 assert sum(p['bytes'] for x in rows for p in x['packets'] if p['kind']=='serialized')==263220
 assert collections.Counter(x['production']for x in read('resource.jsonl') if x['n']==62 and x['peak_RSS_KiB']>0)=={V4:3,PROD:3}
 cases=[x.split('\t')for x in content('open.tsv').splitlines()]
 assert collections.Counter(x[1]for x in cases)==dict(ok=16,order=1,explore=14)
 assert cases[1][:2]==['P1b','order'] and cases[1][-1].count('= 45')==1 and cases[3][-1].count('= 37')==1
 assert cases[3][6:9]==['0','0','0']
 assert content('ch31-public.txt').splitlines()==['STATUS development 1 0 0','STATUS controls 1 0 0']
def matrices():
 for k,v in additional().items():assert content(k)==v,k
 acc=tsv(P+'ACCEPTANCE.tsv')
 states=tsv('STATUS.tsv')
 status={x['id']:x['status'] for x in states}
 assert len(status)==len(states)==46 and [x['id']for x in acc]==[f'I{i:02d}'for i in range(1,36)]
 for x in acc:
  assert all(x.values()) and re.fullmatch('[0-9a-f]{40}',x['SHA']) and x['status']==status[x['id']]
  assert all((D/p).is_file() for p in x['bukti'].split())
 assert [x['id']for x in acc if x['status']=='PARTIAL']=='I07 I14 I15 I18 I19 I20 I25 I31 I34'.split()
 assert [x['id']for x in acc if x['status']=='FAIL']==['I32'] and sum(x['status']=='PASS'for x in acc)==25
 assert [status['AC%02d'%i]for i in range(4,10)]==['PASS']+['PARTIAL']*5
 assert [status['R2-F%02d'%i]for i in range(1,6)]==['PASS']*4+['PARTIAL']
 assert collections.Counter(x['status']for x in tsv(P+'INTELLIGENCE.tsv'))=={'PASS':32,'PARTIAL':2}
 diff=tsv(P+'PRODUCTION-DIFF.tsv')
 for kind,a,b in [('production',798,404),('test',447,23)]:
  items=[x for x in diff if x['kind']==kind]
  assert sum(int(x['added'])for x in items)==a and sum(int(x['deleted'])for x in items)==b
 assert len(set(x['path'] for x in diff))==78
 assert all(x['path'].endswith('.kt') or x['path']=='tools/ci-summary.py' for x in diff)
def checkpoint():
 cps=tsv('CHECKPOINTS.tsv')
 assert [x['cp']for x in cps]==[f'CP{i}'for i in range(48,60)]
 assert all(x['base']==BASE for x in cps) and all(x['produksi']==PROD and x['tree']==TREE for x in cps[-3:])
 assert cps[-1]['CI_terpakai_sisa_aktif']=='3/0/-'
 remotes=dict((line.split()[0],line.split()[2])for line in content('remote-through58.txt').splitlines())
 assert len(remotes)==11 and remotes['CP57']==CI and remotes['CP58']==cps[-1]['pre_checkpoint']
 assert [int(n)for n in re.findall(r'^### (\d+)\.',content(P+'OWNER.md'),re.M)]==list(range(1,26))
 for suffix in ('ENGINEERING.md','ROLLBACK.md','RELEASE-NOTES.md'):assert len(content(P+suffix))>100
 assert len(content('ASU-WO031-R2-2-PROPOSAL.md'))>100
def evidence():
 fixed();continuity();take();integration();matrices()
if __name__=='__main__':
 if not __debug__:raise RuntimeError('Aktifkan assertion')
 checksums();evidence();checkpoint()
 print('Konsisten. 3193 identitas, 36 POST, 18 batas take, 16 DL02, 33 jadwal, 8 R3, 34 subtujuan, 35 kriteria. CI #92 gagal. R2_1_PARTIAL.')
