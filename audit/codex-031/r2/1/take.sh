set -eu
a=audit/codex-031/r2/1
b=audit/codex-031/r2/0
work=$(mktemp -d "$RUNNER_TEMP/take.XXXXXX")
sed '/^fun main(/,$d' "$b/Boundary20.kt" >"$work/Boundary20.kt"
cat "$a/TakeBoundary.kt" >> "$work/Boundary20.kt"
sed "s|d=audit/codex-031/r2/0|d=$work|;s|w=\$(mktemp -d)|w=$work|" "$b/jvm.sh" >"$work/run"
bash "$work/run"
