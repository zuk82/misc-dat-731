package com.example.asu

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEvidencePresenter
import com.example.asu.planner.cancelObserved
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.termux.TermuxJobEntity
import com.example.asu.data.TermuxJobManager
import com.example.asu.termux.TermuxStatus
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import com.example.asu.monitor.ModeStore
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tampilkan dependensi hanya dari checkpoint yang benar-benar tersimpan.
 * ID yang hilang dan status yang belum pasti tidak pernah digambarkan sebagai terpenuhi.
 */
internal fun taskDependencySummary(step: PlanStep, allSteps: List<PlanStep>): String {
    if (step.dependencies.isEmpty()) return "Dependensi: mandiri (tidak ada)"

    val positions = allSteps.withIndex().associate { it.value.stepId to it.index + 1 }
    val byId = allSteps.associateBy { it.stepId }
    val details = step.dependencies.map { dependencyId ->
        val dependency = byId[dependencyId]
        val position = positions[dependencyId]
        when {
            dependency == null -> "ID $dependencyId tidak ditemukan"
            dependency.status == PlannerStatus.SUCCEEDED -> "langkah #$position terpenuhi"
            dependency.status == PlannerStatus.RESULT_UNKNOWN ||
                dependency.status == PlannerStatus.WAITING_RESULT -> "langkah #$position hasil belum diketahui"
            dependency.status == PlannerStatus.FAILED ||
                dependency.status == PlannerStatus.BLOCKED ||
                dependency.status == PlannerStatus.CANCELLED -> "langkah #$position tidak terpenuhi (${TaskUiActions.status(dependency.status)})"
            else -> "langkah #$position belum selesai"
        }
    }
    return "Dependensi: " + details.joinToString("; ")
}

sealed class ActivityTaskItem {
    abstract val id: String
    abstract val title: String
    abstract val status: String
    abstract val checkpointOrSummary: String
    abstract val progressPercent: Int
    abstract val timestamp: Long
    abstract val subtitle: String
    abstract val isTerminal: Boolean

    data class Planner(val task: PlannerEntity) : ActivityTaskItem() {
        override val id: String get() = task.taskId
        override val title: String get() = task.userGoal
        override val status: String get() = task.status
        override val checkpointOrSummary: String get() = TaskUiActions.status(task.status)
        override val progressPercent: Int get() {
            val total = task.parseSteps().size.coerceAtLeast(1)
            return ((task.currentStepIndex.toFloat() / total.toFloat()) * 100).toInt().coerceIn(0, 100)
        }
        override val timestamp: Long get() = task.updatedAt
        override val subtitle: String get() {
            val total = task.parseSteps().size.coerceAtLeast(1)
            return "Indeks langkah ${task.currentStepIndex + 1} · total $total"
        }
        override val isTerminal: Boolean get() = PlannerStatus.isTerminal(task.status)
    }

    data class Termux(val job: TermuxJobEntity) : ActivityTaskItem() {
        override val id: String get() = job.jobId
        override val title: String get() = ">_ Termux: ${job.command}"
        override val status: String get() = job.status
        override val checkpointOrSummary: String get() = TermuxJobManager.statusLabel(job)
        override val progressPercent: Int get() = when (job.status) {
            TermuxStatus.SUCCEEDED.name -> 100
            TermuxStatus.FAILED.name, TermuxStatus.CANCELLED.name, TermuxStatus.REJECTED.name, TermuxStatus.DISPATCH_FAILED.name -> 100
            TermuxStatus.TIMED_OUT.name, TermuxStatus.RESULT_UNKNOWN.name -> 0
            else -> 50
        }
        override val timestamp: Long get() = job.updatedAt
        override val subtitle: String get() = if (job.exitCode != null) "Kode keluar ${job.exitCode}" else "Belum ada kode keluar"
        override val isTerminal: Boolean get() = job.isTerminal
    }
}

class ActivityFragment : Fragment() {

    private val tvCountRunning: TextView get() = requireView().findViewById(R.id.tvCountRunning)
    private val tvCountWaiting: TextView get() = requireView().findViewById(R.id.tvCountWaiting)
    private val tvCountSucceeded: TextView get() = requireView().findViewById(R.id.tvCountSucceeded)
    private val tvCountFailed: TextView get() = requireView().findViewById(R.id.tvCountFailed)

    private val chipFilterAll: TextView get() = requireView().findViewById(R.id.chipFilterAll)
    private val chipFilterRunning: TextView get() = requireView().findViewById(R.id.chipFilterRunning)
    private val chipFilterWaiting: TextView get() = requireView().findViewById(R.id.chipFilterWaiting)
    private val chipFilterSucceeded: TextView get() = requireView().findViewById(R.id.chipFilterSucceeded)
    private val chipFilterFailed: TextView get() = requireView().findViewById(R.id.chipFilterFailed)

    private val rvTaskList: RecyclerView get() = requireView().findViewById(R.id.rvTaskList)
    private val layoutEmptyTasks: View get() = requireView().findViewById(R.id.layoutEmptyTasks)
    private val btnOpenHistory: MaterialButton get() = requireView().findViewById(R.id.btnOpenHistory)

    private var currentFilter: String = "ALL"
    private var allUnifiedTasks: List<ActivityTaskItem> = emptyList()
    private val taskAdapter = UnifiedTaskAdapter { item ->
        if (view != null && isResumed) when (item) {
            is ActivityTaskItem.Planner -> showTaskDetailDialog(item.task)
            is ActivityTaskItem.Termux -> showTermuxDetailDialog(item.job)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_activity, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()




        val pause = view.findViewById<MaterialButton>(R.id.pauseDispatch)
        val stop = view.findViewById<MaterialButton>(R.id.stopDispatch)
        val notice = view.findViewById<TextView>(R.id.dispatchNotice)
        fun render(message: String = "") {
            val state = ExecutionControl.state(ctx)
            pause.text = when (state) {
                ExecutionControl.State.ACTIVE -> getString(R.string.dispatch_pause)
                ExecutionControl.State.PAUSED -> getString(R.string.dispatch_resume)
                ExecutionControl.State.STOPPED -> getString(R.string.dispatch_new)
            }
            stop.isEnabled = state != ExecutionControl.State.STOPPED
            notice.text = message.ifEmpty { when (state) {
                ExecutionControl.State.ACTIVE -> ""
                ExecutionControl.State.PAUSED -> "Dijeda. Periksa tugas dan izin sebelum melanjutkan."
                ExecutionControl.State.STOPPED -> "Stop darurat aktif. Tugas lama ditahan."
            } }
            notice.visibility = if (notice.text.isEmpty()) View.GONE else View.VISIBLE
            pause.tag = state
        }
        render()
        pause.setOnClickListener {
            val before = pause.tag as ExecutionControl.State
            val after = if (before == ExecutionControl.State.ACTIVE) ExecutionControl.State.PAUSED else ExecutionControl.State.ACTIVE
            render(ExecutionControl.change(ctx, before, after))
        }
        stop.setOnClickListener {
            render(ExecutionControl.change(ctx, ExecutionControl.state(ctx), ExecutionControl.State.STOPPED))
        }
        rvTaskList.layoutManager = LinearLayoutManager(ctx)
        rvTaskList.adapter = taskAdapter

        btnOpenHistory.setOnClickListener {
            startActivity(Intent(ctx, HistoryActivity::class.java))
        }

        setupFilterChips()
    }

    override fun onResume() {
        super.onResume()
        refreshTasks()
    }

    private var detail: AlertDialog? = null
    private var evidenceDialog: AlertDialog? = null
    private var generation = 0L
    private var reads: kotlinx.coroutines.Job? = null
    private var modeListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onStart() {
        super.onStart()
        modeListener = ModeStore(requireContext()).addListener {
            evidenceDialog?.dismiss()
            detail?.dismiss()
        }
    }

    override fun onPause() {
        generation++
        evidenceDialog?.dismiss()
        evidenceDialog = null
        detail?.dismiss()
        detail = null
        super.onPause()
    }

    override fun onStop() {
        modeListener?.let { ModeStore(requireContext()).removeListener(it) }
        modeListener = null
        reads?.cancel()
        super.onStop()
    }

    override fun onDestroyView() {
        evidenceDialog?.dismiss()
        evidenceDialog = null
        detail?.dismiss()
        detail = null
        rvTaskList.adapter = null
        allUnifiedTasks = emptyList()
        taskAdapter.submitList(emptyList())
        reads = null
        super.onDestroyView()
    }

    private fun display(dialog: AlertDialog) {
        detail?.dismiss()
        detail = dialog
        dialog.setOnDismissListener { if (detail === dialog) detail = null }
        dialog.show()
    }

    private fun live(dialog: AlertDialog) =
        isResumed && view != null && detail === dialog && dialog.isShowing

    // Only the wait for feedback belongs to this view. Work receives no UI reference.
    private fun submit(dialog: AlertDialog, key: String, operation: suspend (AsuApplication) -> String) {
        if (!live(dialog)) return
        val app = context?.applicationContext as? AsuApplication
        if (app == null || !TaskUiActions.acquire(key)) {
            Toast.makeText(requireContext(), "Tindakan belum dapat dimulai. Periksa tugas.", Toast.LENGTH_SHORT).show()
            return
        }
        dialog.dismiss()
        val ticket = generation
        val work = app.applicationScope.async {
            try {
                operation(app)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                TaskUiActions.UNKNOWN
            }
        }
        work.invokeOnCompletion { TaskUiActions.release(key) }
        viewLifecycleOwner.lifecycleScope.launch {
            val message = work.await()
            if (isResumed) {
                if (ticket == generation)
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                refreshTasks()
            }
        }
    }

    fun refreshTasks() {
        if (!isAdded || view == null || !isResumed) return
        val ctx = context?.applicationContext ?: return
        reads?.cancel()
        reads = viewLifecycleOwner.lifecycleScope.launch {
            val db = AppDatabase.getInstance(ctx)
            val ticket = ExecutionControl.ticket(ctx)
            val plannerTasks = withContext(Dispatchers.IO) {
                try {
                    db.plannerDao().getAllTasks().filter { row ->
                        val ledger = com.example.asu.policy.AttestationAuthority
                        if (row.stageChainState.isBlank()) ledger.unreserved(ctx,row.taskId)
                        else ledger.binding(ctx,row)?.profile?.let { profile ->
                            profile == com.example.asu.prefs.UserPrefs(ctx).recoveryScope()?.profileId
                        } == true
                    }
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val termuxJobs = withContext(Dispatchers.IO) {
                try {
                    db.termuxJobDao().getRecentJobs(50).filter { TermuxJobManager.visibleToSession(ctx,it) }
                } catch (_: Exception) {
                    emptyList()
                }
            }

            if (!isResumed || view == null) return@launch

            if (ExecutionControl.ticket(ctx) != ticket) return@launch
            val unifiedList = mutableListOf<ActivityTaskItem>()
            plannerTasks.forEach { unifiedList.add(ActivityTaskItem.Planner(it)) }
            termuxJobs.forEach { unifiedList.add(ActivityTaskItem.Termux(it)) }
            unifiedList.sortByDescending { it.timestamp }

            allUnifiedTasks = unifiedList
            updateCounts(unifiedList)
            applyFilter(currentFilter)
        }
    }

    private fun updateCounts(tasks: List<ActivityTaskItem>) {
        val running = tasks.count {
            it.status in setOf(
                PlannerStatus.RUNNING, PlannerStatus.READY, PlannerStatus.PLANNED,
                TermuxStatus.RUNNING.name, TermuxStatus.DISPATCHED.name,
                TermuxStatus.CREATED.name, TermuxStatus.QUEUED.name
            )
        }
        val waiting = tasks.count {
            it.status in setOf(
                PlannerStatus.WAITING_APPROVAL, PlannerStatus.WAITING_RESULT, PlannerStatus.RESULT_UNKNOWN, TermuxStatus.TIMED_OUT.name,
                TermuxStatus.WAITING_APPROVAL.name, TermuxStatus.PAUSED.name
            )
        }
        val succeeded = tasks.count {
            it.status in setOf(
                PlannerStatus.SUCCEEDED, TermuxStatus.SUCCEEDED.name
            )
        }
        val failed = tasks.count {
            it.status in setOf(
                PlannerStatus.FAILED, PlannerStatus.BLOCKED, PlannerStatus.CANCELLED,
                TermuxStatus.FAILED.name,
                TermuxStatus.CANCELLED.name,
                TermuxStatus.REJECTED.name, TermuxStatus.DISPATCH_FAILED.name
            )
        }

        tvCountRunning.text = running.toString()
        tvCountWaiting.text = waiting.toString()
        tvCountSucceeded.text = succeeded.toString()
        tvCountFailed.text = failed.toString()
    }

    private fun setupFilterChips() {
        val chips = listOf(
            chipFilterAll to "ALL",
            chipFilterRunning to "RUNNING",
            chipFilterWaiting to "WAITING",
            chipFilterSucceeded to "SUCCEEDED",
            chipFilterFailed to "FAILED"
        )

        for ((chip, filterKey) in chips) {
            chip.setOnClickListener {
                currentFilter = filterKey
                updateChipStyles(filterKey)
                applyFilter(filterKey)
            }
        }
    }

    private fun updateChipStyles(activeKey: String) {
        val ctx = requireContext()
        val activeBg = ContextCompat.getDrawable(ctx, R.drawable.bg_nav_tab_active)
        val inactiveBg = ContextCompat.getDrawable(ctx, R.drawable.bg_nav_tab_inactive)
        val activeColor = ContextCompat.getColor(ctx, R.color.asu_nav_active_text)
        val inactiveColor = ContextCompat.getColor(ctx, R.color.asu_nav_inactive_text)

        val map = mapOf(
            "ALL" to chipFilterAll,
            "RUNNING" to chipFilterRunning,
            "WAITING" to chipFilterWaiting,
            "SUCCEEDED" to chipFilterSucceeded,
            "FAILED" to chipFilterFailed
        )

        for ((key, chip) in map) {
            if (key == activeKey) {
                chip.background = activeBg
                chip.setTextColor(activeColor)
            } else {
                chip.background = inactiveBg
                chip.setTextColor(inactiveColor)
            }
        }
    }

    private fun applyFilter(filterKey: String) {
        val filtered = when (filterKey) {
            "RUNNING" -> allUnifiedTasks.filter {
                it.status in setOf(
                    PlannerStatus.RUNNING, PlannerStatus.READY, PlannerStatus.PLANNED,
                    TermuxStatus.RUNNING.name, TermuxStatus.DISPATCHED.name,
                    TermuxStatus.CREATED.name, TermuxStatus.QUEUED.name
                )
            }
            "WAITING" -> allUnifiedTasks.filter {
                it.status in setOf(
                    PlannerStatus.WAITING_APPROVAL, PlannerStatus.WAITING_RESULT, PlannerStatus.RESULT_UNKNOWN, TermuxStatus.TIMED_OUT.name,
                    TermuxStatus.WAITING_APPROVAL.name, TermuxStatus.PAUSED.name
                )
            }
            "SUCCEEDED" -> allUnifiedTasks.filter {
                it.status in setOf(
                    PlannerStatus.SUCCEEDED, TermuxStatus.SUCCEEDED.name
                )
            }
            "FAILED" -> allUnifiedTasks.filter {
                it.status in setOf(
                    PlannerStatus.FAILED, PlannerStatus.BLOCKED, PlannerStatus.CANCELLED,
                    TermuxStatus.FAILED.name,
                    TermuxStatus.CANCELLED.name,
                    TermuxStatus.REJECTED.name, TermuxStatus.DISPATCH_FAILED.name
                )
            }
            else -> allUnifiedTasks
        }

        taskAdapter.submitList(filtered)
        layoutEmptyTasks.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showTermuxDetailDialog(job: TermuxJobEntity) {
        val ctx = requireContext()
        val visible = TermuxJobManager.visibleToSession(ctx, job)
        val dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_task_detail, null)

        val tvGoal = dialogView.findViewById<TextView>(R.id.tvDetailGoal)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvDetailStatus)
        val tvCheckpoint = dialogView.findViewById<TextView>(R.id.tvDetailCheckpoint)
        val layoutApproval = dialogView.findViewById<View>(R.id.layoutApprovalActions)
        val containerSteps = dialogView.findViewById<LinearLayout>(R.id.containerSteps)
        val btnResume = dialogView.findViewById<MaterialButton>(R.id.btnResumeTask)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnCancelTask)

        if (visible) {
            tvGoal.text = ">_ Perintah Termux: ${job.command}"
            tvStatus.text = TermuxJobManager.statusLabel(job)
            tvCheckpoint.text = "Kode keluar: ${job.exitCode ?: "belum tersedia"} · Status proses tidak membuktikan tujuan."
        } else {
            // A tap may reach the old list while a session change is refreshing it.
            tvGoal.text = "Pekerjaan Termux"
            tvStatus.text = "Detail tidak tersedia untuk sesi ini."
            tvCheckpoint.text = "Kembali ke Aktivitas dan periksa sesi yang aktif."
            refreshTasks()
        }
        layoutApproval.visibility = View.GONE
        containerSteps.removeAllViews()

        val dialog = AlertDialog.Builder(ctx)
            .setView(dialogView)
            .create()

        btnResume.visibility = View.GONE

        if (visible && job.isPending) {
            btnCancel.text = if (job.status == TermuxStatus.CREATED.name) "Batalkan antrean" else "Hentikan pemantauan"
            btnCancel.contentDescription = btnCancel.text
            btnCancel.setOnClickListener {
                submit(dialog, "termux:"+job.jobId) { app ->
                    if (TermuxJobManager.cancelJob(app, job.jobId))
                        "Pembatalan tercatat. Proses eksternal belum tentu berhenti."
                    else "Pembatalan tidak terkonfirmasi."
                }
            }
        } else {
            btnCancel.text = "Tutup"
            btnCancel.setOnClickListener { dialog.dismiss() }
        }

        display(dialog)
    }

    private fun showEvidenceDialog(task: PlannerEntity, step: PlanStep) {
        if (!isResumed || view == null || detail?.isShowing != true) return
        val evidence = PlannerEvidencePresenter.present(task, step)
        val dateFormat = SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale.getDefault())
        fun timestamp(value: Long?): String =
            value?.takeIf { it > 0L }?.let { dateFormat.format(Date(it)) } ?: "Tidak tersedia di record"

        val message = buildString {
            append("Status verifikasi: ").append(evidence.statusLabel)
            append("\nSumber bukti: ").append(evidence.sourceLabel)
            append("\nTask ID: ").append(evidence.taskId)
            append("\nStep ID: ").append(evidence.stepId)
            append("\nAksi: ").append(step.action)
            if (evidence.target.isNotBlank()) append("\nTarget: ").append(evidence.target)
            if (evidence.outcomes.isNotEmpty()) append("\nOutcome: ").append(evidence.outcomes.joinToString(", "))
            append("\nWaktu aksi: ").append(timestamp(evidence.actionAt))
            append("\nWaktu observasi: ").append(timestamp(evidence.observedAt))
            if (evidence.reason.isNotBlank()) append("\n\nAlasan / ketidakpastian:\n").append(evidence.reason)
            if (evidence.detail.isNotBlank()) append("\n\nRincian evidence:\n").append(evidence.detail)
            append("\n\nViewer ini hanya membaca checkpoint dan record verifier tersimpan. Viewer tidak menerbitkan attestation atau mengubah status task.")
        }

        evidenceDialog?.dismiss()
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("Bukti langkah ${step.stepId}")
            .setMessage(message)
            .setPositiveButton("Tutup", null)
            .create()
        evidenceDialog = dialog
        dialog.setOnDismissListener { if (evidenceDialog === dialog) evidenceDialog = null }
        dialog.show()
    }

    private fun showTaskDetailDialog(task: PlannerEntity) {
        val ctx = requireContext()
        val dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_task_detail, null)

        val tvGoal = dialogView.findViewById<TextView>(R.id.tvDetailGoal)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvDetailStatus)
        val tvCheckpoint = dialogView.findViewById<TextView>(R.id.tvDetailCheckpoint)
        val layoutApproval = dialogView.findViewById<View>(R.id.layoutApprovalActions)
        val tvApprovalPrompt = dialogView.findViewById<TextView>(R.id.tvApprovalPrompt)
        val btnApprove = dialogView.findViewById<MaterialButton>(R.id.btnApproveStep)
        val btnReject = dialogView.findViewById<MaterialButton>(R.id.btnRejectStep)
        val containerSteps = dialogView.findViewById<LinearLayout>(R.id.containerSteps)
        val btnResume = dialogView.findViewById<MaterialButton>(R.id.btnResumeTask)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnCancelTask)
        val btnPriority = dialogView.findViewById<MaterialButton>(R.id.btnTaskPriority)

        tvGoal.text = task.userGoal
        tvStatus.text = task.status
        val admitted = ExecutionControl.allowedTask(ctx, task.taskId)
        tvCheckpoint.text = buildString {
            append(TaskUiActions.status(task.status))
            if (!admitted && !PlannerStatus.isTerminal(task.status)) {
                appendLine()
                append(if (ExecutionControl.state(ctx) == ExecutionControl.State.PAUSED)
                    "Dijeda. Periksa izin lagi setelah melanjutkan."
                    else "Tugas ditahan. Periksa hasil sebelumnya sebelum membuat permintaan baru.")
            }
        }

        val steps = task.parseSteps()
        containerSteps.removeAllViews()

        for ((index, step) in steps.withIndex()) {
            val stepView = LayoutInflater.from(ctx).inflate(R.layout.item_planner_step, containerSteps, false)
            val tvStepDesc = stepView.findViewById<TextView>(R.id.tvStepNumberDesc)
            val tvStepStatus = stepView.findViewById<TextView>(R.id.tvStepStatus)
            val tvStepDetails = stepView.findViewById<TextView>(R.id.tvStepActionDetails)
            val tvStepResult = stepView.findViewById<TextView>(R.id.tvStepResult)
            val btnEvidence = stepView.findViewById<MaterialButton>(R.id.btnStepEvidence)

            tvStepDesc.text = "${index + 1}. ${step.description.ifBlank { step.action }}"
            tvStepStatus.text = step.status
            tvStepDetails.text = "Aksi: ${step.action} | Target: ${step.target.ifBlank { "aSu" }}\n${taskDependencySummary(step, steps)}"

            if (step.result.isNotBlank()) {
                tvStepResult.visibility = View.VISIBLE
                tvStepResult.text = TaskUiActions.status(step.status)
            } else {
                tvStepResult.visibility = View.GONE
            }

            btnEvidence.setOnClickListener { showEvidenceDialog(task, step) }
            containerSteps.addView(stepView)
        }

        val dialog = AlertDialog.Builder(ctx)
            .setView(dialogView)
            .create()

        val waiting = steps.getOrNull(task.currentStepIndex)
        val mode = ModeStore(ctx).get()
        if (task.status == PlannerStatus.WAITING_APPROVAL && waiting != null &&
            waiting.status in setOf(PlannerStatus.WAITING_APPROVAL, PlannerStatus.PLANNED)) {
            layoutApproval.visibility = View.VISIBLE
            val request = ActionApprovalManager.getPendingRequests().singleOrNull {
                it.taskId == task.taskId && it.stepId == waiting.stepId
            }
            tvApprovalPrompt.text = if (request == null) "Izin tidak aktif. Periksa kembali tugas."
                else "Langkah '${waiting.description.ifBlank { waiting.action }}' butuh izin."
            btnApprove.isEnabled = admitted && request != null && mode != com.example.asu.core.AsuMode.OFF
            btnReject.isEnabled = request != null
            btnApprove.setOnClickListener {
                if (request == null || !btnApprove.isEnabled) return@setOnClickListener
                submit(dialog, task.taskId) { app ->
                    if (ModeStore(app).get() != mode) TaskUiActions.STALE
                    else TaskUiActions.resume(app, AppDatabase.getInstance(app).plannerDao(), task, request)
                }
            }
            btnReject.setOnClickListener {
                if (!live(dialog) || !btnReject.isEnabled) return@setOnClickListener
                btnReject.isEnabled = false
                btnApprove.isEnabled = false
                val rejected = TaskUiActions.reject(request)
                dialog.dismiss()
                Toast.makeText(ctx, if (rejected) "Tindakan ditolak." else TaskUiActions.STALE,
                    Toast.LENGTH_LONG).show()
                refreshTasks()
            }
        } else layoutApproval.visibility = View.GONE

        // Reprioritization is offered only while the Room row is still in the real READY queue.
        // The coordinator performs a snapshot CAS; planned/running/terminal rows cannot be edited.
        btnPriority.visibility = if (admitted && task.status == PlannerStatus.READY) View.VISIBLE else View.GONE
        if (btnPriority.visibility == View.VISIBLE) {
            btnPriority.text = "Ubah prioritas antrean (${task.priority})"
            btnPriority.setOnClickListener {
                if (!live(dialog)) return@setOnClickListener
                val values = intArrayOf(100, 50, 0, -50, -100)
                val labels = arrayOf(
                    "Sangat tinggi (100)",
                    "Tinggi (50)",
                    "Normal (0)",
                    "Rendah (-50)",
                    "Sangat rendah (-100)"
                )
                val selected = values.indexOf(task.priority).takeIf { it >= 0 } ?: 2
                AlertDialog.Builder(ctx)
                    .setTitle("Prioritas antrean")
                    .setSingleChoiceItems(labels, selected) { chooser, which ->
                        chooser.dismiss()
                        val requestedPriority = values[which]
                        submit(dialog, "priority:${task.taskId}") { app ->
                            TaskUiActions.reprioritizeQueuedTask(
                                AppDatabase.getInstance(app).plannerDao(),
                                task,
                                requestedPriority
                            )
                        }
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        }

        btnResume.visibility = if (TaskUiActions.resumable(task)) View.VISIBLE else View.GONE
        if (btnResume.visibility == View.VISIBLE) {
            btnResume.isEnabled = admitted && mode != com.example.asu.core.AsuMode.OFF
            btnResume.setOnClickListener {
                if (!btnResume.isEnabled) return@setOnClickListener
                submit(dialog, task.taskId) { app ->
                    if (ModeStore(app).get() != mode) TaskUiActions.STALE
                    else TaskUiActions.resume(app, AppDatabase.getInstance(app).plannerDao(), task, null)
                }
            }
        }
        if (PlannerStatus.isTerminal(task.status) || task.status == PlannerStatus.RESULT_UNKNOWN) {
            btnCancel.text = "Tutup"
            btnCancel.setOnClickListener { dialog.dismiss() }
        } else {
            btnCancel.setOnClickListener {
                // Cancellation has its own lane. Never replace the observed row with a newer task.
                submit(dialog, "cancel:"+task.taskId) { app ->
                    TaskUiActions.cancelPlannerTask(app, AppDatabase.getInstance(app).plannerDao(), task)
                }
            }
        }
        display(dialog)
    }

    private inner class UnifiedTaskAdapter(
        private val onItemClick: (ActivityTaskItem) -> Unit
    ) : RecyclerView.Adapter<TaskViewHolder>() {

        private val items = mutableListOf<ActivityTaskItem>()
        private val dateFormat = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())

        fun submitList(newItems: List<ActivityTaskItem>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TaskViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_planner_task, parent, false)
            return TaskViewHolder(view)
        }

        override fun onBindViewHolder(holder: TaskViewHolder, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context

            holder.tvGoal.text = item.title
            holder.tvStatus.text = if (item is ActivityTaskItem.Termux) "Termux" else item.status
            holder.tvTime.text = dateFormat.format(Date(item.timestamp))
            holder.tvStepsCount.text = item.subtitle
            holder.pbProgress.progress = item.progressPercent
            holder.tvCurrentStep.text = item.checkpointOrSummary

            if (item.status == PlannerStatus.WAITING_APPROVAL || item.status == TermuxStatus.WAITING_APPROVAL.name) {
                holder.tvApprovalAlert.visibility = View.VISIBLE
                holder.tvStatus.setTextColor(ContextCompat.getColor(ctx, R.color.asu_status_monitor))
            } else {
                holder.tvApprovalAlert.visibility = View.GONE
                holder.tvStatus.setTextColor(
                    when (item.status) {
                        PlannerStatus.SUCCEEDED, TermuxStatus.SUCCEEDED.name -> ContextCompat.getColor(ctx, R.color.asu_status_on)
                        PlannerStatus.RUNNING, TermuxStatus.RUNNING.name, TermuxStatus.DISPATCHED.name -> ContextCompat.getColor(ctx, R.color.asu_primary)
                        PlannerStatus.FAILED, PlannerStatus.BLOCKED, TermuxStatus.FAILED.name, TermuxStatus.DISPATCH_FAILED.name -> ContextCompat.getColor(ctx, R.color.asu_status_error)
                        else -> ContextCompat.getColor(ctx, R.color.asu_text_muted)
                    }
                )
            }

            holder.itemView.setOnClickListener { onItemClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class TaskViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvGoal: TextView = itemView.findViewById(R.id.tvTaskGoal)
        val tvStatus: TextView = itemView.findViewById(R.id.tvTaskStatusBadge)
        val tvCurrentStep: TextView = itemView.findViewById(R.id.tvTaskCurrentStep)
        val tvApprovalAlert: TextView = itemView.findViewById(R.id.tvApprovalAlert)
        val pbProgress: ProgressBar = itemView.findViewById(R.id.pbTaskProgress)
        val tvTime: TextView = itemView.findViewById(R.id.tvTaskTime)
        val tvStepsCount: TextView = itemView.findViewById(R.id.tvTaskStepsCount)
    }
}
