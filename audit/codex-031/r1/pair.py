"""Match work by ID, outcome, and actual call counts. No failed episode can disappear."""
from score import *
import itertools
from collections import defaultdict
def shape(r):
    return [(e[1],e[5:]) for e in r['events'] if e[1] in ['turn','chat','update','web','tts','model','adapter','settled']]
def threshold(a,b):
    if a==b==None:return 'NA'
    if a is None or b is None:return 'incomplete'
    return 'ok' if b<=a+max(10000,.2*a) else 'FAIL'
def main():
    a,b=[load(p,cost) for p in sys.argv[1:]]
    rows=defaultdict(list)
    for left,right in zip(a,b):
        assert left['id']==right['id']
        key=left['id'].rsplit('-',1)[0]
        rows[key].append((metrics(left),metrics(right),int(shape(left)!=shape(right))))
    print('series','N','diff','main','localA_us','localB_us','local','finalA_us','finalB_us','final',sep='\t')
    for k,v in sorted(rows.items()):
        diff=sum(t[2] for t in v)
        main=sum(sum(b[c] for c in ['mainFiles','mainSql','mainValid','mainPrefs','strict']) for a,b,_ in v)
        out=[k,len(v),diff,main]
        for name in ['local','final']:
            ab=[pct([t[j][name] for t in v],.95) for j in (0,1)]
            out+=ab+['unequal' if diff else threshold(*ab)]
        print(*out,sep='\t')
if __name__=='__main__':main()
