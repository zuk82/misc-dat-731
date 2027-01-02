"""Export a committed audit from a checkout. Output directory must be new."""
import hashlib,subprocess,sys,zipfile
from pathlib import Path
if not __debug__:raise SystemExit(2)
D=Path(__file__).resolve().parent
def git(*args):return subprocess.check_output(['git',*args],cwd=D).decode().strip()
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
root=Path(sys.argv[1]).resolve()
root.mkdir(exist_ok=False)
start='526883c0a3ce4442e86a57b46a0292055b7c8d53'
v='8b72ed76ea240097a51c537e1afcf6f94040f910'
head=git('rev-parse','HEAD')
assert not git('status','--porcelain','--','.')
assert git('ls-remote','origin','refs/heads/codex/asu-takeover-001').split()[0]==head
revs=git('rev-list','--reverse',start+'..HEAD').splitlines()
history=(D/'CHECKPOINTS.tsv').read_text().splitlines()[1:]
assert len(revs)==len(history)
records=['CP\tcommit\tparent\tapp_main_tree']
for h,row in zip(revs,history):
 cp,parent,_,base,tree,*_=row.split('\t')
 assert git('show','-s','--format=%s',h).startswith('R20-'+cp+' ')
 assert git('rev-parse',h+'^')==parent and git('rev-parse',h+':app/src/main')==tree and base==v
 assert all(n.startswith('audit/codex-031/r2/0/') for n in git('diff','--name-only',parent,h,'--',':/').splitlines())
 records.append('\t'.join([cp,h,parent,tree]))
remote=root/'REMOTE.tsv'
remote.write_text('\n'.join(records)+'\n')
content={n:(D/n).read_bytes() for n in git('ls-files').splitlines()}
def archive(name,items):
 z=root/name
 with zipfile.ZipFile(z,'w') as out:
  for n,b in sorted(items.items()):
   i=zipfile.ZipInfo(n)
   i.external_attr=0o100644<<16
   out.writestr(i,b,compress_type=zipfile.ZIP_DEFLATED,compresslevel=9)
 with zipfile.ZipFile(z) as f:
  assert f.testzip() is None and len(f.namelist())==len(items)
  for n,b in items.items():assert f.read(n)==b
 assert z.stat().st_size<=25*1024**2
archive('EVIDENCE.zip',content)
folder='audit/codex-031/r2/0/'
archive('EXECUTOR.zip',{**{folder+n:b for n,b in content.items()},'REMOTE.tsv':remote.read_bytes(),
 'README.md':('R2_0_PARTIAL · '+head+'\n\nMasuk ke '+folder+' dan ikuti REPRODUCE.md serta NEXT_ACTION.md. Snapshot sama dengan EVIDENCE.zip. Checkout Git diperlukan untuk validasi sumber.\n').encode()})
for n in ['NEXT_ACTION.md','EVIDENCE_INDEX.tsv','REPRODUCE.md',*(x for x in content if x.startswith('ASU-WO031-R2-0-'))]:
 (root/n).write_bytes(content[n])
manifest=''.join(sha(p)+'  '+p.name+'\n' for p in sorted(root.iterdir()))
(root/'SHA256SUMS.txt').write_text(manifest)
print(head,len(content),'files per snapshot')
