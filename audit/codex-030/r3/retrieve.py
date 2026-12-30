"""Read an already completed run. This script cannot trigger a workflow."""
from pathlib import Path
import sys, subprocess as sp, hashlib, json, re, zipfile, shutil
repo='zuk82/misc-dat-731'
run, sha, out=sys.argv[1:]
out=Path(out).resolve()
out.mkdir(exist_ok=True,parents=True)
a=Path(__file__).resolve().parent
def get(endpoint,dest=None):
    args=['gh','api',f'repos/{repo}/actions/'+endpoint]
    if dest is None:
        return json.loads(sp.check_output(args))
    if not dest.exists():
        part=dest.with_suffix('.part')
        with open(part,'wb') as fp: sp.run(args,stdout=fp,check=True)
        part.rename(dest)
def write(name,d):
    (a/name).write_text(json.dumps(d,indent=2)+'\n')
def subset(data,keys):
    return {k:data[k] for k in keys.split()}
meta=get('runs/'+run)
assert meta['head_sha']==sha and meta['head_branch']=='codex/asu-takeover-001' and meta['event']=='workflow_dispatch'
assert meta['status']=='completed' and meta['conclusion']=='success'
manifest=subset(meta,'id run_number run_attempt head_sha head_branch event conclusion html_url created_at updated_at')
jobs=get('runs/'+run+'/jobs')['jobs']
manifest['jobs']=[]
labels={'build':'build','restart (29)':'api29','restart (33)':'api33'}
for job in jobs:
    j=subset(job,'name id html_url started_at completed_at conclusion')
    j['steps']=[dict(name=s['name'],conclusion=s['conclusion']) for s in job['steps']]
    manifest['jobs'].append(j)
assert {job['name'] for job in jobs if job['conclusion']=='success'}==set(labels)
write('ci-manifest.json',manifest)
artifacts=get('runs/'+run+'/artifacts')['artifacts']
assert {item['name'] for item in artifacts}=={'test-summary','lint-index','device-proof-29','device-proof-33','ch24-candidate','misc-dat-731-debug-apk'}
verified=[]
for item in artifacts:
    z=out/(str(item['id'])+'.zip')
    get("artifacts/"+str(item['id'])+"/zip",z)
    assert z.stat().st_size==item['size_in_bytes']
    assert item['digest']=='sha256:'+hashlib.sha256(z.read_bytes()).hexdigest()
    r=subset(item,'id name digest size_in_bytes expires_at')
    with zipfile.ZipFile(z) as ar:
        assert ar.testzip() is None
        r['crc_sha256']='PASS'
        r['entries']=len(ar.namelist())
        if r['name']=='misc-dat-731-debug-apk':
            apk=ar.read('app-debug.apk')
            r['apk_sha256']=hashlib.sha256(apk).hexdigest()
            r['apk_bytes']=len(apk)
            (out/'asu-wo030-r3-ci-debug.apk').write_bytes(apk)
        if r['name']=='test-summary': (a/'ci-suites.json').write_bytes(ar.read('test-summary.json'))
        if r['name']=='lint-index': (a/'ci-lint.tsv').write_bytes(ar.read('lint-index.tsv'))
    verified.append(r)
    print('OK',item['name'],flush=True)
write('ci-verified.json',verified)
for j in jobs:
    if j['name'] not in labels: continue
    kind=labels[j['name']]
    path=out/(kind+'.txt')
    get('jobs/'+str(j['id'])+'/logs',path)
    safe=[]
    for text in path.read_text(errors='replace').splitlines():
        s=re.sub(r'^\S+Z\s+','',text).strip()
        if re.match(r'^(?:BUILD SUCCESSFUL|> Task :app:(?:assembleDebug(?:AndroidTest)?|compileReleaseKotlin|compileDebugAndroidTestKotlin|lintDebug)\b|OK \(\d+ tests?\)|PASS |CH\d+|JUNIT |SUP\d+ |Verified using v2|Signer #1 certificate SHA-256 digest:|[a-f0-9]{64}  app/build/outputs/apk/debug/app-debug.apk|APK bytes |\d+ errors?, \d+ warnings?)',s):
            safe.append(re.sub(r'pid=\d+','pid=redacted',s))
    assert safe,kind
    (a/('ci-'+kind+'.txt')).write_text('\n'.join(safe)+'\n')
# Validate the exact byte inventory, including the four interruptions from the device ZIP.
with (a/'ci-files.tsv').open('w') as inv:
    print('artifact_id','name','bytes','crc32','sha256',sep='\t',file=inv)
    for item in sorted(verified,key=lambda i:i['id']):
        with zipfile.ZipFile(out/(str(item['id'])+'.zip')) as ar:
            assert len(set(ar.namelist()))==len(ar.namelist())
            for info in ar.infolist():
                print(item['id'],info.filename,info.file_size,format(info.CRC,'08x'),hashlib.sha256(ar.read(info)).hexdigest(),sep='\t',file=inv)
            if item['name']=='device-proof-29':
                assert 'termux.apk: OK' in (out/'api29.txt').read_text()
                proof=''.join(ar.read(n).decode() for n in ['h09-interrupt.txt','h09.txt'])
                assert all(line.startswith('PASS H09') and line in (a/'ci-api29.txt').read_text() for line in proof.splitlines())
                assert proof.count('restart RESULT_UNKNOWN, no replay')==4
                (a/'ci-h09.txt').write_text('termux.apk: OK\n'+proof)
