set -eu
a=${R21_AUDIT:-audit/codex-031/r2/1}
b=audit/codex-031/r2/0
r=$(mktemp -d "$RUNNER_TEMP/ext.XXXXXX")
# Preserve the same CP47 harness assembly, replace only cases and provider doubles.
sed '/^python3 - "\$d\/bank.tsv"/,$d' "$b/b.sh" > "$r/trial.sh"
cat >>"$r/trial.sh" <<'END'
a=${R21_AUDIT:-audit/codex-031/r2/1}
export R1_SHA=$(git log -1 --format=%H -- app/src/main)
python3 "$a/extra.py" "$w/src/Probe.kt" >"$R1_CASES"
export FILES="$w/src/Probe.kt"
main=$(tr : '\n' < "$w/d1-classpath" | grep '/runtime_app_classes_jar/.*/classes.jar$')
java -cp "$(find "$GRADLE_USER_HOME/caches/modules-2/files-2.1/org.ow2.asm/asm/9.7.1" -name "asm-9.7.1.jar" -print -quit)" "$a/ObserveFiles.java" "$main" "$w/probe"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
bash "$w/run.sh" probe Probe31 bank
END
bash "$r/trial.sh"
