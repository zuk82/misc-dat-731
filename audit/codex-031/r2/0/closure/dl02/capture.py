import json,sys
lines=open(sys.argv[1]).read().splitlines()
r=[json.loads(x.split('\t',1)[1]) for x in lines if 'OUTER30\t' in x]
j=[x.split()[1:] for x in lines if x.startswith('STATUS ')]
assert len(j)==len(r)
for i,(a,s) in enumerate(zip(r,j)):
 a.update(round=i//4,junit=s)
 print(json.dumps(a,separators=(',',':')))
