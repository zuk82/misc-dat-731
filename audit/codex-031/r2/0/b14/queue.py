"""Prioritize evidence gaps, never erase a conditional branch because another target is known."""
from trace import D,read,tsv,fmt,defaultdict,sys,Counter
m={r[0]:r for r in read('methods.tsv.gz')}
groups=defaultdict(set)
for a,kind,o,k,t,path,f,n,events in read('calls.tsv.gz'):
 groups[a].add(f)
rows=[['event','caller','file','method','line','family_in_caller','candidate_count','open_kind']]
for event,a,line,q,v,ids,missing in read('bindings.tsv.gz'):
 if missing=='-':continue
 cat=set()
 for x in missing.split(','):
  if x.startswith('field:'):cat.add('coroutine' if '.L$' in x else 'field')
  elif x.startswith('return:'):cat.add('return')
  elif x.startswith('opcode:') or x=='null_or_cycle':cat.add(x)
  elif '$default(' in x:cat.add('default')
  elif '.set' in x:cat.add('setter')
  else:cat.add('argument')
 rows.append([event,a,m[a][4],m[a][2],line,fmt(groups[a]-{'LOCAL','ASYNC','CALLBACK','FRAMEWORK','SAM'}),0 if ids=='-' else len(ids.split(',')),fmt(cat)])
p=D/'open.tsv'
out=tsv([rows[0]]+sorted(rows[1:],key=lambda r:(r[6]!=0,r[5]=='-',r[2],int(r[4]),r[0])))
if 'write' in sys.argv:p.write_bytes(out)
assert p.read_bytes()==out
print('Unclosed receiver origins',len(rows)-1,'including no candidate',sum(r[6]==0 for r in rows))
