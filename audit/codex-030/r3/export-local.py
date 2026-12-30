"""Capture counters only, from the logs of a completed local run. See LOCAL.md."""
from pathlib import Path
import re,csv,sys,shutil
from collections import Counter
import xml.etree.ElementTree as ET

a=Path('audit/codex-030/r3')
logs=Path(sys.argv[1])
assert __debug__
def read(file):return (logs/file).read_text()
reg=read('reg3.log')
assert reg.count('BUILD SUCCESSFUL')==2 and 'BUILD FAILED' not in reg
tests=Path('app/build/test-results/testDebugUnitTest')
isolated=['com.example.asu.chat.ChatProbe22Test','com.example.asu.specialist.BriefIntegrationTest','com.example.asu.termux.TermuxProtocolTest']
old=list(logs.glob('sqlite.*/TEST-*.xml'))
assert sorted(p.name for p in old)==sorted('TEST-'+s+'.xml' for s in isolated)
assert all(f.read_bytes()==(tests/f.name).read_bytes() for f in old)
with (a/'partitions.tsv').open('w') as out:
    print('partition','module','suites','cases','failures','errors','skipped',sep='\t',file=out)
    for part,mod in [('isolated','app'),('remaining','app'),('remaining','discovery')]:
        samples=[ET.parse(p).getroot() for p in Path(mod+'/build/test-results/testDebugUnitTest').glob('TEST-*.xml')]
        group=[x for x in samples if (x.get('name') in isolated)==(part=='isolated')]
        totals=[sum(int(x.get(k)) for x in group) for k in ['tests','failures','errors','skipped']]
        assert totals[0]>0 and not any(totals[1:])
        print(part,mod,len(group),*totals,sep='\t',file=out)
summary=read('summary3.log')
safe=[l for l in (reg+'\n'+summary).splitlines() if re.match(r'^(BUILD SUCCESSFUL|JUNIT |SUP\d+ |CH\d+[- A-Za-z])',l)]
assert any(s.startswith('CH30-R3 8/8') for s in safe)
(a/'local-tests.txt').write_text('\n'.join(safe)+'\n')
(a/'identities.txt').write_text(next(s for s in read('extract3.log').splitlines() if s.startswith('3081 '))+'\n')
build=read('build3.log')
assert 'BUILD SUCCESSFUL' in build
tasks=[l for l in build.splitlines() if re.match(r'^> Task :\w+:(?:assembleDebug(?:AndroidTest)?|compileReleaseKotlin|compileDebugAndroidTestKotlin|lintDebug)\b|^BUILD SUCCESSFUL',l)]
lint=Path('app/build/reports/lint-results-debug.txt').read_text().splitlines()[-1]
assert lint.startswith('0 errors, ')
(a/'local-build.txt').write_text('\n'.join(tasks+[lint])+'\n')
shutil.copyfile('lint-index.tsv',a/'local-lint.tsv')
def warnings(name):
    return Counter(tuple(s.split('\t')[:3]) for s in (a/(name+'-lint.tsv')).read_text().splitlines())
with (a/'lint-comparison.tsv').open('w') as f:
    sets=[warnings(name) for name in ['../r2/ci','../r2/local','local']]
    print('rule','severity','file','CI84','local84','localR3',sep='\t',file=f)
    for k in sorted(set().union(*sets)):
        if len(set(c[k] for c in sets))>1: print(*k,*(c[k] for c in sets),sep='\t',file=f)
