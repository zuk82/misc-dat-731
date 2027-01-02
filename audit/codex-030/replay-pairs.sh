#!/usr/bin/env bash
# Optional independent reconstruction from repository root. Leaves only temporary copies.
set -euo pipefail
export RUNNER_TEMP="${RUNNER_TEMP:-$(mktemp -d)}"
bash tools/ci-native-runtime.sh
dest=$(mktemp -d "$RUNNER_TEMP/wo30.XXXXXX")
echo "$dest"
h=app/src/test/kotlin/com/example/asu/chat
sha256sum -c audit/codex-030/INSTRUMENT.sha256
git diff --exit-code 0068268 dfd6605 -- app/src/main discovery/src/main
for item in base candidate rollback; do
    mkdir "$dest/$item"
    revision=HEAD
    if [ "$item" = base ]; then revision=42f9475; fi
    git archive "$revision" | tar -xf - -C "$dest/$item"
    cp "$h/Challenge30Test.kt" "$h/Codec30Test.kt" "$dest/$item/$h/"
    # No signing key is needed for the JVM tests.
done
git diff 2811ff9^ 2811ff9 -- app/src/main | (cd "$dest/rollback"; git apply -R -)
for item in base candidate; do
    (
        cd "$dest/$item"
        if [ "$item" = candidate ]; then
            mkdir -p app/build/codec30
            cp ../base/app/build/codec30/export.jsonl app/build/codec30/import.jsonl
        fi
        ./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest \
            --tests '*Challenge30Test*' --tests '*Codec30Test*'
        if ! python3 tools/ch30.py all "../$item.jsonl"; then
            test "$item" = base
            test "$(wc -l < ../base.jsonl)" = 18
        fi
    )
done
for item in base rollback; do
    (
        cd "$dest/$item"
        mkdir -p app/build/codec30
        cp ../candidate/app/build/codec30/export.jsonl app/build/codec30/import.jsonl
        args=(--tests '*Codec30Test*')
        if [ "$item" = rollback ]; then
            args+=(--tests '*Challenge30Test.dev_X*' --tests '*Challenge30Test.dev_C8'
                   --tests '*Challenge30Test.dev_S1' --tests '*Challenge30Test.dev_S5')
        fi
        ./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest "${args[@]}"
        grep 'CODEC30|cross' app/build/test-results/testDebugUnitTest/*Codec30Test.xml
        if [ "$item" = rollback ]; then
            python3 -B - <<'PY'
from tools.ch30 import cases,extract,assess
rows=extract()
assert {r['id'] for r in rows}=={'C8','S1','S5','X1','X2','X3'}
for r in rows:
    c=next(c for c in cases if c['id']==r['id'])
    if r['id']=='S1':
        assert r['calls']==['damar'] and not r['terminal'] and not r['claims']
    else:
        assert not assess(c,r)[0]
PY
        fi
    )
done
echo "Observations saved in $dest"
