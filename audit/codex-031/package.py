"""Build or check the sanitized evidence archive from a Git checkpoint."""
import hashlib
import subprocess
import sys
from pathlib import Path, PurePosixPath
from zipfile import ZIP_DEFLATED, ZipFile

def digest(data):
    return hashlib.sha256(data).hexdigest()

def git(*args):
    return subprocess.check_output(["git", *args])

def approved(name):
    path = PurePosixPath(name)
    assert not path.is_absolute() and ".." not in path.parts and "\\" not in name
    assert all(not part.startswith(".") for part in path.parts)
    assert name == "audit/codex-030/r4/RunR4.java" or path.suffix in (".py", ".md", ".txt", ".kt", ".tsv", ".json", ".jsonl",
                           ".sh", ".sha256", ".gz", ".patch", ".gradle"), name
    assert path.as_posix() == name

def files(ref):
    r = "audit/codex-030/r4/"
    test = "app/src/test/kotlin/com/example/asu/chat/"
    sources = ["audit/codex-031",test+"Challenge31Test.kt", test+"Conversation31Test.kt",
               "app/src/test/resources/challenge31.jsonl", "tools/ci-summary.py",
               "tools/ci-native-runtime.gradle","tools/ci-native-runtime.sh",
               "audit/codex-030/r3/d1-classpath.gradle"]
    sources += [r+x for x in ("score.py","PLAN.tsv","traces.py","RunR4.java","setup.sh",
        "local.sh","local.gradle","run.sh","build-local.py","check-apk.sh","lint.tsv",
        "methods.tsv.gz","ci-final/build.txt","ci-final/lint-delta.tsv")]
    names = git("ls-tree","-r","--name-only",ref,"--",*sources).decode().splitlines()
    data = {name:git("show",ref+":"+name) for name in names}
    data["CHECKPOINT.txt"] = (ref+"  codex/asu-takeover-001\n").encode()
    assert "audit/codex-031/ASU-WO031-Engineering.md" in data
    for name in data:
        approved(name)
    data["SHA256SUMS.txt"] = "".join(digest(data[n])+"  "+n+"\n" for n in sorted(data)).encode()
    return data

mode, path = sys.argv[1:]
assert mode in ("build", "verify")
if mode=="build":
    payload = files(git("rev-parse","HEAD").decode().strip())
    with ZipFile(path,"x",ZIP_DEFLATED) as z:
        for name,body in payload.items():
            z.writestr(name,body)
with ZipFile(path) as z:
    names = z.namelist()
    assert len(names)==len(set(names)) and z.testzip() is None
    ref = z.read("CHECKPOINT.txt").decode().split()[0]
    assert len(ref)==40 and all(c in "0123456789abcdef" for c in ref)
    expected = files(ref)
    assert set(names)==set(expected)
    for name in names:
        approved(name)
        assert z.read(name)==expected[name],name
    print("CRC, unique paths, SHA-256 manifest and Git contents OK",ref,len(names),"files")
    print(digest(Path(path).read_bytes()),path)
