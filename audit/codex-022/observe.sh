#!/usr/bin/env bash
# Run at the repository root with the candidate test runtime and Kotlin compiler.
set -euo pipefail
: "${TEST_CP:?}" "${KOTLIN_CP:?}" "${APP_JAR:?}"
temp=$(mktemp -d)
base=app/src/main/kotlin/com/example/asu
for rev in ef8eaf6 e46c19f; do
    mkdir -p "$temp/$rev"
    git show "$rev:$base/chat/Countdown.kt" > "$temp/Countdown.kt"
    git show "$rev:$base/llm/GoalFrame.kt" > "$temp/GoalFrame.kt"
    java -cp "$KOTLIN_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
        -jvm-target 17 -cp "$TEST_CP" -Xfriend-paths="$APP_JAR" -d "$temp/$rev" \
        "$temp/GoalFrame.kt" "$temp/Countdown.kt" audit/codex-022/Observe22.kt
    java -cp "$temp/$rev:$TEST_CP" com.example.asu.chat.Observe22Kt | sed "s/^/$rev\t/"
done
