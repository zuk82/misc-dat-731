set -euo pipefail
w=${RUNNER_TEMP:?}
export FILES=audit/codex-031/r2/0/b14/Probe40.kt
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/controls-run.sh"
bash "$w/controls-run.sh" cp41 Probe40
grep '^B14' "$w/cp41.log" | LC_ALL=C sort
