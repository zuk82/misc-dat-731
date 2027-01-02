set -eu
d=audit/codex-031/r2/0
w=$(mktemp -d)
cp=$(cat "$RUNNER_TEMP/d1-classpath"|tr : '\n'|grep -v 'coroutines-android'|paste -sd:)
main=$(echo "$cp"|tr : '\n'|grep runtime_app_classes_jar)
lib="$GRADLE_USER_HOME/caches/modules-2/files-2.1"
compiler=$(find "$lib"/org.jetbrains.kotlin/kotlin-compiler-embeddable/1.9.24 "$lib"/org.jetbrains.intellij.deps/trove4j "$lib"/org.jetbrains.kotlin/kotlin-script-runtime/1.9.24 -name '*.jar'|paste -sd:)
mkdir -p "$w/META-INF/services"
echo com.example.asu.chat.Factory20 >"$w/META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory"
echo 'package android.util; public class Log { public static int d(String a,String b){return 0;} }' >"$w/Log.java"
javac -d "$w" "$w/Log.java"
java -cp "$compiler:$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -Xfriend-paths="$main" -classpath "$cp" -d "$w" "$d/Boundary20.kt"
java -Dkotlinx.coroutines.fast.service.loader=false -cp "$w:$cp" com.example.asu.chat.Boundary20Kt "$@"
