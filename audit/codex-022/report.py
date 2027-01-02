"""Compare two Challenge22Test JUnit XML reports without retaining user inputs."""
import csv
import hashlib
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from statistics import median

dest = Path(__file__).parent
source = Path("app/src/test/resources/challenge22.tsv")
assert hashlib.sha256(source.read_bytes()).hexdigest() == (dest/"CH22.sha256").read_text().split()[0]
cases = list(csv.DictReader(source.open(),delimiter="\t"))

def rows(path):
    data = ET.parse(path).findtext("system-out","").splitlines()
    rows = [line.split("|")[1:] for line in data if line.startswith("CH22|")]
    assert len(rows) == len(cases) == 54
    return rows

def write(name, data):
    with (dest/name).open("w") as f:
        csv.writer(f, delimiter="\t", lineterminator="\n").writerows(data)

table = [["id","group","version","observed_frame","frame_match","states","attempt_flags","first_clock_ns","match"]]
completion = [["id","group","expected","baseline_states","candidate_states","baseline_complete","candidate_complete"]]
for case,b,a in zip(cases,rows(sys.argv[1]),rows(sys.argv[2])):
    group = case["eligible"]
    for version,row in [("base",b),("candidate",a)]:
        i,g,plan,state,attempt,first,match = row
        assert [i,g] == [case["id"],group]
        exact = plan == case["frame"]
        assert (match == "true") == (exact and (group == "D" or state == case["outcome"]))
        table.append([i,g,version,plan,int(exact),state,attempt,first,match])
    if group in ("E","R"):
        completion.append([i,g,case["outcome"],b[3],a[3],b[-1],a[-1]])
write("CH22-results.tsv",table)
write("task-completion.tsv",completion)
write("recovery.tsv",[r for r in completion if r[1] in ("group","R")])
for version in ("base","candidate"):
    sample = [r for r in table if r[2] == version]
    times = [int(r[7]) for r in sample if int(r[7]) >= 0]
    print(version,"frames",sum(r[4] for r in sample),"matched by group",
          {g:sum(r[-1]=="true" for r in sample if r[1]==g) for g in "ERHD"},
          "clock probes",len(times),"median ns",median(times))
