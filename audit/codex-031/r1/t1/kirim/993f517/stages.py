"""Locate observed p95 episodes. Ranks may belong to different IDs."""
import gzip,json,math,sys
print('arm','episode','read_us','events_us',sep='\t')
for path in sys.argv[1:]:
    rows=list(map(json.loads,gzip.open(path,'rt')))
    for name in ['cold-worker-failed','hot-main-failed','hot-main-reply','hot-worker-local','hot-worker-reply']:
        sample=[r for r in rows if r['id'].startswith(name)]
        assert len(sample)==30
        def final(r):return [e[0] for e in r['events'] if e[2]=='send' and e[1] in ('chat','update')][-1]
        r=sorted(sample,key=final)[math.ceil(.95*len(sample))-1]
        ev=[e for e in r['events'] if e[2]=='send']
        print(r['sha'],r['id'],sum(e[6] for e in ev if e[1]=='io')//1000,
              [(e[1],e[0]) for e in ev if e[1] in ('turn','entry','chat','update','adapter','model','web','localTake','settled')],sep='\t')
