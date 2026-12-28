"""Export only numeric measurements, controlled enums and boolean contract decisions."""
import csv
import hashlib
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
import re

stage = sys.argv[1]
assert stage in ("baseline", "checkpoint", "candidate")
fixture = Path("app/src/test/resources/challenge24.tsv").read_bytes()
assert hashlib.sha256(fixture).hexdigest() == "e7ba04086ec79210d92ca16460d6f9c85548123e8228d08df9666834ae3f5375"
assert hashlib.sha256(Path("audit/codex-024/protocol.md").read_bytes()).hexdigest() == "2e7bef3328005fc4c8f91b26aec53bc50b15679d2e680da53571cdc24d26e890"
gold = list(csv.DictReader(fixture.decode().splitlines(), delimiter="\t"))
root = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge24Test.xml").getroot()
rows = [s.split("|")[1:] for s in root.findtext("system-out", "").splitlines() if s.startswith("CH24|")]
assert len(rows) == len(gold) == 48
misses = []
for r, g in zip(rows, gold):
    assert len(r) == 16 and r[:2] == [g["id"], g["kind"]]
    assert all(r[i] in ("true", "false") for i in (2,3,4,5,9,13,14))
    assert all(r[i].isdigit() for i in (7,8,11,12,15))
    assert re.fullmatch(r"[-GgQq]+",r[6]) and re.fullmatch(r"[-A-Za-z0-9,:@_/]+",r[10])
    if r[4] != "true":
        misses.append(r[0])
    if stage == "candidate":
        assert r[2] == r[5] == r[13] == "true" and r[14] == "false"
        assert r[6] == g["providers"] and r[10:13] == [g[k] for k in ("trace","volume","minutes")]
        if g["kind"] == "private" or g["id"] == "D11":
            assert r[7:10] == ["0","0","false"]
assert {t.get("name") for t in root.findall("testcase")} == {"contracts","mutationGuards"}
assert root.get("errors") == root.get("skipped") == "0"
failed = root.findall("testcase/failure")
if stage == "candidate":
    assert not misses and not failed
else:
    # Historical versions deliberately fail the unchanged final assertion.
    assert misses and len(failed) == 1 and "CH24 misses [" + ", ".join(misses) + "]" in failed[0].get("message")
    if stage == "checkpoint":
        assert misses == ["H15","H16","H17","H18"]
print("CH24", stage, 48-len(misses), "of 48")
with open(stage+".tsv","w") as f:
    print("stage id kind understood planned pass authority providers history memory marker trace volume minutes output launched ns".replace(" ","\t"),file=f)
    for r in rows:
        print(stage, *r, sep="\t", file=f)

if stage == "candidate":
    data = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Adaptive24Test.xml")
    turns = [x for x in data.findtext("system-out", "").splitlines() if x.startswith("AD24|")]
    assert all(re.fullmatch(r"AD24[|](29|33)[|][A-Z_0-9,=|]+", line) and line.count("|")==5 for line in turns)
    assert all(sum(x.startswith("AD24|"+api+"|") for x in turns) == 22 for api in ("29","33"))
    Path("adaptive.tsv").write_text("api\toperations\ttrace\tprobes\tstates\n"+"".join(
        x[5:].replace("|","\t")+"\n" for x in turns))
