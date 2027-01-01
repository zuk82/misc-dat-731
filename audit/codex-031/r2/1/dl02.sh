#!/usr/bin/env bash
# Reuse CP47 instrumentation and timing, change only the R2 late expectation.
set -eu
d=audit/codex-031/r2/0/closure/dl02
work=$(mktemp -d "$RUNNER_TEMP/observer.XXXXXX")
cp "$d"/{test.sh,Observer.java} "$work"
sed 's/"101",1665L/"000",1665L/g' "$d/fixture.py" >"$work/fixture.py"
sed -i '/^p.write_text(s)$/i s=s.replace(\x27s.log("return")\x27, \x27s.log("return"); s.log("settle",chats.size)\x27)' "$work/fixture.py"
bash "$work/test.sh" | tee "$work/launch.txt"
python3 -B "$d/capture.py" "$(head -1 "$work/launch.txt")/trial.log" >"$work/results.jsonl"
