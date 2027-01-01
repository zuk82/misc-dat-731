#!/bin/bash
# Only the measurements (XML and CH31 traces) absent from hosted artifacts.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
w=${RUNNER_TEMP:?}
a=audit/codex-031
bash "$d/../d14/local-tests.sh" target "$1"
out=app/build/test-results/testDebugUnitTest
python3 -B audit/codex-030/r4/traces.py "$out"/TEST-*Outer30Test.xml "$1/target.jsonl.gz"
python3 -B "$a/r4.py" "$1/target.jsonl.gz"
python3 -B - "$out" "$1" <<'PY'
import sys,xml.etree.ElementTree as ET
from pathlib import Path
x=ET.parse(next(Path(sys.argv[1]).glob("TEST-*WriterFence30Test.xml")))
lines=[s.strip() for s in x.findtext('system-out').splitlines() if s.startswith("FENCE30|")]
assert len(lines)>=6
Path(sys.argv[2],"fence.txt").write_text("\n".join(lines)+"\n")
PY
export CH31_OUT=$w/ch31-final.jsonl
test ! -e "$CH31_OUT"
SKIP=1 bash audit/codex-030/r4/run.sh ch31 Challenge31Test
gzip -nc "$CH31_OUT" > "$1/CH31.jsonl.gz"
python3 -B "$a/check.py" "$1/CH31.jsonl.gz" >"$1/check.txt"
python3 -B "$a/r1/legacy.py" "$1/CH31.jsonl.gz" >"$1/negative.txt"
