#!/bin/bash
set -euo pipefail
git diff --exit-code 8b72ed76ea240097a51c537e1afcf6f94040f910 -- app discovery gradle settings.gradle.kts build.gradle.kts
test -z "$(git ls-files --others --exclude-standard -- app/src discovery/src)"
./gradlew --offline --no-daemon --max-workers=3 -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx5g :app:bundleReleaseClassesToRuntimeJar :discovery:bundleLibRuntimeToJarRelease
