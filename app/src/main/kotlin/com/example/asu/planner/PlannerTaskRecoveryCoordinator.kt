package com.example.asu.planner

import com.example.asu.termux.TermuxJobEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Rebuilds durable planner checkpoints after the process has been interrupted.
 * Termux state is reconciled before retry decisions so external commands are not
 * reissued blindly. The caller owns completed-history retention policy.
 */
internal class PlannerTaskRecoveryCoordinator(
    private val plannerDao: PlannerDao,
    private val pruneOldHistory: suspend () -> Int
) {
    suspend fun recoverInterruptedTasks(
        termuxJobLookup: (suspend (taskId: String, stepId: String) -> TermuxJobEntity?)? = null,
        admitted: (PlannerEntity) -> Boolean = { true },
        context: android.content.Context? = null
    ): List<PlannerEntity> = withContext(Dispatchers.IO) {
        val recovered = mutableListOf<PlannerEntity>()
        val activeTasks = plannerDao.getActiveTasks()
        for (task in activeTasks) {
            if (!admitted(task) || PlannerOwnership.active(task.taskId)) continue
            if (context == null && SearchObligations.managed(task)) continue
            if (task.status == PlannerStatus.WAITING_RESULT) {
                recoverWaitingResultTask(task, termuxJobLookup, admitted)?.let { recovered.add(it) }
                continue
            }
            if (task.status != PlannerStatus.RUNNING) continue
            // A fast receiver can commit while the planner still says RUNNING.
            // Project the exact step to WAITING in memory only. CAS the original snapshot.
            val steps = task.parseStepsStructural()
            val running = steps?.getOrNull(task.currentStepIndex)
            if (running != null && running.status == PlannerStatus.RUNNING &&
                running.dispatchStarted == true && running.action in setOf("runTermux","runTermuxScript") &&
                steps.count { it.status in setOf(PlannerStatus.RUNNING,PlannerStatus.WAITING_RESULT) } == 1) {
                val job = lookup(termuxJobLookup,task.taskId,running.stepId)
                if (job?.isPending == true) continue
                if (job != null && job.taskId == task.taskId && job.stepId == running.stepId) {
                    running.status = PlannerStatus.WAITING_RESULT
                    val waiting = task.copy(status=PlannerStatus.WAITING_RESULT,stepsJson=PlannerEntity.serializeSteps(steps))
                    val resolved = PlannerRecoveryPolicy.recoverWaitingResultTask(waiting,job,System.currentTimeMillis())
                    if (resolved != null) persistRecoveryIfUnchanged(admitted,task,resolved)?.let(recovered::add)
                    continue
                }
            }
            val updated = PlannerRecoveryPolicy.recoverInterruptedTask(
                task = task,
                now = System.currentTimeMillis()
            ) ?: continue
            // (WO#6) The database write boundary is the only place a stale snapshot can be
            // rejected: a concurrent cancel, progress write or stage-chain clear must win.
            val candidate = updated.honorStop(task)
            val next = if (context != null && candidate.status == PlannerStatus.SUCCEEDED &&
                PlannerCompletionPolicy.pending(context,candidate,candidate.parseSteps())) {
                val reason = "Bukti lama tidak berlaku untuk sesi atau izin saat ini. Periksa target tanpa mengulang tindakan."
                candidate.copy(status=PlannerStatus.RESULT_UNKNOWN,checkpoint=reason,errorSummary=reason)
            } else candidate
            persistRecoveryIfUnchanged(admitted,task,next)?.let(recovered::add)
        }
        pruneOldHistory()
        recovered
    }

    private suspend fun recoverWaitingResultTask(
        task: PlannerEntity,
        termuxJobLookup: (suspend (taskId: String, stepId: String) -> TermuxJobEntity?)?,
        admitted: (PlannerEntity) -> Boolean
    ): PlannerEntity? {
        // (WO#5) Batas integritas struktural harus berjalan SEBELUM pemindaian permisif.
        // Rencana yang tidak ter-decode PENUH tidak boleh membuat fungsi ini berhenti lebih
        // awal (return null) hanya karena parser permisif gagal menemukan langkah
        // WAITING_RESULT: kegagalan integritas harus eksplisit, bukan keadaan macet.
        // Bila struktur tidak valid, delegasikan ke policy kanonik (job = null) agar
        // menghasilkan status RESULT_UNKNOWN yang sama dan mempertahankan stepsJson mentah.
        val structuralSteps = task.parseStepsStructural()
        if (structuralSteps == null) {
            val failed = PlannerRecoveryPolicy.recoverWaitingResultTask(
                task = task,
                job = null,
                now = System.currentTimeMillis()
            ) ?: return null
            return persistRecoveryIfUnchanged(admitted, task, failed)
        }
        val step = structuralSteps.singleOrNull { it.status == PlannerStatus.WAITING_RESULT }
        if (step == null) {
            val message = "Langkah tunggu tidak konsisten. Periksa hasil sebelum melanjutkan."
            val uncertain = structuralSteps.mapIndexed { index, candidate ->
                if (candidate.status == PlannerStatus.WAITING_RESULT ||
                    (index == task.currentStepIndex && candidate.status == PlannerStatus.PLANNED))
                    candidate.copy(status = PlannerStatus.RESULT_UNKNOWN, result = message, dispatchStarted = null)
                else candidate
            }
            return persistRecoveryIfUnchanged(admitted, task, task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = PlannerEntity.serializeSteps(uncertain),
                checkpoint = message, updatedAt = System.currentTimeMillis()
            ))
        }
        val job = lookup(termuxJobLookup,task.taskId,step.stepId)
        if (job?.isPending == true && job.taskId == task.taskId && job.stepId == step.stepId) return null
        val updated = PlannerRecoveryPolicy.recoverWaitingResultTask(
            task = task,
            job = job,
            now = System.currentTimeMillis()
        ) ?: return null
        return persistRecoveryIfUnchanged(admitted, task, updated)
    }

    private suspend fun lookup(reader: (suspend (String,String) -> TermuxJobEntity?)?,
                               task: String, step: String): TermuxJobEntity? = try {
        reader?.invoke(task,step)
    } catch (cancelled: CancellationException) { throw cancelled }
      catch (_: Exception) { null }

    private suspend fun persistRecoveryIfUnchanged(admitted: (PlannerEntity) -> Boolean, observed: PlannerEntity, result: PlannerEntity): PlannerEntity? {
        val next = result.honorStop(observed)
        if (!admitted(observed) || PlannerOwnership.active(observed.taskId)) return null
        val committed = plannerDao.commitDecision(observed,next) ?: return null
        if (committed.status == PlannerStatus.SUCCEEDED && SearchObligations.managed(committed) &&
            (plannerDao.searchSnapshot(committed) == null || !admitted(committed))) return null
        return committed
    }
}
