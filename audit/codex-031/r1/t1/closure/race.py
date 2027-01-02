"""Keep the original oracle failure visible and measure the release schedule separately."""
import sys,json,gzip
from pathlib import Path
sys.path.insert(0,'audit/codex-030/r4')
import score
here=Path(__file__).resolve().parent
print('run','passed','failed','winner','channels','take_us','yield_us','release_us','finish_us','finish_minus_take','retry_us',sep='\t')
for tag,p in [('target',here.parent/'d14/target/target.jsonl.gz'),('first',here/'attempt/first.jsonl.gz'),('regression',here/'reg/regression.jsonl.gz'),('recheck',here/'disabled/rollback.jsonl.gz')]:
    rows=list(map(json.loads,gzip.open(p)))
    assert len(rows)==56 and {r['case'] for r in rows}==score.normal
    failed=[]
    for r in rows:
        try: assert score.score(r)
        except AssertionError: failed.append(r['case'])
    assert failed==(['partialRace'] if tag=='first' else []),failed
    case,=[x for x in rows if x['case']=='partialRace']
    events=case['trace']
    take=[t[0] for t in events if t[1]=='take']
    owner,=[t[2] for t in events if t[1]=='owner']
    released,=[t[0] for t in events if t[1]=='released']
    yielded,=[t[0] for t in events if t[1]=='yield']
    finish,=[t[0] for t in events if t[1]=='end' and t[2].endswith('/true')]
    if tag=='first':
        assert released-take[0]>=1500000 and len(take)==1 and case['counts']=='000'
        assert case['partial']==1 and case['closed']==case['effects']==case['model']==0
    print(tag,56-len(failed),','.join(failed) or '-',owner,case['counts'],take[0],yielded,released,finish,finish-take[0],take[1]-take[0] if len(take)>1 else '-',sep='\t')
