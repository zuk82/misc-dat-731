package com.example.asu.chat

import android.app.Application
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class Receipt21ATest {
    @Test fun enqueueAndCallbacks() {
        val q = SpeechQueue()
        check(!q.submit(false) { error("not initialized") })
        check(!q.submit(true) { TextToSpeech.ERROR } && q.state == SpeechQueue.State.REJECTED)
        check(!q.submit(true) { throw IllegalStateException() } && q.state == SpeechQueue.State.AMBIGUOUS)
        var id = ""
        check(q.submit(true) { id = it; TextToSpeech.SUCCESS })
        check(q.state == SpeechQueue.State.ENQUEUED && !q.finish("stale",true))
        check(q.finish(id,true) && q.state == SpeechQueue.State.COMPLETED && !q.finish(id,true))
        check(q.submit(true) { id = it; TextToSpeech.SUCCESS })
        q.cancel()
        check(!q.finish(id,true) && q.state == SpeechQueue.State.CANCELLED)
    }

    @Test fun cancellationCannotEraseTake() = runBlocking {
        for (post in listOf(false,true)) {
            val h = SearchHandoff { true }
            var uses = 0
            val task = launch(start = CoroutineStart.LAZY) {
                val parent = coroutineContext.job
                val sink = object : ChatOrchestratorListener by NoopChatListener {
                    override fun readyForResult() = true
                    override fun onSearchReady(speech: Boolean, take: () -> String?): Boolean {
                        if (!post) parent.cancel()
                        val received = take() != null
                        if (received) uses++
                        if (post) parent.cancel()
                        return received
                    }
                }
                h.offer(sink,false,"test") { true }
            }
            task.start()
            task.join()
            check(task.isCancelled && uses == if (post) 1 else 0)
            check(h.receipt(false) == if (post) SearchHandoff.Receipt.ACCEPTED else SearchHandoff.Receipt.CANCELLED)
        }
    }

    @Test fun timeoutBeforeAndAfter() = runBlocking {
        val h = SearchHandoff { true }
        var uses = 0
        val sink = object : ChatOrchestratorListener by NoopChatListener {
            override fun readyForResult() = true
            override fun onSearchReady(speech: Boolean,take: () -> String?): Boolean {
                if (take() == null) return false
                uses++
                return true
            }
        }
        check(withTimeoutOrNull(0L) { h.offer(sink,false,"value") { true } } == null)
        check(h.receipt(false) == SearchHandoff.Receipt.NOT_OFFERED)
        val result = withTimeoutOrNull<Boolean>(500L) {
            check(h.send { h.offer(sink,false,"value",it) })
            awaitCancellation()
        }
        check(result == null && uses == 1 && h.receipt(false) == SearchHandoff.Receipt.ACCEPTED)
        check(h.offer(sink,false,"value") { true } == SearchHandoff.Outcome.STOP)
    }

    @Test fun exceptionAfterTakeCannotReplay() = runBlocking {
        val h = SearchHandoff { true }
        var uses = 0
        val sink = object : ChatOrchestratorListener by NoopChatListener {
            override fun readyForResult() = true
            override fun onSearchReady(speech: Boolean,take: () -> String?): Boolean {
                check(take() != null)
                uses++
                error("lost acknowledgement")
            }
        }
        check(runCatching { h.offer(sink,false,"value") { true } }.isFailure)
        check(h.receipt(false) == SearchHandoff.Receipt.AMBIGUOUS)
        check(h.offer(sink,false,"value") { true } == SearchHandoff.Outcome.STOP && uses == 1)
    }
}
