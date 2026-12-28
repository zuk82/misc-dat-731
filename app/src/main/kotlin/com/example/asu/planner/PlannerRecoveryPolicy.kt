package com.example.asu.planner

import com.example.asu.termux.TermuxJobEntity
import com.example.asu.termux.TermuxStatus
import org.json.JSONObject

/**
 * Pure state transitions for planner recovery after the app process stops.
 * Unknown external outcomes are never retried automatically.
 */
internal object PlannerRecoveryPolicy {

    fun recoverInterruptedTask(task: PlannerEntity, now: Long): PlannerEntity? {
        if (task.status != PlannerStatus.RUNNING) return null
        val steps = task.parseSteps().toMutableList()
        if (steps.isEmpty()) {
            val message = "Daftar langkah rencana kosong setelah proses aSu terhenti. Keadaan sebelumnya tidak dapat dipastikan; tidak ada aksi yang diulang."
            return task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                checkpoint = "Pemulihan dihentikan: data langkah kosong atau rusak.",
                errorSummary = message,
                updatedAt = now
            )
        }
        // (P2-2/P2-1) Rencana tersimpan yang TIDAK ter-decode PENUH (JSON rusak, entri
        // terpotong) tidak boleh dipulihkan menjadi READY dari prefiks valid sebagian:
        // normalisasi recovery men-serialize ulang langkah, sehingga akan memangkas
        // entri rusak dan memalsukan checkpoint. Gagal-tertutup: RESULT_UNKNOWN, tanpa
        // aksi apa pun diulang, dan data mentah dipertahankan.
        //
        // Yang diperiksa adalah KELENGKAPAN STRUKTURAL, bukan keabsahan graf: bentuk lama
        // yang masih dapat DISEMBUHKAN (mis. verifikasi menempel pada dependensi hantu)
        // tetap boleh dipulihkan ke READY lalu disanitasi saat eksekusi.
        if (task.parseStepsStructural() == null) {
            return task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                checkpoint = "Pemulihan dihentikan: struktur rencana tersimpan tidak valid; data mentah dipertahankan.",
                errorSummary = "Rencana rusak/terpotong setelah proses aSu terhenti. Tidak ada aksi yang diulang.",
                updatedAt = now
            )
        }
        val runningIndex = steps.indexOfFirst { it.status == PlannerStatus.RUNNING }

        if (runningIndex >= 0 && steps[runningIndex].dispatchStarted == false) {
            steps[runningIndex].status = PlannerStatus.PLANNED
            return task.copy(status = PlannerStatus.READY, stepsJson = PlannerEntity.serializeSteps(steps),
                currentStepIndex = runningIndex, checkpoint = "Terhenti sebelum eksekusi. Aman dilanjutkan.")
        }
        // A persisted RUNNING step may already have changed external state. Never replay it.
        if (runningIndex >= 0) {
            val interruptedStep = steps[runningIndex].copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                result = "Proses aSu terhenti saat langkah berjalan; hasil aksi tidak dapat dipastikan. Tidak diulang otomatis."
            )
            steps[runningIndex] = interruptedStep
            return task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = PlannerEntity.serializeSteps(steps),
                currentStepIndex = runningIndex,
                checkpoint = "Pemulihan setelah proses terhenti: langkah ${runningIndex + 1} berstatus RESULT_UNKNOWN",
                errorSummary = interruptedStep.result,
                updatedAt = now
            )
        }

        // executePlan persists the task-level RUNNING state before marking the next step RUNNING.
        // A crash in that small window leaves the next step PLANNED; it is safe to resume because
        // the action dispatch boundary is only crossed after the step-level RUNNING checkpoint.
        val nextIncompleteIndex = steps.indexOfFirst { it.status != PlannerStatus.SUCCEEDED }
        if (nextIncompleteIndex < 0) {
            // The last successful step may have been committed just before process death,
            // before the task-level SUCCEEDED checkpoint was written. Status alone is NOT
            // proof: for a task that requires playback proof, promote to SUCCEEDED only
            // when the canonical MediaSession evidence is still valid for the current
            // context; otherwise recover into RESULT_UNKNOWN so the task re-enters the
            // canonical validation/re-observation path without replaying any completed
            // non-idempotent action. Non-playback tasks keep their existing recovery.
            val projected = MediaPlaybackVerificationPolicy.recoveryProjectionForInterruptedTask(task)
            val projectedSteps = projected.parseSteps()
            val missingOutcomes = GoalCoveragePolicy.requiredOutcomes(task.userGoal) -
                GoalCoveragePolicy.provenOutcomes(task.userGoal, projectedSteps, task.taskId)
            val outcomeFailedClosed = missingOutcomes.isNotEmpty()
            val chainWantsContinue = stageChainWantsContinue(task.stageChainState)
            val verificationMissing = PlannerCompletionPolicy.needsVerification(projectedSteps,task.userGoal,task.taskId)
            val failedClosed = projected.status == PlannerStatus.RESULT_UNKNOWN ||
                outcomeFailedClosed || chainWantsContinue || verificationMissing
            val outcomeMessage = if (outcomeFailedClosed) {
                GoalCoveragePolicy.incompleteOutcomeMessage(task.userGoal, missingOutcomes, atStageLimit = false)
            } else ""
            val chainMessage = if (chainWantsContinue) {
                "Pemulihan: rantai tahap masih berlanjut; tahap persiapan bukan penyelesaian tujuan."
            } else ""
            val verificationMessage = if (verificationMissing) {
                "Pemulihan: tindakan yang mengubah keadaan belum memiliki pemeriksaan read-only akhir."
            } else ""
            return projected.copy(
                status = if (failedClosed) PlannerStatus.RESULT_UNKNOWN else PlannerStatus.SUCCEEDED,
                currentStepIndex = steps.size,
                checkpoint = when {
                    outcomeFailedClosed -> outcomeMessage
                    chainWantsContinue -> chainMessage
                    verificationMissing -> verificationMessage
                    failedClosed -> projected.checkpoint
                    else -> "Pemulihan: seluruh langkah berhasil dan tujuan terverifikasi."
                },
                errorSummary = when {
                    outcomeFailedClosed -> outcomeMessage
                    chainWantsContinue -> chainMessage
                    verificationMissing -> verificationMessage
                    failedClosed -> projected.errorSummary
                    else -> ""
                },
                updatedAt = now
            )
        }

        val nextStep = steps[nextIncompleteIndex]
        return when (nextStep.status) {
            PlannerStatus.PLANNED, "READY" -> task.copy(
                status = PlannerStatus.READY,
                currentStepIndex = nextIncompleteIndex,
                checkpoint = "Pemulihan: langkah ${nextIncompleteIndex + 1} belum mencapai dispatch dan aman dilanjutkan.",
                errorSummary = "",
                // Preserve the time of the interrupted checkpoint. Refreshing it here
                // could let an old pending UI step bypass the 10-minute resume boundary.
                updatedAt = task.updatedAt
            )

            PlannerStatus.RESULT_UNKNOWN -> task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                currentStepIndex = nextIncompleteIndex,
                checkpoint = "Pemulihan: langkah ${nextIncompleteIndex + 1} tetap RESULT_UNKNOWN; tidak diulang otomatis.",
                errorSummary = nextStep.result.ifBlank { task.errorSummary },
                updatedAt = now
            )

            else -> {
                // An unexpected non-pending state paired with task-level RUNNING is inconsistent.
                // Stop conservatively rather than guessing that the step is safe to execute again.
                val uncertainStep = nextStep.copy(
                    status = PlannerStatus.RESULT_UNKNOWN,
                    result = "Checkpoint langkah tidak konsisten setelah proses aSu terhenti. Keadaan eksternal perlu diperiksa; aksi tidak diulang otomatis."
                )
                steps[nextIncompleteIndex] = uncertainStep
                task.copy(
                    status = PlannerStatus.RESULT_UNKNOWN,
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    currentStepIndex = nextIncompleteIndex,
                    checkpoint = "Pemulihan: checkpoint langkah ${nextIncompleteIndex + 1} tidak konsisten; perlu INSPECT.",
                    errorSummary = uncertainStep.result,
                    updatedAt = now
                )
            }
        }
    }

    fun recoverWaitingResultTask(
        task: PlannerEntity,
        job: TermuxJobEntity?,
        now: Long
    ): PlannerEntity? {
        if (task.status != PlannerStatus.WAITING_RESULT) return null
        // (F-1) BATAS INTEGRITAS STRUKTURAL atas rencana tersimpan ASLI. Setiap cabang di
        // bawah MEN-SERIALISASI ULANG langkah, sehingga payload yang tidak ter-decode PENUH
        // (ekor rusak/terpotong, anggota tengah rusak, `dependencies` bertipe salah) TIDAK
        // boleh diproses: parsing permisif dapat diam-diam membuang entri/edge dan memalsukan
        // checkpoint. Gagal-tertutup: pertahankan data mentah apa adanya, jangan menuju READY,
        // jangan menyentuh langkah, jangan mengulang aksi.
        //
        // Yang diperiksa adalah KELENGKAPAN STRUKTURAL, bukan keabsahan graf: bentuk lama yang
        // masih dapat DISEMBUHKAN tetap boleh menuju READY lalu divalidasi ketat sebelum
        // dispatch oleh executePlanInternal (parseStepsStrict).
        val structuralSteps = task.parseStepsStructural()
            ?: return task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                checkpoint = "Pemulihan dihentikan: struktur rencana tersimpan tidak valid; data mentah dipertahankan.",
                errorSummary = "Rencana tersimpan rusak/terpotong saat hasil job Termux dipulihkan. Tidak ada aksi yang diulang.",
                updatedAt = now
            )
        val steps = structuralSteps.toMutableList()
        val index = steps.indexOfFirst { it.status == PlannerStatus.WAITING_RESULT }
        if (index < 0) return null
        val step = steps[index]
        // Only a coherent process receipt can feed the separate outcome policy.
        val receipt = job?.takeIf {
            it.token.isNotBlank() && it.jobId.isNotBlank() && it.updatedAt >= it.createdAt &&
                "ASU_CLEANUP_FAILED" !in it.stderr &&
                ((it.status == "SUCCEEDED" && it.exitCode == 0) ||
                    (it.status == "FAILED" && it.exitCode != null && it.exitCode != 0))
        }
        return when (receipt?.status) {
            TermuxStatus.SUCCEEDED.name -> {
                val completed = step.copy(
                    status = PlannerStatus.SUCCEEDED,
                    result = "Pekerjaan Termux selesai saat aSu tidak aktif (exit code ${receipt.exitCode})."
                )
                val actionAt = receipt.createdAt
                val observedAt = receipt.updatedAt
                val evidence = OutcomeEvidencePolicy.assess(
                    taskId = task.taskId,
                    goal = task.userGoal,
                    step = completed,
                    priorSteps = steps.take(index),
                    actionStartedAt = actionAt,
                    observedAt = observedAt
                )
                if (evidence != null && !evidence.valid) {
                    steps[index] = completed.copy(
                        status = PlannerStatus.RESULT_UNKNOWN,
                        result = "Pekerjaan Termux selesai, tetapi bukti hasil belum memadai: ${evidence.reason}",
                        outcomeEvidence = evidence.toJson().toString()
                    )
                    return task.copy(
                        status = PlannerStatus.RESULT_UNKNOWN,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Pemulihan: langkah ${index + 1} selesai di Termux tetapi outcome belum terbukti",
                        errorSummary = steps[index].result,
                        updatedAt = now
                    )
                }
                steps[index] = if (evidence != null) {
                    completed.copy(outcomeEvidence = evidence.toJson().toString())
                } else {
                    completed
                }
                task.copy(
                    status = PlannerStatus.READY,
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    currentStepIndex = index + 1,
                    checkpoint = "Pemulihan: langkah ${index + 1} berhasil lewat job Termux; siap dilanjutkan",
                    errorSummary = "",
                    // Keep the original interruption time so stale UI work in mixed plans
                    // cannot bypass the stricter 10-minute auto-resume policy.
                    updatedAt = task.updatedAt
                )
            }
            TermuxStatus.FAILED.name -> {
                steps[index] = step.copy(
                    status = PlannerStatus.FAILED,
                    result = "Pekerjaan Termux gagal: ${receipt.summary}"
                )
                task.copy(
                    status = PlannerStatus.FAILED,
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    currentStepIndex = index,
                    checkpoint = "Pemulihan: langkah ${index + 1} gagal di Termux",
                    errorSummary = steps[index].result,
                    updatedAt = now
                )
            }
            else -> {
                steps[index] = step.copy(
                    status = PlannerStatus.RESULT_UNKNOWN,
                    result = "Hasil pekerjaan Termux tidak dapat dipastikan setelah aSu terhenti. Tidak diulang otomatis."
                )
                task.copy(
                    status = PlannerStatus.RESULT_UNKNOWN,
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    currentStepIndex = index,
                    checkpoint = "Pemulihan: langkah ${index + 1} berstatus RESULT_UNKNOWN",
                    errorSummary = steps[index].result,
                    updatedAt = now
                )
            }
        }
    }

    private fun stageChainWantsContinue(raw: String): Boolean = try {
        raw.isNotBlank() && JSONObject(raw).optBoolean("wantsContinue", false)
    } catch (_: Exception) {
        false
    }
}