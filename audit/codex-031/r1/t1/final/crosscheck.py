"""Offline cross-check of the preserved AVD logs, target identities, R4 and UI."""
import csv
import gzip
import hashlib
import json
from pathlib import Path

assert __debug__
f = Path(__file__).resolve().parent
v = f/'v4'
def digest(b):
    return hashlib.sha256(b).hexdigest()
def table(path):
    with path.open() as stream:
        return list(csv.DictReader(stream, delimiter='\t'))
def methods(path):
    return gzip.decompress(path.read_bytes()).decode().splitlines()

ref=(f/'android.txt').read_text().splitlines()
a=f/'android'
for key in 'boot build source verification live live-events restart restart-events cleanup'.split():
    data=gzip.decompress((a/'boot.txt.gz').read_bytes()) if key=='boot' else (a/(key+'.txt')).read_bytes()
    assert key+' '+digest(data) in ref
for name in ('ControlPeer31.kt','Owner31Test.kt'):
    assert name+' '+digest((f.parent/'d14/android'/name).read_bytes()) in ref
for key in ('live','restart'):
    assert 'OK (1 test)' in (a/(key+'.txt')).read_text()
assert 'IPC31 restart stopped stale=0' in (a/'restart-events.txt').read_text()
assert 'AVD directory absent' in (a/'cleanup.txt').read_text()
print('R1 API 34: 9 logs and 2 fixture hashes matched, Binder 1 + restart 1')

library=methods(f.parent/'closure/reg/methods.tsv.gz')
sample=methods(v/'target/methods.tsv.gz')
assert len(sample)==len(set(sample))==85 and set(sample)<=set(library)
assert digest('\n'.join(sorted(sample)).encode()) in (v/'target/identity.txt').read_text()
suites=table(v/'target/suites.tsv')
assert len(suites)==8 and sum(int(r['tests']) for r in suites)==85
for s in suites:
    assert all(s[k]=='0' for k in ['failures','errors','skipped'])
    assert sum(m.split('\t')[:2]==[s['module'],s['suite']] for m in sample)==int(s['tests'])
assert (v/'target/fence.txt').read_text().strip() in (v/'off/status.txt').read_text()
def outcomes(file):
    rows=list(map(json.loads,gzip.open(file)))
    index={r['case']:r for r in rows}
    assert len(index)==len(rows)==56
    for key in ('partialRace','partialRollback1','partialRollback2','cancelWaiter','nestedCommit2'):
        assert index[key]['counts']=='101'
    for key in ('longWriter','cancelSecond','session','regrant','stop','unknown'):
        assert index[key]['counts']=='000'
    assert not index['unknown']['web']
    return {k:(r['counts'],r['actions'],r['web'],r['effects'],r['mainSql']) for k,r in index.items()}
assert outcomes(v/'target/target.jsonl.gz')==outcomes(v/'off/rollback.jsonl.gz')
print('85/85 subset incl. WriterFence 3, R4 56 matched rollback on channels, actions, web, effects and Main SQL')

ui=table(v/'corrected.tsv')
assert len(ui)==len({r['ID'] for r in ui})==36
assert all(r['result']=='ok' and r['takeNoop']==r['replay']==r['newWork']=='0' for r in ui)
assert sum(int(r['takeReturn']) for r in ui)==20 and sum(int(r['ACK']) for r in ui)==16
assert {r['ID'] for r in table(v/'legacy.tsv') if r['result']=='FAIL'}=={
    'P3-full-false-claimed','P3-full-true-claimed'}
print('UI: legacy 34/36, corrected 36/36, takeReturn 20, ACK 16, takeNoop 0')
