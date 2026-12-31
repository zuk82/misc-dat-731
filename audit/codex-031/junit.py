"""Export only suite names, test identities, and synthetic contract markers from local JUnit XML."""
import csv, gzip, hashlib, sys
from pathlib import Path
from xml.etree import ElementTree as ET

out = Path(sys.argv[1])
out.mkdir(exist_ok=True)
suites = []
methods = []
markers = []
isolated = {'ChatProbe22Test','BriefIntegrationTest','TermuxProtocolTest'}
for module, path in zip(('app', 'discovery'),sys.argv[2:]):
    for file in sorted(Path(path).glob('TEST-*.xml')):
        suite = ET.parse(file).getroot()
        name = suite.get('name')
        part = 'isolated' if name.split('.')[-1] in isolated else 'remaining'
        counts = [int(suite.get(k)) for k in ('tests','failures','errors','skipped')]
        suites.append([module,part,name,*counts])
        cases = suite.findall('testcase')
        assert len(cases) == counts[0] and cases
        for case in cases:
            methods.append('\t'.join([module,case.get('classname'),case.get('name')]))
        for line in suite.findtext('system-out','').splitlines():
            if line.startswith(('FENCE30|','R3GUARD|','R2GUARD|','GUARD30|','GUARD29|','SLOTS30|',
                                'CODEC30|','GUARD28|','CH23|','CH28|','CH29|','CH30|')):
                markers.append(line)
with (out/'suites.tsv').open('w') as f:
    w = csv.writer(f,delimiter='\t',lineterminator='\n')
    w.writerow(['module','partition','suite','tests','failures','errors','skipped'])
    w.writerows(suites)
def archive(name,lines):
    (out/name).write_bytes(gzip.compress(('\n'.join(lines)+'\n').encode(),mtime=0))
archive('methods.tsv.gz',sorted(methods))
archive('markers.txt.gz',markers)
def digest(values):
    return hashlib.sha256('\n'.join(sorted(values)).encode()).hexdigest()
assert len(methods) == len(set(methods)) > 0
print(len(methods),'unique methods',digest(methods))
for key in sorted({tuple(s[:2]) for s in suites}):
    subset = [s for s in suites if tuple(s[:2])==key]
    print(*key,len(subset),'suites',*(sum(x[i] for x in subset) for i in range(3,7)))
if len(sys.argv)==4:
    old = gzip.decompress(Path('audit/codex-030/r4/methods.tsv.gz').read_bytes()).decode().splitlines()
    assert len(old)==3161 and digest(old)=='7ec28a54074c26e0f52e832594915ab01376d1f1c0cfdba73cf61cbde79e43de'
    missing = sorted(set(old)-set(methods))
    added = sorted(set(methods)-set(old))
    print('#86',len(old)-len(missing),'matched, missing',len(missing),'new',len(added))
    (out/'delta.tsv').write_text(''.join('-\t'+s+'\n' for s in missing)+''.join('+\t'+s+'\n' for s in added))
    assert not missing and all('.Conversation31Test\t' in s or '.Challenge31Test\t' in s for s in added)
assert all(not any(x[4:]) for x in suites)
