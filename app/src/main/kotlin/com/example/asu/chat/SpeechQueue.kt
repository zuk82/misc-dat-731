package com.example.asu.chat

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Handler
import android.os.Looper
import java.util.UUID

/** Only production sinks can confirm enqueue. Test listeners can acknowledge
 * receipt of a message, which says nothing about a speech engine. */
internal interface SpeechSink {
    fun uncertainEnqueue(): Boolean
    fun enqueue(text: String, binding: MessageBinding): Boolean
}

/** Main-owned. No content, engine or owner survives in the receipt. */
internal class SpeechQueue {
    enum class State { IDLE, OFFERED, ENQUEUED, REJECTED, COMPLETED, AMBIGUOUS, CANCELLED }
    var state = State.IDLE
        private set
    private var active: String? = null

    fun cancel() {
        active = null
        state = State.CANCELLED
    }

    fun submit(ready: Boolean, action: (String) -> Int): Boolean {
        val id = UUID.randomUUID().toString()
        active = id
        state = State.OFFERED
        val code = try { if (ready) action(id) else TextToSpeech.ERROR }
        catch (_: Exception) {
            if (active == id) { active = null; state = State.AMBIGUOUS }
            return false
        }
        if (active != id) return false
        if (code != TextToSpeech.SUCCESS) {
            state = State.REJECTED
            active = null
            return false
        }
        state = State.ENQUEUED
        return true
    }

    fun finish(id: String?, completed: Boolean): Boolean {
        if (id == null || active != id || state != State.ENQUEUED) return false
        active = null
        state = if (completed) State.COMPLETED else State.AMBIGUOUS
        return true
    }

    fun speak(engine: TextToSpeech?, text: String, binding: MessageBinding,
              current: () -> Boolean, status: (Boolean) -> Unit = {}): Boolean =
        submit(engine != null && current() && text.isNotBlank()) { id ->
            val target = engine ?: return@submit TextToSpeech.ERROR
            val main = Handler(Looper.getMainLooper())
            val listener = object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    main.post {
                        if (active == id && id == utteranceId && current() && binding.current()) status(true)
                    }
                }
                private fun end(utteranceId: String?, done: Boolean) {
                    main.post {
                        if (id == utteranceId && current() && binding.current() && finish(id, done)) status(false)
                    }
                }
                override fun onDone(utteranceId: String?) = end(utteranceId, true)
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = end(utteranceId, false)
                override fun onStop(utteranceId: String?, interrupted: Boolean) = end(utteranceId, false)
            }
            if (target.setOnUtteranceProgressListener(listener) != TextToSpeech.SUCCESS ||
                target.voice?.isNetworkConnectionRequired != false || !current() || !binding.take())
                TextToSpeech.ERROR
            else target.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        }
}
