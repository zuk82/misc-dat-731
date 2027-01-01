set -euo pipefail
d=audit/codex-031/r2/0/b14
w=$(mktemp -d "${RUNNER_TEMP:?}/origin.XXXXXX")
opt=()
for pkg in asm asm.tree asm.tree.analysis; do opt+=("--add-exports=java.base/jdk.internal.org.objectweb.$pkg=ALL-UNNAMED"); done
javac "${opt[@]}" -d "$w" "$d/Origin.java"
java -Xmx6g "${opt[@]}" -cp "$w" Origin app/build/intermediates/runtime_app_classes_jar/debug/*/classes.jar discovery/build/intermediates/runtime_library_classes_jar/debug/*/classes.jar >"$w/origin"
TMPDIR="$w" bash "$d/extract.sh" debug >"$w/debug"
python3 -B "$d/link.py" "$w" "$@"
