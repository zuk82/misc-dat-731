set -eu
w=${RUNNER_TEMP:?}
t=app/src/test/kotlin/com/example/asu/chat/Continuity30Test.kt
sed 's/sdk=\[33\]/sdk=[35]/' "$t" >"$w/Continuity30Test.kt"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh > "$w/r3-run.sh"
export FILES="$w/Continuity30Test.kt"
bash "$w/r3-run.sh" replay57 Continuity30Test
sed -n 's/^CONT30\t//p' "$w/replay57.log" >"$w/r3.jsonl"
