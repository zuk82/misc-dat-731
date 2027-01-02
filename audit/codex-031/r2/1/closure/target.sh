#!/bin/bash
set -euo pipefail
t=app/src/test/kotlin/com/example/asu
w=$RUNNER_TEMP
sed 's/package com.example.asu.llm/package com.example.asu.chat\nimport com.example.asu.llm.*/' "$t/llm/ProjectionR21Test.kt" >"$w/ProjectionR21Test.kt"
sed -e '/@Test fun editedWhileDiffPending/a\    @Test fun cleared() = exercise("clear")\n    @Test fun detached() = exercise("detach")\n    @Test fun retired() = exercise("retired")' \
    -e '/"edit" -> adapter.submitList/a\                "clear" -> adapter.submitList(emptyList())\n                "detach" -> rv.adapter = null\n                "retired" -> com.example.asu.core.DeliveryAuthority.revoke()' "$t/chat/RowAuthorityTest.kt" >"$w/RowAuthorityTest.kt"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/target-run.sh"
export FILES="$w/RowAuthorityTest.kt $w/ProjectionR21Test.kt $t/chat/TransportBudgetR21Test.kt"
for suite in ProjectionR21Test TransportBudgetR21Test RowAuthorityTest; do
    echo "$suite"
    bash "$w/target-run.sh" targeted "$suite"
    cp "$w/targeted.log" "$w/$suite.log"
    export SKIP=1
done
