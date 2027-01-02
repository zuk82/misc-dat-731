from pathlib import Path
import xml.etree.ElementTree as ET
import subprocess
print(subprocess.check_output(['git','rev-parse','HEAD','HEAD:app/src/main','HEAD:app/src/test'],text=True).strip())
files=sorted(Path('app/build/test-results/testDebugUnitTest').glob('TEST-*.xml'))
assert len(files)==2
for path in files:
    root=ET.parse(path).getroot()
    print(root.get('name'),*(root.get(k) for k in ['tests','failures','errors','skipped']))
    for row in root.findall('testcase'):
        print(row.get('name'),row.find('failure') is None)
    for line in root.findtext('system-out','').splitlines():
        if line.startswith(('MISS21 ','CH21|G15|')):print(line)
        if line.startswith('OUTER30'):
            import json
            r=json.loads(line.split('\t',1)[1])
            print(r['case'],r['counts'],r['mainSql'],r['effects'])
