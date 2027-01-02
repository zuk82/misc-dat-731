set -eu
a=audit/codex-031/r2/1
w=${RUNNER_TEMP:?}
python3 "$a/recheck.py" "$w/Probe39.kt"
export FILES="$w/Probe39.kt"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/recheck.sh"
bash "$w/recheck.sh" recheck Probe39
grep '^B14' "$w/recheck.log" | LC_ALL=C sort
