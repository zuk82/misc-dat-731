package com.example.asu.chat

import com.example.asu.core.DeliveryAuthority
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

enum class LocalChannel { USER, CHAT, UPDATE, SPEECH }

/** A result is held by the sender until the synchronous Main recipient consumes it.
 * Each channel has a distinct validation and a distinct one-use capability. */
internal class LocalDelivery(
    private val window: DeliveryAuthority.Window,
    private val listener: ChatOrchestratorListener,
    private val current: () -> Boolean
) {
    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
    suspend fun send(channel: LocalChannel, text: String): Boolean = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()[Job]!!
        job.ensureActive()
        if (!window.current() || !current()) return@withContext false
        val offer = window.arm() ?: return@withContext false
        val payload = AtomicReference(text)
        val cancel = job.invokeOnCompletion(onCancelling = true, invokeImmediately = true) {
            offer.close()
            payload.set(null)
        }
        try {
            withContext(Dispatchers.Main.immediate) {
                val thread = Thread.currentThread()
                var received = false
                val acknowledged = listener.onLocalReady(channel) {
                    if (Thread.currentThread() !== thread || !job.isActive || !offer.take()) null
                    else payload.getAndSet(null)?.also { received = true }
                }
                received && acknowledged
            }
        } finally {
            offer.close()
            payload.set(null)
            cancel.dispose()
        }
    }
}
