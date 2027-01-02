"""Export only a verified clean Git snapshot. Invoke at the remote tip after push."""
from gates import *
import subprocess,zipfile,shutil,tempfile
if not __debug__:raise SystemExit('no -O')
FOLDER='audit/codex-031/r2/0/'
BRANCH='codex/asu-takeover-001'
def git(*args):return subprocess.check_output(['git',*args],cwd=D).decode().strip()
def sha(b):return hashlib.sha256(b).hexdigest()
def check(name,path):
 subprocess.run(['sha256sum','--quiet','-c',name],cwd=path,check=True)
def sums(files):
 return ''.join(sha(b)+'  '+n+'\n' for n,b in sorted(files.items())).encode()
def scan(files):
 for n,b in files.items():
  assert not n.startswith('/') and '..' not in Path(n).parts and not n.endswith(('.apk','.db','.keystore','.jks','.class','.jar','.log')),n
  if n.endswith('.gz'):b=gzip.decompress(b)
  assert not re.search(rb'-----BEGIN (?:[A-Z]+ )?PRIVATE KEY-----|gh[pousr]_[a-zA-Z0-9]{30,}|AIza[0-9A-Za-z_-]{35}|gsk_[A-Za-z0-9]{35,}|[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[A-Za-z]{2,}',b),n
def run(root,prfile):
 head=git('rev-parse','HEAD')
 def remote():
  refs=dict(reversed(x.split()) for x in git('ls-remote','origin','refs/heads/'+BRANCH,'refs/pull/1/head').splitlines())
  assert len(refs)==2 and set(refs.values())=={head}
 remote()
 pr=json.loads(prfile.read_text())
 assert pr['head_sha']==head and pr['head']==BRANCH and pr['head_repo_full_name']=='zuk82/misc-dat-731'
 assert pr['state']=='open' and pr['draft'] is True and pr['number']==1 and not pr['merged']
 assert not git('status','--porcelain')
 assert git('rev-parse','HEAD:app/src/main')==TREE
 git('merge-base','--is-ancestor',V,BASE)
 assert not git('diff','--name-only',V,head,'--',':/',':(top,exclude)audit')
 revs=git('rev-list','--reverse',BASE+'..HEAD').splitlines()
 records=[]
 for h,row in zip(revs,tsv(D,'CHECKPOINTS.tsv'),strict=True):
  cp,parent,_,v,tree,*_=row
  assert git('show','-s','--format=%s',h).startswith('R20-'+cp+' ')
  assert parent==git('rev-parse',h+'^') and v==V and git('rev-parse',h+':app/src/main')==tree==TREE
  assert all(n.startswith(FOLDER) for n in git('diff','--name-only',parent,h,'--',':/').splitlines())
  records.append([cp,h,parent,TREE])
 root.mkdir(exist_ok=False)
 names=git('ls-files').splitlines()
 files={n:(D/n).read_bytes() for n in names}
 scan(files)
 check('SHA256SUMS.txt',D)
 def verify(p):
  check('SHA256SUMS.txt',p)
  subprocess.run([sys.executable,'-B','verify.py'],cwd=p,check=True)
 verify(D)
 for sc,output in [('baseline.py','BASELINE.tsv'),('map.py','AUTHORITY-MATRIX.tsv')]:
  assert subprocess.check_output([sys.executable,'-B',str(D/sc)],cwd=D.parents[3])==files[P+output]
 for sc in ['b14/trace.py','closure/resolve.py','closure/matrix.py']:
  subprocess.run([sys.executable,'-B',str(D/sc),'--repo'],cwd=D.parents[3],check=True)
 remote_data=render('CP commit parent app_main_tree',records).encode()
 (root/'REMOTE.tsv').write_bytes(remote_data)
 receipt=[['checkout',head,'clean + verify, trace, baseline, map, resolve, matrix'],['tree',TREE,'non-audit diff empty'],['PR1',pr['state'],'Draft '+BRANCH+' base '+pr['base']],['scan',len(files),'allowlist Git audit, no key/email patterns including gzip']]
 for tag in ('EVIDENCE','EXECUTOR'):
  z=root/(P+'CLOSURE-'+tag+'.zip')
  if tag=='EVIDENCE':items=files;where=''
  else:
   where=FOLDER
   items={FOLDER+n:b for n,b in files.items()}
   items['REMOTE.tsv']=remote_data
   items['README.md']=('# aSu · R2-0 Closure\n\n'+head+'\n\nMulai di '+FOLDER+'NEXT_ACTION.md. Jalankan sha256sum --quiet -c EXECUTOR-CONTENTS.txt di akar. Gunakan DELIVERY.tsv dan matriks penerimaan di luar ZIP untuk CL17/18/20. R2-1 memerlukan mandat Owner.\n').encode()
   items['EXECUTOR-CONTENTS.txt']=sums(items)
  with zipfile.ZipFile(z,'w') as out:
   for n,b in sorted(items.items()):
    i=zipfile.ZipInfo(n);i.external_attr=0o100644<<16
    out.writestr(i,b,compress_type=zipfile.ZIP_DEFLATED,compresslevel=9)
  assert z.stat().st_size<=25*1024**2
  with tempfile.TemporaryDirectory(dir=root.parent) as tmp,zipfile.ZipFile(z) as arc:
   assert arc.testzip() is None and sorted(arc.namelist())==sorted(items)
   arc.extractall(tmp)
   assert all((Path(tmp)/n).read_bytes()==b for n,b in items.items())
   if where:check('EXECUTOR-CONTENTS.txt',Path(tmp))
   verify(Path(tmp)/where)
  receipt.append([tag,sha(z.read_bytes()),str(len(items))+' members byte-equal, CRC, internal hashes, verify and mutations OK'])
 for n,b in files.items():
  if n in ['NEXT_ACTION.md','REPRODUCE.md','EVIDENCE_INDEX.tsv','CHECKPOINTS.tsv','STATUS.tsv'] or n.startswith('ASU-WO031-R2-1-') or (n.startswith(P) and n[len(P):].split('.')[0] in ('CLOSURE-OWNER','CLOSURE-ENGINEERING','CALLBACK-RESOLUTION','AUTHORITY-MATRIX-FINAL','SEMANTIC-MUTATIONS','PARTIAL-RACE','PRODUCT-FINDINGS')):
   (root/n).write_bytes(b)
 remote()
 assert not git('status','--porcelain')
 receipt.append(['remote',head,'branch = refs/pull/1/head = checkout before and after extraction'])
 (root/'DELIVERY.tsv').write_text(render('check value evidence',receipt))
 verdict=evaluate(D,{'CL17':len(receipt)==7,'CL18':pr['head_sha']==head,'CL20':len(receipt)==7 and len(files)>121})
 assert verdict.count('\tPASS\t')==43
 (root/AC).write_text(verdict)
 manifest=P+'CLOSURE-SHA256SUMS.txt'
 (root/manifest).write_bytes(sums({p.name:p.read_bytes() for p in root.iterdir()}))
 check(manifest,root)
 print('R2_0_PASS',head,len(files),'files',len(receipt),'receipt checks',flush=True)
if __name__=='__main__':run(Path(sys.argv[1]).resolve(),Path(sys.argv[2]))
