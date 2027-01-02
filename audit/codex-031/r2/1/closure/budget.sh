#!/bin/bash
set -eu
# Run from each checkout, using the respective compiled JAR.
w=$RUNNER_TEMP
sed '/^fun main(/,$d' "$(dirname "$0")/../../0/Boundary20.kt" > "$w/BudgetProbe.kt"
cat >> "$w/BudgetProbe.kt" <<'KT'
fun main() {
    for (text in listOf("cari di web kaktus lalu hitung 51 kurang 6",
            "hitung 37 tambah 8 lalu cari di web peta bakau")) {
        val turn=com.example.asu.llm.GoalFrame.parse(text)
        val frame=requireNotNull(com.example.asu.llm.ConversationClauses.parse(turn))
        val node=frame.graph.single { it.task.op == com.example.asu.llm.GoalFrame.Op.WEB }
        fun project()=requireNotNull(ClauseSearch.project(frame,node))
        val first=project()
        first.turn.attempts.begin("gemini")
        val duplicate=runCatching { project().turn.attempts.begin("gemini") }.isSuccess
        first.turn.attempts.partial()
        val fallback=runCatching { project().turn.attempts.begin("groq") }.isSuccess
        println("sameTurn=${turn.turn===first.turn} duplicate=$duplicate afterPartial=$fallback")
    }
}
KT
sed -e 's/Boundary20/BudgetProbe/g' -e 's|w=$(mktemp -d)|w=$RUNNER_TEMP|' -e 's|d=audit/codex-031/r2/0|d=$RUNNER_TEMP|' "$(dirname "$0")/../../0/jvm.sh" >"$w/budget-run"
bash "$w/budget-run"
