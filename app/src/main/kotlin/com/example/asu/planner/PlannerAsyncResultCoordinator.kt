package com.example.asu.planner

import android.content.Context
import com.example.asu.core.ActionEvidence
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Persists results reported by asynchronous actions into the durable planner
 * checkpoint. The final write is a Room compare-and-set so stale callbacks cannot
 * overwrite a cancellation or a newer task transition.
 */
internal class PlannerAsyncResultCoordinator(
    private val plannerDao: PlannerDao,
    private val captureOutcomeEvidence: (suspend (Context?, PlannerEntity, PlanStep, ActionResult) -> ActionEvidence?)? = null
) {
    suspend fun updateStepFromAsyncResult(
        taskId: String,
        stepIndex: Int,
        result: ActionResult,
        expectedStepId: String? = null,
        cancellationRequested: Boolean = false,
        context: Context? = null
    ): PlannerEntity? = withContext(Dispatchers.IO) {
        val task = plannerDao.getTask(taskId) ?: return@withContext null
        if (!com.example.asu.chat.ManagedPlan.admitted(context, task)) return@withContext null
        val owner = if (task.stageChainState.isNotBlank() && context != null)
            com.example.asu.prefs.UserPrefs(context).recoveryScope() ?: return@withContext null else null
        // (F-1B) BATAS INTEGRITAS STRUKTURAL atas snapshot tersimpan yang SEDANG diubah.
        // Callback ini men-serialisasi ulang langkah dan melakukan CAS, sehingga payload yang
        // tidak ter-decode PENUH (ekor/anggota tengah rusak, dokumen terpotong, `dependencies`
        // bertipe salah) TIDAK boleh diproses: parsing permisif dapat diam-diam membuang aksi
        // rencana berikutnya atau edge dependensi, lalu menandai READY dan mengantre eksekusi
        // dari rencana yang sudah rusak. CAS tidak membuktikan integritas struktural — yang
        // divalidasi adalah snapshot yang persis dipakai sebagai ekspektasi CAS di bawah.
        // Gagal-tertutup: kembalikan null tanpa menulis apa pun; rencana mentah dipertahankan
        // dan tugas tidak pernah menjadi READY.
        val structuralSteps = task.parseStepsStructural() ?: return@withContext null
        val steps = structuralSteps.toMutableList()
        if (stepIndex != task.currentStepIndex || stepIndex !in steps.indices) return@withContext null

        val step = steps[stepIndex]
        if (expectedStepId != null && step.stepId != expectedStepId) return@withContext null
        if (task.status !in listOf(PlannerStatus.WAITING_RESULT, PlannerStatus.RESULT_UNKNOWN) ||
            step.status !in listOf(PlannerStatus.WAITING_RESULT, PlannerStatus.RESULT_UNKNOWN)
        ) return@withContext null

        // A late gesture result cannot resolve an uncertain send. Preserve the
        // original checkpoint, including the dispatch fence and cancellation state.
        if (task.status == PlannerStatus.RESULT_UNKNOWN &&
            (MessageContinuation.required(task.userGoal, step) ||
                com.example.asu.executor.ToolRegistry.isTermuxBacked(step.action))) return@withContext null

        // A completed Accessibility gesture is not proof of its app-level effect.
        // Keep the same post-condition guard as the synchronous execution path.
        val effectiveResult = PlannerImpactPolicy.unverifiedImpactResult(step, result) ?: result
        step.failureSignal = effectiveResult.failureSignal
        var nextStepStatus = when (effectiveResult.status) {
            ActionStatus.SUCCEEDED -> PlannerStatus.SUCCEEDED
            ActionStatus.FAILED -> PlannerStatus.FAILED
            ActionStatus.TIMED_OUT, ActionStatus.RESULT_UNKNOWN -> PlannerStatus.RESULT_UNKNOWN
            else -> return@withContext null
        }
        val dataChange = GoalCoveragePolicy.requiresDataChangeEvidence(task.userGoal, step)
        val capturedEvidence = if (nextStepStatus == PlannerStatus.SUCCEEDED) {
            captureOutcomeEvidence?.invoke(context, task, step, effectiveResult)
        } else {
            null
        }
        // A DATA_CHANGE never falls back to ActionResult.evidence. Without an
        // authoritative reader (including context == null) the outcome is unknown.
        val independentEvidence = when {
            nextStepStatus != PlannerStatus.SUCCEEDED -> null
            dataChange || com.example.asu.executor.ToolRegistry.isTermuxBacked(step.action) -> capturedEvidence
            else -> capturedEvidence ?: effectiveResult.evidence
        }
        val evidenceActionAt = when (independentEvidence) {
            is ActionEvidence.CameraCapture -> independentEvidence.actionAt
            is ActionEvidence.TermuxTargetState -> independentEvidence.actionAt
            else -> task.updatedAt
        }
        val evidenceObservedAt = when (independentEvidence) {
            is ActionEvidence.CameraCapture -> independentEvidence.observedAt
            is ActionEvidence.TermuxTargetState -> independentEvidence.observedAt
            else -> System.currentTimeMillis()
        }
        val outcomeEvidence = if (nextStepStatus == PlannerStatus.SUCCEEDED) {
            OutcomeEvidencePolicy.assess(
                taskId = taskId,
                goal = task.userGoal,
                step = step,
                priorSteps = steps.take(stepIndex),
                actionMessage = effectiveResult.message,
                actionEvidence = independentEvidence,
                actionStartedAt = evidenceActionAt,
                observedAt = evidenceObservedAt
            )?.let { PlannerCompletionPolicy.bind(it,context,task) }
        } else null
        if (outcomeEvidence != null) {
            step.outcomeEvidence = outcomeEvidence.toJson().toString()
            if (!outcomeEvidence.valid) {
                nextStepStatus = PlannerStatus.RESULT_UNKNOWN
            }
        }
        step.status = nextStepStatus
        step.result = if (outcomeEvidence != null && !outcomeEvidence.valid) {
            "Aksi dipanggil, tetapi bukti hasil belum memadai: ${outcomeEvidence.reason}"
        } else {
            effectiveResult.message.take(MAX_STEP_RESULT_CHARS)
        }

        // A user stop observed at callback time wins over READY. Unknown external outcomes
        // remain RESULT_UNKNOWN because uncertainty must never be hidden by cancellation.
        val persistAsCancelled = cancellationRequested && nextStepStatus != PlannerStatus.RESULT_UNKNOWN
        val newTaskStatus = when {
            nextStepStatus == PlannerStatus.RESULT_UNKNOWN -> PlannerStatus.RESULT_UNKNOWN
            persistAsCancelled -> PlannerStatus.CANCELLED
            nextStepStatus == PlannerStatus.SUCCEEDED -> PlannerStatus.READY
            else -> PlannerStatus.FAILED
        }
        val updatedTask = task.copy(
            status = newTaskStatus,
            stepsJson = PlannerEntity.serializeSteps(steps),
            currentStepIndex = if (nextStepStatus == PlannerStatus.SUCCEEDED) stepIndex + 1 else stepIndex,
            checkpoint = if (persistAsCancelled) {
                "Tugas dibatalkan setelah hasil langkah ${stepIndex + 1} diterima; tidak ada langkah lanjutan yang dijalankan."
            } else {
                "Hasil asinkron langkah ${stepIndex + 1}: ${effectiveResult.message}"
            },
            errorSummary = if (nextStepStatus == PlannerStatus.SUCCEEDED) "" else step.result,
            updatedAt = System.currentTimeMillis()
        )

        val next = updatedTask.honorStop(task)
        if (owner != null && (context == null || com.example.asu.prefs.UserPrefs(context).recoveryScope() != owner)) return@withContext null
        if (!com.example.asu.chat.ManagedPlan.admitted(context, task)) return@withContext null
        if (plannerDao.compareAndSet(task, next) == 1) return@withContext next
        // Only a concurrent stop on this exact operation permits a second attempt.
        val stopped = task.withStopRequest() ?: return@withContext null
        val cancelled = updatedTask.honorStop(stopped)
        cancelled.takeIf { plannerDao.compareAndSet(stopped, cancelled) == 1 }
    }

    private companion object {
        const val MAX_STEP_RESULT_CHARS = 40_000
    }
}
