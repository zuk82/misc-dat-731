package com.example.asu.chat

import com.example.asu.ExecutionControl
import com.example.asu.awareness.DeviceObservation
import com.example.asu.chat.Countdown.State.*
import com.example.asu.llm.*
import com.example.asu.memory.*
import com.example.asu.planner.LocalProjection
import com.example.asu.prefs.ChatHistoryScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.junit.Test

class Contract25Test {
    private val owner = ExecutionControl.Ticket("revision","fixture")

    @Test fun bindingAndMutationControls() = runBlocking {
        val frame = GoalFrame.parse("  Hitung   13 + 7 dan cek baterai lalu catat hasil hitungan")
        val draft = LocalProjection(frame).entries.last()
        check(frame.objective.substring(draft.node.span) == "catat hasil hitungan")
        check(draft.node.dataSource == 1 && draft.node.effectSource == 2)
        check(draft.step.dependencies.toSet() == setOf("${frame.turn.id}/1","${frame.turn.id}/2"))
        val timer = Countdown { 5 }
        val held = timer.execute(owner,frame,{true}) { Countdown.Outcome(HELD,"-") }
        check(held.last().state==HELD)
        val ambiguous = timer.run(owner,GoalFrame.parse("Hitung 8 + 3 dan hitung 7 + 2 dan catat hasil hitungan")) { true }
        check(ambiguous.last().state==HELD && ambiguous.last().text.count { it=='?' }==1)
        check(timer.run(owner,GoalFrame.parse("Catat hasilnya")) { true }.single().state==HELD)
        val restricted = timer.execute(owner,GoalFrame.parse("Cek tugas aktif. Gunakan aplikasi Komet"),{true}) {
            error("substitution")
        }
        check(restricted.size==2 && restricted.all { it.state==HELD })
        val partial = timer.execute(owner,GoalFrame.parse("Cek baterai dan cetak tiket"),{true}) {
            check(it.op==GoalFrame.Op.POWER)
            Countdown.Outcome(VERIFIED,"56%",true,"56%")
        }
        check(partial.map { it.state }==listOf(VERIFIED,HELD))
        val first = timer.run(owner,GoalFrame.parse("Pasang timer 11 menit")) { true }.single().receipt!!
        val old = first.identity
        val revised = timer.run(owner,GoalFrame.parse("Ralat timer jadi 8 menit")) { true }.single()
        val proof = revised.receipt!!
        check("sisa 8 menit" in revised.text && proof.identity==old.copy(version=2) &&
            proof.effect!=null && proof.effect!=first.effect && proof.observation!=first.observation)
        val stale = timer.execute(owner,GoalFrame.parse("Ralat timer jadi 5 menit"),{true},old) { error("route") }
        check(stale.single().state==HELD && timer.reference(owner)==proof.identity)
        val effect = GoalFrame.parse("Naikkan volume media lalu cek volume media dan catat hasilnya")
        var writes = 0
        suspend fun run() = timer.execute(owner,effect,{true}) {
            if (it.op == GoalFrame.Op.VOLUME) {
                writes++
                Countdown.Outcome(VERIFIED,"4 → 5",true)
            } else Countdown.Outcome(VERIFIED,"5/10",true,"5/10")
        }
        val outcomes = run()
        check("• 5/10" in outcomes.last().text)
        val read = outcomes[1].receipt!!
        fun accepts(task: GoalFrame.Task, source: Int?, version: Long, evidence: LocalProjection.Receipt, count: Int) =
            task.op==GoalFrame.Op.VOLUME && task.qualifier=="media" && task.value=="up" &&
                source==2 && version==2L && evidence.verified && evidence.operation=="${effect.turn.id}/2" &&
                evidence.identity.objectId=="media" && count==1
        val write = effect.tasks.first()
        val source = effect.graph.last().dataSource
        val version = proof.identity.version
        check(accepts(write,source,version,read,writes))
        check(!accepts(write.copy(qualifier="alarm"),source,version,read,writes))
        check(!accepts(write.copy(value="down"),source,version,read,writes))
        check(!accepts(write,1,version,read,writes))
        check(!accepts(write,source,old.version,read,writes))
        check(!accepts(write,source,version,proof,writes))
        check(!accepts(write,source,version,read,2))
        check(run().first().state==HELD && writes==1)
    }

    @Test fun unknownAndCancellation() = runBlocking {
        val timer = Countdown { 8 }
        val frame = GoalFrame.parse("Naikkan volume media. Kecilkan volume media. Cek volume media")
        var writes = 0
        suspend fun turn() = timer.execute(owner,frame,{true}) {
            if (it.op==GoalFrame.Op.MEDIA_LEVEL) Countdown.Outcome(VERIFIED,"6/10",true,"6/10")
            else { writes++; Countdown.Outcome(UNKNOWN,"-",true) }
        }
        val first = turn()
        check(first.map { it.state }==listOf(UNKNOWN,HELD,VERIFIED))
        val second = turn()
        check(writes==1 && second.last().receipt!!.observation != first.last().receipt!!.observation)
        // Sequence is enough for a fresh read. A dependent write still needs proof.
        val ordered = GoalFrame.parse("Naikkan volume media kemudian cek volume media")
        val observed = timer.execute(owner,ordered,{true}) {
            when (it.op) {
                GoalFrame.Op.VOLUME -> Countdown.Outcome(UNKNOWN,"?",true)
                GoalFrame.Op.MEDIA_LEVEL -> Countdown.Outcome(VERIFIED,"5/10",true,"5/10")
                else -> error("unexpected adapter")
            }
        }
        check(observed.map { it.state } == listOf(UNKNOWN, VERIFIED))
        check(observed.last().receipt!!.observation != observed.first().receipt!!.observation)
        val partial = timer.execute(owner,GoalFrame.parse("Cek baterai lalu hitung 5 kali 7"),{true}) {
            check(it.op == GoalFrame.Op.POWER)
            Countdown.Outcome(HELD,"unavailable")
        }
        check(partial.map { it.state } == listOf(HELD, VERIFIED) && "35" in partial.last().text)
        val job = launch(start=CoroutineStart.UNDISPATCHED) {
            timer.execute(owner,GoalFrame.parse("Cek baterai dan naikkan volume media"),{true}) {
                if (it.op==GoalFrame.Op.POWER) awaitCancellation()
                writes++
                error("after cancellation")
            }
        }
        job.cancelAndJoin()
        check(writes==1)
    }

    @Test fun memoryAndExpiry() = runBlocking {
        val manager = ActiveMemoryManager(FakeFactDao(), currentHistoryScope={ ChatHistoryScope("p","s",1L) })
        manager.saveStructuredFact("kota","Surabaya")
        manager.saveStructuredFact("kota_lain","Jakarta")
        manager.savePreference("editor","Vim")
        check(manager.retrieveRelevantContext("jelaskan awan").isEmpty())
        check(manager.retrieveForExport("kota").let { "Surabaya" in it && "Jakarta" !in it && "Vim" !in it })
        check(manager.listMemorySummaries().size==3)
        val focus = FocusSession { 10L }
        val scope = ChatHistoryScope("p","s",1L)
        val work = requireNotNull(focus.parse("Prioritaskan tugas tertunda selama 30 menit",scope))
        check(work.topics == setOf(BriefPlan.Topic.WORK,BriefPlan.Topic.PLAN))
        focus.remember(scope,work.topics)
        check(focus.parse("Ralat jadi 20 menit",scope)?.topics == work.topics)
        check(focus.parse("Ralat jadi 20 menit",scope.copy(sessionId="new")) == null)
        val report = GoalFrame.parse("Cek pekerjaan tersisa dan lihat hasil Termux sebelumnya dan periksa baterai")
        check(BriefPlan.coversRemainder(report))
        check(!BriefPlan.coversRemainder(GoalFrame.parse("Cek baterai dan gunakan aplikasi Komet")))
        val fact = DeviceObservation(DeviceObservation.Source.CAPACITY,DeviceObservation.Status.VERIFIED,88,100L)
        check(fact.forUse(DeviceObservation.Use.DECISION,3100)==88)
        check(fact.forUse(DeviceObservation.Use.DECISION,3101)==null)
        check(fact.forUse(DeviceObservation.Use.REPORT,99)==null)
    }

    @Test fun syntheticBodies() = runBlocking {
        for (gemini in listOf(true,false)) for (stream in listOf(true,false)) for (scenario in 0..2) {
            val body = java.io.ByteArrayOutputStream()
            var allowed = scenario != 0
            var opened = false
            val transport = GuardedTransport({ url ->
                object : java.net.HttpURLConnection(url) {
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy() = false
                    override fun getOutputStream(): java.io.OutputStream {
                        opened = true
                        if (scenario==1) allowed=false
                        return body
                    }
                    override fun getResponseCode() = 400
                    override fun getErrorStream() = "fixture".byteInputStream()
                }
            }) { check(allowed) }
            val provider: LlmProvider = if (gemini) GeminiProvider("synthetic25",transport)
                else GroqProvider("synthetic25",transport)
            runCatching {
                if (stream) provider.streamResponse("BODY25",null).collect()
                else provider.generateResponse("BODY25",null)
            }
            check(opened==(scenario!=0))
            check(if (scenario==2) "BODY25" in body.toString() else body.size()==0)
            println("BODY25|$gemini|$stream|$scenario|${body.size()}")
        }
    }
}
