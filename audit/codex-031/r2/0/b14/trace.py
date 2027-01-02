"""Join source, components, registry and CP38 without copying private payloads."""
from census import lines,tsv,zipped
import gzip,sys,re,hashlib
from collections import defaultdict,Counter
from pathlib import Path
D=Path(__file__).resolve().parent
if not __debug__:raise SystemExit(2)
def read(n):
 p=D/n
 return lines(gzip.decompress(p.read_bytes()) if n.endswith('.gz') else p.read_bytes())[1:]
def fmt(a):return ','.join(map(str,sorted(a))) or '-'
def compute(repo=False):
 source={p:h for p,h,_,_ in read('source.tsv')}
 if repo:
  for p,h,_,v in read('source.tsv'):
   if v!='KSP':assert hashlib.sha256(Path(p).read_bytes()).hexdigest()==h,p
  def src(name):
   path=next(p for p in source if p.endswith('/'+name+'.kt'))
   return ['']+Path(path).read_text().splitlines()
  reg,ae=src('ToolRegistry'),src('ActionExecutor')
  actual={m[1] for l in reg if (m:=re.search(r'Definition\((\w+),',l))}
  for a,x,y,z,*_ in read('tools.tsv'):
   key=re.search(r'const val (\w+) = "'+a+'"',reg[int(x)])[1]
   assert 'Definition('+key+',' in reg[int(y)] and 'ToolRegistry.'+key in ae[int(z)].split('->')[0]
   actual.remove(key)
  assert not actual
 classes={}; methods={}; byclass=defaultdict(list); byfile=defaultdict(set)
 for i,c,n,s,file,effects in read('methods.tsv.gz'):
  methods[i]=c,n,s,file,effects
  byclass[c].append(i);byfile[file].add(i)
 def select(ids):
  return fmt({f for i in ids for f in methods[i][-1].split(',') if f!='-'})
 components=[['id','component','class_and_nested_methods','local_closure','manifest_actions']]
 for e,p,l,kind,n,export,perm,actions in read('components.tsv'):
  c='com/example/asu'+n.replace('.','/')
  mids={i for owner in byclass if owner==c or owner.startswith(c+'$') for i in byclass[owner]}
  assert mids,n
  components.append([e,n,fmt(mids),select(mids),actions])
 links=defaultdict(set); families=defaultdict(set); effects=defaultdict(set)
 for a,kind,o,k,t,path,f,num,events in read('calls.tsv.gz'):
  for key in events.split(','):
   idx,l,q=key.split('.')
   links[path,int(l)].add(a);families[path,int(l)].add(f)
   effects[path,int(l)].add(idx)
 incoming=[['caller','source','line','ordinal','op','owner','name','target']]
 for a,l,q,op,b in read('local.tsv.gz'):
  c,n,_,file,_=methods[b]
  if '/executor/' in c or c.endswith(('TermuxBridge','TermuxJobManager','AiBrain','WebSearchClient','WebPageReader','ActionApprovalManager','ExecutionControl','WhatsAppDraftController')):
   incoming.append([a,methods[a][3],l,q,op,c,n,b])
  file=methods[a][3]
  for p in lookup.get(file,[]):links[p,int(l)].add(a)
 match=[['authority','kind','source','lines','callers','outside','direct','possible_local','join']]
 for row in read('../ASU-WO031-R2-0-AUTHORITY-MATRIX.tsv'):
  path=row[12]
  if path=='app/build.gradle.kts':
   if repo:assert hashlib.sha256(Path(path).read_bytes()).hexdigest()==row[-1]
  else:assert source[path]==row[-1],row[0]
  points=set()
  for part in row[14].split(','):
   a,*b=map(int,part.split('-'));points.update(range(a,(b or [a])[0]+1))
  keys=[(path,n) for n in points]
  callers=set().union(*(links[k] for k in keys))
  ev=set().union(*(effects[k] for k in keys))
  direct=set().union(*(families[k] for k in keys))
  match.append([row[0],row[1],path,row[14],fmt(callers),fmt(ev),fmt(direct),select(callers),'outside' if ev else 'local' if callers else 'source_only'])
 callbacks=[['class','parent','interfaces','method_ids','possible_local']]
 for r in lines(gzip.decompress((D/'edges.tsv.gz').read_bytes())):
  if r[0]!='K':continue
  _,c,base,itf=r
  mids=byclass[c]
  if not mids:continue
  if itf or base not in ('java/lang/Object','java/lang/Enum') or any(methods[i][1].startswith('on') for i in mids):
   callbacks.append([c,base,itf or '-',fmt(mids),select(mids)])
 return {'entry.tsv.gz':components,'join.tsv.gz':match,'incoming.tsv.gz':incoming,'callbacks.tsv.gz':callbacks}
lookup=defaultdict(list)
for p,*_ in read('source.tsv'):lookup[Path(p).name].append(p)
if __name__=='__main__':
 result=compute('--repo' in sys.argv)
 for name,rows in result.items():
  if 'write' in sys.argv:(D/name).write_bytes(zipped(tsv(rows)))
  assert tsv(rows)==gzip.decompress((D/name).read_bytes()),name
 print('CP37',dict(Counter(r[-1] for r in result['join.tsv.gz'][1:])), 'components',len(result['entry.tsv.gz'])-1,'callback classes incl. candidates',len(result['callbacks.tsv.gz'])-1)
