"""Verify inventories and score local Brief outcomes without echoing text."""
from pathlib import Path
from xml.etree import ElementTree as ET
import subprocess
for filename, count in [('019/acceptance',142),('019/blueprint-crosswalk',147),
                        ('019/H09',28),('019/route-matrix',9),('025/brief',110)]:
    path=Path('audit/codex-'+filename+'.tsv')
    assert path.read_bytes()==subprocess.check_output(['git','show','303a7f6:'+str(path)])
    assert len(path.read_text().splitlines())==count+1
    print('inventory',filename,count,'unchanged')
corpus=Path('app/src/test/resources/brief-held-id.tsv')
assert corpus.read_bytes()==subprocess.check_output(['git','show','303a7f6:'+str(corpus)])
cases=[line.split('\t')[0] for line in corpus.read_text().splitlines()]
root=ET.parse('app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.BriefOutcomeTest.xml')
rows=[s.split('\t') for s in root.findtext('system-out','').splitlines() if s.startswith('HELD\t')]
assert len(cases)==len(rows)==110 and [int(r[1]) for r in rows]==list(range(1,111))
pos=sum(w!='NONE' and r[4]=='true' for w,r in zip(cases,rows))
neg=sum(w=='NONE' and r[2]=='NONE' for w,r in zip(cases,rows))
print('Brief satisfied',pos,'of',len(cases)-cases.count('NONE'),'negative routing',neg,'of',cases.count('NONE'))
assert (pos,neg)==(80,30)
