"""Compare public input IDs, pre/post budget and observed channels for each class."""
from pathlib import Path
import sys,gzip,json,csv
assert __debug__
f=Path(__file__).resolve().parent
sys.path.insert(0,str(f.parents[1]))
import score
def rows(p):
    return {d['id']:d for d in map(json.loads,gzip.open(p))}
def read(p):
    return {d['set']:d for d in csv.DictReader(p.open(),delimiter='\t') if d['arm']=='F'}
a,b=[read(p/'costs.tsv') for p in (f,f/'v2')]
print('Class','file_delta','validation_delta','queries_delta','writes_delta','model_delta','web_delta',sep='\t')
for key in sorted(a):
    values=[int(b[key][k])-int(a[key][k]) for k in ('fileOps','validation','reads','writes','model','web')]
    print(key,*values,sep='\t')
    assert not any(values[2:])
    assert values[:2]==dict(all=[-1800,-360],warmup=[-90,-18]).get(key,
        [-600,-120] if key in ('project','mix','failed') else [0,0])
print('set','N','pass','model','web','adapters','history_rows','main_files','main_sql',sep='\t')
for d,k in [('before','preview'),('after','preview'),('v2','preview'),('after','bounds'),('v2','bounds')]:
    with (f/d/(k+'.tsv')).open() as table:cases=list(csv.DictReader(table,delimiter='\t'))
    print(d+'/'+k,len(cases),sum(c['result']=='PASS' for c in cases),
        *(sum(int(c[name]) for c in cases) for name in ('model','web','adapter','persisted','mainFile','mainSQL')),sep='\t')
for arm in ('official','equivalent'):
    name='t1' if arm=='official' else 'B'
    x,y=[rows(d/arm/(name+'.jsonl.gz')) for d in (f,f/'v2')]
    assert x.keys()==y.keys()
    import pair
    assert all(pair.shape(x[k])==pair.shape(y[k]) and x[k]['history']==y[k]['history'] for k in x)
    print(arm,len(x),'candidate pairs with identical text, history, calls and cancellation')
