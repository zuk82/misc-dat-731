#!/usr/bin/env bash
# Run in the same environment as run.sh after R4 setup.
set -euo pipefail
./gradlew -I tools/ci-native-runtime.gradle -I audit/codex-030/r4/local.gradle \
  -I audit/codex-030/r3/d1-classpath.gradle --max-workers=3 --daemon \
  -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process \
  :app:printD1Classpath :app:testDebugUnitTest --rerun \
  --tests '*Challenge23Test' --tests '*Conversation31Test' --tests '*Challenge30Test' \
  --tests '*PackageDependencyArchitectureTest' --tests '*SearchEvaluationTest'
