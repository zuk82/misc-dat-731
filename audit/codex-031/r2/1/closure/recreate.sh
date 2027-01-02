#!/bin/bash
# Isolate the object-local budget from the repository CAS.
set -euo pipefail
b=audit/codex-031/r2/0
work=$(mktemp -d "$RUNNER_TEMP/recreate.XXXXXX")
sed '/^fun main(/,$d' "$b/Boundary20.kt" >"$work/Boundary20.kt"
cat >>"$work/Boundary20.kt" <<'KT'
fun main() {
    try {
        runBlocking {
            var now=0L
            fun instance()=SearchHandoff(clock={now},sources=setOf("source-1")) { true }
            val owner=instance()
            var uses=0
            val stale=mutableListOf<()->String?>()
            fun recipient()=object:ChatOrchestratorListener by NoopChatListener {
                override fun readyForResult()=true
                override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                    check(stale.all { it()==null })
                    stale+=take
                    val body=take()
                    if(body!=null) { check(body=="v1"); uses++ }
                    return body!=null
                }
            }
            repeat(2) { check(owner.offer(recipient(),false,"v1"){false}==SearchHandoff.Outcome.CONFLICT) }
            check(owner.offer(recipient(),false,"v1"){true}==SearchHandoff.Outcome.STOP)
            now=1_500_000_000L
            check(owner.offer(recipient(),true,"v1"){true}==SearchHandoff.Outcome.STOP)
            check(uses==0 && stale.size==2)
            println("same-object arms=2 uses=0 channel-deadline=STOP")
            val replacement=instance()
            val result=replacement.offer(recipient(),false,"v1"){true}
            println("replacement without repository CAS result=$result totalArms=${stale.size} uses=$uses")
            check(stale.all { it()==null })
            println("old tokens invalid")
        }
    } finally { ui.shutdownNow() }
}
KT
sed "s|d=audit/codex-031/r2/0|d=$work|;s|w=\$(mktemp -d)|w=$work|" "$b/jvm.sh" >"$work/run"
bash "$work/run"
