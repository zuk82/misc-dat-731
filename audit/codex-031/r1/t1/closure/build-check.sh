#!/bin/bash
# Verify the NORMAL ephemeral debug build. Never install anything.
set -euo pipefail
l=$(cd "$(dirname "$0")" && pwd)
out=${1:?new path}
log=${2:?Gradle build log}
test "$(git rev-parse HEAD)" = 5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
git diff --exit-code HEAD -- app discovery tools
mkdir "$out"
git rev-parse HEAD HEAD:app/src/main HEAD:app/src/test > "$out/source"
grep '^BUILD SUCCESSFUL' "$log"
for task in :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin :app:assembleDebugAndroidTest :app:lintDebug :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug; do
    grep -E "^> Task $task( UP-TO-DATE)?$" "$log"
done > "$out/tasks.txt"
grep '^BUILD SUCCESSFUL' "$log" >> "$out/tasks.txt"
python3 -B "$l/inspect.py" > "$out/process.txt"
bash audit/codex-030/r4/check-apk.sh app/build/outputs/apk/debug/app-debug.apk > "$out/apk.txt"
apk=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
apksigner verify --verbose "$apk" > "$out/instrumentation.txt"
sha256sum "$apk" >> "$out/instrumentation.txt"
aapt dump badging "$apk" |sed -n '1,3p' >> "$out/instrumentation.txt"
python3 -B tools/lint-index.py
cp lint-index.tsv "$out/lint.tsv"
python3 -B - <<'PY' > "$out/lint.txt"
from collections import Counter
from pathlib import Path
def lint(f):
    rows=Path(f).read_text().splitlines()
    assert all(x.split('\t')[1]=='Warning' for x in rows)
    return rows
c=lint('lint-index.tsv')
for name in ['audit/codex-030/r4/lint.tsv','audit/codex-031/results/lint.tsv','audit/codex-031/r1/t1/kirim/build/lint.tsv']:
    prior=lint(name)
    keys=lambda data:Counter(r.rsplit('\t',1)[0] for r in data)
    print(name,len(prior),len(c),'moved/new',sum((Counter(c)-Counter(prior)).values()),
          'added rule/file',keys(c)-keys(prior),'removed rule/file',keys(prior)-keys(c))
PY
