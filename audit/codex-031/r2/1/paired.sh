set -eu
# Run in either worktree with the matching d1-classpath. Supply absolute R21_AUDIT on V4.
export R21_AUDIT=${R21_AUDIT:-$PWD/audit/codex-031/r2/1}
export R21_MATCH=1
bash "$R21_AUDIT/extra.sh" >"$RUNNER_TEMP/extra.out"
python3 -B "$R21_AUDIT/collect.py" "$RUNNER_TEMP" extra >"$RUNNER_TEMP/paired.jsonl"
wc -l "$RUNNER_TEMP/paired.jsonl"
