#!/bin/bash
set -euo pipefail
r=audit/codex-031/r1
d=$r/t1/d14
base=5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
for sha in 5deb91b 72da285 c0c88dd e74c55e; do
    git diff --exit-code "$base" "$sha" -- . ':!audit/codex-031/r1/NEXT_ACTION.md' ':!audit/codex-031/r1/t1/d14'
    git rev-parse "$sha" "$sha:app/src/main" "$sha:app/src/test" "$sha:tools" "$sha:discovery"
done
git diff --exit-code 2831849 "$base" -- tools discovery .github gradle gradlew '*.gradle.kts' gradle.properties audit/codex-031/{junit,check,r4}.py audit/codex-030/r4/score.py
git diff --exit-code "$base" HEAD -- app discovery tools .github gradle gradlew '*.gradle.kts' gradle.properties
git diff --exit-code edcd4fc "$base" -- '*/SearchPublication.kt' '*/SearchHandoff.kt' '*/SearchWrites.kt'
(cd "$d"; sha256sum OFFICIAL.sha256 CONTROLS.sha256 HELD.sha256; sha256sum --quiet -c OFFICIAL.sha256 CONTROLS.sha256 HELD.sha256)
(cd "$r"; sha256sum --quiet -c BASE.sha256 OBSERVERS.sha256 P3.sha256)
echo "Source, oracles and evidence verified"
