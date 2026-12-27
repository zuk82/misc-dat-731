"""Keep rule and relative location only. Do not expose machine paths or source."""
import xml.etree.ElementTree as ET
from pathlib import Path

with open("lint-index.tsv", "w") as out:
    for rule in ET.parse("app/build/reports/lint-results-debug.xml").iter("issue"):
        loc = rule.find("location")
        path = Path(loc.get("file", ""))
        if path.is_absolute():
            path = path.relative_to(Path.cwd()) if path.is_relative_to(Path.cwd()) else Path(path.name)
        print(rule.get("id"), rule.get("severity"), path, loc.get("line", "-"), sep="\t", file=out)
