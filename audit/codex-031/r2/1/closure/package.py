"""Reproducible engineering archives. Invoke from a clean checkpoint checkout."""
import hashlib,io,os,re,subprocess,sys,zipfile
from pathlib import Path
sys.path.insert(0,'..')
from scan import scan
prefix='ASU-WO031-R2-1-CLOSURE-'
base='a347e25f32d6a17b643895ec507290a81b6e79d3'
candidate='a6ebe6af97e84f6e265d06412dc97f158c2348e4'
root=Path(__file__).resolve().parents[5]
def git(*args):
    return subprocess.check_output(['git',*args],cwd=root)
def digest(data):
    return hashlib.sha256(data).hexdigest()
def manifest(files):
    return ''.join(digest(data)+'  '+name+'\n' for name,data in sorted(files.items())).encode()
def inspect(files):
    scan(files.items())
    for name,data in files.items():
        assert not re.search(r'(?i)(^|/)(private\.zip|.*\.(keystore|db|sqlite|apk|jks|p12|pem|key))$',name),name
        stream=io.BytesIO(data)
        if zipfile.is_zipfile(stream):
            with zipfile.ZipFile(stream) as z:
                assert len(set(z.namelist()))==len(z.namelist()) and z.testzip() is None
                inspect({k:z.read(k) for k in z.namelist()})
        else:
            data.decode()
            assert not re.search(rb'(?i)([?&](sig|access_token|x-amz-signature)=|authorization:\s*bearer\s+\S+|https?://[^/\s]+:[^/\s]+@)',data),name
def pack(kind,files):
    files['CONTENTS.sha256']=manifest(files)
    inspect(files)
    name=prefix+kind+'.zip'
    with zipfile.ZipFile(dest/name,'w') as z:
        for k,v in sorted(files.items()):
            info=zipfile.ZipInfo(k,(2020,1,1,0,0,0))
            info.external_attr=0o100644<<16
            z.writestr(info,v,compress_type=zipfile.ZIP_DEFLATED,compresslevel=9)
    with zipfile.ZipFile(dest/name) as z:
        assert files=={k:z.read(k) for k in z.namelist()}
    return name
if __name__=='__main__':
    dest=Path(sys.argv[1]).resolve()
    dest.mkdir(parents=True,exist_ok=True)
    assert __debug__
    subprocess.run(['sha256sum','--quiet','-c','SHA256SUMS.txt'],check=True)
    rel='audit/codex-031/r2/1/closure/'
    files={str(p):p.read_bytes() for p in Path('.').iterdir() if p.is_file()}
    evidence=pack('EVIDENCE',files.copy())
    executor={rel+k:v for k,v in files.items()}
    executor['Closure.patch']=git('diff','--binary',base,candidate,'--','app/src','tools/ci-summary.py')
    executor['RESTORE.md']=('Gunakan git clone https://github.com/zuk82/misc-dat-731.git lalu git checkout --detach '+candidate+
        '. Salin direktori audit dari arsip ini ke checkout terisolasi tersebut. Dari direktori closure jalankan python3 -B verify_closure.py. Closure.patch hanya untuk pembandingan dari CP59. Jangan terapkan lagi pada kandidat.\n').encode()
    runner=pack('EXECUTOR',executor)
    assets={k:(dest/k).read_bytes() for k in (evidence,runner)}
    for short in ('OWNER.md','ENGINEERING.md','ACCEPTANCE.tsv','DELIVERY.md'):
        name=prefix+short
        if name in files:
            assets[name]=files[name]
            (dest/name).write_bytes(files[name])
    inspect(assets)
    (dest/(prefix+'SHA256SUMS.txt')).write_bytes(manifest(assets))
    print('Verified',len(assets),'assets')
