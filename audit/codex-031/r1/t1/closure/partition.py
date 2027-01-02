"""Snapshot a completed XML partition without exporting stdout or raw XML."""
import hashlib,sys,collections,gzip
from pathlib import Path
import xml.etree.ElementTree as ET
assert __debug__
module=sys.argv[1]
assert module in ('app','discovery')
p=Path(module)/'build/test-results/testDebugUnitTest'
base=Path('audit/codex-031/results/regression')
old=gzip.decompress((base/'methods.tsv.gz').read_bytes()).decode().splitlines()
expected={s for s in old if s.split('\t')[0]==module}
if module=='app':
    expected-=set(gzip.decompress((Path(__file__).resolve().parent.parent/'d14/reg/isolated/methods.tsv.gz').read_bytes()).decode().splitlines())
names=[]
rows=[]
for f in sorted(p.glob('TEST-*.xml')):
    x=ET.parse(f).getroot()
    counts=[int(x.attrib[k]) for k in ('tests','failures','errors','skipped')]
    assert counts==[len(x.findall('testcase')),0,0,0] and counts[0]>0, f
    for t in x.findall('testcase'):
        assert not list(t), f
        names.append('\t'.join((module,t.get('classname'),t.get('name'))))
    rows.append([module,x.get('name'),*counts,hashlib.sha256(f.read_bytes()).hexdigest()])
assert len(names)==len(expected) and set(names)==expected
print('module','suite','tests','failures','errors','skipped','sha256_xml',sep='\t')
for row in rows:print(*row,sep='\t')
