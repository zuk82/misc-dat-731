"""Make or verify the sanitized T1 handoff at a specific Git commit."""
import gzip,hashlib,subprocess,sys,re
from pathlib import Path, PurePosixPath
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED
assert __debug__
a='audit/codex-031/'
r='audit/codex-030/r4/'
l=a+'r1/t1/final/'
def git(*args):
    return subprocess.check_output(['git',*args])
def digest(data):return hashlib.sha256(data).hexdigest()
def payload(ref):
    assert re.fullmatch('[0-9a-f]{40}',ref)
    inputs=[a, 'app/src/test/resources/challenge31.jsonl','audit/codex-030/r3/d1-classpath.gradle',
            'audit/codex-030/r3/oracle.py','audit/codex-030/r2/oracle.py']
    inputs+=['tools/'+x for x in 'ci-summary.py ci-native-runtime.gradle ci-native-runtime.sh lint-index.py semantic17.py ch24-report.py ch28.py ch29.py ch30.py'.split()]
    inputs+=[r+x for x in 'score.py PLAN.tsv methods.tsv.gz traces.py local.sh local.gradle run.sh RunR4.java build-local.py check-apk.sh setup.sh lint.tsv'.split()]
    files=git('ls-tree','-r','--name-only',ref,'--',*inputs).decode().splitlines()
    result={}
    for name in files:
        if name.startswith(a+'r1/blind/'):continue
        p=PurePosixPath(name)
        assert not p.is_absolute() and '..' not in p.parts and 'blind' not in p.parts and '\\' not in name
        assert p.suffix in '.md .py .txt .tsv .gz .json .jsonl .java .kt .patch .sha256 .sh .gradle .inc .source .exit'.split() or p.name in ('source','resumed-source'),name
        data=git('show',ref+':'+name)
        raw=gzip.decompress(data) if name.endswith('.gz') else data
        assert not re.search(rb'-----BEGIN [A-Z ]*PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{35,}|github_pat_[A-Za-z0-9_]{50,}|AIza[0-9A-Za-z_-]{35}',raw),name
        assert b'\0' not in raw,name
        if name.startswith(l):
            assert not re.search(rb'(?:[?&]sig=|x-amz-signature[=]|Authorization: Bearer [A-Za-z0-9._-]{20,})',raw,re.I),name
        result[name]=data
    result['CHECKPOINT.txt']=(ref+'  codex/asu-takeover-001\n'+l+'ASU-WO031-R1-T1-FINAL-Engineering.md\n'+'sha256sum -c SHA256SUMS.txt\nbash '+l+'verify.sh\n').encode()
    result['SHA256SUMS.txt']=''.join(digest(result[k])+'  '+k+'\n' for k in sorted(result)).encode()
    return result
mode,path=sys.argv[1:]
assert mode in ('build','verify')
if mode=='build':
    ref=git('rev-parse','HEAD').decode().strip()
    body=payload(ref)
    assert l+'EVIDENCE_INDEX.tsv' in body and l+'verify.sh' in body and l+'ACCEPTANCE_MATRIX.tsv' in body
    with ZipFile(path,'x') as z:
        for k in sorted(body):
            z.writestr(ZipInfo(k),body[k],compress_type=ZIP_DEFLATED,compresslevel=6)
with ZipFile(path) as z:
    ref=z.read('CHECKPOINT.txt').decode().split()[0]
    body=payload(ref)
    assert z.testzip() is None and sorted(z.namelist())==sorted(body)
    for k,v in body.items():assert z.read(k)==v,k
    print(ref,len(body),'files, CRC, manifest, Git and unique paths OK')
    print(digest(Path(path).read_bytes()),path)
