package com.example.asu

import com.example.asu.core.StructuredErrorLogger
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.asu.chat.AsuChatOrchestrator
import com.example.asu.chat.ChatOrchestratorListener
import com.example.asu.chat.VoiceCapture
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Interaksi suara dari Beranda: mendengar, memproses lewat otak yang sama dengan Chat,
 * lalu menjawab. Mengatur gelombang dan teks keadaan di Beranda.
 */
class VoiceInteractionController(
    private val fragment: Fragment,
    private val waveform: VoiceWaveformView,
    private val tvHint: TextView,
    private val tvReply: TextView,
    private val onFinished: () -> Unit
) : ChatOrchestratorListener {

    private enum class Outcome { SUCCESS, FAILED, WAITING, NONE }

    private val ctx: Context = fragment.requireContext().applicationContext
    private val prefs = UserPrefs(ctx)
    private val orchestrator = (ctx as? AsuApplication)?.chatOrchestrator
        ?: AsuChatOrchestrator(AppDatabase.getInstance(ctx), prefs)
    private val handler = Handler(Looper.getMainLooper())

    private val capture = VoiceCapture()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null

    private var listening = false
    private var speaking = false
    private var processing = false
    private var outcome: Outcome = Outcome.NONE
    private var lastAiText = ""
    private var job: Job? = null
    private var released = false
    private var clearScheduled = false

    private val clearOutcomeRunnable = Runnable {
        clearScheduled = false
        outcome = Outcome.NONE
        render()
        onFinished()
    }

    // ---------- Dipanggil dari Beranda ----------

    fun toggle() {
        if (released) return
        if (processing) {
            Toast.makeText(ctx, "aSu masih memproses perintah sebelumnya", Toast.LENGTH_SHORT).show()
            return
        }
        if (listening) {
            recognizer?.stopListening()
            return
        }
        stopSpeaking()
        capture.begin(ctx, fragment.viewLifecycleOwner, fragment.requireActivity().activityResultRegistry, ::startListening)
    }

    fun cancelListening() {
        capture.stopDirect()
        if (listening && !usingSystemDialog) {
            recognizer?.cancel()
            listening = false
            render()
        }
    }

    fun release() {
        released = true
        capture.cancel()
        job?.cancel()
        handler.removeCallbacksAndMessages(null)
        try {
            recognizer?.destroy()
        } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuVoice", "SPEECH_RECOGNIZER_DESTROY_FAILED", error)
            }
        recognizer = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuVoice", "TTS_SHUTDOWN_FAILED", error)
            }
        tts = null
        waveform.setState(VoiceWaveformView.State.IDLE)
    }

    // ---------- Mendengar ----------

    private fun startListening(request: VoiceCapture.Request) {
        val fallbackComponent = if (SpeechRecognizer.isRecognitionAvailable(ctx)) null else findRecognizerComponent()
        if (fallbackComponent == null && !SpeechRecognizer.isRecognitionAvailable(ctx)) {
            startSystemDialog(request)
            return
        }
        handler.removeCallbacks(clearOutcomeRunnable)
        clearScheduled = false
        outcome = Outcome.NONE
        tvReply.text = ""
        tvReply.visibility = android.view.View.GONE

        try {
            recognizer?.destroy()
            val r = if (fallbackComponent != null) SpeechRecognizer.createSpeechRecognizer(ctx, fallbackComponent) else SpeechRecognizer.createSpeechRecognizer(ctx)
            r.setRecognitionListener(recognitionListener(request))
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer = r
            listening = true
            waveform.setLevel(0f)
            render()
            r.startListening(intent)
        } catch (e: Exception) {
            listening = false
            render()
            startSystemDialog(request)
        }
    }

    private fun recognitionListener(request: VoiceCapture.Request) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            handler.post { if (request.live()) render() }
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            if (request.live()) waveform.setLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            handler.post {
                if (!request.live()) return@post
                listening = false

                // Android SpeechRecognizer can report ERROR_INSUFFICIENT_PERMISSIONS
                // even after aSu's runtime permission check passed (OEM/provider issue).
                // Do not ask the user to grant an already-granted permission again:
                // release the direct recognizer and try Android's system speech UI once.
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    val micGranted = ContextCompat.checkSelfPermission(
                        ctx, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (micGranted && !usingSystemDialog) {
                        try {
                            recognizer?.destroy()
                        } catch (destroyError: Exception) {
                            StructuredErrorLogger.warn(
                                "aSuVoice", "SPEECH_RECOGNIZER_FALLBACK_DESTROY_FAILED", destroyError
                            )
                        }
                        recognizer = null
                        render()
                        showReply("Layanan pengenal suara menolak akses meski izin mikrofon aSu aktif. Mencoba jalur suara sistem…")
                        startSystemDialog(request)
                        return@post
                    }
                }

                capture.cancel()
                val message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Tidak terdengar. Coba lagi."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Android menolak akses mikrofon. Periksa kembali izin mikrofon aSu."
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Pengenalan suara butuh koneksi internet."
                    else -> "Pengenalan suara gagal (kode $error)."
                }
                render()
                showReply(message)
                handler.postDelayed({
                    if (request.window.current() && !released && !listening && !processing && !speaking) {
                        tvReply.text = ""
                        tvReply.visibility = android.view.View.GONE
                    }
                }, 2500L)
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
            request.result(text) { acceptVoice(it, request) }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!partial.isNullOrBlank()) {
                handler.post { if (request.live() && listening) showReply("“$partial”") }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    // ---------- Cadangan: dialog suara bawaan sistem ----------

    private var usingSystemDialog = false

    private fun findRecognizerComponent(): android.content.ComponentName? {
        return try {
            val services = ctx.packageManager.queryIntentServices(
                Intent(android.speech.RecognitionService.SERVICE_INTERFACE), 0
            )
            val info = services.firstOrNull()?.serviceInfo ?: return null
            android.content.ComponentName(info.packageName, info.name)
        } catch (_: Exception) {
            null
        }
    }

    private fun startSystemDialog(request: VoiceCapture.Request) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Silakan bicara")
        }
        try {
            usingSystemDialog = true
            listening = true
            waveform.setLevel(0.45f)
            render()
            request.dialog(intent) { acceptVoice(it, request) }
        } catch (e: Exception) {
            usingSystemDialog = false
            listening = false
            render()
            showReply("Layanan pengenalan suara sistem tidak tersedia atau gagal dibuka. Periksa layanan Speech Recognition Android.")
        }
    }

    private fun acceptVoice(text: String?, request: VoiceCapture.Request) {
        if (released || !fragment.isResumed || !request.window.current()) return
        usingSystemDialog = false
        listening = false
        if (text.isNullOrBlank()) {
            render()
            showReply("Tidak terdengar. Coba lagi.")
        } else {
            runCommand(text.trim(), request)
        }
    }

    // ---------- Memproses ----------

    private fun runCommand(text: String, request: VoiceCapture.Request) {
        processing = true
        outcome = Outcome.NONE
        lastAiText = ""
        showReply("“$text”")
        render()
        job = fragment.viewLifecycleOwner.lifecycleScope.launch {
            try {
                orchestrator.handleVoice(text, ctx, this@VoiceInteractionController, request.window)
            } catch (e: Exception) {
                lastAiText = "Error: ${e.message ?: "tidak diketahui"}"
            }
            // Diposting agar berjalan setelah semua pesan dari orkestrator diterima
            handler.post {
                processing = false
                outcome = classify(lastAiText)
                render()
                if (outcome == Outcome.NONE && !speaking) onFinished()
            }
        }
    }

    private fun classify(text: String): Outcome {
        val t = text.trim()
        return when {
            t.startsWith("✅") || t.startsWith("Aksi berhasil") ||
                t.contains("Output Termux (Sukses)") -> Outcome.SUCCESS
            t.startsWith("❌") || t.startsWith("🛑") || t.startsWith("⚠") ||
                t.startsWith("Aksi gagal") || t.startsWith("Aksi ditolak") ||
                t.startsWith("Gagal mengirim") || t.startsWith("Status aksi tidak") ||
                t.startsWith("Error:") || t.contains("(Gagal") -> Outcome.FAILED
            t.startsWith("⏸") || t.startsWith("⏳") ||
                t.startsWith("Perintah berhasil dikirim") ||
                t.contains("Persetujuan diperlukan") -> Outcome.WAITING
            else -> Outcome.NONE
        }
    }

    // ---------- Menjawab ----------

    private fun speak(raw: String) {
        if (released || !prefs.voiceOn) return
        val clean = raw
            .replace(Regex("[\\p{So}\\p{Cs}\\uFE0F]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) return
        val text = if (clean.length > 600) clean.substring(0, 600) else clean

        if (tts == null) {
            pendingSpeech = text
            tts = TextToSpeech(ctx) { status ->
                handler.post {
                    if (released) return@post
                    val engine = tts
                    if (status == TextToSpeech.SUCCESS && engine != null) {
                        val result = engine.setLanguage(Locale.forLanguageTag("id-ID"))
                        ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                            result != TextToSpeech.LANG_NOT_SUPPORTED
                        if (ttsReady) {
                            engine.setOnUtteranceProgressListener(utteranceListener)
                            pendingSpeech?.let {
                                pendingSpeech = null
                                speakNow(it)
                            }
                        }
                    }
                }
            }
            return
        }
        if (ttsReady) speakNow(text) else pendingSpeech = text
    }

    private fun speakNow(text: String) {
        val engine = tts ?: return
        try {
            speaking = true
            render()
            val code = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "voice_${System.currentTimeMillis()}")
            if (code != TextToSpeech.SUCCESS) {
                speaking = false
                render()
            }
        } catch (_: Exception) {
            speaking = false
            render()
        }
    }

    private fun stopSpeaking() {
        try {
            tts?.stop()
        } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuVoice", "TTS_STOP_FAILED", error)
            }
        speaking = false
    }

    private val utteranceListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}

        override fun onDone(utteranceId: String?) {
            handler.post {
                speaking = false
                render()
                if (!processing && outcome == Outcome.NONE) onFinished()
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            handler.post {
                speaking = false
                render()
            }
        }
    }

    // ---------- Pendengar dari orkestrator (sama dengan Chat) ----------

    override fun readyForResult() = !released && fragment.isResumed && fragment.view != null

    override fun onUserMessageAdded(text: String) {}

    override fun onAiMessageAdded(text: String) {
        handler.post {
            if (text.isNotBlank() && !text.startsWith("Langkah ")) {
                lastAiText = text
                showReply(text)
            }
        }
    }

    override fun onAiMessageUpdated(text: String) {
        handler.post {
            if (text.isNotBlank()) {
                lastAiText = text
                showReply(text)
            }
        }
    }

    override fun onSpeechRequested(text: String) {
        handler.post { speak(text) }
    }

    override fun onProcessingStateChanged(isProcessing: Boolean) {
        handler.post {
            processing = isProcessing
            render()
        }
    }

    // ---------- Tampilan ----------

    private fun showReply(text: String) {
        val short = if (text.length > 160) text.substring(0, 160) + "…" else text
        tvReply.text = short
        tvReply.visibility = android.view.View.VISIBLE
    }

    private fun render() {
        if (released) return
        val showingOutcome = !listening && !speaking && !processing && outcome != Outcome.NONE

        val state = when {
            listening -> VoiceWaveformView.State.LISTENING
            speaking -> VoiceWaveformView.State.SPEAKING
            processing -> VoiceWaveformView.State.EXECUTING
            showingOutcome && outcome == Outcome.SUCCESS -> VoiceWaveformView.State.SUCCESS
            showingOutcome && outcome == Outcome.FAILED -> VoiceWaveformView.State.FAILED
            showingOutcome && outcome == Outcome.WAITING -> VoiceWaveformView.State.EXECUTING
            else -> VoiceWaveformView.State.IDLE
        }
        waveform.setState(state)

        val (hint, colorRes) = when {
            listening -> Pair("Mendengarkan…", R.color.asu_status_on)
            speaking -> Pair("Menjawab…", R.color.asu_primary)
            processing -> Pair("Memproses perintah…", R.color.asu_status_monitor)
            showingOutcome && outcome == Outcome.SUCCESS -> Pair("Berhasil", R.color.asu_status_on)
            showingOutcome && outcome == Outcome.FAILED -> Pair("Gagal", R.color.asu_status_error)
            showingOutcome && outcome == Outcome.WAITING -> Pair("Menunggu persetujuanmu", R.color.asu_status_monitor)
            else -> Pair("aSu siap menerima perintahmu.", R.color.asu_text_muted)
        }
        tvHint.text = hint
        tvHint.setTextColor(ContextCompat.getColor(ctx, colorRes))

        if (showingOutcome && !clearScheduled) {
            clearScheduled = true
            handler.postDelayed(clearOutcomeRunnable, 3000L)
        }
    }
}
