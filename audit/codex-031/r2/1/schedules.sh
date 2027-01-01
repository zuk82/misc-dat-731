#!/usr/bin/env bash
# From repository root. Same dispatcher barriers and delays as CP47.
set -euo pipefail
a=audit/codex-031/r2/1
b=audit/codex-031/r2/0
work=$(mktemp -d "$RUNNER_TEMP/h21.XXXXXX")
echo "$work"
sed -e '/val listener=object:ChatOrchestratorListener by NoopChatListener{/a\ override fun readyForResult()=id!="lost"' \
    -e 's/(System.nanoTime()-start)\/1000/(System.nanoTime()-start)/' -e 's/events_us/events_ns/' \
    "$b/Boundary20.kt" >"$work/Boundary20.kt"
sed "s|d=audit/codex-031/r2/0|d=$work|;s|w=\$(mktemp -d)|w=$work|" "$b/jvm.sh" >"$work/run"
cases=(clean fast slow relevant lost after H1 twice second unknown failed)
bash "$work/run" "${cases[@]}" "${cases[@]}" "${cases[@]}" >"$work/events.tsv"
