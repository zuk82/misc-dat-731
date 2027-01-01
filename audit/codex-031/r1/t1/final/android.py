"""Read hashes and evidence only. Never execute files from the attachment."""
from pathlib import Path
import sys,tarfile,hashlib,subprocess,re
assert __debug__
def sha(data):return hashlib.sha256(data).hexdigest()
def git(*args):return subprocess.check_output(['git',*args])
f=Path(__file__).resolve().parent
base='4690d9d31e258899bb0ea80e9c436b7df784b00b'
c='5deb91bc71b66ff6056097655e0f70b7eaa7f4f3'
a=Path(sys.argv[1])
assert sha(a.read_bytes())=='52dced9507668b5c9cbf1a6caeb88b36afa0d199e86e3f8cb489ce2757fd5b39'
data={}
with tarfile.open(a) as t:
    for e in t:
        if e.isdir():continue
        assert e.isfile() and e.name.startswith('ASU-ENV-ANDROID-01-R1-EXECUTOR/') and '..' not in e.name.split('/')
        k=e.name.split('/',1)[1]
        assert k not in data
        data[k]=t.extractfile(e).read()
def log(name):return data[name+'.log'].decode()
manifest=data.pop('SHA256SUMS')
checks={s[68:]:s[:64] for s in manifest.decode().splitlines()}
assert checks=={k:sha(v) for k,v in data.items()}
print('R1',sha(a.read_bytes()),'internal',len(checks),'PASS')
src=log('source')
assert base in src and c in src
for path in 'app/build.gradle.kts app/src/androidTest app/src/debug app/src/main audit/codex-030/r4 build.gradle.kts discovery gradle settings.gradle.kts tools'.split():
    line=git('ls-tree',c,path).decode().strip()
    assert line and src.count(line)==2 and git('ls-tree',base,path)==git('ls-tree',c,path)
for name in ('ControlPeer31.kt','Owner31Test.kt'):
    digest=sha((f.parent/'d14/android'/name).read_bytes())
    assert digest in src
    print(name,digest)
manifest=git('show',base+':app/src/debug/AndroidManifest.xml').replace(b'<application>',b'<application>\n        <service android:name=".ControlPeer31" android:exported="false" android:process=":lease_fixture" />')
assert sha(manifest) in src
print('debug manifest',sha(manifest))
for name in ['boot','build','source','verification','live','live-events','restart','restart-events','cleanup']:
    print(name,checks[name+'.log'])
assert 'BUILD SUCCESSFUL' in log('build')
assert log('verification').count("Verified using v2 scheme (APK Signature Scheme v2): true")==2
for line in data['apk.sha256'].decode().splitlines():assert line[:64] in log('verification')
for phase in ('live','restart'):
    assert 'OK (1 test)' in log(phase) and 'INSTRUMENTATION_CODE: -1' in log(phase)
    assert 'com.example.asu.Owner31Test' in log(phase)
b=log('boot')
markers=['loopback TCP OK, no external interface','Network is unreachable','boot_seconds=248 sys.boot_completed=1 pm=OK qemu=1 api=34 abi=x86_64 net=lo','no prior packages','START live','OK (1 test)','force-stop com.example.asu.qxpdjj exit=0','START restart','OK (1 test)','D11 done, same Android boot']
i=0
for m in markers:
    i=b.index(m,i)+len(m)
    print(m)
for phase,pids in [('live',[3371,3401]),('restart',[3501])]:
    s=log(phase+'-events')
    for pid in pids:
        assert 'am_proc_start: [0,'+str(pid)+',10141,com.example.asu.qxpdjj' in s
    codes=re.findall(r'IPC31 .*',s)
    if phase=='live':assert codes==['IPC31 code='+str(n)+' owner=3371 peer=3401' for n in [31,32,34]]
    else:assert codes[-1]=='IPC31 restart stopped stale=0' and '3501' in s
    print(phase,pids,'uid=10141',codes)
assert 'AVD directory absent' in log('cleanup')
print('cleanup verified, emulator_exit=137 after tests' if 'emulator_exit=137' in b else 'cleanup verified')
