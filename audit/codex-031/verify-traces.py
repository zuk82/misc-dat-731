"""Verify frozen oracle, Git lineage and independently checked recordings. Run from repository root."""
import gzip
import hashlib
import json
import subprocess
import sys
from pathlib import Path

import check

root = Path(__file__).parent
archive = root / "traces"


def git(ref):
    return subprocess.check_output(["git", "rev-parse", ref], text=True).strip()


def sha(data):
    return hashlib.sha256(data).hexdigest()


def verify(name):
    meta = json.loads((archive / (name+".json")).read_text())
    path = archive / (name+".jsonl.gz")
    raw = gzip.decompress(path.read_bytes())
    assert sha(path.read_bytes()) == meta["gzip"] and sha(raw) == meta["raw"]
    ref = meta["revision"]
    assert git(ref+":app/src/main") == meta["production"]
    assert meta["instrument"] == git("8484b1f")
    assert meta["build"].startswith("BUILD SUCCESSFUL")
    if name.startswith(("base-", "first-")):
        assert ref == git("edcd4fc" if name.startswith("base-") else "fd73fa0")
    else:
        assert ref == git({"post":"4ba5f85", "final":"2831849"}[name])
        assert git(ref+":app/src/test") == meta["tests"]
        assert meta["exit"] == 0 and not meta["check_failures"]
    expected = {k for k,v in check.oracle.items() if "-" not in name or
                (v["group"] == "reserve") == name.endswith("-reserve")}
    rows = check.read(path)
    assert len(expected) == len(rows) == meta["count"] and {t["id"] for t in rows} == expected
    for row in rows:
        x = check.oracle[row["id"]]
        turns = [x["input"]]
        if x["change"] == "intervene":
            turns.append("Hitung 21 tambah 4")
        if x["answer"]:
            turns.append(x["answer"])
        assert [e[2] for e in row["events"] if e[1] == "turn"] == turns
        assert row["events"][-1][1] == "settled"
    proc = subprocess.run([sys.executable, "-B", str(root/"check.py"), str(path)],
                          text=True, capture_output=True)
    results = [json.loads(line) for line in proc.stdout.splitlines()]
    assert len(results) == len(expected) and 'Traceback' not in proc.stderr, proc.stderr
    assert sum(r["turns"] for r in results) == meta["turns"]
    failures = [r["id"] for r in results if r["errors"]]
    assert proc.returncode == int(bool(failures)) and failures == meta["check_failures"]
    print(name, ref, meta["turns"], "turns, exit", proc.returncode, proc.stderr.strip())


assert len(check.oracle) == 69
for manifest, digest in [("FREEZE", "728ceab9aa5dd0f0e8a1ec31b315b8dd5dbbeda8f8f30fa22b59d7b78da99adb"),
                         ("INSTRUMENT", "a0b4dec23ec35d4cc631c8d3a1a3390a0f6e411bdaa41befb28d74580a032824")]:
    path = root / (manifest+".sha256")
    assert sha(path.read_bytes()) == digest
    subprocess.run(["sha256sum", "-c", str(path)], check=True)
required = {"base-dev","base-reserve","first-dev","first-reserve","post","final"}
assert {p.stem for p in archive.glob("*.json")} == required
for name in sorted(required):
    verify(name)
