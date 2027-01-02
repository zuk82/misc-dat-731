package com.example.asu.chat

import android.app.Application
import com.example.asu.core.SearchPublication
import java.time.Duration
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class Claim21ATest {
    private fun key() = SearchHandoff.Identity("session","mandate",UUID.randomUUID().toString(),"r",1,false)
    private fun reconstruct(id: SearchHandoff.Identity) =
        SearchHandoff.claimed(id.copy(), setOf("r"), System.currentTimeMillis())

    @Test fun twoSuccessorsAndIndependentWork() = runBlocking {
        val id = key()
        val a = reconstruct(id)
        val b = reconstruct(id)
        val gate = CompletableDeferred<Unit>()
        val claims = listOf(a,b).map { h -> async(Dispatchers.Default) { gate.await(); h.beginDelivery() } }
        gate.complete(Unit)
        check(claims.awaitAll().count { it } == 1)
        check(reconstruct(id.copy(partial=true)).beginDelivery())
        check(reconstruct(key()).beginDelivery())
        var uses = 0
        val sink = object : ChatOrchestratorListener by NoopChatListener {
            override fun readyForResult() = true
            override fun onSearchReady(speech: Boolean,take: () -> String?): Boolean {
                if (take() == null) return false
                uses++
                return true
            }
        }
        check(a.send { stable ->
            SearchPublication.priorityWrite("other") {}
            a.offer(sink,false,"payload",stable)
        })
        check(!b.send { b.offer(sink,false,"payload",it) })
        check(uses == 1)
    }

    @Test fun secondOfferRejectsRetainedTokenAndThirdArm() = runBlocking {
        for (millis in listOf(1499L,1500L,1501L,1650L)) {
            val id = key()
            var arms = 0
            var old: (() -> String?)? = null
            val listener = object : ChatOrchestratorListener by NoopChatListener {
                override fun readyForResult() = true
                override fun onSearchReady(speech: Boolean,take: () -> String?): Boolean {
                    arms++
                    if (arms == 1) {
                        old = take
                        check(take() == null)
                        return false
                    }
                    check(arms == 2 && old!!() == null)
                    ShadowSystemClock.simulateDeepSleep(Duration.ofMillis(millis))
                    val value = take()
                    check(take() == null)
                    return value != null
                }
            }
            check(reconstruct(id).offer(listener,false,"body") { false } == SearchHandoff.Outcome.CONFLICT)
            val outcome = reconstruct(id).offer(listener,false,"body") { true }
            check((outcome == SearchHandoff.Outcome.ACCEPTED) == (millis < 1500))
            check(reconstruct(id).offer(listener,false,"body") { true } == SearchHandoff.Outcome.STOP)
            check(arms == 2 && old!!() == null)
            if (millis >= 1500) check(!reconstruct(id).current())
        }
    }

    @Test fun sharedClockAcrossChannels() = runBlocking {
        val id = key()
        val a = reconstruct(id)
        check(a.invalidated() == SearchHandoff.Outcome.CONFLICT)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMillis(1000))
        val next = reconstruct(id)
        check(next.invalidated() == SearchHandoff.Outcome.CONFLICT)
        ShadowSystemClock.simulateDeepSleep(Duration.ofMillis(500))
        check(!next.current())
        val sink = object : ChatOrchestratorListener by NoopChatListener {
            override fun readyForResult() = true
            override fun onSearchReady(speech: Boolean,take: () -> String?): Boolean = error("expired")
        }
        check(next.offer(sink,true,"late") { true } == SearchHandoff.Outcome.STOP)
    }
}
