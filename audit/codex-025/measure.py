"""Run after :app:testDebugUnitTest --tests '*.Challenge25Test'."""
import sys
from pathlib import Path
from xml.etree import ElementTree as ET
stage, = sys.argv[1:]
assert stage in ('baseline','candidate')
root = Path(__file__).parent
xml = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge25Test.xml")
rows = [line.split('|')[1:] for line in xml.findtext('system-out','').splitlines() if line.startswith('CH25|')]
cases = Path("app/src/test/resources/challenge25.tsv").read_text().splitlines()[1:]
assert [x[0] for x in rows] == [x.split('\t')[0] for x in cases] and len(rows)==32
with (root/(stage+'.tsv')).open('x') as f:
    print('id group understood planned contract writes evidence held questions ns'.replace(' ','\t'),file=f)
    for row in rows:
        print(*row,sep='\t',file=f)
for g in ('single','pair','revision','data','partial','negative'):
    group=[r for r in rows if r[1]==g]
    print(g, len(group),*[sum(r[i]=='true' for r in group) for i in (2,3,4)])
