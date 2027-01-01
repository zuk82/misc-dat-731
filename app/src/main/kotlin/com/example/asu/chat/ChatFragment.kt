package com.example.asu.chat

import com.example.asu.llm.TurnModality

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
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
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomsheet.BottomSheetDialog
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.asu.MainActivity
import com.example.asu.AsuApplication
import com.example.asu.ModeSelectionSheet
import com.example.asu.R
import com.example.asu.files.FileReader
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ChatDao
import com.example.asu.ExecutionControl
import com.example.asu.core.AsuMode
import com.example.asu.core.AccessibilityModeControllerRegistry
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.MonitorService
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

class ChatFragment : Fragment(), ChatOrchestratorListener {

    private lateinit var adapter: ChatAdapter
    private val messagesList = mutableListOf<ChatMessage>()
    private lateinit var orchestrator: AsuChatOrchestrator
    private lateinit var chatDao: ChatDao
    private lateinit var prefs: UserPrefs
    private lateinit var modeStore: ModeStore
    private var modeDialog: BottomSheetDialog? = null
    private var localDialog: AlertDialog? = null
    private var localJob: Job? = null
    private val localCommands = kotlinx.coroutines.sync.Mutex()
    private var modeListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private var ttsGeneration = 0

    private var speechRecognizer: SpeechRecognizer? = null
    @Volatile private var isListening = false
    private var waveformAnimator: ObjectAnimator? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var isAiProcessing = false
    private var activeAiJob: Job? = null
    @Volatile private var acceptingResults = false
    override fun readyForResult() = acceptingResults
    private var messageVersion = 0L
    private var consultingLocally = false

    private lateinit var recyclerView: RecyclerView
    private lateinit var etMessage: EditText
    private lateinit var btnSend: ImageButton
    private lateinit var btnMic: ImageButton
    private lateinit var btnAttach: ImageButton
    private lateinit var btnClearChat: ImageButton

    private lateinit var chatModeBadge: View
    private lateinit var chatModeDot: View
    private lateinit var chatModeLabel: TextView

    private lateinit var tvVoiceState: TextView
    private lateinit var ivWaveformVoice: ImageView

    private val draftController = WhatsAppDraftController(this) { onAiMessageAdded(it) }

    private val speechRecognizerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (!isAdded || view == null) return@registerForActivityResult
        stopWaveformAnimation()
        if (result.resultCode == Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!spokenText.isNullOrBlank()) {
                setVoiceState("Memahami perintah suara.")
                etMessage.setText(spokenText)
                sendMessage(spokenText)
            } else {
                setVoiceState("Siap. Ketik pesan atau gunakan suara.")
            }
        } else {
            setVoiceState("Pengenalan suara dibatalkan.")
            mainHandler.postDelayed({
                if (isAdded && view != null && !isAiProcessing) setVoiceState("Siap. Ketik pesan atau gunakan suara.")
            }, 2000)
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isAdded || view == null) return@registerForActivityResult
        if (isGranted) startSpeechToText()
        else Toast.makeText(requireContext(), "Izin mikrofon diperlukan", Toast.LENGTH_SHORT).show()
    }

    private data class CropRequest(val owner: ExecutionControl.Ticket, val at: Long)
    private var cropRequest: CropRequest? = null
    private val progressPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val request = cropRequest ?: return@registerForActivityResult
        cropRequest = null
        val ctx = context?.applicationContext ?: return@registerForActivityResult
        if (uri?.scheme != "content" || view == null) return@registerForActivityResult
        fun age() = android.os.SystemClock.elapsedRealtime() - request.at
        fun valid() = age() in 0L..120000L && ExecutionControl.valid(ctx, request.owner)
        if (!valid()) return@registerForActivityResult
        localJob?.cancel()
        localJob = viewLifecycleOwner.lifecycleScope.launch {
            val answer = withContext(Dispatchers.IO) {
                withCancellationSafeFallback("Gambar tidak dapat dibaca. Pilih potongan yang lebih kecil.") {
                    com.example.asu.observe.ProgressVision.inspect(null, age(), valid()) {
                        ctx.contentResolver.openInputStream(uri)
                    }
                }
            }
            viewLifecycleOwner.lifecycle.withResumed {
                if (!valid()) return@withResumed
                localDialog?.dismiss()
                localDialog = AlertDialog.Builder(requireContext()).setMessage(answer)
                    .setPositiveButton(android.R.string.ok, null).create().apply {
                        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                        show()
                    }
            }
        }
    }

    private var documentRequest: CropRequest? = null
    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val request = documentRequest ?: return@registerForActivityResult
        documentRequest = null
        if (uri?.scheme == "content" && isAdded && view != null) {
            val ctx = context?.applicationContext ?: return@registerForActivityResult
            if (!documentCurrent(ctx,request)) return@registerForActivityResult
            localJob?.cancel()
            localJob = viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                val fileText = FileReader.readAttachment(ctx, uri)
                withContext(Dispatchers.Main) {
                    viewLifecycleOwner.lifecycle.withResumed {
                        if (documentCurrent(ctx,request)) showAttachmentDialog(fileText,request)
                    }
                }
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_chat, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        prefs = UserPrefs(ctx)
        modeStore = ModeStore(ctx)
        val database = AppDatabase.getInstance(ctx)
        chatDao = database.chatDao()
        orchestrator = (ctx.applicationContext as? AsuApplication)?.chatOrchestrator
            ?: AsuChatOrchestrator(database, prefs)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                orchestrator.readiness.monitor(ctx.applicationContext) { message ->
                    if (isResumed && isVisible) Toast.makeText(ctx,message,Toast.LENGTH_LONG).show()
                }
            }
        }

        recyclerView = view.findViewById(R.id.chatRecyclerView)
        etMessage = view.findViewById(R.id.etMessage)
        btnSend = view.findViewById(R.id.btnSend)
        btnMic = view.findViewById(R.id.btnMic)
        btnAttach = view.findViewById(R.id.btnAttach)
        btnClearChat = view.findViewById(R.id.btnClearChat)

        chatModeBadge = view.findViewById(R.id.chatModeBadge)
        chatModeDot = view.findViewById(R.id.chatModeDot)
        chatModeLabel = view.findViewById(R.id.chatModeLabel)

        tvVoiceState = view.findViewById(R.id.tvVoiceState)
        ivWaveformVoice = view.findViewById(R.id.ivWaveformVoice)

        adapter = ChatAdapter(onSpeak = ::toggleSpeak,
            onCopy = ::copyMessage, onShare = ::shareMessage)
        recyclerView.layoutManager = LinearLayoutManager(ctx).apply { stackFromEnd = true }
        recyclerView.adapter = adapter
        // Replace the loading row in place so an empty holder cannot overlap the reply.
        (recyclerView.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false

        loadHistory()
        updateModeUi()

        chatModeBadge.setOnClickListener {
            showModeSelectionDialog(ctx)
        }

        btnSend.setOnClickListener {
            if (consultingLocally && activeAiJob?.isActive == true) {
                activeAiJob?.cancel()
                updateLastMessage("Konsultasi dibatalkan. Tidak ada tindakan eksternal.")
            } else if (isAiProcessing) {
                showStopLimitNotice()
            } else {
                val text = etMessage.text.toString().trim()
                if (text.isNotEmpty()) sendMessage(text, typed = true)
            }
        }

        btnAttach.setOnClickListener {
            AlertDialog.Builder(ctx).setTitle("Lampiran")
                .setItems(arrayOf("Baca dokumen", "Perkirakan progres dari gambar")) { _, which ->
                    if (which == 0) {
                        prefs.currentChatHistoryScope()
                        val ticket = ExecutionControl.ticket(ctx)
                        if (ticket.owner != null && ExecutionControl.valid(ctx,ticket)) {
                            documentRequest = CropRequest(ticket,android.os.SystemClock.elapsedRealtime())
                            filePickerLauncher.launch("*/*")
                        } else Toast.makeText(ctx,"Periksa sesi dan kontrol.",Toast.LENGTH_SHORT).show()
                    }
                    else AlertDialog.Builder(ctx).setTitle("Indikator tanpa angka")
                        .setMessage("Jika angka tidak tersedia, pilih potongan rapat satu batang horizontal atau vertikal, maksimal 2 MB. Hindari data pribadi. Analisis hanya di perangkat, tanpa menyimpan gambar atau jawaban.")
                        .setNegativeButton("Batal", null)
                        .setPositiveButton("Pilih potongan") { _, _ ->
                            prefs.currentChatHistoryScope()
                            val ticket = ExecutionControl.ticket(ctx)
                            if (ticket.owner != null && ExecutionControl.valid(ctx, ticket)) {
                                cropRequest = CropRequest(ticket, android.os.SystemClock.elapsedRealtime())
                                progressPicker.launch("image/*")
                            } else Toast.makeText(ctx, "Periksa sesi dan kontrol di Aktivitas.", Toast.LENGTH_SHORT).show()
                        }.show()
                }.show()
        }

        btnClearChat.setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Hapus Riwayat Chat?")
                .setMessage("Semua pesan dalam sesi obrolan akan dihapus.")
                .setPositiveButton("Hapus") { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                        prefs.currentChatHistoryScope()?.let { scope ->
                            chatDao.clearMessagesForScope(scope.profileId, scope.sessionId)
                            prefs.rotateChatHistorySession()
                            FileHistory(database).clear(ctx, scope)
                        }
                        withContext(Dispatchers.Main) {
                            if (isAdded) {
                                clearChatUi()
                                Toast.makeText(ctx, "Percakapan dihapus", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        btnMic.setOnClickListener {
            if (isListening) {
                stopSpeechRecognition()
            } else {
                if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    startSpeechToText()
                } else {
                    requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        acceptingResults = true
        val app = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            orchestrator.publishWaitingResults(app, this@ChatFragment)
        }
        updateModeUi()
    }

    fun updateModeUi() {
        if (!isAdded || view == null || !::chatModeLabel.isInitialized || !::chatModeDot.isInitialized) return
        val ctx = context ?: return
        val app = ctx.applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val (mode, admission) = withContext(Dispatchers.IO) {
                modeStore.get() to ExecutionControl.state(app)
            }
            if (isAdded && view != null) renderMode(mode, admission)
        }
    }

    private fun renderMode(mode: AsuMode, admission: ExecutionControl.State) {
        val ctx = context ?: return
        chatModeLabel.text = when (admission) {
            ExecutionControl.State.ACTIVE -> mode.name
            ExecutionControl.State.PAUSED -> getString(R.string.chat_paused)
            ExecutionControl.State.STOPPED -> getString(R.string.chat_stopped)
        }

        val (dotColor, textColor) = when (if (admission == ExecutionControl.State.ACTIVE) mode else AsuMode.OFF) {
            AsuMode.ON -> Pair(
                ContextCompat.getColor(ctx, R.color.asu_status_on),
                ContextCompat.getColor(ctx, R.color.asu_status_on)
            )
            AsuMode.MONITOR -> Pair(
                ContextCompat.getColor(ctx, R.color.asu_status_monitor),
                ContextCompat.getColor(ctx, R.color.asu_status_monitor)
            )
            AsuMode.OFF -> Pair(
                ContextCompat.getColor(ctx, R.color.asu_status_off),
                ContextCompat.getColor(ctx, R.color.asu_text_muted)
            )
        }

        chatModeDot.backgroundTintList = ColorStateList.valueOf(dotColor)
        chatModeLabel.setTextColor(textColor)
    }

    private fun documentCurrent(ctx: android.content.Context, request: CropRequest) =
        ExecutionControl.valid(ctx,request.owner) &&
            android.os.SystemClock.elapsedRealtime() - request.at in 0L..120000L

    private fun showAttachmentDialog(fileContent: String, request: CropRequest) {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            hint = "Tambahkan instruksi (opsional)..."
            setPadding(24, 20, 24, 20)
        }

        localDialog?.dismiss()
        localDialog = AlertDialog.Builder(ctx)
            .setTitle("Pratinjau dokumen")
            .setMessage("Isi yang terbaca dapat dikirim ke penyedia AI saat kamu memilih Kirim. Periksa data pribadi.\n\n${fileContent.take(120)}…")
            .setView(input)
            .setPositiveButton("Kirim ke aSu") { _, _ ->
                if (!documentCurrent(ctx,request)) {
                    Toast.makeText(ctx,"Sesi atau izin berubah. Pilih dokumen lagi.",Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val userNote = input.text.toString().trim()
                val prompt = if (userNote.isNotBlank()) {
                    "$userNote\n\n[Isi Dokumen Terlampir]:\n$fileContent"
                } else {
                    "[Isi Dokumen Terlampir]:\n$fileContent"
                }
                sendMessage(prompt)
            }
            .setNegativeButton("Batal", null)
            .create().apply {
                window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                show()
            }
    }

    private fun setVoiceState(stateText: String) {
        if (isAdded && view != null && ::tvVoiceState.isInitialized) {
            if (tvVoiceState.text.toString() == stateText) return
            tvVoiceState.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            tvVoiceState.text = stateText
        }
    }

    private fun startWaveformAnimation() {
        if (!isAdded || view == null || !::ivWaveformVoice.isInitialized) return
        val ctx = context ?: return
        if (waveformAnimator == null) {
            waveformAnimator = ObjectAnimator.ofFloat(ivWaveformVoice, "alpha", 0.35f, 1.0f).apply {
                duration = 450
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
            }
        }
        if (waveformAnimator?.isRunning != true) {
            waveformAnimator?.start()
        }
        ivWaveformVoice.setColorFilter(ContextCompat.getColor(ctx, R.color.asu_primary))
    }

    private fun stopWaveformAnimation() {
        if (!isAdded || view == null || !::ivWaveformVoice.isInitialized) return
        val ctx = context ?: return
        waveformAnimator?.cancel()
        ivWaveformVoice.alpha = 1.0f
        ivWaveformVoice.setColorFilter(ContextCompat.getColor(ctx, R.color.asu_text_muted))
    }

    private fun showStopLimitNotice() {
        if (!isAdded) return
        Toast.makeText(
            context,
            "Kontrol STOP engine belum tersedia dari Chat. Aksi yang sudah dikirim mungkin masih berjalan; periksa Aktivitas untuk status tugas dan gunakan kontrol task yang tersedia.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun updateSendButtonState(processing: Boolean) {
        if (!isAdded || view == null || !::btnSend.isInitialized) return
        if (processing && consultingLocally) {
            btnSend.setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            btnSend.contentDescription = "Batalkan konsultasi lokal"
        } else if (processing) {
            btnSend.setImageResource(android.R.drawable.ic_menu_info_details)
            btnSend.contentDescription = "Info penghentian; kontrol STOP engine tidak tersedia di Chat"
        } else {
            btnSend.setImageResource(android.R.drawable.ic_menu_send)
            btnSend.contentDescription = "Kirim"
        }
    }

    private fun addMessage(message: ChatMessage) {
        if (!isAdded || view == null || !::adapter.isInitialized || !::recyclerView.isInitialized) return
        messageVersion++
        if (!message.binding.current()) return
        messagesList.removeAll { !it.binding.current() }
        messagesList.add(message)
        adapter.submitList(messagesList.toList()) {
            if (messagesList.isNotEmpty() && isAdded && view != null) {
                recyclerView.scrollToPosition(messagesList.size - 1)
            }
        }
    }

    private fun updateLastMessage(newText: String) {
        if (isAdded && view != null && ::adapter.isInitialized && messagesList.isNotEmpty()) {
            val lastIdx = messagesList.size - 1
            val lastMsg = messagesList[lastIdx]
            if (!lastMsg.binding.current()) return
            messagesList[lastIdx] = lastMsg.copy(text = newText)
            adapter.submitList(messagesList.toList()) {
                if (messagesList.isNotEmpty() && isAdded) {
                    recyclerView.scrollToPosition(messagesList.size - 1)
                }
            }
        }
    }

    private fun clearChatUi() {
        if (!isAdded || view == null || !::adapter.isInitialized) return
        messagesList.clear()
        adapter.submitList(emptyList())
    }

    private val controlListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "state") updateModeUi()
    }

    override fun onStart() {
        super.onStart()
        requireContext().getSharedPreferences("dispatch_control", 0).registerOnSharedPreferenceChangeListener(controlListener)
        modeListener = modeStore.addListener {
            mainHandler.post {
                if (!isAdded || view == null) return@post
                modeDialog?.dismiss()
                modeDialog = null
                updateModeUi()
            }
        }
        setupTts()
    }

    override fun onPause() {
        acceptingResults = false
        dismissModeDialog()
        super.onPause()
    }

    override fun onStop() {
        if (consultingLocally && activeAiJob?.isActive == true) {
            activeAiJob?.cancel()
            updateLastMessage("Konsultasi dibatalkan saat layar ditutup.")
        }
        localJob?.cancel()
        localDialog?.dismiss()
        localDialog = null
        dismissModeDialog()
        modeListener?.let(modeStore::removeListener)
        modeListener = null
        stopSpeechRecognition()
        releaseTts()
        stopWaveformAnimation()
        context?.getSharedPreferences("dispatch_control", 0)?.unregisterOnSharedPreferenceChangeListener(controlListener)
        super.onStop()
    }

    private fun dismissModeDialog() {
        modeDialog?.setOnDismissListener(null)
        modeDialog?.dismiss()
        modeDialog = null
    }

    private fun setupTts() {
        if (tts != null) return
        val currentGen = ++ttsGeneration
        val holder = arrayOfNulls<TextToSpeech>(1)
        val appCtx = context?.applicationContext ?: return

        try {
            val engine = TextToSpeech(appCtx) { status ->
                activity?.runOnUiThread {
                    val candidate = holder[0] ?: return@runOnUiThread
                    if (currentGen != ttsGeneration || !isAdded || tts !== candidate) {
                        try { candidate.shutdown() } catch (e: Exception) { Log.w(TAG, "TTS_STALE_FRAGMENT_ENGINE_SHUTDOWN_FAILED (${e.javaClass.simpleName})") }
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
        try { engine?.stop() } catch (e: Exception) { Log.w(TAG, "TTS_STOP_FAILED_DURING_FRAGMENT_RELEASE (${e.javaClass.simpleName})") }
        try { engine?.shutdown() } catch (e: Exception) { Log.w(TAG, "TTS_SHUTDOWN_FAILED_DURING_FRAGMENT_RELEASE (${e.javaClass.simpleName})") }
    }

    private fun toggleSpeak(text: String, binding: MessageBinding) {
        if (!readyForResult() || !binding.current()) return
        val engine = tts
        if (engine != null && engine.isSpeaking) {
            try { engine.stop() } catch (e: Exception) { Log.w(TAG, "TTS_STOP_FAILED_WHILE_TOGGLING (${e.javaClass.simpleName})") }
            stopWaveformAnimation()
            return
        }
        if (!ttsReady) {
            Toast.makeText(requireContext(), "Suara belum siap, coba lagi sebentar", Toast.LENGTH_SHORT).show()
            return
        }
        val plain = text.replace(Regex("[*#`]+"), "").replace(Regex("\\s+"), " ").trim()
        if (plain.isNotBlank()) speakSafely(plain, binding)
    }

    private fun copyMessage(text: String, binding: MessageBinding) {
        val ctx = context ?: return
        val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("Pesan aSu", text)
        if (!readyForResult() || !binding.take()) return
        clipboard.setPrimaryClip(clip)
        Toast.makeText(ctx, "Disalin", Toast.LENGTH_SHORT).show()
    }

    private fun shareMessage(text: String, binding: MessageBinding) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, "Bagikan pesan")
        if (!readyForResult() || !binding.take()) return
        startActivity(chooser)
    }

    private fun speakSafely(text: String, binding: MessageBinding) {
        if (!ttsReady || !isAdded) return
        val engine = tts ?: return
        try {
            val truncated = if (text.length > 2000) text.substring(0, 2000) else text
            val utteranceId = "chat_${System.currentTimeMillis()}"

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    activity?.runOnUiThread {
                        if (isAdded) {
                            setVoiceState("Berbicara...")
                            startWaveformAnimation()
                        }
                    }
                }
                override fun onDone(id: String?) {
                    activity?.runOnUiThread {
                        if (isAdded) {
                            stopWaveformAnimation()
                            if (!isAiProcessing) {
                                setVoiceState("Siap. Ketik pesan atau gunakan suara.")
                            }
                        }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    activity?.runOnUiThread {
                        if (isAdded) {
                            stopWaveformAnimation()
                            if (!isAiProcessing) {
                                setVoiceState("Siap. Ketik pesan atau gunakan suara.")
                            }
                        }
                    }
                }
            })

            if (!readyForResult() || tts !== engine || !ttsReady ||
                engine.voice?.isNetworkConnectionRequired != false || !binding.take()) return
            engine.speak(truncated, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memutar TTS", e)
            stopWaveformAnimation()
        }
    }

    private fun loadHistory() {
        val version = messageVersion
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val scope = prefs.currentChatHistoryScope()
            val binding = MessageBinding()
            val history = scope?.let { chatDao.getRecentMessagesForScope(it.profileId, it.sessionId, 30) }.orEmpty()
            val current = scope != null && prefs.isCurrentChatHistoryScope(scope)
            withContext(Dispatchers.Main) {
                if (isAdded && current && binding.current() && version == messageVersion) {
                    messagesList.clear()
                    history.reversed().forEach { msg ->
                        messagesList.add(ChatMessage(msg.content, msg.role == "user", binding = binding))
                    }
                    adapter.submitList(messagesList.toList()) {
                        if (messagesList.isNotEmpty() && isAdded) {
                            recyclerView.scrollToPosition(messagesList.size - 1)
                        }
                    }
                }
            }
        }
    }

    private fun sendMessage(text: String, typed: Boolean = false) {
        if (!isAdded || view == null || !isResumed) return
        if (isAiProcessing || consultingLocally || activeAiJob?.isActive == true) {
            Toast.makeText(context, "Harap tunggu, respon sebelumnya sedang diproses...", Toast.LENGTH_SHORT).show()
            return
        }

        val admission = MessageBinding()
        val appCtx = context?.applicationContext ?: requireContext().applicationContext
        etMessage.setText("")
        val readOnly = TurnModality.localReply(text) != null
        if (!readOnly && (text.trimStart().startsWith("/memori", true) || text.trim().equals("/baterai", true))) {
            localJob?.cancel()
            localDialog?.dismiss()
            localJob = viewLifecycleOwner.lifecycleScope.launch {
                val reply = localCommands.withLock { withContext(Dispatchers.IO) {
                    try { com.example.asu.awareness.DeviceAwareness(appCtx).localReply(text, typed) }
                    catch (_: SecurityException) { "Akses lokal ditolak." }
                } }
                if (admission.current() && isResumed && isAdded && view != null) {
                    localDialog = AlertDialog.Builder(requireContext()).setMessage(reply)
                        .setPositiveButton(android.R.string.ok, null).create().apply {
                            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                            show()
                        }
                }
            }
            return
        }
        consultingLocally = true
        activeAiJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                consultingLocally = readOnly || !draftController.isPreview(text) &&
                    withContext(Dispatchers.IO) { orchestrator.isLocalConsultation(text) }
                if (!admission.current() || !readyForResult() || !isAdded || view == null) return@launch
                if (!consultingLocally && draftController.handle(text, requireActivity(), viewLifecycleOwner)) return@launch
                setVoiceState("Berpikir...")
                updateSendButtonState(true)
                orchestrator.handleMessage(text, appCtx, this@ChatFragment)
            } finally {
                if (consultingLocally) {
                    consultingLocally = false
                    if (view != null) onProcessingStateChanged(false)
                }
            }
            withContext(Dispatchers.Main) {
                if (!isAdded || view == null) return@withContext
                updateSendButtonState(false)
                if (tts?.isSpeaking != true) {
                    setVoiceState("Siap. Ketik pesan atau gunakan suara.")
                    stopWaveformAnimation()
                }
            }
        }
    }

    override fun onChatHistoryScopeChanged() {
        activity?.runOnUiThread {
            if (isAdded && view != null) {
                messagesList.clear()
                adapter.submitList(emptyList())
            }
        }
    }

    override fun onUserMessageAdded(text: String) {
        val binding = MessageBinding()
        activity?.runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (isAdded && view != null) {
                addMessage(ChatMessage(text, true, binding = binding))
            }
        }
    }

    override fun onAiMessageAdded(text: String) {
        val binding = MessageBinding()
        activity?.runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (isAdded && view != null) {
                addMessage(ChatMessage(text, false, binding = binding))
            }
        }
    }

    override fun onAiMessageUpdated(text: String) {
        val binding = MessageBinding()
        activity?.runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (isAdded && view != null) {
                updateLastMessage(text)
            }
        }
    }

    override fun onSpeechRequested(text: String) {
        val binding = MessageBinding()
        activity?.runOnUiThread {
            if (!binding.current()) return@runOnUiThread
            if (isAdded) {
                // Chat tidak membaca otomatis; gunakan tombol suara pada pesan.
            }
        }
    }

    override fun onProcessingStateChanged(isProcessing: Boolean) {
        activity?.runOnUiThread {
            if (!isAdded) return@runOnUiThread
            isAiProcessing = isProcessing
            if (view == null) return@runOnUiThread
            updateSendButtonState(isProcessing)
            if (isProcessing) {
                setVoiceState("Menjalankan tugas & berpikir...")
            } else {
                if (tts?.isSpeaking != true) {
                    setVoiceState("Siap. Ketik pesan atau gunakan suara.")
                    stopWaveformAnimation()
                }
            }
        }
    }

    fun startSpeechToText() {
        val ctx = context ?: return
        if (tts?.isSpeaking == true) {
            tts?.stop()
            stopWaveformAnimation()
        }

        if (SpeechRecognizer.isRecognitionAvailable(ctx)) {
            try {
                speechRecognizer?.destroy()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(ctx).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            activity?.runOnUiThread {
                                isListening = true
                                setVoiceState("Mendengarkan...")
                                startWaveformAnimation()
                            }
                        }
                        override fun onBeginningOfSpeech() {
                            activity?.runOnUiThread {
                                setVoiceState("Mendengarkan...")
                            }
                        }
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            activity?.runOnUiThread {
                                isListening = false
                                setVoiceState("Memahami perintah...")
                                stopWaveformAnimation()
                            }
                        }
                        override fun onError(error: Int) {
                            activity?.runOnUiThread {
                                isListening = false
                                stopWaveformAnimation()
                                val msg = when (error) {
                                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                                        "Tidak ada suara terdeteksi."
                                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                        "Koneksi jaringan pengenal suara terputus."
                                    SpeechRecognizer.ERROR_CLIENT ->
                                        "Pengenalan suara dibatalkan."
                                    SpeechRecognizer.ERROR_AUDIO ->
                                        "Kesalahan rekaman audio."
                                    else ->
                                        "Pengenalan suara gagal (kode: $error)."
                                }
                                setVoiceState(msg)
                                mainHandler.postDelayed({
                                    if (isAdded && !isAiProcessing) setVoiceState("Siap. Ketik pesan atau gunakan suara.")
                                }, 2500)
                            }
                        }
                        override fun onResults(results: Bundle?) {
                            activity?.runOnUiThread {
                                isListening = false
                                stopWaveformAnimation()
                                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                val spokenText = matches?.firstOrNull()?.trim()
                                if (!spokenText.isNullOrBlank()) {
                                    setVoiceState("Memahami perintah suara.")
                                    etMessage.setText(spokenText)
                                    sendMessage(spokenText)
                                } else {
                                    setVoiceState("Siap. Ketik pesan atau gunakan suara.")
                                }
                            }
                        }
                        override fun onPartialResults(partialResults: Bundle?) {
                            val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val partial = matches?.firstOrNull()?.trim()
                            if (!partial.isNullOrBlank()) {
                                activity?.runOnUiThread {
                                    if (isAdded && view != null) setVoiceState("Mendengar: \"$partial\"...")
                                }
                            }
                        }
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                }
                speechRecognizer?.startListening(intent)
                setVoiceState("Mendengarkan...")
                startWaveformAnimation()
                return
            } catch (e: Exception) {
                Log.w(TAG, "SpeechRecognizer gagal, beralih ke RecognizerIntent fallback", e)
            }
        }

        // Fallback jika SpeechRecognizer bawaan gagal diinisialisasi
        val fallbackIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
        }
        try {
            setVoiceState("Mendengarkan...")
            startWaveformAnimation()
            speechRecognizerLauncher.launch(fallbackIntent)
        } catch (e: Exception) {
            stopWaveformAnimation()
            setVoiceState("Siap. Ketik pesan atau gunakan suara.")
            Toast.makeText(context, "Pengenal suara tidak tersedia di perangkat ini", Toast.LENGTH_SHORT).show()
        }
    }

    fun stopSpeechRecognition() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
        } catch (e: Exception) { Log.w(TAG, "SPEECH_RECOGNIZER_STOP_FAILED (${e.javaClass.simpleName})") }
        isListening = false
        stopWaveformAnimation()
        setVoiceState("Siap. Ketik pesan atau gunakan suara.")
    }

    private fun showModeSelectionDialog(ctx: Context) {
        if (!isAdded || view == null) return
        dismissModeDialog()
        val openedMode = modeStore.get()
        val dialog = ModeSelectionSheet.show(ctx, openedMode) { selectedMode ->
            if (isAdded && view != null && modeStore.get() == openedMode) {
                when (selectedMode) {
                AsuMode.ON -> {
                    if (modeStore.set(AsuMode.ON)) {
                        MonitorService.stopServiceOnly(ctx)
                        AccessibilityModeControllerRegistry.refreshModeState()
                        Toast.makeText(ctx, "Mode ON Aktif", Toast.LENGTH_SHORT).show()
                    }
                }
                AsuMode.MONITOR -> (activity as? MainActivity)?.startMonitorNow()
                AsuMode.OFF -> {
                    MonitorService.stop(ctx)
                    (activity as? MainActivity)?.cancelScanWork(clearResult = true)
                    Toast.makeText(ctx, "Mode OFF", Toast.LENGTH_SHORT).show()
                }
            }
                updateModeUi()
                (activity as? MainActivity)?.refresh()
            }
        }
        modeDialog = dialog
        dialog.setOnDismissListener {
            if (modeDialog === dialog) modeDialog = null
        }
    }

    override fun onDestroyView() {
        localJob?.cancel()
        localDialog?.dismiss()
        localDialog = null
        dismissModeDialog()
        modeListener?.let(modeStore::removeListener)
        modeListener = null
        if (::recyclerView.isInitialized) recyclerView.adapter = null
        draftController.clear()
        activeAiJob?.cancel()
        consultingLocally = false
        stopSpeechRecognition()
        try { speechRecognizer?.destroy() } catch (e: Exception) { Log.w(TAG, "SPEECH_RECOGNIZER_DESTROY_FAILED (${e.javaClass.simpleName})") }
        speechRecognizer = null
        releaseTts()
        stopWaveformAnimation()
        mainHandler.removeCallbacksAndMessages(null)
        cropRequest = null
        super.onDestroyView()
    }

    companion object {
        private const val TAG = "ChatFragment"
    }
}
