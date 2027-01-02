import json,math,statistics,random
from pathlib import Path
rows=list(map(json.loads,Path('samples.jsonl').read_text().splitlines()))
def quant(xs,q):
    return sorted(xs)[math.ceil(len(xs)*q)-1]
rng=random.Random(31021)
print('arm group n p50_us p95_us p99_us main sql files model bytes web http calc link cpu_median_s rss_median_KiB premodel_p50_us aftermodel_p50_us vs delta_p95_us pct_p95 slower median_pair_us boot_low boot_high'.replace(' ','\t'))
for group in ['calc','mix']:
    prior={}
    for name in ('V4','CP59','Closure'):
        seq=sorted((d for d in rows if d['arm']==name and group in d['id'] and int(d['id'].split('-')[-1])>=3),key=lambda d:(d['batch'],d['id']))
        assert len(seq)==204 and len(set((d['batch'],d['id']) for d in seq))==204
        us=[d['us'] for d in seq]
        summary=[name,group,len(us),*(quant(us,q) for q in (.50,.95,.99)),*(sum(d[k] for d in seq) for k in 'main sql io model size web http calc link'.split()),*(statistics.median(d[k] for d in seq) for k in ('cpu','rss'))]
        summary.extend([statistics.median(d["premodel"] for d in seq),statistics.median(d["us"]-d["premodel"] for d in seq)] if group=="mix" else ["-","-"])
        if not prior: print(*summary,*['-']*7,sep='\t')
        for base,old in prior.items():
            delta=[b-a for a,b in zip(old,us)]
            boot=[statistics.median(rng.choices(delta,k=len(delta))) for i in range(2000)]
            diff=quant(us,.95)-quant(old,.95)
            print(*summary,base,diff,round(100*diff/quant(old,.95),2),sum(x>0 for x in delta),statistics.median(delta),quant(boot,.025),quant(boot,.975),sep='\t')
        prior[name]=us
