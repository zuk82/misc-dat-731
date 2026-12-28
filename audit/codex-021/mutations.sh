#!/usr/bin/env bash
# Run after testDebugUnitTest. Override only the compiled clause parser in a
# temporary directory. Reject a build error or an unrelated failure as evidence.
set -euo pipefail
: "${TEST_CP:?Set TEST_CP to the app debug unit test runtime classpath}"
: "${APP_JAR:?Set APP_JAR to the runtime app classes.jar}"
: "${KOTLIN_CP:?Set KOTLIN_CP to the Kotlin 1.9.24 compiler classpath}"
dir=$(mktemp -d)
source=app/src/main/kotlin/com/example/asu/llm/GoalFrame.kt
for variant in control polarity minutes edge; do
    mkdir -p "$dir/$variant"
    case "$variant" in
        control) cp "$source" "$dir/GoalFrame.kt" ;;
        polarity) sed 's/copy(condition=guard,denied=denied,exception=exception)/copy(condition=guard,denied=false,exception=exception)/' "$source" >"$dir/GoalFrame.kt" ;;
        minutes) sed 's/Task(op,goal.value,goal.qualifier/Task(op,if (op == Op.START) "99" else goal.value,goal.qualifier/' "$source" >"$dir/GoalFrame.kt" ;;
        edge) sed 's/copy(dependency=dependency)/copy(dependency=null)/' "$source" >"$dir/GoalFrame.kt" ;;
    esac
    java -cp "$KOTLIN_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
        -jvm-target 17 -cp "$TEST_CP" -Xfriend-paths="$APP_JAR" -d "$dir/$variant" "$dir/GoalFrame.kt"
    if java -cp "$dir/$variant:$TEST_CP" org.junit.runner.JUnitCore com.example.asu.chat.Frame21Test > "$dir/$variant.txt"; then
        [[ $variant == control ]]
        echo "control PASS"
    else
        [[ $variant != control ]]
        grep -q 'semanticContract(com.example.asu.chat.Frame21Test)' "$dir/$variant.txt"
        grep -q 'IllegalStateException' "$dir/$variant.txt"
        echo "$variant DETECTED"
    fi
done
