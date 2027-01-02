package com.example.asu.chat

import com.example.asu.llm.TurnModality

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.asu.core.DiagnosticLog as Log
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.asu.R
import com.example.asu.AsuApplication
import com.example.asu.files.FileReader
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ChatDao
import com.example.asu.prefs.UserPrefs
import com.example.asu.data.TermuxJobManager
import com.example.asu.policy.Redactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class ChatActivity : AppCompatActivity(), ChatOrchestratorListener {

    private lateinit var adapter: ChatAdapter
    private val messagesList = mutableListOf<ChatMessage>()
    private lateinit var orchestrator: AsuChatOrchestrator
    private lateinit var chatDao: ChatDao
    private lateinit var prefs: UserPrefs

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private var ttsGeneration = 0

    private var speechRecognizer: SpeechRecognizer? = null
    @Volatile private var isListening = false
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var isAiProcessing = false
    private var activeAiJob: Job? = null
    @Volatile private var acceptingResults = false
    override fun readyForResult() = acceptingResults
    private var messageVersion = 0L
    private var activationTimeout: Runnable? = null
    private var pendingActivationCallback: (() -> Unit)? = null

    private val draftController = WhatsAppDraftController(this) { onAiMessageAdded(it) }

    private val speechRecognizerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!spokenText.isNullOrBlank()) {
                findViewById<EditText>(R.id.etMessage).setText(spokenText)
                sendMessage(spokenText)
            }
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) startSpeechToText()
        else Toast.makeText(this, "Izin mikrofon diperlukan", Toast.LENGTH_SHORT).show()
    }

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val fileText = FileReader.readAttachment(applicationContext, uri)
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed) {
                        findViewById<EditText>(R.id.etMessage).setText("[Isi File]:\n$fileText")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)

        prefs = UserPrefs(this)
        val database = AppDatabase.getInstance(this)
        chatDao = database.chatDao()
        orchestrator = (applicationContext as? AsuApplication)?.chatOrchestrator
            ?: AsuChatOrchestrator(database, prefs)

        val recyclerView = findViewById<RecyclerView>(R.id.chatRecyclerView)
        adapter = ChatAdapter()
        recyclerView.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        recyclerView.adapter = adapter
        // Replace the loading row in place so an empty holder cannot overlap the reply.
        (recyclerView.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false

        loadHistory()

        findViewById<ImageButton>(R.id.btnSend).setOnClickListener {
            val text = findViewById<EditText>(R.id.etMessage).text.toString().trim()
            if (text.isNotEmpty()) sendMessage(text)
        }

        findViewById<ImageButton>(R.id.btnAttach).setOnClickListener {
            filePickerLauncher.launch("*/*")
        }

        findViewById<ImageButton>(R.id.btnClearChat).setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) {
                prefs.currentChatHistoryScope()?.let { scope ->
                    chatDao.clearMessagesForScope(scope.profileId, scope.sessionId)
                    prefs.rotateChatHistorySession()
                    FileHistory(database).clear(this@ChatActivity, scope)
                }
                withContext(Dispatchers.Main) {
                    clearChatUi()
                    Toast.makeText(this@ChatActivity, "Percakapan dihapus", Toast.LENGTH_SHORT).show()
                }
            }
        }

        findViewById<ImageButton>(R.id.btnMic).setOnClickListener {
            if (isListening) {
                stopSpeechRecognition()
            } else {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startSpeechToText()
                } else {
                    requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }

        lifecycleScope.launch(Dispatchers.IO) {
            TermuxJobManager.reconcileDanglingJobs(applicationContext)
        }

        if (intent.getBooleanExtra(EXTRA_START_VOICE, false)) {
            handleVoiceTrigger()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_START_VOICE, false)) {
            handleVoiceTrigger()
        }
    }

    private fun handleVoiceTrigger() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startSpeechToText()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun addMessage(message: ChatMessage) {
        messageVersion++
        if (!message.binding.current()) return
        messagesList.removeAll { !it.binding.current() }
        messagesList.add(message)
        adapter.submitList(messagesList.toList()) {
            if (messagesList.isNotEmpty()) {
                findViewById<RecyclerView>(R.id.chatRecyclerView).scrollToPosition(messagesList.size - 1)
            }
        }
    }

    private fun updateLastMessage(newText: String) {
        if (messagesList.isNotEmpty()) {
            val lastIdx = messagesList.size - 1
            val lastMsg = messagesList[lastIdx]
            if (!lastMsg.binding.current()) return
            messagesList[lastIdx] = lastMsg.copy(text = newText)
            adapter.submitList(messagesList.toList()) {
                if (messagesList.isNotEmpty()) {
                    findViewById<RecyclerView>(R.id.chatRecyclerView).scrollToPosition(messagesList.size - 1)
                }
            }
        }
    }

    private fun clearChatUi() {
        messagesList.clear()
        adapter.submitList(emptyList())
    }

    override fun onResume() {
        super.onResume()
        acceptingResults = true
        lifecycleScope.launch {
            orchestrator.publishWaitingResults(applicationContext, this@ChatActivity)
        }
    }

    override fun onPause() {
        acceptingResults = false
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        setupTts()
    }

    override fun onStop() {
        stopSpeechRecognition()
        releaseTts()
        super.onStop()
    }

    private fun setupTts() {
        if (tts != null || isFinishing || isDestroyed) return
        val currentGen = ++ttsGeneration
        val holder = arrayOfNulls<TextToSpeech>(1)

        try {
            val engine = TextToSpeech(applicationContext) { status ->
                runOnUiThread {
                    val candidate = holder[0] ?: return@runOnUiThread
                    if (currentGen != ttsGeneration || isFinishing || isDestroyed || tts !== candidate) {
                        try { candidate.shutdown() } catch (e: Exception) { Log.w(TAG, "TTS_STALE_ENGINE_SHUTDOWN_FAILED (${e.javaClass.simpleName})") }
                        return@runOnUiThread
                    }
                    if (status == TextToSpeech.SUCCESS) {
                        try {
                            val result = candidate.setLanguage(Locale.forLanguageTag("id-ID"))
                            ttsReady = result >= TextToSpeech.LANG_AVAILABLE
                        } catch (e: Exception) {
                            Log.w(TAG, "Gagal setLanguage TTS", e)
                            ttsReady = false
                        }
                    } else {
                        ttsReady = false
                    }
                }
            }
            holder[0] = engine
            tts = engine
        } catch (e: Exception) {
            Log.e(TAG, "Gagal menginisialisasi TextToSpeech", e)
            tts = null
            ttsReady = false
        }
    }

    private fun releaseTts() {
        ttsGeneration++
        ttsReady = false
        val engine = tts
        tts = null
        try { engine?.stop() } catch (e: Exception) { Log.w(TAG, "TTS_STOP_FAILED_DURING_RELEASE (${e.javaClass.simpleName})") }
        try { engine?.shutdown() } catch (e: Exception) { Log.w(TAG, "TTS_SHUTDOWN_FAILED_DURING_RELEASE (${e.javaClass.simpleName})") }
    }

    private fun speakSafely(text: String, binding: MessageBinding) {
        if (!ttsReady || isFinishing || isDestroyed) return
        val engine = tts ?: return
        try {
            val truncated = if (text.length > 2000) text.substring(0, 2000) else text
            val utteranceId = "chat_${System.currentTimeMillis()}"

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {}
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {}
            })

            if (!readyForResult() || tts !== engine || !ttsReady ||
                engine.voice?.isNetworkConnectionRequired != false || !binding.take()) return
            engine.speak(truncated, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memutar TTS", e)
        }
    }

    private fun loadHistory() {
        val version = messageVersion
        lifecycleScope.launch(Dispatchers.IO) {
            val scope = prefs.currentChatHistoryScope()
            val binding = MessageBinding()
            val history = scope?.let { chatDao.getRecentMessagesForScope(it.profileId, it.sessionId, 20) }.orEmpty()
            val current = scope != null && prefs.isCurrentChatHistoryScope(scope)
            withContext(Dispatchers.Main) {
                if (!isFinishing && !isDestroyed && current && binding.current() && version == messageVersion) {
                    messagesList.clear()
                    history.reversed().forEach { msg ->
                        messagesList.add(ChatMessage(msg.content, msg.role == "user", binding = binding))
                    }
                    adapter.submitList(messagesList.toList()) {
                        if (messagesList.isNotEmpty()) {
                            findViewById<RecyclerView>(R.id.chatRecyclerView).scrollToPosition(messagesList.size - 1)
                        }
                    }
                }
            }
        }
    }

    private fun sendMessage(text: String) {
        if (isAiProcessing || activeAiJob?.isActive == true) {
            Toast.makeText(this, "Harap tunggu, respon sebelumnya sedang diproses...", Toast.LENGTH_SHORT).show()
            return
        }
        dismissModeActivation()
        findViewById<EditText>(R.id.etMessage).setText("")
        activeAiJob = lifecycleScope.launch {
            if (TurnModality.localReply(text) == null && RecoveryTurn.parse(text) == null &&
                draftController.handle(text, this@ChatActivity, this@ChatActivity)) return@launch
            orchestrator.handleMessage(text, applicationContext, this@ChatActivity)
        }
    }

    override fun onChatHistoryScopeChanged() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                messagesList.clear()
                adapter.submitList(emptyList())
            }
        }
    }

    override fun onUserMessageAdded(text: String) {
        val binding = MessageBinding()
        runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (!isFinishing && !isDestroyed) {
                addMessage(ChatMessage(text, true, binding = binding))
            }
        }
    }

    override fun onAiMessageAdded(text: String) {
        val binding = MessageBinding()
        runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (!isFinishing && !isDestroyed) {
                addMessage(ChatMessage(text, false, binding = binding))
            }
        }
    }

    override fun onAiMessageUpdated(text: String) {
        val binding = MessageBinding()
        runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (!isFinishing && !isDestroyed) {
                updateLastMessage(text)
            }
        }
    }

    override fun onSpeechRequested(text: String) {
        val binding = MessageBinding()
        runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (!isFinishing && !isDestroyed) {
                speakSafely(text, binding)
            }
        }
    }

    override fun onProcessingStateChanged(isProcessing: Boolean) {
        isAiProcessing = isProcessing
    }

    override fun onModeActivationRequested(
        action: String,
        target: String,
        details: String,
        onActivate: () -> Unit
    ) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            dismissModeActivation()
            val panel = findViewById<LinearLayout>(R.id.modeActivationPanel) ?: return@runOnUiThread
            val safeTarget = Redactor.redact(target).take(180)
            val safeDetails = Redactor.redact(details).take(220)
            val parameters = if (safeDetails.isBlank()) "" else "\nParameter: $safeDetails"
            findViewById<TextView>(R.id.tvModeActivationPrompt).text =
                "Mode aSu sedang OFF. Izinkan satu aksi ini saja?\n" +
                    "Aksi: $action\nTarget: $safeTarget$parameters\n" +
                    "Izin terikat pada aksi dan parameter persis, hanya berlaku 10 detik, lalu habis setelah satu pemakaian. Mode global tetap OFF."
            pendingActivationCallback = onActivate
            panel.visibility = android.view.View.VISIBLE
            findViewById<android.view.View>(R.id.btnModeActivationRun).setOnClickListener {
                val callback = pendingActivationCallback ?: return@setOnClickListener
                dismissModeActivation()
                callback.invoke()
            }
            findViewById<android.view.View>(R.id.btnModeActivationCancel).setOnClickListener {
                dismissModeActivation()
                addMessage(ChatMessage("Izin satu-kali dibatalkan. Mode tetap OFF.", false))
            }
            val expiry = Runnable {
                if (pendingActivationCallback != null) {
                    dismissModeActivation()
                    addMessage(ChatMessage("Permintaan izin satu-kali kedaluwarsa setelah 10 detik. Mode tetap OFF.", false))
                }
            }
            activationTimeout = expiry
            mainHandler.postDelayed(expiry, 10_000L)
        }
    }

    private fun dismissModeActivation() {
        activationTimeout?.let(mainHandler::removeCallbacks)
        activationTimeout = null
        pendingActivationCallback = null
        findViewById<LinearLayout>(R.id.modeActivationPanel)?.visibility = android.view.View.GONE
    }

    private fun startSpeechToText() {
        if (tts?.isSpeaking == true) {
            try { tts?.stop() } catch (e: Exception) { Log.w(TAG, "TTS_STOP_FAILED_BEFORE_SPEECH_RECOGNITION (${e.javaClass.simpleName})") }
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            try {
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            isListening = true
                            Toast.makeText(this@ChatActivity, "Mendengarkan...", Toast.LENGTH_SHORT).show()
                        }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            isListening = false
                        }
                        override fun onError(error: Int) {
                            isListening = false
                        }
                        override fun onResults(results: Bundle?) {
                            isListening = false
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val spokenText = matches?.firstOrNull()?.trim()
                            if (!spokenText.isNullOrBlank()) {
                                findViewById<EditText>(R.id.etMessage).setText(spokenText)
                                sendMessage(spokenText)
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                }
                speechRecognizer?.startListening(intent)
                return
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer gagal, beralih ke RecognizerIntent fallback", e)
            }
        }

        val fallbackIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
        }
        try {
            speechRecognizerLauncher.launch(fallbackIntent)
        } catch (e: Exception) {
            Toast.makeText(this, "Pengenal suara tidak tersedia di perangkat ini", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopSpeechRecognition() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
        } catch (e: Exception) { Log.w(TAG, "SPEECH_RECOGNIZER_STOP_FAILED (${e.javaClass.simpleName})") }
        isListening = false
    }

    override fun onDestroy() {
        draftController.clear()
        activeAiJob?.cancel()
        stopSpeechRecognition()
        try { speechRecognizer?.destroy() } catch (e: Exception) { Log.w(TAG, "SPEECH_RECOGNIZER_DESTROY_FAILED (${e.javaClass.simpleName})") }
        speechRecognizer = null
        releaseTts()
        dismissModeActivation()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ChatActivity"
        const val EXTRA_START_VOICE = "com.example.asu.chat.START_VOICE"
    }
}