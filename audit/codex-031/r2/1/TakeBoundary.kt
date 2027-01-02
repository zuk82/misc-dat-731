// Append to CP47's Factory20 in a disposable JVM test directory.
fun main() {
    println("run\tchannel\tdelta_ns\tarms\ttakes\told_during\told_after\tack\tthird")
    try {
        runBlocking {
            repeat(3) { run ->
                for (speech in listOf(false, true)) {
                    for (delta in listOf(1499999999L,1500000000L,1500000001L)) {
                        val base=2_000_000_000L
                        val clock=java.util.concurrent.atomic.AtomicLong(base)
                        val h=SearchHandoff(clock=clock::get) { true }
                        var arms=0
                        var takes=0
                        var oldDuring=0
                        var retained:(()->String?)?=null
                        val l=object:ChatOrchestratorListener by NoopChatListener {
                            override fun readyForResult()=true
                            override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                                arms++
                                if (arms==1) {
                                    retained=take
                                    check(take()==null)
                                    return false
                                }
                                check(arms==2)
                                if (retained!!()!=null) oldDuring++
                                // The arm succeeded. Advance the clock inside the receiver.
                                clock.set(base+delta)
                                val body=take()
                                if (body!=null) { check(body=="payload"); takes++ }
                                check(take()==null)
                                return body!=null
                            }
                        }
                        check(h.offer(l,false,"payload"){false}==SearchHandoff.Outcome.CONFLICT)
                        clock.set(base+50L)
                        check(h.invalidated()==SearchHandoff.Outcome.CONFLICT)
                        val ok=h.offer(l,speech,"payload"){true}==SearchHandoff.Outcome.ACCEPTED
                        val after=if(retained!!()!=null) 1 else 0
                        val third=h.offer(l,speech,"payload"){true}
                        check(third==SearchHandoff.Outcome.STOP && arms==2 && after+oldDuring==0)
                        check(ok==(delta<1_500_000_000L) && takes==if(ok) 1 else 0)
                        println(listOf(run,if(speech)"voice" else "chat",delta,arms,takes,oldDuring,after,ok,third).joinToString("\t"))
                    }
                }
            }
        }
    } finally { ui.shutdownNow() }
}
