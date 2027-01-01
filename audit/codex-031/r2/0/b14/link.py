"""Supplementary debug callback origins for aligned release sites only."""
from trace import D,read,lines,tsv,zipped,Path,sys,gzip,defaultdict,fmt,Counter
def normalized(p):
 return lines(p.read_bytes().replace(b'$app_debug',b'$app_release').replace(b'$discovery_debug',b'$discovery_release'))
methods={tuple(r[1:4]):r[0] for r in read('methods.tsv.gz')}
names={c+'.'+k+t:i for (c,k,t),i in methods.items()}
raw=lines(gzip.decompress((D/'edges.tsv.gz').read_bytes()))
def generate(w):
 debug=set(tuple(r) for r in normalized(w/'debug') if r[0] in ('C','W','H','D'))
 aligned={(methods[c,n,t],q) for op,c,src,n,t,l,q,*rest in (r for r in raw if len(r)==10) if op in ('C','W','H','D') and (op,c,src,n,t,l,q,*rest) in debug}
 rows=[]
 for c,n,t,q,kind,key,v in normalized(w/'origin'):
  mid=methods.get((c,n,t))
  if not mid or (kind!='return' and (mid,q) not in aligned):continue
  rows.append([mid,q,kind,key,v])
 return [['caller','ordinal','edge','key','producer']]+sorted(rows)
def connect(input):
 rel=defaultdict(set);calls={}
 full={i:n for n,i in names.items()}
 for mid,q,kind,key,v in input:
  vals={full[mid]+'#'+x[5:] if x.startswith('slot:') else x for x in v.split('|')}
  if kind=='invoke':calls[mid,q]=vals
  elif kind=='assign':rel['field:'+key].update(vals)
  elif kind=='return':rel['return:'+key].update(vals)
  else:rel[key].update(vals)
 result=[['event','caller','line','ordinal','producer','method_candidates','open_origin']]
 for a,kind,o,k,t,path,f,num,events in read('calls.tsv.gz'):
  if not o.startswith('kotlin/jvm/functions/'):continue
  for site in events.split(','):
   event,l,q=site.split('.')
   start=calls[a,q]; todo=list(start); seen=set(); ids=set(); missing=set()
   while todo:
    x=todo.pop()
    if x in seen:continue
    seen.add(x)
    if x in rel:todo.extend(rel[x])
    elif x=='opcode:1':continue
    elif x.startswith('handle:') and x[7:] in names:ids.add(names[x[7:]])
    elif x.startswith('type:') or x.endswith('.INSTANCE'):
     cls=x.split(':',1)[1].removesuffix('.INSTANCE')
     found={i for (c,n,s),i in methods.items() if c==cls and n in ('invoke','invokeSuspend')}
     if found:ids.update(found)
     else:missing.add(x)
    else:missing.add(x)
   if not ids and not missing:missing.add('null_or_cycle')
   result.append([event,a,l,q,fmt(start),fmt(ids),fmt(missing)])
 assert len(calls)==len(result)-1==554
 return result
if __name__=='__main__':
 file=D/'origins.tsv.gz'
 if len(sys.argv)>1:
  rows=generate(Path(sys.argv[1]))
  if 'write' in sys.argv:file.write_bytes(zipped(tsv(rows)))
  assert gzip.decompress(file.read_bytes())==tsv(rows)
 rows=connect(read('origins.tsv.gz'))
 name=D/'bindings.tsv.gz'
 if 'write' in sys.argv:name.write_bytes(zipped(tsv(rows)))
 assert gzip.decompress(name.read_bytes())==tsv(rows)
 print('FunctionN',len(rows)-1,'with candidates',sum(r[5]!='-' for r in rows[1:]),'with open origin',sum(r[6]!='-' for r in rows[1:]))
