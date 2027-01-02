"""Compare the public restart witnesses, no synthesis of new kill observations."""
from pathlib import Path
import csv,zipfile,io
with zipfile.ZipFile(Path(__file__).with_name("A015-A.zip")) as z:
    rows=list(csv.DictReader(io.StringIO(z.read("evidence/RESTART.tsv").decode()),delimiter="\t"))
assert len(rows)==36
for kind in ("claimPart","claimOnly"):
    samples={r['checkpoint']:r for r in rows if r['series']=='restart' and r['outcome']==kind}
    assert len(samples)==6
    for key,r in samples.items():
        assert all(r[x]=='true' for x in ('binding','lease','same_owner'))
        assert r['version']=='18' and r['model']==r['web']=='0'
        assert r['total_offers']==r['chat']==str(int(key=='preCAS'))
        assert r['history_before']==r['history_after']==str(int(key=='postReturn'))
    def visible(key):
        return {k:v for k,v in samples[key].items() if k!='checkpoint'}
    assert visible('preTake')==visible('postTake')==visible('preHistory')==visible('postCAS')
    print(kind,'admitted preCAS=1 postCAS=0 identicalObservations=4 committedHistory=1')
