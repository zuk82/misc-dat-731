"""Require CH23 semantics even in a filtered Gradle invocation."""
from pathlib import Path
import sys
from xml.etree import ElementTree as ET

suite = ET.parse(Path(sys.argv[1]) / "TEST-com.example.asu.chat.Challenge23Test.xml").getroot()
assert suite.get("tests") == "1" and all(suite.get(k) == "0" for k in ("errors","failures","skipped"))
rows = [s for s in suite.findtext("system-out", "").splitlines() if s.startswith("CH23|")]
assert len(rows) == 60
for index,line in enumerate(rows,1):
    print(line)
    assert line.split("|")[1:7] == [str(index),"true","true","true","false","true"], index
