"""From checkout root: python3 -B audit/codex-030/verify30.py. No Android runtime needed."""
from pathlib import Path
import csv, hashlib, json, subprocess, sys
from collections import Counter
sys.path.insert(0, "tools")
from ch30 import assess, cases

A = Path("audit/codex-030")
def git(*args):
    return subprocess.check_output(["git", *args])
def check_manifest(name, rev=None):
    for line in (A/name).read_text().splitlines():
        sha, path = line.split("  ", 1)
        data = git("show", rev+":"+path) if rev else Path(path).read_bytes()
        assert hashlib.sha256(data).hexdigest() == sha, path
def rows(name):
    return list(csv.DictReader((A/name).read_text().splitlines(), delimiter="\t"))
def traces(name):
    return [json.loads(line) for line in (A/name).read_text().splitlines()]
def by_id(items):
    index = {r["id"]:r for r in items}
    assert len(index) == len(items)
    return index

assert __debug__, "Run without -O"
check_manifest("FREEZE.sha256","33197b0")
check_manifest("INSTRUMENT.sha256")
check_manifest("PAIRED.sha256")
assert git("show","33197b0:audit/codex-030/FREEZE.sha256") == (A/"FREEZE.sha256").read_bytes()
for start,end in [("0068268","dfd6605"),("0068268","42f9475"),("364aab1","35d5717"),("3fff2f9","HEAD")]:
    assert not git("diff","--name-only",start,end,"--","app/src/main","discovery/src/main",".github")
assert git("diff","--name-only","364aab1","3fff2f9","--","app/src/main").decode().splitlines() == ["app/src/main/kotlin/com/example/asu/chat/Countdown.kt"]
print("Freeze, final instrument, paired traces and production ancestry OK")
spec = by_id(cases)
assert Counter(k[0] for k in spec)==dict(C=8,S=6,X=4)
pairs = by_id(rows("PAIRS.tsv"))
assert spec.keys()==pairs.keys()
assert Counter(r["delta"] for r in pairs.values())=={"membaik":12,"tetap":6}
for version in ["baseline","candidate"]:
    data = by_id(traces(version+"-dev.jsonl")+traces(version+"-reserved.jsonl"))
    assert data.keys()==spec.keys()
    for k,r in data.items():
        errors,delivery,wins = assess(spec[k],r)
        col = "base_failures" if version=="baseline" else "candidate_failures"
        assert (",".join(errors) or "-")==pairs[k][col], (version,k,errors)
        if version=="candidate":
            assert not errors
            if k in ["X2","X3","X4"]: assert wins==0 and r["direct"]=="RESULT_UNKNOWN"
            if k in ["S3","S6"]: assert len(delivery)==1 and not r["claims"]
    first = by_id(traces("first-"+version+"-reserved.jsonl"))["S4"]
    assert "technical" in assess(spec["S4"],first)[0] and not first["calls"]
    print(version, "18 paired, first S4 NOT_VERIFIED, variant measured")
for rev,expected in [("WO29",(791,209,6,5)),("WO30",(1039,221,3,0))]:
    cost = by_id([r for r in rows("COST.tsv") if r["revision"]==rev])
    sql = by_id([r for r in rows("SQL.tsv") if r["revision"]==rev])
    assert cost.keys()==sql.keys()==spec.keys()
    def total(*fields):
        return sum(int(row[f]) for f in fields for row in cost.values())
    actual=(total("SELECT"),total("INSERT","UPDATE","DELETE"),total("proposal"),total("summary"))
    assert actual==expected,actual
    assert max(int(r["maxSourcePerTxn"]) for r in sql.values())<=1
    print(rev, "SELECT, writes, proposals, summaries", actual)
for path in ["base-codec.txt","CONTROLS.txt"]:
    assert (A/path).read_text().count("CODEC30|cross|")==4
assert len(traces("rollback.jsonl"))==6
print("Both decoders and selective rollback traces present")
final = by_id(traces("CH30-final.jsonl"))
assert final.keys()==spec.keys()
assert sum(row["select"] for row in final.values())==1039
for k,r in final.items():
    assert not assess(spec[k],r)[0], k
    for field in ("calls","hits","claims","metric","history","projection","terminal","events","direct","resume","leak"):
        assert r[field]==data[k][field], (k,field)
assert [k for k in final if data[k]["chat"]!=final[k]["chat"]]==["C6"]
assert "ditahan" in " ".join(final["C6"]["chat"])
print("Final CH30 18/18, only C6 reply changed, SELECT",sum(row["select"] for row in final.values()))
goals={r["id"] for r in rows("../codex-029/CH29_FROZEN.tsv") if r["outcome"]=="complete"}
ch29=by_id(rows("local-CH29.tsv"))
assert len(goals)==14 and len(ch29)==27
assert all(r["pass"]=="true" and bool(int(r["ever_success"]))==(k in goals) for k,r in ch29.items())
assert all(r["outcome"]=="PASS" for r in rows("control-tests.tsv"))
print("CH29 all 14 complete, 0/13 incorrect successes")
def counts(file):
    modules=json.loads((A/file).read_text())
    flat={(m,s["name"]):s["tests"] for m,v in modules.items() for s in v}
    assert len(flat)==sum(map(len,modules.values()))
    assert not any(s[k] for v in modules.values() for s in v for k in ["errors","failures","skipped"])
    return flat
base=counts("../codex-029/ci-suites.json")
local=counts("local-suites.json")
assert base.items()<=local.items() and sum(base.values())==3033 and sum(local.values())==3062
assert counts("ci-suites.json")==local
for file in ("local-tests.txt","ci-build.txt"):
    log=(A/file).read_text()
    for marker in ["CH23 matched 60","CH29 internal 27/27","CH30 internal 18/18",
                   "JUNIT CI82 3033 800706dd4f28223ee20fb2e0202ff6d1187a9d16b456c3105be063a0a61c4f48",
                   "JUNIT identities 3062 bc9035397c5481c9b701ae95939485ff2e1a0b9994e2d0eacd3c544040af5eaa"]:
        assert marker in log, (file,marker)
manifest=json.loads((A/"ci-manifest.json").read_text())
assert manifest["conclusion"]=="success"
assert {job["name"] for job in manifest["jobs"] if job["conclusion"]=="success"}=={"build","restart (29)","restart (33)"}
for path,tree in manifest["source_trees"].items():
    assert git("rev-parse","HEAD:"+path).decode().strip()==tree
    assert git("rev-parse",manifest["head_sha"]+":"+path).decode().strip()==tree
assert (A/"ci-api29.txt").read_text().count("restart RESULT_UNKNOWN, no replay")==4
assert "PASS reboot" in (A/"ci-api33.txt").read_text()
criteria=by_id(rows("ACCEPTANCE_030.tsv"))
matrix=by_id(rows("ACCEPTANCE_MATRIX.tsv"))
assert len(criteria)==13 and criteria.keys()==matrix.keys()
for k,r in matrix.items():
    assert r["prioritas"]==criteria[k]["prioritas"] and r["kriteria"]==criteria[k]["kriteria"]
    assert all((A/p).stat().st_size for p in r["bukti_relatif"].split())
print("Local and CI suites, identity digests, tested trees and evidence links OK")
print("Recorded verdicts",Counter(r["status"] for r in matrix.values()))
