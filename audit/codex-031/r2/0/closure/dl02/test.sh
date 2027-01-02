#!/bin/bash
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
base=${RUNNER_TEMP:?}
w=$(mktemp -d "$base/closure.XXXXXX")
echo "$w"
cp "$base/d1-classpath" "$w/"
ln -s "$base/sdk" "$w/sdk"
export RUNNER_TEMP=$w
cp app/src/test/kotlin/com/example/asu/chat/Outer*kt "$w/"
python3 -B "$d/fixture.py" "$w"
opt=--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED
javac "$opt" -d "$w" "$d/Observer.java"
echo 'Premain-Class: Observer' >"$w/agent.mf"
(cd "$w" && jar cfm observer.jar agent.mf Observer*.class)
export FILES=$(echo "$w"/Outer*kt)
sed -e 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' -e "s|java -ea|java $opt -javaagent:$w/observer.jar -ea|" audit/codex-030/r4/run.sh >"$w/run.sh"
cases=(fullRace partialRace fullDelayed partialDelayed)
bash "$w/run.sh" trial Outer30Test "${cases[@]}" "${cases[@]}" "${cases[@]}" "${cases[@]}"
