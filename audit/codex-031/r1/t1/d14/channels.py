"""Delivery and durable observations. Keep separate producers and ambiguous ACKs."""
import gzip,json,sys
from pathlib import Path
assert __debug__
g=Path(sys.argv[1])
print('producer','id','beforeClaim','scanClaim','offer','take','ack','returnedClaim','repeatClaim','links','eligibleLinks','tts','effects','views',sep='\t')
for name,n in [('chat',24),('managed',12),('views',36),('both',2)]:
    with gzip.open(g/(name+'.jsonl.gz'),'rt') as f:rows=list(map(json.loads,f))
    assert len(rows)==len({r['id'] for r in rows})==n
    for r in rows:
        ev=[e for e in r['events'] if e[2]!='send']
        _,kind,history,who=r['id'].split('-')
        facts={e[2]:e[5:] for e in ev if e[1]=='row'}
        def state(phase):
            s=facts[phase]
            return 'closed' if s[1] else 'partial' if s[2] else 'open' if s[3] and s[4]==1 else 'absent'
        def channel(k):return [e[2] for e in ev if e[1]=='io' and e[5]==k+':false']
        offer,take,ack=[channel(k) for k in ('offer','taken','ack')]
        links=[x for x in r['history'] if 'https://' in x[1]]
        tts=sum(e[1]=='tts' or e[1]=='io' and e[5]=='taken:true' for e in ev)
        new=sum(e[1] in ('model','web','adapter','effect') for e in ev)
        view=[str(e[7])+'/'+str(e[8]) for e in ev if e[1]=='view']
        assert len(take)<=1 and not new and not tts
        assert not any(e=='repeat' for e in offer+take+ack)
        assert not any(x[2] for x in links) and len(links)<=1
        assert all(x[0]=='ai' and 'https://example.org/r-kenari' in x[1] for x in links)
        if history=='false' or name in ('views','both'):assert not links
        if who=='claimed':assert not offer and not take and not ack
        else:assert state('before')=='open'
        if name=='views' or who=='noop':
            assert 'scan' not in offer+take+ack
            if who!='claimed':assert state('scan')=='open'
        if who in ('activity','fragment','noop'):
            assert offer==take==ack==['return']
        if who in ('activity','fragment'):
            assert view==['1/1','1/1']
            assert state('return')==state('repeat')==('closed' if kind=='full' else 'partial')
        print(name,r['id'],state('before'),state('scan'),*['+'.join(v) or '-' for v in (offer,take,ack)],
              state('return'),state('repeat'),len(links),sum(x[2] for x in links),tts,new,','.join(view) or '-',sep='\t')
