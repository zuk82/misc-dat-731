#!/bin/bash
# Direktorinya sementara dan baru, tanpa data pribadi.
set -euo pipefail
: "${RUNNER_TEMP:?}" "${GRADLE_USER_HOME:?}" "${ANDROID_HOME:?}" "${JAVA_HOME:?}"
export PATH="$JAVA_HOME/bin:$PATH"
d=audit/codex-031/r2/0
git diff --quiet 8b72ed76ea240097a51c537e1afcf6f94040f910 -- app discovery .github gradle
p=org/json/json/20240303/json-20240303.jar
j=android-all-instrumented-15-robolectric-12650502-i7.jar
cd "$RUNNER_TEMP"
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  asu-test-repo/$p"|sha256sum -c -
echo "33c2d7cc4186d4605269d5d411fa1818972c5b30a9f70bfbbd3d430b076af52f  sdk/$j"|sha256sum -c -
cd - >/dev/null
./gradlew --offline --no-daemon --max-workers=3 -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx5g -I audit/codex-030/r4/local.gradle -I audit/codex-030/r3/d1-classpath.gradle :app:bundleDebugClassesToRuntimeJar :app:generateDebugUnitTestConfig :discovery:bundleLibRuntimeToJarDebug :discovery:processDebugJavaRes :app:printD1Classpath
