"""Read archived SQLite counts/IDs, then the real remaining XML. No reconstructed XML."""
from collections import Counter
from pathlib import Path
import csv, gzip, hashlib, sys

assert __debug__
d = Path(__file__).resolve().parent.parent / 'd14'
base = d/'reg/isolated'
for row in (d/'HELD.sha256').read_text().splitlines():
    digest, name = row.split()
    assert hashlib.sha256((d/name).read_bytes()).hexdigest() == digest
saved_ids = gzip.decompress((base/'methods.tsv.gz').read_bytes()).decode().splitlines()
saved_counts = list(csv.reader((base/'suites.tsv').read_text().splitlines(),delimiter='\t'))[1:]
saved_counts = [x[:3] + list(map(int,x[3:])) for x in saved_counts]
assert len(saved_ids)==len(set(saved_ids))==10 and len(saved_counts)==3
assert Counter(x.split('\t')[1] for x in saved_ids)=={s[2]:s[3] for s in saved_counts}
assert all(s[:2]==['app','isolated'] and s[4:]==[0,0,0] for s in saved_counts)
assert all(i.startswith('app\t') for i in saved_ids)
assert len((base/'hash-xml.txt').read_text().splitlines())==3
for x in saved_counts:
    assert not (Path('app/build/test-results/testDebugUnitTest')/('TEST-'+x[2]+'.xml')).exists()
# Supply initial partition data only. All downstream oracle checks execute as committed.
kind=sys.argv.pop(1)
if kind=='junit':
    path=Path('audit/codex-031/junit.py')
    init={'methods = []':'methods = saved_ids.copy()', 'suites = []':'suites = saved_counts.copy()'}
else:
    assert kind=='summary'
    path=Path('tools/ci-summary.py')
    init={'identities = []':'identities = saved_ids.copy()'}
src=path.read_text()
for old,new in init.items():
    assert src.count('\n'+old+'\n')==1
    src=src.replace('\n'+old+'\n','\n'+new+'\n')
sys.path.insert(0,str(path.parent.resolve()))
sys.argv[0]=str(path)
exec(compile(src,str(path),'exec'),dict(__name__='__main__',__file__=str(path),
                                      saved_ids=saved_ids,saved_counts=saved_counts))
