"""Summarize comparable R2 and CH30 costs. No pooling with CH30-R3."""
from pathlib import Path
import csv,json
a=Path('audit/codex-030/r3')
def data(path):return {r['id']:r for r in map(json.loads,(a/path).read_text().splitlines())}
def metrics(d,r2):
    return [d['select'],d['writes'] if r2 else len(d['journal']),len(d['calls']),len(d['hits']),
            d['model'] if r2 else d['io'].count('model')+d['io'].count('summary'),
            d.get('rounds'),d.get('maxRead'),d['ms'],d.get('recovery'),d.get('obligations')]
with (a/'legacy-cost.tsv').open('w') as f:
    w=csv.writer(f,delimiter='\t',lineterminator='\n')
    w.writerow(['corpus','id']+[k+'_'+suffix for k in 'select writes web hits model rounds maxRootRead ms recoveryB obligationsB'.split() for suffix in ['84','R3','delta']])
    for name,prior,current in [('CH30','../r2/CH30.jsonl','CH30.jsonl'),('R2','../r2/regression.jsonl','R2.jsonl')]:
        x,y=data(prior),data(current)
        assert x.keys()==y.keys()
        for k in sorted(x):
            line=[name,k]
            for v,n in zip(metrics(x[k],name=='R2'),metrics(y[k],name=='R2')):
                line+=['NA']*3 if v is None else [v,n,n-v]
            w.writerow(line)
        for label,seq in [('84',x),('R3',y)]:
            vals=[metrics(r,name=='R2') for r in seq.values()]
            print(name,label,[sum(v) if None not in v else '-' for v in zip(*vals)])
with (a/'R2-cost-vs83.tsv').open('w') as f:
    w=csv.writer(f,delimiter='\t',lineterminator='\n')
    fields=['select','writes','rounds','web','hits','model','ms','mainSql']
    w.writerow(['id','distinct_rows_per_full_round']+[k+'_'+suffix for k in fields for suffix in ['83','R3','delta']])
    entries=data('R2.jsonl')
    for row in csv.DictReader((a/'../r2/COST.tsv').open(),delimiter='\t'):
        r=entries[row['id']]
        line=[row['id'],row['distinct_rows_per_full_round']]
        for k in fields:
            old=int(row[k+'_83'])
            value=len(r['calls']) if k=='web' else len(r['hits']) if k=='hits' else r[k]
            line.extend([old,value,value-old])
        w.writerow(line)
