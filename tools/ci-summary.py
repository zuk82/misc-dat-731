"""Export suite counts only. Never publish stdout, stack traces or device data."""
from pathlib import Path
import xml.etree.ElementTree as ET
import json

report = {}
for module in ("app", "discovery"):
    suites = []
    for path in sorted(Path(module, "build/test-results/testDebugUnitTest").glob("TEST-*.xml")):
        root = ET.parse(path).getroot()
        counts = {key: int(root.get(key)) for key in ("tests", "failures", "errors", "skipped")}
        suites.append(dict(name=root.get("name"), **counts))
    report[module] = suites
    print(module, len(suites), "suites", sum(x["tests"] for x in suites), "cases")
Path("test-summary.json").write_text(json.dumps(report, indent=2))
if not all(any(s["tests"] for s in suites) for suites in report.values()):
    raise SystemExit("Missing test results")

# Cross-check suite counters against individual test cases, without logging payloads.
for module, suites in report.items():
    totals = {k: sum(s[k] for s in suites) for k in ("tests", "failures", "errors", "skipped")}
    actual = dict.fromkeys(totals, 0)
    for path in Path(module, "build/test-results/testDebugUnitTest").glob("TEST-*.xml"):
        for case in ET.parse(path).getroot().findall("testcase"):
            actual["tests"] += 1
            for k in ("failure", "error", "skipped"):
                if case.find(k) is not None:
                    actual["skipped" if k == "skipped" else k + "s"] += 1
    print("JUNIT", module, json.dumps(actual, sort_keys=True))
    if totals != actual or any(actual[k] for k in ("failures", "errors", "skipped")):
        raise SystemExit("JUnit verification failed in " + module)

# Publish only aggregate semantic and safety counts. No prompts, responses or app data.
challenge = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.ChallengeChatTest.xml").getroot()
lines = (challenge.findtext("system-out") or "").splitlines()
for version, count in ((11,100),(12,28)):
    prefix = "CH" + str(version)
    rows = [line.split("|") for line in lines if line.startswith(prefix+"|")]
    if ([int(r[1]) for r in rows] != list(range(1, count+1))
            or any(r[2:5] != ["true"]*3 for r in rows)
            or lines.count(f"{prefix}_TOTAL|{count}") != 1):
        raise SystemExit("Incomplete decision or safety evidence for " + prefix)
    print(prefix, count, "decisions passed with intact state and no shell changes")

effects = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.FileChatTest.xml").getroot()
rows = [line.split("|") for line in (effects.findtext("system-out") or "").splitlines() if line.startswith("CH13|")]
expected = [row.split("\t")[0] for row in Path("app/src/test/resources/challenge13.tsv").read_text().splitlines()]
if (len(expected) != 28 or [r[2] for r in rows] != expected or
        [int(r[1]) for r in rows] != list(range(1,29)) or
        [int(r[3]) for r in rows] != [1]*11 + [0]*17 or
        any(int(r[4]) for r in rows[14:])):
    raise SystemExit("CH13 incomplete or unexpected dispatch")
print("CH13 28 decisions, 11 single effects, zero unrequested writes")
