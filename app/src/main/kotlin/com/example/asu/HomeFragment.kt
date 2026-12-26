package com.example.asu

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.memory.AppDatabase
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.MonitorService
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeFragment : Fragment() {

    private lateinit var store: ModeStore
    private lateinit var prefs: UserPrefs

    private lateinit var tvModeLabel: TextView
    private lateinit var viewModeDot: View
    private lateinit var badgeModeContainer: View

    private lateinit var cardActiveTask: View
    private lateinit var layoutRunningTask: LinearLayout
    private lateinit var layoutNoActiveTask: LinearLayout
    private lateinit var tvActiveTaskTitle: TextView
    private lateinit var tvActiveTaskStatus: TextView
    private lateinit var tvActiveTaskStep: TextView
    private lateinit var progressActiveTask: ProgressBar

    private lateinit var containerRelevantTasks: LinearLayout
    private lateinit var tvNoRelevantTasks: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_home, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        store = ModeStore(ctx)
        prefs = UserPrefs(ctx)

        tvModeLabel = view.findViewById(R.id.tvModeLabel)
        viewModeDot = view.findViewById(R.id.viewModeDot)
        badgeModeContainer = view.findViewById(R.id.badgeModeContainer)

        cardActiveTask = view.findViewById(R.id.cardActiveTask)
        layoutRunningTask = view.findViewById(R.id.layoutRunningTask)
        layoutNoActiveTask = view.findViewById(R.id.layoutNoActiveTask)
        tvActiveTaskTitle = view.findViewById(R.id.tvActiveTaskTitle)
        tvActiveTaskStatus = view.findViewById(R.id.tvActiveTaskStatus)
        tvActiveTaskStep = view.findViewById(R.id.tvActiveTaskStep)
        progressActiveTask = view.findViewById(R.id.progressActiveTask)

        containerRelevantTasks = view.findViewById(R.id.containerRelevantTasks)
        tvNoRelevantTasks = view.findViewById(R.id.tvNoRelevantTasks)

        badgeModeContainer.setOnClickListener {
            showModeSelectionDialog(ctx)
        }

        view.findViewById<View>(R.id.btnActionScan).setOnClickListener {
            (activity as? MainActivity)?.scanInSeconds(5)
        }

        view.findViewById<View>(R.id.btnActionCommand).setOnClickListener {
            startVoiceInteraction()
        }

        view.findViewById<View>(R.id.btnActionSettings).setOnClickListener {
            startActivity(Intent(ctx, SettingsActivity::class.java))
        }

        view.findViewById<View>(R.id.btnViewAllTasks).setOnClickListener {
            (activity as? MainActivity)?.navigateToPage(0)
        }

        cardActiveTask.setOnClickListener {
            (activity as? MainActivity)?.navigateToPage(0)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private var voice: VoiceInteractionController? = null

    private val speechDialogLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val text = if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data
                ?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
        } else {
            null
        }
        voice?.onSystemSpeechResult(text)
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceInteraction()
        } else {
            Toast.makeText(requireContext(), "Izin mikrofon diperlukan untuk interaksi suara", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startVoiceInteraction() {
        val ctx = context ?: return
        val root = view ?: return
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val controller = voice ?: VoiceInteractionController(
            fragment = this,
            waveform = root.findViewById(R.id.voiceWaveform),
            tvHint = root.findViewById(R.id.tvVoiceHint),
            tvReply = root.findViewById(R.id.tvVoiceReply),
            launchSystemSpeech = { intent -> speechDialogLauncher.launch(intent) },
            onFinished = { refresh() }
        ).also { voice = it }
        controller.toggle()
    }

    override fun onStop() {
        voice?.cancelListening()
        super.onStop()
    }

    override fun onDestroyView() {
        voice?.release()
        voice = null
        super.onDestroyView()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    fun refresh() {
        if (!isAdded) return
        val ctx = context ?: return

        val mode = store.get()
        tvModeLabel.text = when (mode) {
            AsuMode.ON -> "AKTIF"
            AsuMode.MONITOR -> "MONITOR"
            AsuMode.OFF -> "NONAKTIF"
        }
        updateStatusCard(ctx, mode)

        val (dotColor, textColor) = when (mode) {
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

        viewModeDot.backgroundTintList = ColorStateList.valueOf(dotColor)
        tvModeLabel.setTextColor(textColor)

        viewLifecycleOwner.lifecycleScope.launch {
            loadPlannerData(ctx)
        }
    }

    private fun updateStatusCard(ctx: Context, mode: AsuMode) {
        val root = view ?: return
        val geminiOk = prefs.hasGeminiApiKey || (BuildConfig.GEMINI_API_KEY.isNotBlank() &&
            !BuildConfig.GEMINI_API_KEY.startsWith("DEFAULT_") &&
            BuildConfig.GEMINI_API_KEY != "your_api_key_here" &&
            !BuildConfig.GEMINI_API_KEY.startsWith("AQ."))
        val groqOk = prefs.hasGroqApiKey || (BuildConfig.GROQ_API_KEY.isNotBlank() &&
            !BuildConfig.GROQ_API_KEY.startsWith("DEFAULT_") &&
            BuildConfig.GROQ_API_KEY != "your_api_key_here")
        val brain = if (geminiOk || groqOk) "Kunci tersedia" else "AI Offline"
        val (ready, readyColor) = when (mode) {
            AsuMode.ON -> if (ASuAccessibilityService.instance != null) {
                Pair("Siap membantu", R.color.asu_status_on)
            } else {
                Pair("Aksesibilitas belum aktif", R.color.asu_status_monitor)
            }
            AsuMode.MONITOR -> Pair("Memantau", R.color.asu_status_monitor)
            else -> Pair("Nonaktif", R.color.asu_status_off)
        }
        root.findViewById<TextView>(R.id.tvStatusMode).text = mode.name
        root.findViewById<TextView>(R.id.tvStatusBrain).text = brain
        root.findViewById<TextView>(R.id.tvStatusReady).apply {
            text = ready
            setTextColor(ContextCompat.getColor(ctx, readyColor))
        }
    }

    private suspend fun loadPlannerData(ctx: Context) {
        val db = AppDatabase.getInstance(ctx)
        val activeTasks = withContext(Dispatchers.IO) {
            try {
                db.plannerDao().getActiveTasks()
            } catch (_: Exception) {
                emptyList()
            }
        }

        val recentTasks = withContext(Dispatchers.IO) {
            try {
                db.plannerDao().getRecentTasks(3)
            } catch (_: Exception) {
                emptyList()
            }
        }

        if (!isAdded) return

        val activeTask = activeTasks.firstOrNull()
        if (activeTask != null) {
            layoutRunningTask.visibility = View.VISIBLE
            layoutNoActiveTask.visibility = View.GONE

            tvActiveTaskTitle.text = activeTask.userGoal
            tvActiveTaskStatus.text = activeTask.status

            val steps = activeTask.parseSteps()
            val total = steps.size.coerceAtLeast(1)
            val current = (activeTask.currentStepIndex + 1).coerceAtMost(total)

            tvActiveTaskStep.text = "Tahap $current dari $total"

            val progressPercent = ((current.toFloat() / total.toFloat()) * 100).toInt()
            progressActiveTask.progress = progressPercent
        } else {
            layoutRunningTask.visibility = View.GONE
            layoutNoActiveTask.visibility = View.VISIBLE
        }

        containerRelevantTasks.removeAllViews()
        if (recentTasks.isEmpty()) {
            tvNoRelevantTasks.visibility = View.VISIBLE
            containerRelevantTasks.addView(tvNoRelevantTasks)
        } else {
            tvNoRelevantTasks.visibility = View.GONE
            recentTasks.forEachIndexed { index, task ->
                if (index > 0) {
                    containerRelevantTasks.addView(buildDivider(ctx))
                }
                containerRelevantTasks.addView(buildTaskRow(ctx, task))
            }
        }
    }

    private fun buildDivider(ctx: Context): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        ).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        }
        setBackgroundColor(ContextCompat.getColor(ctx, R.color.asu_divider))
    }

    private fun buildTaskRow(ctx: Context, task: PlannerEntity): View {
        val (statusText, colorRes) = when (task.status) {
            PlannerStatus.SUCCEEDED -> Pair("Selesai", R.color.asu_status_on)
            PlannerStatus.RUNNING, PlannerStatus.WAITING_RESULT -> Pair("Sedang berjalan", R.color.asu_status_monitor)
            PlannerStatus.WAITING_APPROVAL -> Pair("Menunggu persetujuan", R.color.asu_status_monitor)
            PlannerStatus.PLANNED, PlannerStatus.READY -> Pair("Direncanakan", R.color.asu_status_off)
            PlannerStatus.CANCELLED -> Pair("Dibatalkan", R.color.asu_status_off)
            else -> Pair("Gagal", R.color.asu_status_error)
        }
        val color = ContextCompat.getColor(ctx, colorRes)
        val isDone = task.status == PlannerStatus.SUCCEEDED
        val isFailed = colorRes == R.color.asu_status_error

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                (activity as? MainActivity)?.navigateToPage(0)
            }
        }

        // Penanda status: lingkaran terisi + centang (selesai/gagal) atau cincin (lainnya)
        val indicator = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(14) }
            gravity = Gravity.CENTER
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (isDone || isFailed) {
                    setColor(color)
                } else {
                    setColor(android.graphics.Color.TRANSPARENT)
                    setStroke(dp(3), color)
                }
            }
            text = when {
                isDone -> "✓"
                isFailed -> "!"
                else -> ""
            }
            setTextColor(android.graphics.Color.WHITE)
        }

        val textBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textBox.addView(TextView(ctx).apply {
            text = task.userGoal
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.asu_text_main))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        textBox.addView(TextView(ctx).apply {
            text = statusText
            textSize = 13f
            setTextColor(ContextCompat.getColor(ctx, R.color.asu_text_muted))
        })

        row.addView(indicator)
        row.addView(textBox)

        if (task.status == PlannerStatus.RUNNING) {
            val steps = task.parseSteps()
            val total = steps.size.coerceAtLeast(1)
            val current = (task.currentStepIndex + 1).coerceAtMost(total)
            val percent = ((current.toFloat() / total.toFloat()) * 100).toInt()
            row.addView(TextView(ctx).apply {
                text = "$percent%"
                textSize = 14f
                setTextColor(ContextCompat.getColor(ctx, R.color.asu_text_muted))
            })
        }
        return row
    }

    private fun showModeSelectionDialog(ctx: Context) {
        ModeSelectionSheet.show(ctx, store.get()) { selectedMode ->
            when (selectedMode) {
                AsuMode.ON -> {
                    if (store.set(AsuMode.ON)) {
                        MonitorService.stopServiceOnly(ctx)
                        ASuAccessibilityService.instance?.refreshModeState()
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
            refresh()
        }
    }
}
