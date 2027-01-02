#!/usr/bin/env bash
# Run from the repository root with two disposable worktrees on Linux.
set -euo pipefail
test "$(getconf CLK_TCK)" = 100
here=$PWD/audit/codex-025
dest=${1:?Pass a new directory for the isolated comparison}
mkdir -p "$dest"
dest=$(cd "$dest" && pwd)
for version in baseline candidate; do
    ref=a49a4cf1551e5f657e212dcc6d363d0697fc08e8
    if [[ $version == candidate ]]; then ref=$(python3 -c "import json; print(json.load(open('$here/validation.json'))['source'])"); fi
    git worktree add --detach "$dest/$version" "$ref"
    (
        cd "$dest/$version"
        cp "$here/Matrix25.kt" app/src/test/kotlin/com/example/asu/chat/
        ./gradlew :app:testDebugUnitTest --tests '*.Matrix25'
        python3 - <<'PY'
from xml.etree import ElementTree as ET
from pathlib import Path
lines = ET.parse('app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Matrix25.xml').findtext('system-out','').splitlines()
Path('../'+Path.cwd().name+'-matrix.txt').write_text('\n'.join(s for s in lines if s.startswith(('MATRIX25|','COST25|')))+'\n')
PY
    )
done
