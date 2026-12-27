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
