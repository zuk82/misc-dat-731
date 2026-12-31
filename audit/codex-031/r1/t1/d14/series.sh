#!/bin/bash
# Run from the right-hand checkout. Arguments select profile, trial or official.
# Arguments 2..5 are the left checkout, left and right classpath dirs, new result dir.
set -euo pipefail
mode=$1
left=$(realpath "$2")
right=$(pwd)
dir=$(cd "$(dirname "$0")" && pwd)
sourceDir=$(realpath "$dir/../..")
case "$mode" in
  official|profile) expected=2831849 ;;
  trial) expected=993f517 ;;
  *) exit 2;;
esac
test "$(git -C "$left" rev-parse HEAD)" = "$(git rev-parse "$expected")"
test -z "$(git -C "$left" status --porcelain -- app discovery)"
test -z "$(git status --porcelain -- app discovery)"
mkdir "$5"
out=$(realpath "$5")
for side in A B; do
    if [ "$side" = A ]; then cpdir=$3; tree=$left; else cpdir=$4; tree=$right; fi
    t=$out/$side
    mkdir "$t"
    cp "$cpdir/d1-classpath" "$t/"
    ln -s "$(realpath "$cpdir/sdk")" "$t/sdk"
    grep -qF "$tree/app/build/" "$t/d1-classpath"
    git -C "$tree" rev-parse HEAD HEAD:app/src/main HEAD:app/src/test >"$t/revision"
    jar=$(tr : '\n' <"$t/d1-classpath"|grep '/runtime_app_classes_jar/.*/classes.jar$')
    sha256sum "$jar" | cut -d' ' -f1 >>"$t/revision"
done
export RUNNER_TEMP="$out/B"
bash "$sourceDir/t1/kirim/harness.sh"
h=$RUNNER_TEMP/h
# Select the existing UPDATE adapter in the scratch copy exactly as checks.sh does.
sed -i 's|^src=\$root/audit/codex-031/r1$|src=$RUNNER_TEMP/h|' "$h/t1/relay/pair.sh"
if [ "$mode" = official ]; then
    python3 -B "$dir/adapt.py" "$h"
fi
if [ "$mode" != official ]; then
    export DIAG_DIR=$dir
    # In the profile only, observe the application jar from an overlay before RunR4.
    sed -i '/python3 .*instrument.py/a\  python3 -B "$DIAG_DIR/observe.py" "$src"' "$h/probe.sh"
    sed -i '/^export R1_OVERRIDE/i\sed -i \x27/^javac /i bash "$DIAG_DIR/weave.sh" "$main" "$W/$name"\x27 "$R1_OVERRIDE"\nsed -i \x27s|^java -ea |java -Xlog:gc,safepoint:file="$W/pause.txt":uptimenanos,level,tags -ea |\x27 "$R1_OVERRIDE"' "$h/reprobe.sh"
    if [ "$mode" = trial ]; then
        sed -i '/observe.py/a\  if [[ "$R1_ARM" = 1 ]]; then python3 -B "$DIAG_DIR/revision.py" "$src/ExecutionControl.kt"; fi' "$h/probe.sh"
        sed -i 's/git rev-parse 2831849/git rev-parse 993f517/' "$h/t1/relay/pair.sh"
    fi
    python3 -B "$dir/pressure.py" "$out/end" > "$out/pressure.txt" &
    monitor=$!
    trap 'touch "$out/end"; wait "$monitor"' EXIT
fi
bash "$h/t1/relay/pair.sh" "$left" "$out/A"
cmp "$out/A/paired.cases" "$out/B/paired.cases"
for arm in A B; do
    grep '^STATUS' "$out/$arm/paired.log"
    wc -l "$out/$arm/paired.jsonl"
done
