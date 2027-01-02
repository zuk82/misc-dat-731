import sys,gzip,json
from pathlib import Path
assert __debug__
f=Path(__file__).resolve().parent
sys.path.insert(0,'audit/codex-030/r4')
import score
print('fixture','release','winner','first_us','dispatch_return','budget','await','yield','release','end','notified','exit_budget','retry','channels','sql_main','effects',sep='\t')
for version in ('before','after'):
    rows=list(map(json.loads,gzip.open(f/version/'timing.jsonl.gz')))
    assert len(rows)==2
    for i,r in enumerate(rows):
        def ev(k):return [x for x in r['trace'] if x[1]==k]
        def first(k):return ev(k)[0][0]
        a=first('take')
        finish,=[e[0] for e in ev('end') if e[2].endswith('/true')]
        assert r['case']=='partialRace' and r['fixture'] and not(r['mainSql'] or r['effects'] or r['model'])
        assert r['partial']==1 and not r['closed'] and r['web']==['kenari','nilam']
        assert sorted(e[2].split('/')[1] for e in ev('cas'))==['0','1']
        owner,=ev('owner')
        assert all(e[2].startswith(owner[2]+'/') for e in ev('offer'))
        assert not any('sender' in e[2] for e in ev('active')) and max(r['rounds'].values())<=2
        assert a<=first('dispatchReturn')<=first('budgetStart')<=first('awaitStart')
        assert a<=first('released')<finish<=first('notified')
        if i: assert a<=first('afterNegativeAck')<=first('released')
        else: assert first('awaitStart')<=first('yield')<=first('released')
        if not i and version=='before':
            assert ev('budgetEnd')[0][2]=='null' and first('budgetEnd')-first('budgetStart')>=1500000
            assert first('budgetEnd')<=first('yield') and len(ev('take'))==1 and r['counts']=='000'
            assert any(e[2].startswith('false/') and first('awaitStart')<=e[0]<first('budgetEnd') for e in ev('restore'))
            assert any('TimeoutCoroutine' in e[2] and e[2].startswith('true/') for e in ev('install'))
        else:
            assert score.score(r) and r['counts']=='101' and ev('budgetEnd')[0][2]=='ACCEPTED'
            assert finish<ev('take')[1][0]<a+1500000
        print(version,'independent' if i else 'restore',owner[2],a,
            *[first(k)-a for k in ['dispatchReturn','budgetStart','awaitStart','yield','released']],
            finish-a,first('notified')-a,first('budgetEnd')-a,ev('take')[1][0]-a if len(ev('take'))>1 else '-',
            r['counts'],r['mainSql'],r['effects'],sep='\t')
