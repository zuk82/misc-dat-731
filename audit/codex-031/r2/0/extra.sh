set -eu
d=audit/codex-031/r2/0
base=${RUNNER_TEMP:?}
w=$(mktemp -d "$base/extra.XXXXXX")
echo "$w"
cp "$base/d1-classpath" "$w/"
ln -s "$base/sdk" "$w/sdk"
export RUNNER_TEMP=$w
cp app/src/test/kotlin/com/example/asu/chat/Outer*kt "$w/"
sed -i 's/sdk=\[33\]/sdk=[35]/; /val text=take()$/i\                if(!resuming && firstConflict!=0L){ s.log("lost",who);return false }
' "$w/Outer30Test.kt"
sed -i '/fun fullRace()/s/"101"/"000"/; /fun partialRace()/s/"101"/"000"/' "$w/Outer30Test.kt"
export FILES=$(echo "$w"/Outer*kt)
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
bash "$w/run.sh" trial Outer30Test fullRace partialRace
