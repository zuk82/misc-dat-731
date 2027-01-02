"""Validate the complete FINAL inventory and mandate mapping, including an extracted copy."""
import csv
import hashlib
from pathlib import Path
import re

assert __debug__
f=Path(__file__).resolve().parent
def rows(p):
    with (f/p).open() as stream:
        return list(csv.DictReader(stream, delimiter='\t'))

index=rows('EVIDENCE_INDEX.tsv')
paths={p.relative_to(f).as_posix() for p in f.rglob('*') if p.is_file()
       and p.name!='EVIDENCE_INDEX.tsv' and '__pycache__' not in p.parts}
assert len(index)==len(paths) and paths=={r['path'] for r in index}
for row in index:
    p=f/row['path']
    assert not p.is_symlink() and re.fullmatch('[0-9a-f]{40}',row['SHA_referensi'])
    data=p.read_bytes()
    assert len(data)==int(row['bytes']) and hashlib.sha256(data).hexdigest()==row['sha256'],p
print(len(paths),'FINAL file digests and sizes OK')

criteria=rows('ACCEPTANCE_MATRIX.tsv')
expected=[prefix+f'{i:02}' for prefix,n in [('F',28),('31-',18),('D',16)] for i in range(1,n+1)]
assert [r['ID'] for r in criteria]==expected
old={r['ID']:r for name in ('31','D') for r in rows('../closure/'+name+'.tsv')}
assert len(old)==34
for r in criteria:
    key=r['ID']
    assert None not in r and all(v and v.strip() for v in r.values()),key
    assert r['Status'] in {'PASS','PARTIAL','NOT_VERIFIED','BLOCKED','FAIL'}
    if key in old:
        assert (r['Kriteria'],r['Status_closure'])==(old[key]['Fokus'],old[key]['Status'])
    for ref in r['Artefak'].split():
        p=(f/ref).resolve()
        assert p.is_relative_to(f.parents[2]) and 'blind' not in p.parts and p.is_file(),ref
assert [r['ID'] for r in criteria[:28] if r['Status']!='PASS']==['F11']
assert all(r['Status']=='PARTIAL' for r in criteria if r['ID'] in ('F11','D01','D13'))
report=(f/'ASU-WO031-R1-T1-FINAL-Engineering.md').read_text()
assert re.findall(r'^### (\d+)\.',report,re.M)==list(map(str,range(1,15)))
assert 'T1_PARTIAL' in report and (f/'CANDIDATE4.txt').read_text().splitlines()[0] in report
for doc in ('ASU-WO031-R1-T1-FINAL-Engineering.md','NEXT_ACTION.md','RELEASE_NOTES.md','REPRODUCE.md'):
    for link in re.findall(r'\]\(([^)]+)\)',(f/doc).read_text()):
        if not link.startswith('https://'):assert (f/link.split('#')[0]).is_file(),link
print('28 F + 18 legacy + 16 D, evidence references and 14 answers OK')
