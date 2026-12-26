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
import com.example.asu.planner.ApprovalLifecyclePolicy
import com.example.asu.planner.GoalExecutionState
import com.example.asu.planner.MultiStepPlanner
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.planner.cancelObserved
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.termux.TermuxJobEntity
import com.example.asu.data.TermuxJobManager
import com.example.asu.termux.TermuxStatus
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        override val checkpointOrSummary: String get() = task.checkpoint.ifBlank {
            val steps = task.parseSteps()
            "Langkah ${task.currentStepIndex + 1}/${steps.size.coerceAtLeast(1)}"
        }
        override val progressPercent: Int get() {
            val total = task.parseSteps().size.coerceAtLeast(1)
            return ((task.currentStepIndex.toFloat() / total.toFloat()) * 100).toInt().coerceIn(0, 100)
        }
        override val timestamp: Long get() = task.updatedAt
        override val subtitle: String get() {
            val total = task.parseSteps().size.coerceAtLeast(1)
            return "${task.currentStepIndex}/$total Langkah Selesai"
        }
        override val isTerminal: Boolean get() = PlannerStatus.isTerminal(task.status)
    }

    data class Termux(val job: TermuxJobEntity) : ActivityTaskItem() {
        override val id: String get() = job.jobId
        override val title: String get() = ">_ Termux: ${job.command}"
        override val status: String get() = job.status
        override val checkpointOrSummary: String get() = job.summary.ifBlank { "Token: ${job.token}" }
        override val progressPercent: Int get() = when (job.status) {
            TermuxStatus.SUCCEEDED.name -> 100
            TermuxStatus.FAILED.name, TermuxStatus.CANCELLED.name, TermuxStatus.REJECTED.name, TermuxStatus.DISPATCH_FAILED.name -> 100
            TermuxStatus.TIMED_OUT.name, TermuxStatus.RESULT_UNKNOWN.name -> 100
            else -> 50
        }
        override val timestamp: Long get() = job.updatedAt
        override val subtitle: String get() = if (job.exitCode != null) "Kode Exit: ${job.exitCode}" else "Proses latar belakang"
        override val isTerminal: Boolean get() = job.isTerminal
    }
}

class ActivityFragment : Fragment() {

    private lateinit var tvCountRunning: TextView
    private lateinit var tvCountWaiting: TextView
    private lateinit var tvCountSucceeded: TextView
    private lateinit var tvCountFailed: TextView

    private lateinit var chipFilterAll: TextView
    private lateinit var chipFilterRunning: TextView
    private lateinit var chipFilterWaiting: TextView
    private lateinit var chipFilterSucceeded: TextView
    private lateinit var chipFilterFailed: TextView

    private lateinit var rvTaskList: RecyclerView
    private lateinit var layoutEmptyTasks: View
    private lateinit var btnOpenHistory: MaterialButton

    private var currentFilter: String = "ALL"
    private var allUnifiedTasks: List<ActivityTaskItem> = emptyList()
    private val taskAdapter = UnifiedTaskAdapter { item ->
        when (item) {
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

        tvCountRunning = view.findViewById(R.id.tvCountRunning)
        tvCountWaiting = view.findViewById(R.id.tvCountWaiting)
        tvCountSucceeded = view.findViewById(R.id.tvCountSucceeded)
        tvCountFailed = view.findViewById(R.id.tvCountFailed)

        chipFilterAll = view.findViewById(R.id.chipFilterAll)
        chipFilterRunning = view.findViewById(R.id.chipFilterRunning)
        chipFilterWaiting = view.findViewById(R.id.chipFilterWaiting)
        chipFilterSucceeded = view.findViewById(R.id.chipFilterSucceeded)
        chipFilterFailed = view.findViewById(R.id.chipFilterFailed)

        rvTaskList = view.findViewById(R.id.rvTaskList)
        layoutEmptyTasks = view.findViewById(R.id.layoutEmptyTasks)
        btnOpenHistory = view.findViewById(R.id.btnOpenHistory)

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

    fun refreshTasks() {
        if (!isAdded) return
        val ctx = context ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val db = AppDatabase.getInstance(ctx)
            val plannerTasks = withContext(Dispatchers.IO) {
                try {
                    db.plannerDao().getAllTasks()
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val termuxJobs = withContext(Dispatchers.IO) {
                try {
                    db.termuxJobDao().getRecentJobs(50)
                } catch (_: Exception) {
                    emptyList()
                }
            }

            if (!isAdded) return@launch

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
                PlannerStatus.RUNNING, PlannerStatus.READY,
                TermuxStatus.RUNNING.name, TermuxStatus.DISPATCHED.name,
                TermuxStatus.CREATED.name, TermuxStatus.QUEUED.name
            )
        }
        val waiting = tasks.count {
            it.status in setOf(
                PlannerStatus.WAITING_APPROVAL, PlannerStatus.WAITING_RESULT,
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
                TermuxStatus.FAILED.name, TermuxStatus.TIMED_OUT.name,
                TermuxStatus.CANCELLED.name, TermuxStatus.RESULT_UNKNOWN.name,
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
                    PlannerStatus.RUNNING, PlannerStatus.READY,
                    TermuxStatus.RUNNING.name, TermuxStatus.DISPATCHED.name,
                    TermuxStatus.CREATED.name, TermuxStatus.QUEUED.name
                )
            }
            "WAITING" -> allUnifiedTasks.filter {
                it.status in setOf(
                    PlannerStatus.WAITING_APPROVAL, PlannerStatus.WAITING_RESULT,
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
                    TermuxStatus.FAILED.name, TermuxStatus.TIMED_OUT.name,
                    TermuxStatus.CANCELLED.name, TermuxStatus.RESULT_UNKNOWN.name,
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
        val dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_task_detail, null)

        val tvGoal = dialogView.findViewById<TextView>(R.id.tvDetailGoal)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvDetailStatus)
        val tvCheckpoint = dialogView.findViewById<TextView>(R.id.tvDetailCheckpoint)
        val layoutApproval = dialogView.findViewById<View>(R.id.layoutApprovalActions)
        val containerSteps = dialogView.findViewById<LinearLayout>(R.id.containerSteps)
        val btnResume = dialogView.findViewById<MaterialButton>(R.id.btnResumeTask)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnCancelTask)

        tvGoal.text = ">_ Perintah Termux: ${job.command}"
        tvStatus.text = job.status
        tvCheckpoint.text = "Token: ${job.token} | Exit Code: ${job.exitCode ?: "-"}\nRingkasan: ${job.summary}"
        layoutApproval.visibility = View.GONE

        containerSteps.removeAllViews()

        if (job.stdout.isNotBlank()) {
            val stdoutView = TextView(ctx).apply {
                text = "Output (Stdout):\n${job.stdout.trim()}"
                setTextColor(ContextCompat.getColor(ctx, R.color.asu_text_main))
                textSize = 12f
                setPadding(12, 8, 12, 8)
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_pill_container)
            }
            containerSteps.addView(stdoutView)
        }

        if (job.stderr.isNotBlank()) {
            val stderrView = TextView(ctx).apply {
                text = "Error (Stderr):\n${job.stderr.trim()}"
                setTextColor(ContextCompat.getColor(ctx, R.color.asu_status_error))
                textSize = 12f
                setPadding(12, 8, 12, 8)
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_pill_container)
            }
            containerSteps.addView(stderrView)
        }

        val dialog = AlertDialog.Builder(ctx)
            .setView(dialogView)
            .create()

        btnResume.visibility = View.GONE

        if (!job.isTerminal) {
            btnCancel.text = "Hentikan Pekerjaan"
            btnCancel.setOnClickListener {
                viewLifecycleOwner.lifecycleScope.launch {
                    val stopped = TermuxJobManager.cancelJob(ctx, job.jobId)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ctx, if (stopped) "Pekerjaan Termux dibatalkan" else "Gagal membatalkan pekerjaan", Toast.LENGTH_SHORT).show()
                        refreshTasks()
                    }
                }
                dialog.dismiss()
            }
        } else {
            btnCancel.text = "Tutup"
            btnCancel.setOnClickListener { dialog.dismiss() }
        }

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

        tvGoal.text = task.userGoal
        tvStatus.text = task.status
        tvCheckpoint.text = task.checkpoint.ifBlank { "Status: ${task.status}" }

        val steps = task.parseSteps()
        containerSteps.removeAllViews()

        for ((index, step) in steps.withIndex()) {
            val stepView = LayoutInflater.from(ctx).inflate(R.layout.item_planner_step, containerSteps, false)
            val tvStepDesc = stepView.findViewById<TextView>(R.id.tvStepNumberDesc)
            val tvStepStatus = stepView.findViewById<TextView>(R.id.tvStepStatus)
            val tvStepDetails = stepView.findViewById<TextView>(R.id.tvStepActionDetails)
            val tvStepResult = stepView.findViewById<TextView>(R.id.tvStepResult)

            tvStepDesc.text = "${index + 1}. ${step.description.ifBlank { step.action }}"
            tvStepStatus.text = step.status
            tvStepDetails.text = "Aksi: ${step.action} | Target: ${step.target.ifBlank { "aSu" }}"

            if (step.result.isNotBlank()) {
                tvStepResult.visibility = View.VISIBLE
                tvStepResult.text = "Hasil: ${step.result}"
            } else {
                tvStepResult.visibility = View.GONE
            }

            containerSteps.addView(stepView)
        }

        val dialog = AlertDialog.Builder(ctx)
            .setView(dialogView)
            .create()

        val waitingStep = steps.firstOrNull { it.status == PlannerStatus.WAITING_APPROVAL }
        if (task.status == PlannerStatus.WAITING_APPROVAL && waitingStep != null) {
            layoutApproval.visibility = View.VISIBLE
            tvApprovalPrompt.text = "⚠️ Langkah '${waitingStep.description.ifBlank { waitingStep.action }}' butuh izin."

            val pendingReq = ActionApprovalManager.getPendingRequests().firstOrNull {
                it.taskId == task.taskId && it.stepId == waitingStep.stepId
            }

            btnApprove.setOnClickListener {
                val request = pendingReq
                if (request == null) {
                    Toast.makeText(ctx, "Permintaan persetujuan sudah tidak aktif.", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    refreshTasks()
                    return@setOnClickListener
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val db = AppDatabase.getInstance(ctx)
                    val plannerDao = db.plannerDao()
                    val orchestrator = (ctx.applicationContext as? AsuApplication)?.chatOrchestrator
                    val current = ActionApprovalManager.getPendingRequestById(request.requestId)
                    val preApproval = ApprovalLifecyclePolicy.validate(
                        request = current,
                        plannerDao = plannerDao,
                        expectedStatus = com.example.asu.policy.ApprovalRequestStatus.PENDING,
                        chainStopped = orchestrator?.isTaskStopRequested(ctx.applicationContext, task.taskId) == true
                    )
                    if (!preApproval.valid) {
                        Toast.makeText(ctx, "Persetujuan tidak berlaku: ${preApproval.reason}", Toast.LENGTH_LONG).show()
                        dialog.dismiss()
                        refreshTasks()
                        return@launch
                    }
                    if (!ActionApprovalManager.approve(request.requestId)) {
                        Toast.makeText(ctx, "Persetujuan sudah diproses atau kedaluwarsa.", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        refreshTasks()
                        return@launch
                    }
                    val approved = ApprovalLifecyclePolicy.validate(
                        request = current,
                        plannerDao = plannerDao,
                        expectedStatus = com.example.asu.policy.ApprovalRequestStatus.APPROVED,
                        chainStopped = orchestrator?.isTaskStopRequested(ctx.applicationContext, task.taskId) == true
                    )
                    if (!approved.valid || !ApprovalLifecyclePolicy.claimForDispatch(approved, plannerDao)) {
                        ActionApprovalManager.reject(request.requestId)
                        Toast.makeText(ctx, "Persetujuan dibatalkan: tugas berubah atau dibatalkan.", Toast.LENGTH_LONG).show()
                        dialog.dismiss()
                        refreshTasks()
                        return@launch
                    }
                    Toast.makeText(ctx, "Persetujuan diberikan. Melanjutkan...", Toast.LENGTH_SHORT).show()
                    val planner = MultiStepPlanner(plannerDao)
                    val result = planner.resumeTask(
                        task.taskId,
                        ctx.applicationContext,
                        shouldStopBeforeNextStep = {
                            orchestrator?.isTaskStopRequested(ctx.applicationContext, task.taskId) == true
                        }
                    )
                    if (result.goalState == GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ||
                        result.goalState == GoalExecutionState.VERIFICATION_PENDING
                    ) {
                        (ctx.applicationContext as? AsuApplication)?.chatOrchestrator
                            ?.resumeStageChainForTask(task.taskId, ctx.applicationContext, com.example.asu.chat.NoopChatListener)
                    }
                    refreshTasks()
                }
                dialog.dismiss()
            }

            btnReject.setOnClickListener {
                if (pendingReq != null) {
                    ActionApprovalManager.reject(pendingReq.requestId)
                    Toast.makeText(ctx, "Tindakan ditolak.", Toast.LENGTH_SHORT).show()
                }
                dialog.dismiss()
                refreshTasks()
            }
        } else {
            layoutApproval.visibility = View.GONE
        }

        if (PlannerStatus.isTerminal(task.status)) {
            btnResume.visibility = View.GONE
            btnCancel.text = "Tutup"
            btnCancel.setOnClickListener { dialog.dismiss() }
        } else {
            btnResume.visibility = View.VISIBLE
            btnResume.setOnClickListener {
                viewLifecycleOwner.lifecycleScope.launch {
                    val db = AppDatabase.getInstance(ctx)
                    val planner = MultiStepPlanner(db.plannerDao())
                    val orchestrator = (ctx.applicationContext as? AsuApplication)?.chatOrchestrator
                    Toast.makeText(ctx, "Melanjutkan tugas...", Toast.LENGTH_SHORT).show()
                    val result = planner.resumeTask(
                        task.taskId,
                        ctx.applicationContext,
                        shouldStopBeforeNextStep = {
                            orchestrator?.isTaskStopRequested(ctx.applicationContext, task.taskId) == true
                        }
                    )
                    if (result.goalState == GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ||
                        result.goalState == GoalExecutionState.VERIFICATION_PENDING
                    ) {
                        (ctx.applicationContext as? AsuApplication)?.chatOrchestrator
                            ?.resumeStageChainForTask(task.taskId, ctx.applicationContext, com.example.asu.chat.NoopChatListener)
                    }
                    refreshTasks()
                }
                dialog.dismiss()
            }

            btnCancel.setOnClickListener {
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    val db = AppDatabase.getInstance(ctx)
                    val result = db.plannerDao().cancelObserved(task)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ctx, result.message, Toast.LENGTH_SHORT).show()
                        refreshTasks()
                    }
                }
                dialog.dismiss()
            }
        }

        dialog.show()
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
            holder.tvStatus.text = item.status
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
