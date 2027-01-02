"""Independently compare CI suite counts with the historical inventory and the exact logged digest."""
from pathlib import Path
import csv,collections,gzip,hashlib,json,sys,re
assert __debug__
here=Path(__file__).resolve().parent
base=here.parents[1]/'closure/reg'
def digest(data):return hashlib.sha256(data).hexdigest()
def lint(name):
    return list(csv.reader((here/f'{name}-lint.tsv').open(),delimiter='\t'))
def issues(data):
    return collections.Counter(tuple(x[:3]) for x in data)
assert len(lint(86))==279
print('CI86 lint',dict(collections.Counter(x[1] for x in lint(86))))
for n in sys.argv[1:]:
    run,number,attempt,source,branch,*extra=(here/f'{n}.tsv').read_text().splitlines()[0].split('\t')
    assert n==number and attempt=='1' and branch=='codex/asu-takeover-001'
    meta=json.loads((here/f'{n}-status.json').read_text())
    assert meta['id']==int(run) and meta['run_attempt']==int(attempt) and meta['head_sha']==source
    assert meta['event']=='workflow_dispatch' and meta['head_branch']==branch
    print(n,source,meta['conclusion'])
    print('jobs',[(j['name'],j['conclusion']) for j in meta['jobs']])
    if not (here/f'{n}-summary.json').exists():
        assert meta['conclusion']!='success'
        continue
    summary=json.loads((here/f'{n}-summary.json').read_text())
    actual={(m,s['name']):tuple(s[k] for k in ('tests','failures','errors','skipped')) for m,suites in summary.items() for s in suites}
    assert len(actual)==sum(len(s) for s in summary.values())
    library=gzip.decompress((base/'methods.tsv.gz').read_bytes()).decode().splitlines()
    inventory=collections.Counter(tuple(x.split('\t')[:2]) for x in library)
    counts=[sum(t[i] for t in actual.values()) for i in range(4)]
    print('suites',len(actual),'counts',counts)
    log=(here/f'{n}-build.txt').read_text()
    # A failing emulator must not bypass identity checks on a successful build.
    jobs={j['name']:j['conclusion'] for j in meta['jobs']}
    if n=='89':
        assert meta['conclusion']=='failure' and jobs=={'restart (29)':'failure','restart (33)':'success','historical':'skipped','build':'success'}
        from reconcile import verify
        verify(here,meta)
    if jobs['build']=='success':
        assert len(library)==len(set(library))==3172
        assert actual=={k:(v,0,0,0) for k,v in inventory.items()}
        methodHash=digest('\n'.join(sorted(library)).encode())
        assert 'JUNIT identities 3172 '+methodHash in log
        print('identity matched',methodHash)
        assert 'JUNIT CI86 3161 7ec28a54074c26e0f52e832594915ab01376d1f1c0cfdba73cf61cbde79e43de WO31 11' in log
        for t in ('compileDebugAndroidTestKotlin','assembleDebug','compileReleaseKotlin','lintDebug'):
            assert ':app:'+t in log,t
        if n!='89':assert jobs=={'restart (29)':'success','restart (33)':'success','historical':'skipped','build':'success'}
        if n=='89':
            assert '0 errors, 279 warnings' in log and issues(lint(89))==issues(lint(86))
        for api,steps in [('33',['vision','navigation','board','restart','external','storage','reboot','strategy26']),('29',['navigation','upgrade','provider'])]:
            prefix='89-2' if n=='89' and api=='29' else n
            lines=(here/f'{prefix}-restart{api}.txt').read_text().splitlines()
            assert all('PASS '+k in lines for k in steps),api
    if (here/f'{n}-lint.tsv').exists():
        current=lint(n)
        print('CI lint',dict(collections.Counter(x[1] for x in current)),
            'added',dict(issues(current)-issues(lint(86))),'removed',dict(issues(lint(86))-issues(current)),
            'location differences',sum((collections.Counter(map(tuple,current))-collections.Counter(map(tuple,lint(86)))).values()))
