package com.example.asu.chat

import com.example.asu.core.SearchPublication
import com.example.asu.executor.WebActionExecutor
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.web.WebSearchHit
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Diagnostics outside the four frozen pairs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class Handoff30Test {
    private open class Receiver: ChatOrchestratorListener {
        val chat = AtomicInteger()
        val voice = AtomicInteger()
        override fun onUserMessageAdded(text:String) {}
        override fun onAiMessageAdded(text:String) { chat.incrementAndGet() }
        override fun onAiMessageUpdated(text:String) { chat.incrementAndGet() }
        override fun onSpeechRequested(text:String) { voice.incrementAndGet() }
        override fun onProcessingStateChanged(isProcessing:Boolean) {}
    }

    private fun probe(mode:String) = runBlocking {
        var live = true
        val handoff = SearchHandoff { live }
        var attempts = 0
        var taken = 0
        val retained = mutableListOf<() -> String?>()
        val receiver = object:Receiver() {
            override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                retained += take
                if (mode=="absent") return false
                if (mode=="expired") live = false
                val text = take()
                check(take()==null)
                if (text!=null) {
                    taken++
                    if (mode=="lost") throw CancellationException("after take")
                    if (mode=="exception") error("after take")
                    if (mode=="rejected") return false
                    if (speech) onSpeechRequested(text) else onAiMessageAdded(text)
                }
                if (mode=="ambiguous") return true
                if (mode=="revoked") SearchPublication.changing { Unit }
                return text!=null
            }
        }
        if (mode=="voice") check(handoff.send { handoff.offer(receiver,false,"ok",it) })
        val result = runCatching {
            handoff.send { valid ->
                attempts++
                if (mode in setOf("repeated","ambiguous","revoked") || mode=="voice" && attempts==1)
                    SearchPublication.plannerWrite { Unit }
                handoff.offer(receiver,mode=="voice","ok",valid)
            }
        }
        check(retained.all { it()==null })
        check(attempts == if (mode in setOf("repeated","voice")) 2 else 1)
        check(taken == when(mode) {
            "voice" -> 2
            "lost","exception","rejected" -> 1
            else -> 0
        })
        check(receiver.chat.get()==receiver.voice.get() && receiver.chat.get()==if(mode=="voice") 1 else 0)
        when(mode) {
            "lost" -> check(result.exceptionOrNull() is CancellationException)
            "exception" -> check(result.exceptionOrNull() is IllegalStateException)
            else -> check(result.getOrThrow()==(mode=="voice"))
        }
        println("R3GUARD|$mode|attempts=$attempts|taken=$taken|chat=${receiver.chat.get()}|speech=${receiver.voice.get()}")
    }

    @Test fun voiceOnly() = probe("voice")
    @Test fun repeatedConflict() = probe("repeated")
    @Test fun noListener() = probe("absent")
    @Test fun expiresAtTake() = probe("expired")
    @Test fun cancelledAfterTake() = probe("lost")
    @Test fun throwsAfterTake() = probe("exception")
    @Test fun falseAfterTake() = probe("rejected")
    @Test fun ambiguousAck() = probe("ambiguous")
    @Test fun revokedAfterConflict() = probe("revoked")

    private fun overlapping(hold:Boolean) = runBlocking {
        val handoff = SearchHandoff { true }
        val release = CountDownLatch(1)
        val entered = CompletableDeferred<Unit>()
        val writer = launch(Dispatchers.IO) {
            SearchPublication.plannerWrite {
                entered.complete(Unit)
                check(release.await(10,TimeUnit.SECONDS))
            }
        }
        var rounds=0
        try {
            withTimeout(5_000) { entered.await() }
            val start=System.nanoTime()
            val result=withTimeout(5_000) {
                handoff.send { valid ->
                    rounds++
                    if (valid()) SearchHandoff.Outcome.ACCEPTED else {
                        if (!hold) release.countDown()
                        handoff.invalidated()
                    }
                }
            }
            val ms=(System.nanoTime()-start)/1_000_000
            check(result!=hold && rounds==if(hold) 1 else 2)
            if (hold) check(ms in 1_400..3_000)
            println("R3GUARD|writer|held=$hold|rounds=$rounds|accepted=$result|ms=$ms")
        } finally {
            release.countDown()
            writer.join()
        }
    }

    @Test fun writerExits()=overlapping(false)
    @Test fun writerTimeout()=overlapping(true)

    private fun room(partial:Boolean) {
        val queue = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val future = worker.submit<Unit> { runBlocking { withTimeout(30_000) { exercise(partial) } } }
            val start=System.nanoTime()
            while (!future.isDone && System.nanoTime()-start<40_000_000_000L) {
                if (!queue.isIdle) queue.runOneTask() else Thread.yield()
            }
            future.get(1,TimeUnit.SECONDS)
        } finally { worker.shutdownNow() }
    }

    private suspend fun exercise(partial:Boolean) {
        val ctx=RuntimeEnvironment.getApplication()
        val prefs=UserPrefs(ctx)
        val scope=checkNotNull(prefs.currentChatHistoryScope())
        check(com.example.asu.monitor.ModeStore(ctx).set(com.example.asu.core.AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        val name="handoff-${System.nanoTime()}.db"
        val db=AppDatabase.create(ctx,name,true)
        try {
            val id="r3-claim"
            val goal=if(partial) "Cari jati lalu cari pinus" else "Cari jati"
            val chain=ChainState(id,goal,false,1,0,0,"",requestSequence=19)
            val items=if(partial) listOf("jati","pinus") else listOf("jati")
            val row=PlannerEntity(id,goal,PlannerStatus.PLANNED,
                PlannerEntity.serializeSteps(items.map { PlanStep(it,"find","webSearch",it) }),
                stageChainState=StageChainStore.toJson(chain).toString())
            check(ManagedPlan.publish(db,ctx,row,scope))
            val dao=db.plannerDao()
            val calls=AtomicInteger()
            val engine=MultiStepPlanner(dao,AsuChatOrchestrator(db,prefs).memoryManager)
            engine.actionDispatchOverride={ _,target,_,_,_,_,_,_ ->
                calls.incrementAndGet()
                WebActionExecutor({_,_,_,_->null},searchWeb={
                    if(it=="pinus") emptyList() else listOf(WebSearchHit("jati","https://example.org/jati","test"))
                }).executeWebSearch(target,ctx)
            }
            val outcome=engine.executeQueuedPlan(row,ctx)
            check(outcome.goalVerified!=partial && StageFollowUp.isFinished(outcome.status)) { outcome.status }
            val rounds=AtomicInteger()
            val claims=AtomicInteger()
            val barrier=CyclicBarrier(2)
            val offers=AtomicInteger()
            val loserFinished=CompletableDeferred<Unit>()
            val receiver=object:Receiver() {
                override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
                    offers.incrementAndGet()
                    return super.onSearchReady(speech,take)
                }
            }
            suspend fun follow() {
                var lost=false
                val chat=AsuChatOrchestrator(db,prefs)
                val observer=object:PlannerDao by dao {
                    override suspend fun compareAndSet(expected:PlannerEntity,next:PlannerEntity):Int {
                        if ("partialOffered" in next.stageChainState) {
                            claims.incrementAndGet()
                            barrier.await(10,TimeUnit.SECONDS)
                        }
                        val result=dao.compareAndSet(expected,next)
                        if ("partialOffered" in next.stageChainState) {
                            lost=result==0
                            if (!lost) withTimeout(10_000) { loserFinished.await() }
                        }
                        return result
                    }
                    override suspend fun searchSnapshot(expected:PlannerEntity,partial:Boolean):List<String>? {
                        val raw=dao.searchSnapshot(expected,partial)
                        if (rounds.incrementAndGet()==3 && !partial) SearchPublication.plannerWrite { Unit }
                        return raw
                    }
                }
                chat.javaClass.getDeclaredField("plannerDao").apply { isAccessible=true }.set(chat,observer)
                chat.withCurrentConversationScope {
                    chat.runStageFollowUp(id,19,id,outcome.status,goal,false,1,0,0,"",ctx,receiver,outcome.goalState)
                }
                if (lost) loserFinished.complete(Unit)
            }
            if(partial) coroutineScope { List(2) { async(Dispatchers.IO) { follow() } }.awaitAll() }
            else follow()
            follow()
            val history=db.chatDao().getRecentMessages(20).filter { "https://example.org/jati" in it.content }
            println("OBS|partial=$partial|status=${outcome.status}|calls=$calls|claims=$claims|offers=$offers|rounds=$rounds|history=${history.size}|retired=${dao.getTask(id)?.stageChainState==RETIRED_CHAIN}")
            check(calls.get()==items.size && offers.get()==1 && history.size==1)
            check(("Bagian yang belum tersedia — pinus" in history.single().content)==partial)
            check(claims.get()==if(partial) 2 else 0)
            check(rounds.get()==4)
            println("R3GUARD|room|partial=$partial|calls=$calls|claims=$claims|offers=$offers|rounds=$rounds|history=${history.size}")
        } finally {
            db.close()
            ctx.deleteDatabase(name)
            StageChainStore.clearAllForTest()
        }
    }
    @LooperMode(LooperMode.Mode.PAUSED)
    @Test fun competingPartial()=room(true)
    @LooperMode(LooperMode.Mode.PAUSED)
    @Test fun historyOnly()=room(false)
}
