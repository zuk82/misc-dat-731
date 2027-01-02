"""Export only allowlisted fields from production Chat observations, never prompts."""
import sys,re
from pathlib import Path
import xml.etree.ElementTree as ET
stage,=sys.argv[1:]
assert stage in ('baseline','candidate','first')
root=ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge26Test.xml")
rows=[s[5:] for s in root.findtext('system-out','').splitlines() if s.startswith('CH26|')]
assert [r.split('|')[0] for r in rows]==['B1','D1','B2','D2','B3','D3','C1','C2','T1','T2','T3']
assert all(re.fullmatch('[A-Z0-9_,|truefals]+',r) and len(r.split('|'))==11 for r in rows)
if stage=='candidate':
    assert all(r.endswith('|true') for r in rows) and not root.findall('testcase/failure')
path=Path(__file__).with_name(stage+'.tsv')
with path.open('x') as out:
    print('case ops plan adapters probes states markers effects questions ns contract'.replace(' ','\t'),file=out)
    for r in rows: print(r.replace('|','\t'),file=out)
