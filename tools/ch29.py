"""Extract public, synthetic observations only. A crashed/timeout fixture is not a pass."""
import csv,sys,re
from pathlib import Path
from xml.etree import ElementTree as ET
columns="id pass calls hits prep proposals tasks room_writes recovery_B obligations_B room_success ever_success event metric chat tts history summary projection early readable interrupted ms trace".split()
audit=Path("audit/codex-029")
def corpus():
    with (audit/"CH29_FROZEN.tsv").open() as f:
        return {r['id']:r for r in csv.DictReader(f,delimiter="\t")}
def export():
    expected=corpus()
    folder=Path("app/build/test-results/testDebugUnitTest")
    root=ET.parse(next(folder.glob("TEST-*.Challenge29Test.xml"))).getroot()
    cases={c.get("name").removeprefix("case_"):c for c in root.findall("testcase")}
    assert cases.keys()==expected.keys() and len(cases)==int(root.get("tests")) and root.get("skipped")=="0"
    lines=(root.findtext("system-out") or "").splitlines()
    rows={}
    for line in lines:
        if not line.startswith("CH29\t"): continue
        row=line.split("\t")[1:]
        assert len(row)==len(columns) and row[0] not in rows and row[0] in cases
        assert re.fullmatch(r"[A-Za-z0-9,:>_\t-]+",line)
        assert (row[1]=="true")== (cases[row[0]].find("failure") is None)
        rows[row[0]]=row
    assert rows.keys()==expected.keys(), "No measurement for "+str(sorted(expected.keys()-rows.keys()))
    print(*columns,sep="\t")
    for key in expected: print(*rows[key],sep="\t")
if __name__=="__main__": export()
