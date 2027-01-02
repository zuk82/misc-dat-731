"""Offline subset of the original Android attachment, without installers or executable setup."""
import re,hashlib,gzip
from pathlib import Path
f=Path(__file__).resolve().parent
p=f/'android'
h={line[68:]:line[:64] for line in (p/'input.sha256.txt').read_text().splitlines()}
assert __debug__ and len(h)==28
def check(name,path):
    data=gzip.decompress((p/"boot.txt.gz").read_bytes()) if name=="boot.log" else path.read_bytes()
    assert hashlib.sha256(data).hexdigest()==h[name],name
    return data.decode()
def log(k):return check(k+'.log',p/(k+'.txt'))
for k in ['boot','build','source','verification','live','live-events','restart','restart-events','cleanup','checks']:log(k)
for row in check('apk.sha256',p/'apk.sha256.txt').splitlines():assert row in log('verification')
assert 'BUILD SUCCESSFUL' in log('build')
assert 'boot_seconds=248 sys.boot_completed=1 pm=OK qemu=1 api=34 abi=x86_64 net=lo' in log('boot')
assert 'loopback TCP OK, no external interface' in log('boot') and 'Network is unreachable' in log('boot')
assert 'AVD directory absent' in log('cleanup') and log('verification').count('Verified using v2 scheme (APK Signature Scheme v2): true')==2
for fixture in ['ControlPeer31.kt','Owner31Test.kt']:
    assert hashlib.sha256((f.parent/'d14/android'/fixture).read_bytes()).hexdigest() in log('source')
for key in ['live','restart']:
    assert 'OK (1 test)' in log(key) and 'INSTRUMENTATION_CODE: -1' in log(key)
    assert 'com.example.asu.Owner31Test' in log(key)
assert re.findall('IPC31 code=(.+)',log('live-events'))==[str(c)+' owner=3371 peer=3401' for c in (31,32,34)]
assert re.search(r'3501\s+\d+ I System.out: IPC31 restart stopped stale=0',log('restart-events'))
for n in [3371,3401,3501]:assert 'am_proc_start: [0,'+str(n)+',10141,com.example.asu.qxpdjj' in log('restart-events')
assert re.search(r'START live.*force-stop com.example.asu.qxpdjj exit=0.*START restart.*D11 done, same Android boot',log('boot'),re.S)
print('R1 subset PASS, API34, IPC live 1/1, restart 1/1. No CAS-ACK kill.')
