#!/usr/bin/env bash
# Supplemental replay on the candidate Gradle runtime with WO022 vs WO023 local executor.
set -eu
: "${TEST_CP:?}" "${KOTLIN_CP:?}" "${APP_CLASSES:?}"
temp=$(mktemp -d)
base=app/src/main/kotlin/com/example/asu
sed '/val start = System.nanoTime()/i\                        println("BEGIN23|" + (index+1))' app/src/test/kotlin/com/example/asu/chat/Challenge23Test.kt > "$temp/Challenge23Test.kt"
for rev in bc0b882 "${CANDIDATE:-876c74a}"; do
    git show "$rev:$base/chat/Countdown.kt" | sed '/^        return results$/,+1c\        return@withLock results\n    }.also { outcomes -> println("NODES23|" + outcomes.mapIndexed { i, item -> "${frame.tasks[i].op},${item.state},${item.attempted}" }.joinToString("/")) }' > "$temp/Countdown.kt"
    for src in GoalFrame LocalGoal; do git show "$rev:$base/llm/$src.kt" > "$temp/$src.kt"; done
    java -cp "$KOTLIN_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -module-name app_debug \
        -jvm-target 17 -classpath "$TEST_CP" -Xfriend-paths="$APP_CLASSES" -d "$temp/$rev" "$temp"/*.kt
    (cd app && java -cp "$temp/$rev:$TEST_CP" org.junit.runner.JUnitCore com.example.asu.chat.Challenge23Test)
done
