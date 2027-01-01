"""Inventaris panggilan biner release, tanpa mengeksekusi kelas aplikasi."""
from collections import Counter, defaultdict
from pathlib import Path
import subprocess, csv, gzip, hashlib, re, sys, io
from xml.etree import ElementTree
D=Path(__file__).resolve().parent
V='8b72ed76ea240097a51c537e1afcf6f94040f910'
if not __debug__:raise SystemExit(2)
def sha(b):return hashlib.sha256(b).hexdigest()
def tsv(rows):
 return ''.join('\t'.join(map(str,r))+'\n' for r in rows).encode()
def zipped(b):
 z=io.BytesIO()
 with gzip.GzipFile(fileobj=z,mode='wb',mtime=0,compresslevel=6) as g:g.write(b)
 return z.getvalue()
def git(*cmd):return subprocess.check_output(['git',*cmd]).decode().strip()
def lines(blob):return [l.split('\t') for l in blob.decode().splitlines()]
def create(raw):
 git('diff','--exit-code',V,'--','app','discovery','.github','gradle')
 paths=git('ls-files','app/src/main','app/src/release','discovery/src/main','discovery/src/release').splitlines()
 generated=sorted(Path('app/build/generated/ksp/release').rglob('*.java'))
 paths+=list(map(str,generated))
 sources=[['path','sha256','lines','basis']]
 components=[['id','path','line','type','name','external','permission','actions']]
 index=defaultdict(list)
 for name in paths:
  p=Path(name)
  b=p.read_bytes()
  ln=len(b.splitlines())
  sources.append([name,sha(b),ln,'KSP' if p in generated else V])
  if p.suffix in ('.kt','.java'):
   index[p.name].append((str(p.parent).split('kotlin/')[-1],name))
  if p.name=='AndroidManifest.xml':
   root=ElementTree.fromstring(b)
   a='{http://schemas.android.com/apk/res/android}'
   for node in root.iter():
    if node.tag not in ('application','provider','receiver','service','activity','activity-alias'): continue
    n=node.attrib.get(a+'name','-')
    num=next((i for i,l in enumerate(b.decode().splitlines(),1) if '"'+n+'"' in l),0)
    actions=','.join(x.get(a+'name') for x in node.findall('intent-filter/action'))
    components.append(['E%02d'%len(components),p,num,node.tag,n,node.get(a+'exported','-'),node.get(a+'permission','-'),actions or '-'])
 records=lines(raw)
 classes={r[1] for r in records if r[0]=='K'}
 methods={tuple(r[i] for i in (1,3,4)) for r in records if r[0]=='M'}
 files={}
 enclosing={r[1]:r[2] for r in records if r[0]=="M"}
 for r in records:
  if r[0]!='M':continue
  if r[2] in ('-','BuildConfig.java'):
   assert re.search(r'/(R(\$.*)?|BuildConfig)$',r[1]),r[1]
   files[r[1]]='AGP-generated'
   continue
  opts=index[r[2]]
  if not opts:opts=index[enclosing.get(r[1].split("$")[0])]
  if len(opts)>1:opts=[e for e in opts if e[0]==r[1].rsplit('/',1)[0]]
  assert len(opts)==1,(r[:4],opts)
  files[r[1]]=opts[0][1]
 assert files.keys()<=classes
 names=Counter()
 rows=[['event','kind','caller','path','method','line','op','callee','name','descriptor']]
 for r in records:
  if r[0] in ('K','P','M'):continue
  op,c,src,m,desc,l,idx,to,n,sig=r
  if op=='W' and to in classes:continue
  if op in ('C','H') and (to,n,sig) in methods:continue
  typ=('inherited' if to in classes else 'external')+'-'+op
  name=to.rsplit('/',1)[-1] if to in classes else to
  names[typ,name,n]+=1
  rows.append([len(rows),typ,c,files[c],m,l,idx,to,n,sig])
 refs=[['kind','owner','name','n']]+[list(k)+[v] for k,v in sorted(names.items())]
 return {'source.tsv':tsv(sources),'components.tsv':tsv(components),'symbols.tsv':tsv(refs),
         'edges.tsv.gz':zipped(raw),'outside.tsv.gz':zipped(tsv(rows))}
if __name__=='__main__':
 mode,path=sys.argv[1:]
 assert mode in ('build','check')
 for name,b in create(Path(path).read_bytes()).items():
  if mode=='build':(D/name).write_bytes(b)
  else:assert (D/name).read_bytes()==b,name
  print(name,len(b),sha(b))
