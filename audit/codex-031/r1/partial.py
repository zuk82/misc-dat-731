"""Reuse the frozen P3 observer for the independent partial series."""
import gzip,json,sys
from pathlib import Path
with gzip.open(sys.argv[1],'rt') as f:
    rows=[json.loads(x) for x in f]
assert [r['id'] for r in rows]==[f'P3-partial-{h}-{who}' for h in ['false','true'] for who in ['active','noop','rotate','ambiguous','claimed','race']]
for r in rows:
    v=r['events']
    assert any(e[1]=='cut' and e[5]=='partial' for e in v)
    print(r['id'],*[str([e[5:10] for e in v if e[1]=='row' and e[2]==p]) for p in ['before','scan','return','repeat']],[(e[2],e[5]) for e in v if e[1]=='io' and ':' in e[5]],[(e[2],e[1]) for e in v if e[2]!='send' and (e[1] in ['web','adapter','model','tts'] or e[1]=='chat' and 'https://' in e[5])],sum('https://' in t for _,t,_ in r['history']),sep='\t')
