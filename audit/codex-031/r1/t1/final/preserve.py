"""Compare semantic output, delivery and all accepted node positions, including negative controls."""
import gzip,sys,json,collections
from pathlib import Path
sys.path.insert(0,'audit/codex-031')
import check
assert __debug__
f=Path(__file__).resolve().parent
old=check.collect([f.parent/'closure/reg/CH31.jsonl.gz'])
new=check.collect([f/'v4/target/CH31.jsonl.gz'])
assert old.keys()==new.keys()==check.oracle.keys() and len(new)==69
fields='id split category status turns accepted questions model adapter web effects'.split()
print(*fields,'delta',sep='\t')
for name in sorted(old):
    r=new[name]
    assert r['status']=='PASS' and all(old[name][k]==r[k] for k in fields+['actual']),name
    print(*(r[k] for k in fields),'equal',sep='\t')
assert sum(r['turns'] for r in new.values())==75
assert collections.Counter(r['category'] for r in new.values() if r['split']!='control')==dict(full=16,partial=7,clarify=1)
