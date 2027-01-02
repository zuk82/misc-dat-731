"""Recheck all groups on the original denominators. Times in microseconds."""
import sys,gzip,json,collections,csv
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[2]))
import score, pair

def review(folder,output):
    rows=[score.load(folder/(k+'.jsonl.gz'),score.cost) for k in ['base','t1']]
    groups=collections.defaultdict(list)
    for a,b in zip(*rows):
        assert a['id']==b['id']
        groups[a['id'].rsplit('-',1)[0]].append((a,b))
    assert len(groups)==36
    def put(*args): print(*args,sep='\t',file=output)
    put('series','N','diff','historyDiff','mainB','metric','missingA','missingB','p50A','p50B','p95A','p95B','limit','status','rankA','rankB','readB','maxGapB','bracketB','threadsB')
    for k,rs in sorted(groups.items()):
        assert len(rs)==(3 if k.startswith('warmup') else 30)
        diff=sum(pair.shape(a)!=pair.shape(b) for a,b in rs)
        hd=sum(a['history']!=b['history'] for a,b in rs)
        sides=[[dict(id=r['id'],ev=r['events'],**score.metrics(r)) for r in col] for col in zip(*rs)]
        main=sum(r[x] for r in sides[1] for x in ('mainFiles','mainValid','mainPrefs','mainSql','strict'))
        for m in ['local','final']:
            values=[[r[m] for r in side] for side in sides]
            x,y=[score.pct(v,.95) for v in values]
            ends=[next((r for r in side if r[m]==t),None) if t is not None else None for side,t in zip(sides,[x,y])]
            extra=['-']*4
            if ends[1]:
                last=ends[1]
                ev=[e for e in last['ev'] if e[2]=='send' and e[0]<=y and e[1] not in ('point','pump','resource','clock','caller')]
                gap,i,j=max(((j[0]-i[0],i,j) for i,j in zip(ev,ev[1:])),key=lambda t:t[0])
                def name(e):return e[1]+('/'+e[5] if e[1] in ('io','localOffer') else '')
                extra=[last['readUs'],gap,name(i)+' -> '+name(j),str(i[4])+'->'+str(j[4])]
            put(k,len(rs),diff,hd,main,m,*(v.count(None) for v in values),*(score.pct(v,.5) for v in values),
                x,y,x+max(10000,.2*x) if x is not None else '-',pair.threshold(x,y) if not diff else 'unequal',
                *(r['id'] if r else '-' for r in ends),*extra)
if __name__=='__main__':
    assert __debug__
    review(Path(sys.argv[1]),sys.stdout)
