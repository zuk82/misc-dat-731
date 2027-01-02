"""Aggregate costs and check observability independently of outcome equivalence."""
from pathlib import Path
import sys,collections,gzip,json
assert __debug__
root=Path(__file__).resolve().parent
f=root/sys.argv[1] if len(sys.argv)>1 else root
sys.path.insert(0,str(root.parents[1]))
import score,pair
names=['entry','mainFiles','fileOps','mainSql','reads','writes','validation','model','modelBytes','adapter','web','tts','effect','historyRows','eligible','chatBytes','strict']
print('arm','set','N',*names,sep='\t')
for side,path in [('C',root.parent/'d14/official/t1.jsonl.gz'),('A',f/'official/base.jsonl.gz'),('F',f/'official/t1.jsonl.gz')]:
    rows=score.load(path,score.cost)
    groups=collections.defaultdict(list)
    for r in rows:
        group,lane,task,index=r['id'].split('-')
        v=[e for e in r['events'] if e[2]=='send']
        metrics=score.metrics(r)
        metrics.update(validation=sum(e[1]=='io' and e[5]=='validation' for e in v),
            historyRows=len(r['history']),eligible=sum(bool(x[2]) for x in r['history']),
            chatBytes=sum(len(e[5].encode()) for e in v if e[1] in ('chat','update')))
        if group=='warmup': groups['warmup'].append(metrics)
        else:
            groups['all'].append(metrics)
            groups[task].append(metrics)
        if side=='F':
            assert not any(metrics[k] for k in ('mainFiles','mainValid','mainPrefs','mainSql','strict','effect'))
        if task=='hold':
            out=[e[5] for e in v if e[1] in ('chat','update')]
            if side=='F':
                assert not any(metrics[k] for k in ('adapter','model','web','tts','historyRows','writes'))
                assert not any(e[1] in ('historyRead','local') for e in v)
                assert len(out)==1 and all(w in out[0] for w in ('Pratinjau','Bagian 1 ditahan','Bagian 2 ditahan'))
            else:
                assert [e[6] for e in v if e[1]=='model']==[score.col(v,'turn')[0]]
                assert score.col(v,'web')==[score.col(v,'turn')[0].split(' ',1)[1]]
                assert metrics['eligible']==2
    assert len(groups['warmup'])==36 and len(groups['all'])==720 and len(groups['hold'])==120
    for k in sorted(groups):
        print(side,k,len(groups[k]),*(sum(row[n] for row in groups[k]) for n in names),sep='\t')
