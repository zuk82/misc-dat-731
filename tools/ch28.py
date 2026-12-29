"""Export only anonymous counters. Require a complete paired observation."""
from pathlib import Path
import xml.etree.ElementTree as ET

def export():
    folder = Path("audit/codex-028")
    keys = [line.split("\t")[0] for line in (folder/"CH28_FROZEN.tsv").read_text().splitlines()[1:]]
    report, = Path("app/build/test-results/testDebugUnitTest").glob("TEST-*.Challenge28Test.xml")
    root = ET.parse(report).getroot()
    rows = [line.split("\t")[1:] for line in root.findtext("system-out").splitlines() if line.startswith("CH28\t")]
    assert sorted(keys)==sorted(r[0] for r in rows) and len(keys)==27
    assert len(root.findall("testcase"))==len(keys)
    assert all(len(r)==13 and all(x.isdigit() or x in ("true","false") for x in r[1:]) for r in rows)
    print("id\tpass\trequests\tbytes\tsuccessors\tattempts\teffects\thits\tinspections\tcomplete\troom_writes\tpeak_checkpoint_B\tms")
    for row in sorted(rows):
        print("\t".join(row))

if __name__=="__main__":
    export()
