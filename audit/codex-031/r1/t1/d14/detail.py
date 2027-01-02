"""Interpret observer timestamps only on a labelled diagnostic series, never change scores."""
from pathlib import Path
from collections import defaultdict, Counter
import sys,bisect,re,statistics,csv
sys.path.insert(0,str(Path(__file__).resolve().parents[2]))
from score import load,cost,pct,metrics

def read_pressure(p):
    rows=[list(map(int,s.split()[:4])) for s in p.read_text().splitlines()[1:]]
    times=[v[0] for v in rows]
    def delta(start,end):
        i=max(0,bisect.bisect_right(times,start)-1)
        j=min(len(rows)-1,bisect.bisect_left(times,end))
        return rows[j][2]-rows[i][2],(rows[j][1]-rows[i][1])*1000/max(1,times[j]-times[i])
    return delta

def summarize(folder):
    pressure=read_pressure(folder/'pressure.txt')
    with (folder/'dispatch.tsv').open('w') as dist,(folder/'episodes.tsv').open('w') as ep,(folder/'calls.tsv').open('w') as callers:
        print('side','group','metric_us_or_count','N','p50','p95','max',sep='\t',file=dist)
        print('side','id','seq','caller','frames',sep='\t',file=callers)
        first=True
        for side in ('base','t1'):
            by=defaultdict(lambda:defaultdict(list))
            stops=[]
            for l in (folder/(side+'.pause.txt')).read_text().splitlines():
                m=re.match(r'\[(\d+)ns\].*Safepoint .*Total: (\d+) ns',l)
                if m:stops.append([int(t)//1000 for t in m.groups()])
            for r in load(folder/(side+'.jsonl.gz'),cost):
                ev=r['events']
                v=metrics(r)
                end=v['final']
                t=next(e for e in ev if e[1]=='clock')
                ns,up=t[5],t[6]*1000
                throttle,cores=pressure(ns,ns+1000*end)
                gc=next(e for e in ev if e[1]=='resource')
                seq=0
                for e in ev:
                    if e[1]!='caller':continue
                    seq+=1
                    print(side,r['id'],seq,e[5][4],'/'.join(e[5][3:]),sep='\t',file=callers)
                assert not any(e[1]=='point' and e[5]=='differentStamp' for e in ev)
                assert sum(e[1]=='point' and e[5]=='sameStamp' for e in ev)==v['fileOps']//5
                points=[e for e in ev if e[1]=='point']
                q=defaultdict(list)
                main=[];worker=[];validation=[];read=[];alloc=[];oncpu=[];checks={};ready={}
                for e in points:
                    name=e[5]
                    if name.startswith('q:'):q[name[2:]].append(e)
                    elif name.startswith('run:') and q[name[4:]]:
                        src=q[name[4:]].pop(0)
                        (main if e[3] else worker).append((src[0],e[0]-src[0]))
                    if name=='validation':checks[e[4]]=e
                    if name=='sameStamp':
                        a=checks.pop(e[4])
                        read.append(e[0]-a[0]);alloc.append(e[7]-a[7]);oncpu.append((e[6]-a[6])//1000)
                    if name.startswith('run:LocalDelivery$send$2'):ready[e[4]]=e
                    if name=='arm' and e[4] in ready:validation.append(e[0]-ready.pop(e[4])[0])
                assert not any(q.values()),(side,r['id'],q.keys())
                first_event=lambda name:next(e[0] for e in ev if e[1]==name)
                user=first_event('user')
                first_chat=first_event('chat')
                before=[e for e in ev if e[0]<=user and e[1] in ('io','entry','localOffer','node','local')]
                largest=max(b[0]-a[0] for a,b in zip(before,before[1:]))
                pump=[e for e in ev if e[1]=='pump' and e[5]<end]
                beforemain=[t for a,t in main if a<=end]
                beforework=[t for a,t in worker if a<=end]
                pauses=[n for stop,n in stops if stop>=up-1000 and stop-n<=up+end+1000]
                d=dict(local=v['local'],final=end,entry=first_event('entry'),user=user,entryUser=user-first_event('entry'),
                       userChat=first_chat-user,largestPreUser=largest,nMain=len(beforemain),nOther=len(beforework),
                       mainSum=sum(beforemain),mainMax=max(beforemain,default=0),otherSum=sum(beforework),otherMax=max(beforework,default=0),
                       mainPreUser=sum(t for a,t in main if a<=user),otherPreUser=sum(t for a,t in worker if a<=user),
                       pumpIdleMax=max([e[6] for e in pump],default=None),pumpSleepMax=max([e[7] for e in pump],default=None),
                       pauseNearMax=max(pauses,default=0),gcEpisode=gc[6],gcMs=gc[5],throttleNear=throttle,coresNear=round(cores,2),
                       validates=len(read),readWall=sum(read),readCpu=sum(oncpu),allocBytes=sum(alloc),
                       validationToArm=sum(validation) if validation else None,ioUs=v['readUs'],stampOps=v['fileOps'])
                if first:
                    print('side','id',*d,sep='\t',file=ep);first=False
                print(side,r['id'],*d.values(),sep='\t',file=ep)
                for k,t in d.items():
                    if t is not None:by[r['id'].rsplit('-',1)[0]][k].append(t)
            for group,cols in sorted(by.items()):
                for k,vs in cols.items():
                    print(side,group,k,len(vs),pct(vs,.5),pct(vs,.95),max(vs),sep='\t',file=dist)
if __name__=='__main__':
    assert __debug__
    summarize(Path(sys.argv[1]))
