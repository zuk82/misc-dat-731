#!/bin/bash
# CP69 and compatible later checkouts. Separate JVM, synthetic Main.
set -eu
w=$(mktemp -d "$RUNNER_TEMP/components.XXXXXX")
sed '/^fun main(/,$d' audit/codex-031/r2/0/Boundary20.kt >"$w/Boundary20.kt"
cat >>"$w/Boundary20.kt" <<'KT'
fun main() {
    try {
        runBlocking {
            for (separate in listOf(false,true)) {
                fun instance()=SearchHandoff(clock={0L},sources=setOf("task")) { true }
                val a=instance()
                val b=if(separate)instance() else a
                val gate=CompletableDeferred<Unit>()
                var uses=0
                val r=object:ChatOrchestratorListener by NoopChatListener {
                    override fun readyForResult()=true
                    override fun onSearchReady(speech:Boolean,take:()->String?)=take()?.also{uses++}!=null
                }
                val jobs=listOf(a,b).map { h -> async { gate.await(); h.offer(r,false,"result"){true} } }
                gate.complete(Unit)
                println("separate=$separate accepted="+jobs.awaitAll().count{it==SearchHandoff.Outcome.ACCEPTED}+" uses=$uses")
            }
            for(post in listOf(false,true)){
                val h=SearchHandoff(clock={0L}){true}
                val entered=CompletableDeferred<Unit>()
                val release=CountDownLatch(1)
                var uses=0
                var ack=false
                val r=object:ChatOrchestratorListener by NoopChatListener {
                    override fun readyForResult()=true
                    override fun onSearchReady(speech:Boolean,take:()->String?):Boolean{
                        if(post && take()!=null)uses++
                        entered.complete(Unit)
                        check(release.await(10,TimeUnit.SECONDS))
                        if(!post && take()!=null)uses++
                        ack=uses>0
                        return ack
                    }
                }
                val result=async { h.send{h.offer(r,false,"result",it)} }
                entered.await()
                result.cancel()
                release.countDown()
                result.join()
                println("post=$post cancelled=${result.isCancelled} takes=$uses ack=$ack")
            }
            val h=SearchHandoff(clock={0L}){true}
            val r=object:ChatOrchestratorListener by NoopChatListener {
                override fun readyForResult()=true
                override fun onSearchReady(speech:Boolean,take:()->String?):Boolean{
                    com.example.asu.core.DeliveryAuthority.revoke()
                    return take()!=null
                }
            }
            println("authority-revoked="+h.offer(r,false,"result"){true})
        }
    } finally {ui.shutdownNow()}
}
KT
sed "s|d=audit/codex-031/r2/0|d=$w|;s|w=\$(mktemp -d)|w=$w|" audit/codex-031/r2/0/jvm.sh >"$w/run"
bash "$w/run"
