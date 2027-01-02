#!/usr/bin/env bash
# Run from the checkout root with the same Android SDK and JDK as CI.
set -euo pipefail
A=audit/codex-030
sha256sum -c "$A/INSTRUMENT.sha256"
export RUNNER_TEMP="${RUNNER_TEMP:-$(mktemp -d)}"
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest \
  --tests '*Challenge30Test*' --tests '*Guard30Test*' --tests '*Codec30Test*' \
  --tests '*SearchEvaluationTest*' --tests '*Challenge29Test*' --tests '*Guard29Test*'
python3 tools/ch30.py all "$RUNNER_TEMP/current.jsonl"
python3 tools/ch29.py >"$RUNNER_TEMP/ch29.tsv"
bash tools/ci-regression.sh
python3 tools/semantic17.py
python3 tools/ci-summary.py
./gradlew -I tools/ci-native-runtime.gradle :app:assembleDebug :app:compileReleaseKotlin \
  :app:compileDebugAndroidTestKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug \
  :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug
python3 tools/lint-index.py
python3 -B tools/report30.py
