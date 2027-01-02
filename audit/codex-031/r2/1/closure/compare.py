"""Read frozen O3 fixtures from each revision without modifying the legacy oracle."""
from pathlib import Path
import runpy,r3
old=runpy.run_path('../baseline/r3_old.py')['score']
def rows(path):
    return {d['id']:d for d in r3.prior.read(Path(path))}
v4,cp,new=map(rows,['v4.jsonl','../r3.jsonl','r3.jsonl'])
print('case V4_old CP59_old CP59_candidate Closure old_offers new_offers source_equal events'.replace(' ','\t'))
for key in sorted(cp):
    assert old(v4[key])[0]=='PASS'
    try: status=old(cp[key])[0]
    except AssertionError as exc:
        assert exc.__traceback__.tb_next.tb_lineno==67
        status='FAIL'
    assert (status=='FAIL')==(key in ('A1','C0','D0','D1'))
    t=new[key]['trace']
    def offers(d): return sum(e['k']=='offerChat' for e in d['trace'])
    def one(k):
        e,=[e for e in t if e['k']==k]
        return e['v']
    print(key,'PASS',status,r3.prior.score(cp[key])[0],r3.score(new[key])[0],offers(v4[key]),offers(new[key]),one('gate')==one('observed'),','.join(str(e['n'])+e['k'] for e in t if e['k'] in 'gate observed priority rolledBack committed take returned late'.split()),sep='\t')
