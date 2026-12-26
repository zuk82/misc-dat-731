package com.example.asu

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HistoryActivity : AppCompatActivity() {

    private lateinit var etSearch: EditText
    private lateinit var tvHistoryStats: TextView
    private lateinit var rvHistoryList: RecyclerView
    private lateinit var layoutEmptyHistory: View
    private lateinit var btnClearArchive: ImageButton

    private lateinit var chipPeriodAll: TextView
    private lateinit var chipPeriodToday: TextView
    private lateinit var chipPeriodWeek: TextView
    private lateinit var chipPeriodMonth: TextView

    private lateinit var chipStatusAll: TextView
    private lateinit var chipStatusSucceeded: TextView
    private lateinit var chipStatusFailed: TextView
    private lateinit var chipStatusCancelled: TextView

    private var currentPeriod: String = "ALL"
    private var currentStatus: String = "ALL"
    private var currentSearch: String = ""

    private var rawHistoryTasks: List<PlannerEntity> = emptyList()
    private val historyAdapter = HistoryTaskAdapter { task -> showDetailDialog(task) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        findViewById<ImageButton>(R.id.btnBackHistory).setOnClickListener {
            finish()
        }

        etSearch = findViewById(R.id.etSearchHistory)
        tvHistoryStats = findViewById(R.id.tvHistoryStats)
        rvHistoryList = findViewById(R.id.rvHistoryList)
        layoutEmptyHistory = findViewById(R.id.layoutEmptyHistory)
        btnClearArchive = findViewById(R.id.btnClearArchive)

        chipPeriodAll = findViewById(R.id.chipPeriodAll)
        chipPeriodToday = findViewById(R.id.chipPeriodToday)
        chipPeriodWeek = findViewById(R.id.chipPeriodWeek)
        chipPeriodMonth = findViewById(R.id.chipPeriodMonth)

        chipStatusAll = findViewById(R.id.chipStatusAll)
        chipStatusSucceeded = findViewById(R.id.chipStatusSucceeded)
        chipStatusFailed = findViewById(R.id.chipStatusFailed)
        chipStatusCancelled = findViewById(R.id.chipStatusCancelled)

        rvHistoryList.layoutManager = LinearLayoutManager(this)
        rvHistoryList.adapter = historyAdapter

        setupFilters()
        setupSearch()
        setupClearArchive()
    }

    private fun setupFilters() {
        val periodMap = mapOf(
            chipPeriodAll to "ALL",
            chipPeriodToday to "TODAY",
            chipPeriodWeek to "WEEK",
            chipPeriodMonth to "MONTH"
        )
        for ((chip, key) in periodMap) {
            chip.setOnClickListener {
                currentPeriod = key
                updatePeriodChipStyles(key)
                applyFiltersAndSearch()
            }
        }

        val statusMap = mapOf(
            chipStatusAll to "ALL",
            chipStatusSucceeded to "SUCCEEDED",
            chipStatusFailed to "FAILED",
            chipStatusCancelled to "CANCELLED"
        )
        for ((chip, key) in statusMap) {
            chip.setOnClickListener {
                currentStatus = key
                updateStatusChipStyles(key)
                applyFiltersAndSearch()
            }
        }
    }

    private fun setupSearch() {
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentSearch = s?.toString()?.trim() ?: ""
                applyFiltersAndSearch()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private var loadJob: kotlinx.coroutines.Job? = null
    private var popup: AlertDialog? = null
    private var clearing = false

    override fun onStart() {
        super.onStart()
        loadHistory()
    }

    override fun onStop() {
        popup?.dismiss()
        popup = null
        loadJob?.cancel()
        rawHistoryTasks = emptyList()
        historyAdapter.submitList(emptyList())
        super.onStop()
    }

    private fun setupClearArchive() {
        btnClearArchive.setOnClickListener {
            popup?.dismiss()
            popup = AlertDialog.Builder(this)
                .setTitle("Bersihkan Semua Arsip Riwayat?")
                .setMessage("Hapus arsip tugas terminal dari basis data lokal? Tindakan ini tidak menghapus data di aplikasi lain.")
                .setPositiveButton("Hapus Arsip") { _, _ ->
                    if (!clearing) {
                        clearing = true
                        loadJob?.cancel()
                        btnClearArchive.isEnabled = false
                        rawHistoryTasks = emptyList()
                        applyFiltersAndSearch()
                        lifecycleScope.launch {
                            val result = try {
                                val count = withContext(Dispatchers.IO) {
                                    AppDatabase.getInstance(applicationContext).plannerDao().clearHistoryTasks()
                                }
                                "$count catatan lokal dihapus."
                            } catch (cancel: kotlinx.coroutines.CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                "Penghapusan lokal tidak terkonfirmasi."
                            }
                            clearing = false
                            btnClearArchive.isEnabled = true
                            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                                Toast.makeText(this@HistoryActivity, result, Toast.LENGTH_SHORT).show()
                                loadHistory()
                            }
                        }
                    }
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun loadHistory() {
        if (clearing) return
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val history = withContext(Dispatchers.IO) {
                try {
                    db.plannerDao().getHistoryTasks()
                } catch (_: Exception) {
                    emptyList()
                }
            }
            rawHistoryTasks = history
            applyFiltersAndSearch()
        }
    }

    private fun updatePeriodChipStyles(activeKey: String) {
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_nav_tab_active)
        val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_nav_tab_inactive)
        val activeColor = ContextCompat.getColor(this, R.color.asu_nav_active_text)
        val inactiveColor = ContextCompat.getColor(this, R.color.asu_nav_inactive_text)

        val map = mapOf(
            "ALL" to chipPeriodAll,
            "TODAY" to chipPeriodToday,
            "WEEK" to chipPeriodWeek,
            "MONTH" to chipPeriodMonth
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

    private fun updateStatusChipStyles(activeKey: String) {
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_nav_tab_active)
        val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_nav_tab_inactive)
        val activeColor = ContextCompat.getColor(this, R.color.asu_nav_active_text)
        val inactiveColor = ContextCompat.getColor(this, R.color.asu_nav_inactive_text)

        val map = mapOf(
            "ALL" to chipStatusAll,
            "SUCCEEDED" to chipStatusSucceeded,
            "FAILED" to chipStatusFailed,
            "CANCELLED" to chipStatusCancelled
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

    private fun applyFiltersAndSearch() {
        val now = System.currentTimeMillis()
        val calendar = Calendar.getInstance()

        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val startOfToday = calendar.timeInMillis

        calendar.add(Calendar.DAY_OF_YEAR, -7)
        val startOfWeek = calendar.timeInMillis

        calendar.timeInMillis = startOfToday
        calendar.add(Calendar.DAY_OF_YEAR, -30)
        val startOfMonth = calendar.timeInMillis

        var filtered = rawHistoryTasks

        // 1. Period Filter
        filtered = when (currentPeriod) {
            "TODAY" -> filtered.filter { it.updatedAt >= startOfToday }
            "WEEK" -> filtered.filter { it.updatedAt >= startOfWeek }
            "MONTH" -> filtered.filter { it.updatedAt >= startOfMonth }
            else -> filtered
        }

        // 2. Status Filter
        filtered = when (currentStatus) {
            "SUCCEEDED" -> filtered.filter { it.status == PlannerStatus.SUCCEEDED }
            "FAILED" -> filtered.filter { it.status == PlannerStatus.FAILED || it.status == PlannerStatus.BLOCKED }
            "CANCELLED" -> filtered.filter { it.status == PlannerStatus.CANCELLED }
            else -> filtered
        }

        // 3. Search Query Filter
        if (currentSearch.isNotBlank()) {
            val q = currentSearch.lowercase(Locale.getDefault())
            filtered = filtered.filter {
                it.userGoal.lowercase(Locale.getDefault()).contains(q) ||
                    it.checkpoint.lowercase(Locale.getDefault()).contains(q)
            }
        }

        tvHistoryStats.text = "Menampilkan ${filtered.size} tugas tersimpan"
        historyAdapter.submitList(filtered)
        layoutEmptyHistory.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showDetailDialog(task: PlannerEntity) {
        if (clearing || task !in rawHistoryTasks) return
        popup?.dismiss()
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_task_detail, null)

        val tvGoal = dialogView.findViewById<TextView>(R.id.tvDetailGoal)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvDetailStatus)
        val tvCheckpoint = dialogView.findViewById<TextView>(R.id.tvDetailCheckpoint)
        val containerSteps = dialogView.findViewById<LinearLayout>(R.id.containerSteps)
        val btnResume = dialogView.findViewById<MaterialButton>(R.id.btnResumeTask)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnCancelTask)

        tvGoal.text = task.userGoal
        tvStatus.text = task.status
        tvCheckpoint.text = TaskUiActions.status(task.status)

        val steps = task.parseSteps()
        containerSteps.removeAllViews()

        for ((index, step) in steps.withIndex()) {
            val stepView = LayoutInflater.from(this).inflate(R.layout.item_planner_step, containerSteps, false)
            val tvStepDesc = stepView.findViewById<TextView>(R.id.tvStepNumberDesc)
            val tvStepStatus = stepView.findViewById<TextView>(R.id.tvStepStatus)
            val tvStepDetails = stepView.findViewById<TextView>(R.id.tvStepActionDetails)
            val tvStepResult = stepView.findViewById<TextView>(R.id.tvStepResult)

            tvStepDesc.text = "${index + 1}. ${step.description.ifBlank { step.action }}"
            tvStepStatus.text = step.status
            tvStepDetails.text = "Aksi: ${step.action} | Target: ${step.target.ifBlank { "aSu" }}"

            if (step.result.isNotBlank()) {
                tvStepResult.visibility = View.VISIBLE
                tvStepResult.text = TaskUiActions.status(step.status)
            } else {
                tvStepResult.visibility = View.GONE
            }

            containerSteps.addView(stepView)
        }

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        btnResume.visibility = View.GONE
        btnCancel.text = "Tutup"
        btnCancel.setOnClickListener { dialog.dismiss() }

        popup = dialog
        dialog.show()
    }

    private inner class HistoryTaskAdapter(
        private val onItemClick: (PlannerEntity) -> Unit
    ) : RecyclerView.Adapter<HistoryViewHolder>() {

        private val items = mutableListOf<PlannerEntity>()
        private val dateFormat = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())

        fun submitList(newItems: List<PlannerEntity>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_planner_task, parent, false)
            return HistoryViewHolder(view)
        }

        override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
            val task = items[position]
            val ctx = holder.itemView.context

            holder.tvGoal.text = task.userGoal
            holder.tvStatus.text = task.status
            holder.tvTime.text = dateFormat.format(Date(task.updatedAt))

            val steps = task.parseSteps()
            val total = steps.size.coerceAtLeast(1)
            val current = task.currentStepIndex.coerceAtMost(total)

            holder.tvStepsCount.text = "$current/$total Langkah Selesai"
            val progressPercent = ((current.toFloat() / total.toFloat()) * 100).toInt()
            holder.pbProgress.progress = progressPercent
            holder.tvCurrentStep.text = TaskUiActions.status(task.status)
            holder.tvApprovalAlert.visibility = View.GONE

            holder.tvStatus.setTextColor(
                when (task.status) {
                    PlannerStatus.SUCCEEDED -> ContextCompat.getColor(ctx, R.color.asu_status_on)
                    PlannerStatus.CANCELLED -> ContextCompat.getColor(ctx, R.color.asu_text_muted)
                    else -> ContextCompat.getColor(ctx, R.color.asu_status_error)
                }
            )

            holder.itemView.setOnClickListener { onItemClick(task) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class HistoryViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvGoal: TextView = itemView.findViewById(R.id.tvTaskGoal)
        val tvStatus: TextView = itemView.findViewById(R.id.tvTaskStatusBadge)
        val tvCurrentStep: TextView = itemView.findViewById(R.id.tvTaskCurrentStep)
        val tvApprovalAlert: TextView = itemView.findViewById(R.id.tvApprovalAlert)
        val pbProgress: ProgressBar = itemView.findViewById(R.id.pbTaskProgress)
        val tvTime: TextView = itemView.findViewById(R.id.tvTaskTime)
        val tvStepsCount: TextView = itemView.findViewById(R.id.tvTaskStepsCount)
    }
}
