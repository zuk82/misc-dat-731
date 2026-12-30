import json,sys,hashlib,subprocess,xml.etree.ElementTree as ET
from pathlib import Path
A=Path('audit/codex-030/r3')
def suites():
    for mod in ('app','discovery'):
        for f in sorted(Path(mod,'build/test-results/testDebugUnitTest').glob('TEST-*.xml')):
            x=ET.parse(f).getroot()
            assert all(int(x.get(k))==0 for k in ('skipped','failures','errors'))
            yield mod,x
ids=[]
controls=[]
ch23=[]
for module,x in suites():
    for c in x.findall('testcase'):
        ids.append('\t'.join((module,c.attrib['classname'],c.attrib['name'])))
    for line in x.findtext('system-out','').splitlines():
        if line.startswith(('R3GUARD|','R2GUARD|','GUARD30|','GUARD29|','SLOTS30|','CODEC30|','GUARD28|')):
            controls.append(line)
        elif line.startswith('CH23|'): ch23.append(line)
def digest(seq): return hashlib.sha256('\n'.join(sorted(seq)).encode()).hexdigest()
new=[entry for entry in ids if entry.split('\t')[1] in ('com.example.asu.chat.Continuity30Test','com.example.asu.chat.Handoff30Test')]
old=set(ids)-set(new)
assert len(ids)==len(set(ids))==3102 and len(new)==21
assert digest(old)=='1afe59f19f3bbcba2a27164d713d915cd8bee6ac3995d947e95f4184a46ccb66'
assert len([s for s in controls if s.startswith('R2GUARD|')])==7
assert len(ch23)==60 and len([s for s in controls if s.startswith('R3GUARD|')])==13
print(len(old),digest(old),len(new),digest(new),len(ids),digest(ids))
(A/'controls.txt').write_text('\n'.join(sorted(controls))+'\n')
(A/'CH23.txt').write_text('\n'.join(ch23)+'\n')
(A/'new-tests.tsv').write_text('\n'.join(sorted(new))+'\n')
(A/'local-suites.json').write_bytes(Path('test-summary.json').read_bytes())
pub='app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Publication30Test.xml'
for name,args in {'regression':[str(A/'oracle.py'),pub.replace('Publication30','Continuity30'),str(A/'regression.jsonl')], 'R2':['audit/codex-030/r2/oracle.py',pub,str(A/'R2.jsonl')], 'CH30':['tools/ch30.py','all',str(A/'CH30.jsonl')], 'CH29':['tools/ch29.py'], 'CH28':['tools/ch28.py']}.items():
    text=subprocess.check_output(['python3','-B']+args,text=True)
    (A/(name+('.tsv' if name in ('CH28','CH29') else '.txt'))).write_text(text)
subprocess.run(['python3','-B',str(A/'oracle.py'),str(A/'regression.jsonl')],check=True)
