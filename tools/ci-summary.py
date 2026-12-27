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
