package com.example.asu.planner

import com.example.asu.ExecutionControl
import com.example.asu.core.SearchPublication

import com.example.asu.AsuApplication
import com.example.asu.core.AsuMode
import com.example.asu.monitor.InteractionSession
import com.example.asu.core.ModeAction
import com.example.asu.monitor.ModeGate
import com.example.asu.core.ModeGateDecision
import com.example.asu.monitor.ModeStore
import com.example.asu.core.PlannerAwarenessLease
import com.example.asu.core.PlannerAwarenessRegistry

import android.content.Context
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.core.ActionEvidence
import com.example.asu.executor.ToolRegistry
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.accessibility.MediaSessionPlaybackProbe
import com.example.asu.observe.ScreenGuard
import com.example.asu.observe.SystemUiQuickSettingsPolicy
import com.example.asu.observe.ScreenDigest
import com.example.asu.observe.MusicPlaybackEvidence
import com.example.asu.observe.MusicPlaybackBaselineStore
import com.example.asu.observe.MusicPlaybackTargetStore
import com.example.asu.executor.MusicPlayerTargetResolver
import com.example.asu.termux.TermuxJobEntity
import com.example.asu.llm.AiBrain
import com.example.asu.core.ActiveMemoryContext
import com.example.asu.core.DVerifiedExperienceRequest
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AttemptRequest
import com.example.asu.policy.AuthorizationGeneration
import com.example.asu.policy.TaskGrantStore
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.metrics.LocalMetrics
import com.example.asu.prefs.UserPrefs
import com.example.asu.verifier.VerifyTextResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import org.json.JSONObject
import com.example.asu.core.FailureSignal

/**
 * Hasil eksekusi sebuah rencana multi-langkah.
 */
data class PlanExecutionResult(
    val taskId: String,
    val status: String,
    val message: String,
    val completedSteps: Int,
    val totalSteps: Int,
    val lastStepResult: ActionResult? = null,
    /** True only when the original user goal, not merely the stage, is proven complete. */
    val goalVerified: Boolean = false,
    /** Semantic goal state; status alone is never sufficient for terminal success. */
    val goalState: GoalExecutionState = GoalExecutionState.fromStatus(status, goalVerified)
)

/** Snapshot event emitted after planner checkpoints for live execution monitoring. */
data class PlannerExecutionEvent(
    val taskId: String,
    val status: String,
    val currentStepIndex: Int,
    val completedSteps: Int,
    val totalSteps: Int,
    val checkpoint: String,
    val timestamp: Long = System.currentTimeMillis()
)

/** Builds a durable uncertainty checkpoint when cancellation happens after dispatch. */
internal object PlannerInterruptionCheckpoint {
    fun markActionUnknown(
        task: PlannerEntity,
        steps: MutableList<PlanStep>,
        index: Int,
        totalSteps: Int
    ): PlannerEntity {
        val step = steps[index]
        step.status = PlannerStatus.RESULT_UNKNOWN
        step.result = "Eksekusi dibatalkan; efek tindakan mungkin sudah terjadi. Verifikasi keadaan aktual sebelum mengulang."
        return task.copy(
            status = PlannerStatus.RESULT_UNKNOWN,
            stepsJson = PlannerEntity.serializeSteps(steps),
            currentStepIndex = index,
            checkpoint = "Langkah ${index + 1}/$totalSteps dibatalkan; hasil perlu diverifikasi",
            errorSummary = step.result,
            updatedAt = System.currentTimeMillis()
        )
    }
}

/**
 * Correlate one actual dispatch attempt with fresh Accessibility metadata. The lease is
 * observation-only: it cannot authorize, verify, or replay an external action.
 */
private suspend fun <T> withAwarenessAttempt(
    task: PlannerEntity,
    step: PlanStep,
    targetPackage: String,
    operationId: String,
    attemptId: String,
    block: suspend (PlannerAwarenessLease?) -> T
): T {
    val port = PlannerAwarenessRegistry.current
    val lease = try {
        port?.bindOperation(task.taskId, step.stepId, operationId, attemptId, targetPackage)
    } catch (_: RuntimeException) {
        null
    }
    return try {
        block(lease)
    } finally {
        lease?.let {
            try { port?.finishOperation(it) }
            catch (_: RuntimeException) { /* Observation failure must not mask action outcome. */ }
        }
    }
}

/**
 * Mesin Pelaksana Rencana Bertahap (Multi-Step Planner) aSu:
 * - Memecah tujuan kompleks menjadi urutan langkah terstruktur dengan dependensi eksplisit.
 * - Mengeksekusi langkah secara berurutan dan atomik melalui ActionExecutor.
 * - Menyimpan checkpoint di setiap transisi langkah ke database Room.
 * - Mendukung jeda persetujuan (WAITING_APPROVAL) dan kelanjutan tanpa pengulangan langkah sukses.
 * - Menangani status tidak pasti (RESULT_UNKNOWN / TIMED_OUT) tanpa eksekusi ulang buta.
 * - Menyimpan pengalaman tugas hanya melalui attestation Stage D (fail-closed sampai tersedia).
 */
class MultiStepPlanner(
    private val plannerDao: PlannerDao,
    private val memoryManager: ActiveMemoryContext? = null,
    private val actionExecutor: ActionExecutor = ActionExecutor.default,
    /** Test seam; production callbacks use the process-owned AsuApplication scope. */
    private val asyncCallbackScopeOverride: CoroutineScope? = null
) {
    // Satu planner instance mengeksekusi satu rencana pada satu waktu.
    private val queueExecutionMutex = Mutex()
    private val queueCoordinator by lazy {
        PlannerQueueCoordinator(
            plannerDao = plannerDao,
            queueExecutionMutex = queueExecutionMutex,
            validateTerminalSuccess = { task, context -> validateTerminalSuccess(task, context) },
            executePlanInternal = { task, context, progress, async, event, stop ->
                executeOwned(task, context, progress, async, event, stop, claimed = true)
            }
        )
    }
    private val asyncResultCoordinator by lazy {
        PlannerAsyncResultCoordinator(plannerDao) { context, task, step, result ->
            if (context == null) null
            else capturePostActionEvidence(context, task, step, result, task.updatedAt)
        }
    }
    private val taskRecoveryCoordinator by lazy {
        PlannerTaskRecoveryCoordinator(
            plannerDao = plannerDao,
            pruneOldHistory = { pruneOldHistory() }
        )
    }

    // Test-only seam: production dispatch always falls through to ActionExecutor.
    internal var actionDispatchOverride: ((String, String, Context, String, String, String, String, ((ActionResult) -> Unit)?) -> ActionResult)? = null
    internal var observationWaitOverride: (suspend (Long, Long) -> Unit)? = null
    internal var termuxProbeOverride: (suspend (Context, String, String, String) -> ActionResult?)? = null
    // Test-only seam. Production must keep this null until a genuinely authoritative
    // provider adapter exists; no production code assigns it.
    internal var persistenceReadOverride: (suspend (Context, PlannerEntity, PlanStep) -> ActionEvidence.PersistenceRead?)? = null

    private val termuxOutcomeObserver by lazy {
        TermuxOutcomeObserver(TermuxProbeRunner { context, command, taskId, probeStepId ->
            runTermuxProbe(context, command, taskId, probeStepId)
        })
    }



    /** Revoke every D attempt for a planner operation when the user stops or supersedes it. */
    private suspend fun revokePlannerDAttestations(context: Context, taskId: String, reason: String) {
        try {
            if (!AttestationAuthority.cancelWithProjectionBarrier(context, taskId, reason)) {
                Log.e(TAG, "PLANNER_D_ATTESTATION_REVOCATION_UNCONFIRMED")
            }
        } catch (error: Exception) {
            // Planner cancellation still wins in Room. A failed D revoke is logged and
            // must never be interpreted as evidence or permission to publish memory.
            Log.e(TAG, "PLANNER_D_ATTESTATION_REVOCATION_UNCONFIRMED", error)
        }
    }

    private fun stopRequested(check: (() -> Boolean)?): Boolean = try {
        check?.invoke() == true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w(TAG, "Stop-signal observer failed; continuing the current plan safely", error)
        false
    }

    private suspend fun runTermuxProbe(
        context: Context,
        command: String,
        taskId: String,
        probeStepId: String
    ): ActionResult? {
        termuxProbeOverride?.let { return it(context, command, taskId, probeStepId) }
        val deferred = CompletableDeferred<ActionResult>()
        val initial = try {
            withContext(Dispatchers.IO) {
                actionExecutor.executeRunTermux(context, command, "", taskId, probeStepId) { result ->
                    deferred.complete(result)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Termux independent probe dispatch failed", error)
            return null
        }
        return when (initial.status) {
            ActionStatus.SUCCEEDED, ActionStatus.FAILED, ActionStatus.REJECTED,
            ActionStatus.NEED_APPROVAL, ActionStatus.DISPATCH_FAILED,
            ActionStatus.TIMED_OUT, ActionStatus.RESULT_UNKNOWN -> initial
            else -> withTimeoutOrNull(20_000L) { deferred.await() }
        }
    }

    private suspend fun capturePreTermuxObservation(
        context: Context,
        task: PlannerEntity,
        step: PlanStep
    ) {
        val plan = TermuxOutcomeObservationPolicy.planFor(task.userGoal, step)
        step.preOutcomeObservation = if (plan == null) {
            ""
        } else {
            TermuxProbeSnapshotJson.encode(
                termuxOutcomeObserver.capture(context, plan, task.taskId, step.stepId, "before")
            )
        }
    }

    private suspend fun capturePostActionEvidence(
        context: Context,
        task: PlannerEntity,
        step: PlanStep,
        result: ActionResult,
        actionStartedAt: Long
    ): ActionEvidence? {
        if (ToolRegistry.isTermuxBacked(step.action)) {
            val plan = TermuxOutcomeObservationPolicy.planFor(task.userGoal, step) ?: return null
            val before = TermuxProbeSnapshotJson.decode(step.preOutcomeObservation)
            val after = termuxOutcomeObserver.capture(context, plan, task.taskId, step.stepId, "after")
            return ActionEvidence.TermuxTargetState(
                taskId = task.taskId,
                stepId = step.stepId,
                targetIdentity = plan.targetIdentity,
                probeKind = plan.kind.name,
                before = before,
                after = after,
                actionAt = actionStartedAt,
                observedAt = after?.observedAt ?: 0L
            )
        }
        if (GoalCoveragePolicy.requiresDataChangeEvidence(task.userGoal, step)) {
            return persistenceReadOverride?.invoke(context, task, step)
        }
        return result.evidence
    }

    /** Persist uncertainty whenever cancellation interrupts a dispatched external attempt. */
    private suspend fun persistInterruptedAction(
        context: Context,
        task: PlannerEntity,
        steps: MutableList<PlanStep>,
        index: Int,
        totalSteps: Int
    ) {
        val interruptedTask = PlannerInterruptionCheckpoint.markActionUnknown(task, steps, index, totalSteps)
        withContext(NonCancellable + Dispatchers.IO) {
            persistPlannerTask(context, task, interruptedTask)
        }
    }

    /** Parser rencana dipisahkan agar validasi graph dapat diuji tanpa state planner. */
    fun isPlanJson(response: String): Boolean = PlannerPlanParser.isPlanJson(response)

    fun parsePlan(jsonString: String, goalOverride: String? = null, context: Context? = null): PlannerEntity? {
        val raw = PlannerPlanParser.parsePlan(jsonString) ?: return null
        val parsed = if (context == null) raw else raw.copy(taskId =
            com.example.asu.ExecutionControl.newTaskId(context, raw.taskId) ?: return null)
        val withGoal = if (goalOverride.isNullOrBlank()) parsed else parsed.copy(userGoal = com.example.asu.policy.Redactor.redact(goalOverride))
        return MediaPlaybackVerificationPolicy.ensureFinalObservation(withGoal)
    }

    internal fun orderStepsByDependencies(steps: List<PlanStep>): List<PlanStep> =
        PlannerPlanParser.orderStepsByDependencies(steps)

    /**
     * Menyimpan dan mengeksekusi rencana secara berurutan.
     */
    suspend fun executePlan(
        task: PlannerEntity,
        context: Context,
        onStepProgress: ((step: PlanStep, current: Int, total: Int) -> Unit)? = null,
        onAsyncResult: ((ActionResult) -> Unit)? = null,
        onExecutionEvent: ((PlannerExecutionEvent) -> Unit)? = null,
        shouldStopBeforeNextStep: (() -> Boolean)? = null
    ): PlanExecutionResult = withContext(ExecutionControl.element(context)) {
        queueExecutionMutex.withLock {
            executeOwned(task, context, onStepProgress, onAsyncResult, onExecutionEvent, shouldStopBeforeNextStep, allowInsert = true)
        }
    }

    private class LostCheckpoint : RuntimeException()

    /** Queue and direct calls meet here. Only the queue can supply a preclaimed row. */
    private fun ownerBlocked(task: PlannerEntity) = PlanExecutionResult(task.taskId, PlannerStatus.BLOCKED,
        "Tugas ditahan. Periksa profil pemilik dan checkpoint.", 0, task.parseSteps().size)

    private suspend fun executeOwned(
        task: PlannerEntity, context: Context,
        progress: ((PlanStep, Int, Int) -> Unit)?, async: ((ActionResult) -> Unit)?,
        event: ((PlannerExecutionEvent) -> Unit)?, stop: (() -> Boolean)?,
        claimed: Boolean = false, allowInsert: Boolean = false
    ): PlanExecutionResult {
        suspend fun latest() = resultFromPersistedState(task.taskId, "Checkpoint berubah. Periksa status tugas.", null)
        val session = if (task.stageChainState.isNotBlank()) UserPrefs(context).recoveryScope() ?: return ownerBlocked(task) else null
        if (!com.example.asu.chat.ManagedPlan.admitted(context, task)) return ownerBlocked(task)
        PlannerOwnership.enter(task.taskId)
        try {
            val stored = plannerDao.getTask(task.taskId)
            if (stored != null && stored != task) return latest()
            if (stored == null && !allowInsert) return latest()
            if (task.status == PlannerStatus.SUCCEEDED || task.status == PlannerStatus.CANCELLED ||
                task.status == PlannerStatus.WAITING_RESULT || (!claimed && task.status == PlannerStatus.RUNNING)
            ) return latest()
            val steps = task.parseStepsStructural()
            if (steps?.any { it.stopAfterResult || it.status == PlannerStatus.RUNNING ||
                    it.status == PlannerStatus.WAITING_RESULT } == true) {
                if (claimed || task.status == PlannerStatus.READY || task.status == PlannerStatus.PLANNED) {
                    val uncertain = task.copy(status = PlannerStatus.RESULT_UNKNOWN,
                        checkpoint = "Langkah belum dipastikan. Periksa hasil tanpa mengulang tindakan.")
                    if (stored != null) plannerDao.compareAndSet(task, uncertain)
                }
                return latest()
            }
            val owned = if (claimed) task else task.copy(status = PlannerStatus.RUNNING,
                updatedAt = System.currentTimeMillis())
            if (stored == null) {
                if (plannerDao.insertTaskIfAbsent(owned) < 0L) return latest()
            } else if (!claimed && plannerDao.updateTaskIfActive(task, owned) != 1) return latest()
            return withContext(com.example.asu.ExecutionControl.element(context)) {
                executePlanInternal(owned, context, progress, async, event, stop, session)
            }
        } catch (_: LostCheckpoint) {
            return latest()
        } finally {
            PlannerOwnership.leave(task.taskId)
        }
    }

    private suspend fun executePlanInternal(
        task: PlannerEntity,
        context: Context,
        onStepProgress: ((step: PlanStep, current: Int, total: Int) -> Unit)?,
        onAsyncResult: ((ActionResult) -> Unit)?,
        onExecutionEvent: ((PlannerExecutionEvent) -> Unit)?,
        shouldStopBeforeNextStep: (() -> Boolean)?,
        session: com.example.asu.prefs.ChatHistoryScope?
    ): PlanExecutionResult = withContext(Dispatchers.Default) {
        val admission = ExecutionControl.ticket(context)
        fun stale() = !ExecutionControl.valid(context, admission) ||
            session != null && UserPrefs(context).recoveryScope() != session
        var observed = task
        suspend fun checkpoint(next: PlannerEntity) {
            persistPlannerTask(context, observed, next)
            observed = next
        }
        suspend fun verifyOwner() {
            if (stale() || plannerDao.getTask(observed.taskId) != observed || !com.example.asu.chat.ManagedPlan.admitted(context, observed)) throw LostCheckpoint()
        }
        verifyOwner()
        // Kegagalan callback UI/observer tidak boleh menghentikan eksekusi.
        val onStepProgress = isolateObserver(onStepProgress)
        val onAsyncResult = isolateObserver(onAsyncResult)
        val onExecutionEvent = isolateObserver(onExecutionEvent)
        // (P2-2 / T-1) BATAS VALIDASI STRUKTURAL atas RENCANA TERSIMPAN ASLI. Payload
        // stepsJson ASLI wajib ter-decode PENUH sebelum transformasi apa pun (penyisipan
        // verifikasi MediaSession, rekonsiliasi bukti basi, normalisasi) yang dapat
        // membuang atau mengubah isinya. Parsing permisif TIDAK BOLEH menjadi dasar
        // keputusan validitas: rencana rusak/terpotong gagal-tertutup TANPA mengeksekusi
        // prefiks valid dan TANPA menulis ulang stepsJson asli (mis. memangkas entri rusak).
        //
        // Yang diperiksa di sini adalah KELENGKAPAN STRUKTURAL (semua entri ter-decode),
        // bukan keabsahan graf dependensi: bentuk lama yang masih DAPAT DISEMBUHKAN
        // (mis. verifikasi menempel pada dependensi hantu) harus melewati batas ini agar
        // penyembuhan dapat berjalan, lalu diblokir/gagal-tertutup. Keabsahan graf penuh
        // ditegakkan SETELAH penyembuhan dan SEBELUM dispatch (lihat di bawah).
        val originalStructuralSteps = task.parseStepsStructural()
        if (originalStructuralSteps == null) {
            return@withContext failClosedOnInvalidStoredPlan(task, context)
        }
        // Gerbang verifikasi pemutaran bersifat idempoten dan hanya relevan untuk
        // rencana yang menuntut bukti. Keputusan "menuntut bukti" diambil dari langkah
        // ASLI yang sudah tervalidasi struktural, bukan dari parsing permisif.
        val originalRequiresPlaybackProof =
            MediaPlaybackVerificationPolicy.requiresPlaybackProof(task.userGoal, originalStructuralSteps)
        val gatedTask = if (originalRequiresPlaybackProof) {
            MediaPlaybackVerificationPolicy.ensureFinalObservation(task)
                .let { reconcileStaleMusicVerification(it, context) }
        } else {
            task
        }
        // Validasi graf KETAT sebelum dispatch: menjamin rencana final (setelah
        // penyembuhan) memiliki graf dependensi yang sah. Bila penyembuhan tidak dapat
        // menghasilkan graf sah (mis. dependensi hantu yang tidak tersentuh verifikasi),
        // rencana gagal-tertutup tanpa mengeksekusi apa pun.
        val validatedSteps = gatedTask.parseStepsStrict()
        if (validatedSteps == null) {
            return@withContext failClosedOnInvalidStoredPlan(task, context)
        }

        val currentMode = try { ModeStore(context).get() } catch (_: Exception) { AsuMode.OFF }
        val interactionSession = try { InteractionSession(context) } catch (_: Exception) { null }
        val plannerGate = try {
            ModeGate.authorize(currentMode, ModeAction.PLANNER, interactionSession, ModeGate.isScreenInteractive(context))
        } catch (_: Exception) {
            if (currentMode == AsuMode.MONITOR) ModeGateDecision.SESSION_REQUIRED else ModeGateDecision.MODE_OFF
        }
        if (plannerGate != ModeGateDecision.ALLOW) {
            val pauseForMonitor = currentMode == AsuMode.MONITOR &&
                (plannerGate == ModeGateDecision.SESSION_REQUIRED || plannerGate == ModeGateDecision.SCREEN_REQUIRED)
            val haltedStatus = if (pauseForMonitor) PlannerStatus.WAITING_APPROVAL else PlannerStatus.BLOCKED
            val message = if (plannerGate == ModeGateDecision.SCREEN_REQUIRED) {
                ModeGate.message(plannerGate)
            } else if (pauseForMonitor) {
                "Sesi MONITOR berakhir sebelum rencana dilanjutkan. Panggil aSu lagi untuk melanjutkan."
            } else ModeGate.message(plannerGate)
            val halted = gatedTask.copy(
                status = haltedStatus,
                checkpoint = message,
                errorSummary = message,
                updatedAt = System.currentTimeMillis()
            )
            checkpoint(halted)
            return@withContext PlanExecutionResult(
                taskId = halted.taskId,
                status = haltedStatus,
                message = message,
                completedSteps = validatedSteps.count { it.status == PlannerStatus.SUCCEEDED },
                totalSteps = validatedSteps.size
            )
        }

        // TASK 3 (audit): plan yang meminta pemutaran musik tetapi tidak dapat memuat
        // langkah verifikasi MediaSession (mis. sudah menyentuh MAX_PLAN_STEPS) tidak
        // boleh dieksekusi. Verifikasi tidak boleh dilewati diam-diam; plan diblokir
        // sebelum langkah dependen berjalan, dan diblokir juga saat resume/replan.
        if (originalRequiresPlaybackProof &&
            !MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(validatedSteps)
        ) {
            val gateMessage = "Rencana meminta pemutaran musik, tetapi langkah verifikasi MediaSession tidak dapat dijamin " +
                "dalam batas " + PlannerPlanParser.MAX_PLAN_STEPS + " langkah. Rencana diblokir sebelum langkah bergantung " +
                "dijalankan agar verifikasi tidak dilewati; aSu tidak mengklaim sukses tanpa bukti."
            val blockedTask = gatedTask.copy(
                status = PlannerStatus.BLOCKED,
                checkpoint = gateMessage,
                errorSummary = gateMessage,
                updatedAt = System.currentTimeMillis()
            )
            checkpoint(blockedTask)
            return@withContext PlanExecutionResult(
                taskId = blockedTask.taskId,
                status = PlannerStatus.BLOCKED,
                message = gateMessage,
                completedSteps = 0,
                totalSteps = validatedSteps.size
            )
        }

        var currentTask = SearchObligations.pin(gatedTask,session).copy(
            status = PlannerStatus.RUNNING,
            updatedAt = System.currentTimeMillis()
        )
        checkpoint(currentTask)
        onExecutionEvent?.invoke(PlannerExecutionEvent(
            taskId = currentTask.taskId, status = currentTask.status, currentStepIndex = currentTask.currentStepIndex,
            completedSteps = 0, totalSteps = currentTask.parseSteps().size, checkpoint = currentTask.checkpoint
        ))

        val aiBrain = AiBrain(UserPrefs(context))

        val steps = validatedSteps.toMutableList()
        val totalSteps = steps.size
        var completedCount = 0
        var lastResult: ActionResult? = null

        // Pemutar yang DIMINTA pengguna secara eksplisit (mis. "di Spotify"). Bila ada,
        // baseline dan verifikasi final terikat pada pemutar ini, sehingga pemutar lain
        // yang kebetulan terbuka TIDAK PERNAH memuaskan permintaan.
        val requestedPlayerPackage = MusicPlayerTargetResolver.resolveMentionedPlayer(currentTask.userGoal)

        // Record the MediaSession state before any music step runs. The final
        // verification step compares against it, so a song that was already
        // playing cannot be mistaken for the result of this plan. Baseline dan
        // observasi pasca-aksi memakai package pemutar TARGET yang sama, sehingga
        // sesi aplikasi lain tidak pernah menggantikan pemutar target.
        if (MediaPlaybackVerificationPolicy.requiresPlaybackProofFor(currentTask)) {
            val baselinePackage = requestedPlayerPackage
                ?: MusicPlaybackTargetStore.get(currentTask.taskId)
                ?: MusicPlayerTargetResolver.resolve(
                    MusicPlaybackIntent.resolveUniquePlayerTarget(currentTask.parseSteps()) ?: "",
                    context
                )
            val baselineState = try {
                MediaSessionPlaybackProbe.current(context, baselinePackage)
            } catch (error: Exception) {
                Log.w(TAG, "MUSIC_BASELINE_CHECK_FAILED", error)
                MusicPlaybackEvidence.PlaybackState.Unavailable
            }
            MusicPlaybackBaselineStore.record(
                currentTask.taskId,
                MusicPlaybackBaselineStore.Baseline(
                    state = baselineState,
                    expectedTitle = MusicPlaybackEvidence.extractExpectedTitle(currentTask.userGoal),
                    expectedPackage = baselinePackage
                )
            )
        }

        suspend fun stopAtSafeBoundary(
            index: Int,
            step: PlanStep,
            notifyProgress: Boolean
        ): PlanExecutionResult {
            val preserveUncertain = step.status == PlannerStatus.RESULT_UNKNOWN ||
                step.status == PlannerStatus.WAITING_RESULT ||
                step.status == PlannerStatus.WAITING_APPROVAL
            if (!preserveUncertain) {
                step.status = PlannerStatus.CANCELLED
                step.result = "Belum dijalankan karena pengguna memulai tujuan baru."
            }
            val stoppedStatus = when (step.status) {
                PlannerStatus.RESULT_UNKNOWN -> PlannerStatus.RESULT_UNKNOWN
                PlannerStatus.WAITING_RESULT -> PlannerStatus.WAITING_RESULT
                PlannerStatus.WAITING_APPROVAL -> PlannerStatus.WAITING_APPROVAL
                else -> PlannerStatus.CANCELLED
            }
            val stopMessage = if (preserveUncertain) {
                "Rencana dijeda untuk tujuan baru; hasil langkah ini tetap perlu ditinjau."
            } else {
                "Rencana dihentikan pada batas aman sebelum langkah berikutnya karena ada tujuan baru."
            }
            currentTask = currentTask.copy(
                status = stoppedStatus,
                stepsJson = PlannerEntity.serializeSteps(steps),
                currentStepIndex = index,
                checkpoint = stopMessage,
                errorSummary = if (preserveUncertain) step.result else "",
                updatedAt = System.currentTimeMillis()
            )
            checkpoint(currentTask)
            // The durable Room task state is the cross-restart stop fence. D then revokes
            // its attempt/attestation rows; the E1 writer also checks this Room state atomically.
            revokePlannerDAttestations(context, currentTask.taskId, "planner stopped at safe boundary")
            if (notifyProgress) onStepProgress?.invoke(step, index + 1, totalSteps)
            onExecutionEvent?.invoke(PlannerExecutionEvent(
                taskId = currentTask.taskId,
                status = currentTask.status,
                currentStepIndex = index,
                completedSteps = completedCount,
                totalSteps = totalSteps,
                checkpoint = currentTask.checkpoint
            ))
            return PlanExecutionResult(
                taskId = currentTask.taskId,
                status = stoppedStatus,
                message = stopMessage,
                completedSteps = completedCount,
                totalSteps = totalSteps
            )
        }

        for (index in steps.indices) {
            val step = steps[index]

            // Jika langkah sudah sukses sebelumnya (misal saat resume), lewati
            if (step.status == PlannerStatus.SUCCEEDED) {
                completedCount++
                continue
            }

            // Jika langkah sudah ditandai gagal atau dibatalkan sebelumnya, lewati eksekusinya
            if (step.status == PlannerStatus.FAILED || step.status == PlannerStatus.CANCELLED) {
                continue
            }

            // Langkah yang diisolasi sebagai BLOCKED (mis. konsumen pemutaran yang tidak
            // dapat digerbang tanpa membentuk siklus) TIDAK boleh dijalankan ulang, bahkan
            // ketika resume/replan menormalkan ulang statusnya menjadi PLANNED. Gerbang
            // yang gagal-tertutup harus tetap tertutup.
            if (step.status == PlannerStatus.BLOCKED) {
                continue
            }

            // A superseding request never interrupts an action already in flight.
            // It is observed only after the previous step checkpoint has been persisted.
            if (stopRequested(shouldStopBeforeNextStep)) {
                return@withContext stopAtSafeBoundary(index, step, notifyProgress = true)
            }

            // A user cancellation persisted while the previous action was in flight
            // wins over this scheduler. Do not write another checkpoint over it.
            if (plannerDao.getTask(currentTask.taskId)?.status == PlannerStatus.CANCELLED) {
                revokePlannerDAttestations(context, currentTask.taskId, "user cancellation observed in Room")
                return@withContext PlanExecutionResult(
                    taskId = currentTask.taskId,
                    status = PlannerStatus.CANCELLED,
                    message = "Tugas dibatalkan oleh pengguna; langkah berikutnya tidak dijalankan.",
                    completedSteps = completedCount,
                    totalSteps = totalSteps
                )
            }

            // Langkah berstatus tidak pasti TIDAK boleh dijalankan ulang secara buta.
            // aSu memeriksa dulu keadaan nyata; hanya aksi idempotent yang boleh diulang.
            if (step.status == PlannerStatus.RESULT_UNKNOWN) {
                val resolution = resolveUncertainStep(step, currentTask.userGoal)
                if (resolution == UncertainResolution.VERIFIED) {
                    step.status = PlannerStatus.SUCCEEDED
                    step.result = RecoveryTextPolicy.recoveredMessage()
                    completedCount++
                    currentTask = currentTask.copy(
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index + 1,
                        checkpoint = "Langkah ${index + 1}/$totalSteps dipulihkan lewat verifikasi",
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    continue
                }
                if (resolution == UncertainResolution.STILL_UNKNOWN) {
                    val unknownMsg = "Langkah ${index + 1} masih tidak pasti dan tidak aman diulang otomatis; butuh pemeriksaan hasil."
                    currentTask = currentTask.copy(
                        status = PlannerStatus.RESULT_UNKNOWN,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Langkah ${index + 1}/$totalSteps tidak pasti; tidak diulang otomatis",
                        errorSummary = unknownMsg,
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    return@withContext PlanExecutionResult(
                        taskId = currentTask.taskId,
                        status = PlannerStatus.RESULT_UNKNOWN,
                        message = unknownMsg,
                        completedSteps = completedCount,
                        totalSteps = totalSteps
                    )
                }
                // SAFE_TO_RETRY: aksi idempotent, lanjut dieksekusi ulang.
            }

            // Periksa dependensi: semua langkah dependensi harus sudah SUCCEEDED
            val unfulfilledDeps = step.dependencies.filter { depId ->
                val depStep = steps.firstOrNull { it.stepId == depId }
                depStep == null || depStep.status != PlannerStatus.SUCCEEDED
            }

            if (unfulfilledDeps.isNotEmpty()) {
                // Verifikasi musik yang TIDAK PASTI tidak boleh menghentikan aksi mandiri
                // yang tidak bergantung padanya (mis. rana kamera). Langkah yang benar-benar
                // bergantung pada bukti itu dilewati (tidak dieksekusi) dan rencana tetap
                // berakhir tidak pasti lewat pemeriksaan kelengkapan di akhir loop.
                if (blockedOnlyByUncertainMusicVerification(step, steps)) {
                    continue
                }
                // Verifikasi musik yang GAGAL/DIBATALKAN: langkah yang benar-benar
                // bergantung padanya DIBLOKIR (fail-closed, tidak dieksekusi), tetapi ini
                // BUKAN penghentian seluruh scheduler. Cabang independen sesudahnya harus
                // tetap dijalankan, sehingga aSu tidak berhenti hanya karena satu subgoal
                // gagal. Status akhir tetap gagal-tertutup lewat pemeriksaan di akhir loop.
                if (blockedOnlyByMusicVerificationFailure(step, steps)) {
                    val branchMsg = "Langkah ${step.stepId} diblokir: verifikasi musik tidak berhasil (${unfulfilledDeps.joinToString()})"
                    step.status = PlannerStatus.BLOCKED
                    step.result = branchMsg
                    currentTask = currentTask.copy(
                        status = PlannerStatus.BLOCKED,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Langkah ${index + 1} diblokir oleh verifikasi musik yang gagal; cabang mandiri tetap dijalankan",
                        errorSummary = branchMsg,
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    continue
                }
                val errorMsg = "Langkah ${step.stepId} diblokir: dependensi belum terpenuhi (${unfulfilledDeps.joinToString()})"
                step.status = PlannerStatus.BLOCKED
                step.result = errorMsg
                currentTask = currentTask.copy(
                    status = PlannerStatus.BLOCKED,
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    currentStepIndex = index,
                    checkpoint = "Terhenti pada langkah ${index + 1}: Dependensi tidak terpenuhi",
                    errorSummary = errorMsg,
                    updatedAt = System.currentTimeMillis()
                )
                checkpoint(currentTask)
                return@withContext PlanExecutionResult(
                    taskId = currentTask.taskId,
                    status = PlannerStatus.BLOCKED,
                    message = errorMsg,
                    completedSteps = completedCount,
                    totalSteps = totalSteps
                )
            }

            // Deterministic app-intent guard: generic music tasks must not open
            // an unrelated app invented by the model (e.g. a video client). Scoped to
            // the SEMANTIC ROLE of this step's own application segment so a compound
            // plan's WhatsApp/camera/settings step is never hijacked to "music" just
            // because the whole goal mentions "lagu".
            val resolvedAppTarget = PlannerAppIntentPolicy.resolveTarget(
                currentTask.userGoal, step, steps, index
            )
            if (resolvedAppTarget != step.target) {
                val rejectedTarget = step.target
                step.target = resolvedAppTarget
                step.description = "Buka aplikasi musik pilihan/default"
                step.result = "AI mengusulkan aplikasi '$rejectedTarget' yang tidak disebut pengguna; target dialihkan ke resolver aplikasi musik."
            }

            // Re-evaluate the resolved target before even a pre-action probe. No model
            // can supply a failure signal or clear the parent's checkpoint.
            val safety = RecoveryPolicy.history(currentTask)
            val search = SearchObligations.current(currentTask)
            fun eligible():Boolean {
                if (search!=null && !safety.pending) {
                    if (step.action==ToolRegistry.WEB_SEARCH)
                        return SearchObligations.permits(currentTask,search,safety,step)
                    if (step.action!=ToolRegistry.OBSERVE_SCREEN) return false
                }
                if (currentTask.stageChainState.isNotBlank() && SearchObligations.ambiguous(currentTask.userGoal)) return false
                return RecoveryPolicy.permits(context,currentTask.userGoal,safety,step,steps)
            }
            if (!eligible()) {
                step.status = PlannerStatus.BLOCKED
                step.result = if (SearchObligations.ambiguous(currentTask.userGoal))
                    "Mohon perjelas kueri wajib, pilihan alternatif dan urutan pencarian."
                else search?.report() ?: "Metode ditahan. Perlu bukti atau prasyarat baru."
                if (step.action in setOf(ToolRegistry.WEB_SEARCH,ToolRegistry.WEB_OPEN) &&
                    com.example.asu.llm.PayloadScope.of(currentTask.userGoal).local)
                    step.failureSignal = FailureSignal.EXPORT_DENIED
                val held = currentTask.copy(status=step.status,checkpoint=step.result,
                    stepsJson=PlannerEntity.serializeSteps(steps))
                checkpoint(held)
                return@withContext resultFromPersistedState(task.taskId,held.checkpoint,null)
            }
            // Capture an independent target state before dispatch so no-op actions
            // cannot be confused with a real deletion/write/commit.
            if (ToolRegistry.isTermuxBacked(step.action)) {
                capturePreTermuxObservation(context, currentTask, step)
            }

            // Tandai langkah RUNNING dan perbarui checkpoint Room
            step.status = PlannerStatus.RUNNING
            step.dispatchStarted = false
            currentTask = currentTask.copy(
                status = PlannerStatus.RUNNING,
                stepsJson = PlannerEntity.serializeSteps(steps),
                currentStepIndex = index,
                checkpoint = "Menjalankan langkah ${index + 1}/$totalSteps: ${step.description.ifBlank { step.action }}",
                updatedAt = System.currentTimeMillis()
            )
            checkpoint(currentTask)
            onExecutionEvent?.invoke(PlannerExecutionEvent(
                taskId = currentTask.taskId, status = currentTask.status, currentStepIndex = index,
                completedSteps = completedCount, totalSteps = totalSteps, checkpoint = currentTask.checkpoint
            ))

            onStepProgress?.invoke(step, index + 1, totalSteps)
            // The observer may have paused or switched sessions. No effect was sent:
            // restore the resumable step instead of stranding a RUNNING checkpoint.
            if (stale() || !com.example.asu.ExecutionControl.allowedTask(context, task.taskId)) {
                step.status = PlannerStatus.PLANNED
                val held = currentTask.copy(status = PlannerStatus.PLANNED,
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    checkpoint = "Ditahan sebelum pengiriman. Periksa sesi dan izin di Aktivitas.")
                checkpoint(held)
                return@withContext resultFromPersistedState(task.taskId, held.checkpoint, null)
            }
            // Re-check after observers/UI callbacks, immediately before the external action boundary.
            if (stopRequested(shouldStopBeforeNextStep)) {
                return@withContext stopAtSafeBoundary(index, step, notifyProgress = false)
            }

            val finalTarget = step.target
            val finalAction = step.action
            val actionStartedAt = System.currentTimeMillis()

            // Pengamatan layar sebelum aksi UI: berhenti bila layar jelas terhalang (dialog izin/sistem, terkunci).
            val screenBlock = if (finalAction in UI_GUARDED_ACTIONS) guardScreen(finalAction, finalTarget, context, currentTask.userGoal) else null
            // Simpan kondisi layar sebelum klik agar penerimaan ACTION_CLICK tidak
            // disamakan dengan keberhasilan navigasi. Snapshot baru akan dibandingkan
            // setelah aksi; tanpa bukti transisi, langkah menjadi RESULT_UNKNOWN.
            val preActionDigest = if (finalAction == ToolRegistry.CLICK_TEXT || finalAction == ToolRegistry.TAP_AT) {
                try { actionExecutor.observeScreen() } catch (_: Exception) { null }
            } else null
            if (step.stepId == "article-publication") {
                val publication = PublicationIntent.parse(currentTask.userGoal)
                if (publication == null || preActionDigest == null || step.verifyPackage != preActionDigest.packageName ||
                    !publication.matches(preActionDigest) || step.verifyText != publication.expected ||
                    step.target != "Terbitkan" || step.action != ToolRegistry.CLICK_TEXT) {
                    step.status = PlannerStatus.BLOCKED
                    step.result = "Draf atau aplikasi berubah. Tinjau ulang sebelum menerbitkan."
                    val held = currentTask.copy(status = step.status, checkpoint = step.result,
                        stepsJson = PlannerEntity.serializeSteps(steps))
                    checkpoint(held)
                    return@withContext resultFromPersistedState(task.taskId, held.checkpoint, null)
                }
            }
            // Keep the exact foreground element geometry used to ground a coordinate tap.
            val preActionSnapshot = if (finalAction == ToolRegistry.TAP_AT) ScreenObservationStore.latest() else null
            val recordUncertainCoordinateTapBounds: () -> Unit = {
                if (finalAction == ToolRegistry.TAP_AT) {
                    val coordinates = Regex("""^\s*(\d{1,5})\s*,\s*(\d{1,5})\s*$""").matchEntire(finalTarget)
                    val x = coordinates?.groupValues?.getOrNull(1)?.toIntOrNull()
                    val y = coordinates?.groupValues?.getOrNull(2)?.toIntOrNull()
                    if (x != null && y != null) {
                        val recorded = ScreenObservationStore.markUncertainCoordinateTap(
                            snapshot = preActionSnapshot, foregroundPackage = preActionDigest?.packageName.orEmpty(),
                            x = x, y = y, taskId = currentTask.taskId
                        )
                        if (!recorded) Log.w(TAG, "UNCERTAIN_COORDINATE_TAP_BOUNDS_NOT_RECORDED taskId=${currentTask.taskId}")
                    }
                }
            }
            if (MessageContinuation.required(currentTask.userGoal, step, preActionDigest) &&
                !MessageContinuation.matches(currentTask, context, preActionDigest)) {
                // No action occurred. Preserve successful preparation and allow a
                // deliberate retry after a fresh, unambiguous observation.
                val message = "Aplikasi, penerima, atau draf belum dapat dipastikan. Pesan belum dikirim."
                step.status = PlannerStatus.RESULT_UNKNOWN
                step.result = message
                currentTask = currentTask.copy(status = PlannerStatus.RESULT_UNKNOWN,
                    stepsJson = PlannerEntity.serializeSteps(steps), checkpoint = message, errorSummary = message)
                checkpoint(currentTask)
                return@withContext resultFromPersistedState(currentTask.taskId, message, null)
            }
            val observationOperation = java.util.UUID.randomUUID()
            val observationToken = if (screenBlock == null && needsScreenObservation(finalAction)) {
                ScreenObservationStore.requestFor(currentTask.taskId, step.stepId, observationOperation, 1)
            } else null
            var postActionLinesForEvidence: List<String>? = null
            // Commit a fence before calling an external executor. A stop before this
            // write wins the CAS. After it, cancellation must retain the pending result.
            if (screenBlock == null) {
                // Baseline pra-aksi untuk langkah ber-post-condition: hanya perubahan
                // nyata dari kondisi ini yang boleh merekonsiliasi hasil setelah restart.
                if (step.verifyText.isNotBlank() && step.preScreenText.isBlank()) {
                    step.preScreenText = try {
                        actionExecutor.observeScreen()?.lines?.joinToString("\n").orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                }
                if (memoryManager != null && GoalCoveragePolicy.outcomesAchievedBy(currentTask.userGoal, step).isNotEmpty() &&
                    step.dAttestationAttemptId.isBlank()
                ) {
                    val scope = try { UserPrefs(context).currentChatHistoryScope() } catch (_: Exception) { null }
                    val targetPackage = preActionDigest?.packageName?.takeIf { it.isNotBlank() }
                    if (scope != null && targetPackage != null) {
                        val grantId = TaskGrantStore.authorizationGrantId(context, currentTask.taskId, targetPackage)
                            ?: ActionApprovalManager.authorizationGrantId(
                                finalAction, finalTarget, targetPackage, approvalDetails(currentTask, step),
                                currentTask.taskId, step.stepId
                            )
                        val generation = AuthorizationGeneration.snapshot()
                        val memoryConsentGeneration = memoryManager.captureMemoryConsentGeneration()
                        val live = AttestationAuthority.beginAttempt(context, AttemptRequest(
                            operationId = currentTask.taskId, taskId = currentTask.taskId, stepId = step.stepId,
                            action = finalAction, target = finalTarget, targetPackage = targetPackage,
                            grantId = grantId, authorizationGeneration = generation,
                            profileId = scope.profileId, profileSessionId = scope.sessionId,
                            profileGeneration = scope.generation
                        ))
                        if (live != null && memoryConsentGeneration != null) {
                            val registered = memoryManager.registerDExperienceConsentSnapshot(
                                live.attemptId, memoryConsentGeneration
                            )
                            if (!registered) Log.w(TAG, "PLANNER_E_MEMORY_CONSENT_SNAPSHOT_NOT_REGISTERED")
                        }
                        if (live != null) {
                            step.dAttestationAttemptId = live.attemptId
                            step.dAttestationOperationId = live.operationId
                            step.dAttestationTargetPackage = targetPackage
                            step.dAttestationGrantId = grantId.orEmpty()
                            step.dAttestationAuthorizationGeneration = generation
                            step.dAttestationProfileId = scope.profileId
                            step.dAttestationProfileSessionId = scope.sessionId
                            step.dAttestationProfileGeneration = scope.generation
                        }
                    }
                }
                step.dispatchStarted = true
                currentTask = currentTask.copy(stepsJson = PlannerEntity.serializeSteps(steps))
                checkpoint(currentTask)
                verifyOwner()
            }
            val searchStarted = System.nanoTime()
            var result = try {
                val asyncResultCallback: (ActionResult) -> Unit = callback@{ asyncResult ->
                    if (stale()) return@callback
                    if (asyncResult.status == ActionStatus.RESULT_UNKNOWN) recordUncertainCoordinateTapBounds()
                    // Callback hanya memperbarui checkpoint lalu memberi sinyal ke antrean tunggal.
                    handleAsyncResult(admission, session,
                        taskId = currentTask.taskId,
                        stepIndex = index,
                        stepId = step.stepId,
                        result = asyncResult,
                        context = context,
                        onStepProgress = onStepProgress,
                        onAsyncResult = onAsyncResult,
                        onExecutionEvent = onExecutionEvent,
                        shouldStopBeforeNextStep = shouldStopBeforeNextStep
                    )
                }
                val dispatchAndObservation = withAwarenessAttempt(
                    task = currentTask,
                    step = step,
                    targetPackage = preActionDigest?.packageName.orEmpty(),
                    operationId = observationOperation.toString(),
                    attemptId = "1"
                ) { awarenessLease ->
                    // A prior result can disappear between scheduling and dispatch.
                    val missingSource = finalAction==ToolRegistry.WEB_SEARCH &&
                        search?.items?.any { it.state==SearchState.VERIFIED }==true &&
                        plannerDao.searchSnapshot(currentTask,partial=true)==null
                    fun dispatch() =
                        actionDispatchOverride?.invoke(
                            finalAction,
                            finalTarget,
                            context,
                            approvalDetails(currentTask, step),
                            currentTask.taskId,
                            step.stepId,
                            PlannerRiskContext.forStep(currentTask.userGoal, step),
                            asyncResultCallback
                        ) ?: actionExecutor.executeActionAfterScreenGuard(
                            action = finalAction,
                            target = finalTarget,
                            context = context,
                            details = approvalDetails(currentTask, step),
                            taskId = currentTask.taskId,
                            stepId = step.stepId,
                            riskContext = PlannerRiskContext.forStep(currentTask.userGoal, step),
                            onAsyncResult = asyncResultCallback
                        )
                    val actionResult = screenBlock ?: if (missingSource || !eligible() || stale() || stopRequested(shouldStopBeforeNextStep))
                        ActionResult(ActionStatus.REJECTED,"Prasyarat eksekusi berubah.",finalAction,finalTarget)
                    else if (finalAction == ToolRegistry.WEB_SEARCH && search != null &&
                        com.example.asu.chat.ClauseSearch.projected(searchChainId(currentTask))) {
                        val chain = searchChainId(currentTask)
                        val prefs = UserPrefs(context)
                        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
                        com.example.asu.executor.WebActionExecutor.bound({
                            job?.isActive == true && !stale() && !stopRequested(shouldStopBeforeNextStep) &&
                                prefs.remoteReasoning && com.example.asu.chat.ClauseSearch.matches(chain, prefs.remoteRevision) &&
                                com.example.asu.monitor.ModeStore(context).get() == com.example.asu.core.AsuMode.ON
                        }, ::dispatch)
                    } else dispatch()
                    val postActionDigest = observationToken?.takeUnless {
                        finalAction == ToolRegistry.OPEN_APP && actionResult.status == ActionStatus.FAILED &&
                            actionResult.missingBeforeLaunch
                    }?.let { awaitPostActionDigest(it) }
                    // The separate post-action snapshot can explicitly rebind the event ledger
                    // when the observed foreground application has changed.
                    if (awarenessLease != null && postActionDigest?.packageName?.isNotBlank() == true) {
                        PlannerAwarenessRegistry.current?.switchTarget(awarenessLease, postActionDigest.packageName)
                    }
                    actionResult to postActionDigest
                }
                if (stale()) {
                    persistInterruptedAction(context, currentTask, steps, index, totalSteps)
                    throw LostCheckpoint()
                }
                val actionResult = dispatchAndObservation.first
                val postActionDigest = dispatchAndObservation.second
                postActionLinesForEvidence = postActionDigest?.lines
                val beforeActiveLines = preActionDigest?.let { digest ->
                    val prefix = "[${digest.packageName}]"
                    digest.lines.filter { it.startsWith(prefix, ignoreCase = true) }
                }.orEmpty()
                val afterActiveLines = postActionDigest?.let { digest ->
                    val prefix = "[${digest.packageName}]"
                    digest.lines.filter { it.startsWith(prefix, ignoreCase = true) }
                }.orEmpty()
                val clickHasNoObservableTransition =
                    finalAction == ToolRegistry.CLICK_TEXT &&
                    actionResult.status == ActionStatus.SUCCEEDED &&
                    step.verifyText.isBlank() &&
                    (preActionDigest == null || postActionDigest == null ||
                        beforeActiveLines.isEmpty() || afterActiveLines.isEmpty() ||
                        (preActionDigest.packageName == postActionDigest.packageName &&
                            beforeActiveLines == afterActiveLines))
                val clickEvidenceResult = if (clickHasNoObservableTransition) {
                    actionResult.copy(
                        status = ActionStatus.RESULT_UNKNOWN,
                        message = "Android menerima ACTION_CLICK, tetapi aSu tidak melihat perubahan layar yang membuktikan tujuan klik tercapai. Perlu INSPECT; langkah tidak boleh ditandai SUCCEEDED."
                    )
                } else actionResult
                // A music plan's final verification step must carry a positive MediaSession
                // signal for the target player, and the playback must have started during
                // this plan. Audio already playing before the plan never proves success.
                val musicBaseline = MusicPlaybackBaselineStore.get(currentTask.taskId)
                // Package pemutar TARGET untuk membandingkan bukti MediaSession: pakai
                // package yang benar-benar di-resolve executor (mis. Spotify) bila ada,
                // lalu baseline, lalu resolusi dari target langkah. Bila semuanya tidak
                // dapat dipastikan, biarkan null agar verifikasi gagal-tertutup.
                val expectedPlayerPackage = requestedPlayerPackage
                    ?: MusicPlaybackTargetStore.get(currentTask.taskId)
                    ?: musicBaseline?.expectedPackage
                    ?: MusicPlayerTargetResolver.resolve(
                        MusicPlaybackIntent.resolveUniquePlayerTarget(currentTask.parseSteps()) ?: "",
                        context
                    )
                val evidenceCheckedResult = MediaPlaybackVerificationPolicy.verifyObservationFor(
                    currentTask, finalAction, finalTarget, clickEvidenceResult,
                    before = musicBaseline?.state ?: MusicPlaybackEvidence.PlaybackState.Unavailable,
                    expectedTitle = musicBaseline?.expectedTitle
                        ?: MusicPlaybackEvidence.extractExpectedTitle(currentTask.userGoal),
                    expectedPackage = expectedPlayerPackage,
                    // Metadata package baseline ikut divalidasi: bila berbeda dari package
                    // final, verifikasi gagal-tertutup (invariant identitas baseline).
                    baselineExpectedPackage = musicBaseline?.expectedPackage
                )
                // (F1) Bukti pemutaran yang benar-benar terverifikasi diikat ke generasi
                // rencana + identitas anchor/aksi. Resume/replan dengan anchor atau aksi
                // yang berbeda menghasilkan generasi lain, sehingga bukti lama ditolak.
                if (evidenceCheckedResult.status == ActionStatus.SUCCEEDED &&
                    MediaPlaybackVerificationPolicy.isMusicVerificationStep(step)
                ) {
                    step.evidenceBinding = MediaPlaybackVerificationPolicy.buildEvidenceBinding(
                        task = currentTask,
                        verifyStepId = step.stepId,
                        expectedPackage = expectedPlayerPackage,
                        expectedTitle = musicBaseline?.expectedTitle
                            ?: MusicPlaybackEvidence.extractExpectedTitle(currentTask.userGoal)
                    )
                }
                val postActionBlock = if (
                    evidenceCheckedResult.status == ActionStatus.SUCCEEDED && postActionDigest != null
                ) {
                    postActionScreenBlock(finalAction, finalTarget, postActionDigest)
                } else null
                postActionBlock ?: evidenceCheckedResult
            } catch (cancelled: CancellationException) {
                // The external action may already have taken effect. Persist uncertainty
                // before propagating cancellation so recovery never blindly repeats it.
                recordUncertainCoordinateTapBounds()
                persistInterruptedAction(context, currentTask, steps, index, totalSteps)
                throw cancelled
            }

            // Unknown results block the originating element bounds until explicit INSPECT.
            if (result.status == ActionStatus.RESULT_UNKNOWN) recordUncertainCoordinateTapBounds()
            if (finalAction == ToolRegistry.OBSERVE_SCREEN && result.status == ActionStatus.SUCCEEDED) {
                val reconciled = ScreenObservationStore.reconcileUncertainCoordinateTap(
                    ScreenObservationStore.latest()
                )
                if (!reconciled) {
                    Log.i(TAG, "UNCERTAIN_COORDINATE_TAP_REMAINS_BLOCKED taskId=${currentTask.taskId}")
                }
            }
            // SMART RETRY: hanya openApp saat traversal lock timeout; aksi non-idempoten tidak diulang.
            while (SmartRetryPolicy.shouldRetry(step, result) &&
                (currentTask.stageChainState.isBlank() || result.failureSignal==FailureSignal.BUSY)) {
                step.retryCount += 1
                step.result = "Lock eksekusi sedang sibuk; percobaan ulang ${step.retryCount}/${step.maxRetries.coerceIn(0, SmartRetryPolicy.MAX_RETRIES)}."
                currentTask = currentTask.copy(
                    stepsJson = PlannerEntity.serializeSteps(steps),
                    currentStepIndex = index,
                    checkpoint = "Menunggu lock eksekusi sebelum mencoba ulang langkah ${index + 1}/$totalSteps",
                    errorSummary = "",
                    updatedAt = System.currentTimeMillis()
                )
                checkpoint(currentTask)
                delay(SmartRetryPolicy.delayBeforeRetry(step.retryCount))

                if (plannerDao.getTask(currentTask.taskId)?.status == PlannerStatus.CANCELLED) {
                    return@withContext stopAtSafeBoundary(index, step, notifyProgress = false)
                }
                verifyOwner()
                val retryScreenBlock = if (finalAction in UI_GUARDED_ACTIONS) {
                    guardScreen(finalAction, finalTarget, context, currentTask.userGoal)
                } else null
                if (!eligible() || stale() || stopRequested(shouldStopBeforeNextStep)) {
                    result = ActionResult(ActionStatus.REJECTED,"Prasyarat retry berubah.")
                } else if (retryScreenBlock != null) {
                    result = retryScreenBlock
                } else {
                    val retryObservationToken = if (needsScreenObservation(finalAction)) {
                        ScreenObservationStore.requestFor(currentTask.taskId, step.stepId, observationOperation, 2)
                    } else null
                    try {
                        val retryAsyncResultCallback: (ActionResult) -> Unit = { asyncResult ->
                            handleAsyncResult(admission, session,
                                taskId = currentTask.taskId,
                                stepIndex = index,
                                stepId = step.stepId,
                                result = asyncResult,
                                context = context,
                                onStepProgress = onStepProgress,
                                onAsyncResult = onAsyncResult,
                                onExecutionEvent = onExecutionEvent,
                                shouldStopBeforeNextStep = shouldStopBeforeNextStep
                            )
                        }
                        val retryDispatchAndObservation = withAwarenessAttempt(
                            task = currentTask,
                            step = step,
                            targetPackage = preActionDigest?.packageName.orEmpty(),
                            operationId = observationOperation.toString(),
                            attemptId = "2"
                        ) { awarenessLease ->
                            val retryActionResult = actionDispatchOverride?.invoke(
                            finalAction,
                            finalTarget,
                            context,
                            approvalDetails(currentTask, step),
                            currentTask.taskId,
                            step.stepId,
                            PlannerRiskContext.forStep(currentTask.userGoal, step),
                            retryAsyncResultCallback
                        ) ?: actionExecutor.executeActionAfterScreenGuard(
                            action = finalAction,
                            target = finalTarget,
                            context = context,
                            details = approvalDetails(currentTask, step),
                            taskId = currentTask.taskId,
                            stepId = step.stepId,
                            riskContext = PlannerRiskContext.forStep(currentTask.userGoal, step),
                            onAsyncResult = retryAsyncResultCallback
                        )
                            val retryPostActionDigest = retryObservationToken?.takeUnless {
                                finalAction == ToolRegistry.OPEN_APP && retryActionResult.status == ActionStatus.FAILED &&
                                    retryActionResult.missingBeforeLaunch
                            }?.let { awaitPostActionDigest(it) }
                            if (awarenessLease != null && retryPostActionDigest?.packageName?.isNotBlank() == true) {
                                PlannerAwarenessRegistry.current?.switchTarget(awarenessLease, retryPostActionDigest.packageName)
                            }
                            retryActionResult to retryPostActionDigest
                        }
                        result = retryDispatchAndObservation.first
                        val retryPostActionDigest = retryDispatchAndObservation.second
                        if (result.status == ActionStatus.SUCCEEDED && retryPostActionDigest != null) {
                            result = postActionScreenBlock(finalAction, finalTarget, retryPostActionDigest) ?: result
                        }
                    } catch (cancelled: CancellationException) {
                        persistInterruptedAction(context, currentTask, steps, index, totalSteps)
                        throw cancelled
                    }
                }
            }

            // DYNAMIC REPLANNING: hanya pulihkan clickText ketika target memang tidak ada.
            // Tidak berlaku untuk typeText, klik yang gagal dieksekusi, aksi final, atau Termux.
            if (!MessageContinuation.required(currentTask.userGoal, step) && DynamicReplanner.canReplan(step, result) &&
                result.failureSignal==FailureSignal.MISSING_LABEL && !safety.pending) {
                val visibleTexts = actionExecutor.getCurrentScreenTexts()
                if (visibleTexts.isNotEmpty()) {
                    val replanPrompt = DynamicReplanner.buildPrompt(
                        goal = currentTask.userGoal,
                        step = step,
                        failureMessage = result.message,
                        visibleTexts = visibleTexts
                    )
                    val local = DynamicReplanner.localAlternativeTarget(step.target,visibleTexts)
                    // Reserve before a dynamic model call too. A new label must still
                    // pass the screen, intent, owner and attempt guards.
                    val debit = if (local==null) RecoveryPolicy.debitNavigation(currentTask,
                        step.copy(failureSignal=result.failureSignal)) else null
                    val modelAlternativeTarget = if (debit==null) null else try {
                        currentTask = debit
                        checkpoint(currentTask)
                        verifyOwner()
                        val suggestion = aiBrain.thinkForGoal(currentTask.userGoal, replanPrompt, DynamicReplanner.SYSTEM_INSTRUCTION) {
                            !stale() && shouldStopBeforeNextStep?.invoke() != true
                        }
                        DynamicReplanner.parseAlternativeTarget(suggestion, step.target, visibleTexts)
                    } catch (lost: LostCheckpoint) {
                        throw lost
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        Log.w(TAG, "Dynamic replanning AI tidak tersedia; mencoba pemetaan label lokal yang konservatif", e)
                        null
                    }
                    val alternativeTarget = local ?: modelAlternativeTarget

                    if (alternativeTarget != null && !GoalCoveragePolicy.isSendControl(alternativeTarget) &&
                        eligible() && !stale() && !stopRequested(shouldStopBeforeNextStep) &&
                        RecoveryPolicy.permits(context,currentTask.userGoal,safety,step.copy(target=alternativeTarget))) {
                        val originalTarget = step.target
                        step.target = alternativeTarget
                        step.retryCount += 1
                        step.result = "Target '$originalTarget' tidak ditemukan; mencoba jalur navigasi terlihat '$alternativeTarget' (replan ${step.retryCount}/${DynamicReplanner.MAX_ATTEMPTS_PER_STEP})."
                        currentTask = currentTask.copy(
                            stepsJson = PlannerEntity.serializeSteps(steps),
                            currentStepIndex = index,
                            checkpoint = "Mencoba alternatif navigasi untuk langkah ${index + 1}/$totalSteps",
                            updatedAt = System.currentTimeMillis()
                        )
                        checkpoint(currentTask)

                        if (plannerDao.getTask(currentTask.taskId)?.status == PlannerStatus.CANCELLED) {
                            return@withContext stopAtSafeBoundary(index, step, notifyProgress = false)
                        }
                        verifyOwner()
                        val alternateScreenBlock = guardScreen(ToolRegistry.CLICK_TEXT, alternativeTarget, context, currentTask.userGoal)
                        if (alternateScreenBlock != null) {
                            result = alternateScreenBlock
                        } else {
                            val alternateObservationToken = ScreenObservationStore.requestFor(currentTask.taskId, step.stepId, observationOperation, 3)
                            try {
                                val alternateDispatch = withAwarenessAttempt(
                                    task = currentTask,
                                    step = step,
                                    targetPackage = preActionDigest?.packageName.orEmpty(),
                                    operationId = observationOperation.toString(),
                                    attemptId = "3"
                                ) { awarenessLease ->
                                    val alternateActionResult = actionExecutor.executeActionAfterScreenGuard(
                                        action = ToolRegistry.CLICK_TEXT,
                                        target = alternativeTarget,
                                        context = context,
                                        details = approvalDetails(currentTask, step),
                                        taskId = currentTask.taskId,
                                        stepId = step.stepId,
                                        riskContext = PlannerRiskContext.forStep(currentTask.userGoal, step)
                                    ) { asyncResult ->
                                        handleAsyncResult(admission, session,
                                            taskId = currentTask.taskId,
                                            stepIndex = index,
                                            stepId = step.stepId,
                                            result = asyncResult,
                                            context = context,
                                            onStepProgress = onStepProgress,
                                            onAsyncResult = onAsyncResult,
                                            onExecutionEvent = onExecutionEvent,
                                            shouldStopBeforeNextStep = shouldStopBeforeNextStep
                                        )
                                    }
                                    val alternatePostActionDigest = awaitPostActionDigest(alternateObservationToken)
                                    if (awarenessLease != null && alternatePostActionDigest?.packageName?.isNotBlank() == true) {
                                        PlannerAwarenessRegistry.current?.switchTarget(awarenessLease, alternatePostActionDigest.packageName)
                                    }
                                    alternateActionResult to alternatePostActionDigest
                                }
                                val alternateActionResult = alternateDispatch.first
                                val alternatePostActionDigest = alternateDispatch.second
                                val alternatePostActionBlock = if (
                                    alternateActionResult.status == ActionStatus.SUCCEEDED &&
                                    alternatePostActionDigest != null
                                ) {
                                    postActionScreenBlock(ToolRegistry.CLICK_TEXT, alternativeTarget, alternatePostActionDigest)
                                } else null
                                val guardedAlternateResult = alternatePostActionBlock ?: alternateActionResult
                                result = guardedAlternateResult.copy(
                                    message = "Replan UI memakai label '$alternativeTarget'. ${guardedAlternateResult.message}"
                                )
                            } catch (cancelled: CancellationException) {
                                persistInterruptedAction(context, currentTask, steps, index, totalSteps)
                                throw cancelled
                            }
                        }
                        Log.i(TAG, "DYNAMIC_REPLAN_LABEL_SELECTED")
                    }
                }
            }

            // Rekam package pemutar yang benar-benar di-resolve executor saat langkah
            // pembuka pemutar berhasil, sehingga verifikasi membandingkan bukti
            // MediaSession terhadap pemutar TARGET (mis. Spotify), bukan aplikasi
            // yang di-hardcode. First-wins: resume/replan tidak mengubah target.
            // Bila pengguna meminta pemutar EKSPLISIT dan yang terbuka adalah pemutar
            // LAIN, package yang salah itu TIDAK direkam agar tidak pernah menggantikan
            // target yang diminta.
            val resolvedPlayerPackage = result.packageName
            val wrongPlayerLaunched = requestedPlayerPackage != null &&
                !resolvedPlayerPackage.isNullOrBlank() &&
                !requestedPlayerPackage.equals(resolvedPlayerPackage, ignoreCase = true)
            if (result.status == ActionStatus.SUCCEEDED &&
                finalAction == ToolRegistry.OPEN_APP &&
                !resolvedPlayerPackage.isNullOrBlank() &&
                MusicPlaybackIntent.isAudioPlayerOpen(step) &&
                !wrongPlayerLaunched
            ) {
                MusicPlaybackTargetStore.record(currentTask.taskId, resolvedPlayerPackage)
                // Integritas identitas baseline: target pemutar aktual baru diketahui
                // sekarang (mis. perintah generik tanpa menyebut aplikasi). Ambil ulang
                // baseline dari package aktual ini SEBELUM aksi pemutaran berjalan,
                // sehingga baseline dan observasi akhir terikat pada target yang sama.
                rebaselineForResolvedTarget(currentTask, context, resolvedPlayerPackage)
            }

            if (stale()) {
                persistInterruptedAction(context, currentTask, steps, index, totalSteps)
                throw LostCheckpoint()
            }
            if (search!=null && finalAction==ToolRegistry.WEB_SEARCH && result.status==ActionStatus.SUCCEEDED &&
                !SearchObligations.matches(result,step,searchStarted)) {
                result=ActionResult(ActionStatus.REJECTED,
                    "Hasil tidak terikat pada kueri yang diminta. "+search.report(),finalAction,step.target)
            }
            step.failureSignal = if (result.missingBeforeLaunch && finalAction==ToolRegistry.OPEN_APP &&
                result.status==ActionStatus.FAILED) FailureSignal.MISSING_HANDLER else result.failureSignal
            lastResult = result
            if (search!=null && finalAction==ToolRegistry.WEB_SEARCH && result.status!=ActionStatus.SUCCEEDED) {
                val state=if (result.status in setOf(ActionStatus.FAILED,ActionStatus.REJECTED)) SearchState.OPEN
                    else SearchState.UNCERTAIN
                currentTask=SearchObligations.record(currentTask,step,state)
            }

            when (result.status) {
                ActionStatus.SUCCEEDED -> {
                    val unverifiedImpact = unverifiedImpactResult(step, result)
                    if (unverifiedImpact != null) {
                        LocalMetrics.recordUnverifiedSuccessPrevented(context)
                        step.status = PlannerStatus.RESULT_UNKNOWN
                        step.result = unverifiedImpact.message.take(MAX_STEP_RESULT_CHARS)
                        currentTask = currentTask.copy(
                            status = PlannerStatus.RESULT_UNKNOWN,
                            stepsJson = PlannerEntity.serializeSteps(steps),
                            currentStepIndex = index,
                            checkpoint = "Langkah ${index + 1}/$totalSteps berdampak, tetapi belum terverifikasi",
                            errorSummary = step.result,
                            updatedAt = System.currentTimeMillis()
                        )
                        checkpoint(currentTask)
                        onStepProgress?.invoke(step, index + 1, totalSteps)
                        onExecutionEvent?.invoke(PlannerExecutionEvent(
                            taskId = currentTask.taskId, status = currentTask.status, currentStepIndex = index,
                            completedSteps = completedCount, totalSteps = totalSteps, checkpoint = currentTask.checkpoint
                        ))
                        return@withContext PlanExecutionResult(
                            taskId = currentTask.taskId,
                            status = PlannerStatus.RESULT_UNKNOWN,
                            message = "Aksi berdampak sudah dijalankan, tetapi hasilnya belum terbukti. aSu tidak akan mengklaim berhasil atau mengulang otomatis.",
                            completedSteps = completedCount,
                            totalSteps = totalSteps,
                            lastStepResult = unverifiedImpact
                        )
                    }
                    // A click is action evidence, not outcome evidence. For goals with an
                    // explicit outcome, require a post-condition that is new, relevant,
                    // task-correlated and not the control label itself. The validated
                    // record is persisted; a rejection is persisted too, never upgraded.
                    val independentEvidence = capturePostActionEvidence(
                        context, currentTask, step, result, actionStartedAt
                    )
                    val outcomeEvidence = OutcomeEvidencePolicy.assess(
                        taskId = currentTask.taskId,
                        goal = currentTask.userGoal,
                        step = step,
                        priorSteps = steps.take(index),
                        preActionLines = preActionDigest?.lines,
                        postActionLines = postActionLinesForEvidence,
                        actionMessage = result.message,
                        actionEvidence = independentEvidence,
                        actionStartedAt = actionStartedAt,
                        observedAt = System.currentTimeMillis(),
                        actionPackage = preActionDigest?.packageName
                    )?.let { PlannerCompletionPolicy.bind(it,context,currentTask) }
                    if (outcomeEvidence != null) {
                        step.outcomeEvidence = outcomeEvidence.toJson().toString()
                    }
                    val outcomeEvidenceGap = outcomeEvidence?.takeIf { !it.valid }?.reason
                    if (outcomeEvidenceGap != null) {
                        LocalMetrics.recordUnverifiedSuccessPrevented(context)
                        step.status = PlannerStatus.RESULT_UNKNOWN
                        step.result = "Aksi dipanggil, tetapi bukti hasil belum memadai: $outcomeEvidenceGap".take(MAX_STEP_RESULT_CHARS)
                        currentTask = currentTask.copy(
                            status = PlannerStatus.RESULT_UNKNOWN,
                            stepsJson = PlannerEntity.serializeSteps(steps),
                            currentStepIndex = index,
                            checkpoint = "Langkah ${index + 1}/$totalSteps dijalankan, tetapi bukti hasil belum memadai",
                            errorSummary = step.result,
                            updatedAt = System.currentTimeMillis()
                        )
                        checkpoint(currentTask)
                        onStepProgress?.invoke(step, index + 1, totalSteps)
                        onExecutionEvent?.invoke(PlannerExecutionEvent(
                            taskId = currentTask.taskId, status = currentTask.status, currentStepIndex = index,
                            completedSteps = completedCount, totalSteps = totalSteps, checkpoint = currentTask.checkpoint
                        ))
                        return@withContext PlanExecutionResult(
                            taskId = currentTask.taskId,
                            status = PlannerStatus.RESULT_UNKNOWN,
                            message = "Aksi sudah dijalankan, tetapi aSu belum dapat membuktikan hasilnya: $outcomeEvidenceGap Tidak akan mengklaim berhasil atau mengulang otomatis.",
                            completedSteps = completedCount,
                            totalSteps = totalSteps,
                            lastStepResult = result.copy(
                                status = ActionStatus.RESULT_UNKNOWN,
                                message = step.result
                            )
                        )
                    }
                    var uiVerified = false
                    // Verifikasi hanya dijalankan jika rencana secara eksplisit memberi post-condition UI.
                    // Aksi Termux tidak dipaksa melalui verifier UI; hasilnya diverifikasi lewat TermuxJob.
                    if (step.verifyText.isNotBlank() && !ToolRegistry.isTermuxBacked(finalAction)) {
                        val verification = actionExecutor.verifyVisibleText(
                            expectedText = step.verifyText,
                            expectedPackage = step.verifyPackage.ifBlank { result.packageName.orEmpty() },
                            timeoutMs = step.verifyTimeoutMs,
                            exact = step.verifyExact
                        )
                        if (verification != VerifyTextResult.FOUND) {
                            val verificationMessage = when (verification) {
                                VerifyTextResult.NOT_FOUND -> "Teks konfirmasi '${step.verifyText}' tidak ditemukan setelah aksi."
                                VerifyTextResult.UNKNOWN -> "Hasil verifikasi UI tidak dapat dipastikan (layar/package tidak tersedia atau pemindaian tidak lengkap)."
                                VerifyTextResult.FOUND -> ""
                            }
                            if (outcomeEvidence != null && outcomeEvidence.valid) {
                                step.outcomeEvidence = outcomeEvidence.copy(
                                    valid = false,
                                    reason = "verifikasi UI gagal: $verificationMessage"
                                ).toJson().toString()
                            }
                            step.status = PlannerStatus.RESULT_UNKNOWN
                            step.result = "Aksi dipanggil, tetapi belum terverifikasi: $verificationMessage"
                            val uncertainResult = result.copy(
                                status = ActionStatus.RESULT_UNKNOWN,
                                message = step.result
                            )
                            lastResult = uncertainResult
                            currentTask = currentTask.copy(
                                status = PlannerStatus.RESULT_UNKNOWN,
                                stepsJson = PlannerEntity.serializeSteps(steps),
                                currentStepIndex = index,
                                checkpoint = "Aksi langkah ${index + 1}/$totalSteps telah dijalankan, tetapi hasil UI belum terverifikasi",
                                errorSummary = verificationMessage,
                                updatedAt = System.currentTimeMillis()
                            )
                            checkpoint(currentTask)
                            onStepProgress?.invoke(step, index + 1, totalSteps)
                            return@withContext PlanExecutionResult(
                                taskId = currentTask.taskId,
                                status = PlannerStatus.RESULT_UNKNOWN,
                                message = "Aksi sudah dipanggil, tetapi aSu belum dapat memastikan hasilnya: $verificationMessage Tidak akan mengulang otomatis.",
                                completedSteps = completedCount,
                                totalSteps = totalSteps,
                                lastStepResult = uncertainResult
                            )
                        }
                        uiVerified = true
                    }

                    step.status = PlannerStatus.SUCCEEDED
                    step.result = if (uiVerified) {
                        "${result.message} (${OutcomeEvidencePolicy.VERIFIED_MARKER})"
                    } else if (isImpactfulUnverified(step)) {
                        "${result.message} (BELUM TERVERIFIKASI: aksi berdampak tanpa verifyText; keberhasilan belum terbukti)"
                    } else result.message
                    currentTask = SearchObligations.record(currentTask,step,SearchState.VERIFIED)
                    completedCount++
                    currentTask = currentTask.copy(
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index + 1,
                        checkpoint = "Langkah ${index + 1}/$totalSteps berhasil: ${step.description.ifBlank { step.action }}",
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                }
                ActionStatus.NEED_APPROVAL -> {
                    AttestationAuthority.abandonAttempt(context, step.dAttestationAttemptId)
                    step.dAttestationAttemptId = ""
                    step.dAttestationOperationId = ""
                    step.dAttestationTargetPackage = ""
                    step.dAttestationGrantId = ""
                    step.dAttestationAuthorizationGeneration = 0L
                    step.dAttestationProfileId = ""
                    step.dAttestationProfileSessionId = ""
                    step.dAttestationProfileGeneration = 0L
                    step.status = PlannerStatus.WAITING_APPROVAL
                    step.pendingSendScope = if (session != null && !stale() &&
                        MessageContinuation.required(currentTask.userGoal, step))
                        SendBinding.scope(currentTask, step, session) else ""
                    step.result = result.message.take(MAX_STEP_RESULT_CHARS)
                    currentTask = currentTask.copy(
                        status = PlannerStatus.WAITING_APPROVAL,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Menunggu persetujuan pada langkah ${index + 1}/$totalSteps: ${result.message}",
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    return@withContext PlanExecutionResult(
                        taskId = currentTask.taskId,
                        status = PlannerStatus.WAITING_APPROVAL,
                        message = result.message,
                        completedSteps = completedCount,
                        totalSteps = totalSteps,
                        lastStepResult = result
                    )
                }
                ActionStatus.DISPATCHED -> {
                    // Pekerjaan asynchronous (misalnya Termux)
                    step.status = PlannerStatus.WAITING_RESULT
                    step.result = result.message.take(MAX_STEP_RESULT_CHARS)
                    currentTask = currentTask.copy(
                        status = PlannerStatus.WAITING_RESULT,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Langkah ${index + 1}/$totalSteps dikirim ke background (menunggu hasil)...",
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    return@withContext PlanExecutionResult(
                        taskId = currentTask.taskId,
                        status = PlannerStatus.WAITING_RESULT,
                        message = result.message,
                        completedSteps = completedCount,
                        totalSteps = totalSteps,
                        lastStepResult = result
                    )
                }
                ActionStatus.TIMED_OUT, ActionStatus.RESULT_UNKNOWN -> {
                    // Status tidak dapat dipastikan; JANGAN jalankan ulang otomatis
                    step.status = PlannerStatus.RESULT_UNKNOWN
                    step.result = result.message.take(MAX_STEP_RESULT_CHARS)
                    if (MediaPlaybackVerificationPolicy.isMusicVerificationStep(step)) {
                        // Verifikasi musik tidak pasti: jangan hentikan seluruh rencana.
                        // Aksi mandiri (mis. rana kamera) tetap boleh berjalan, sedangkan
                        // langkah yang bergantung pada bukti ini tidak dieksekusi (lihat
                        // pemeriksaan dependensi) dan rencana tetap gagal-tertutup sebagai
                        // RESULT_UNKNOWN.
                        currentTask = currentTask.copy(
                            status = PlannerStatus.RESULT_UNKNOWN,
                            stepsJson = PlannerEntity.serializeSteps(steps),
                            currentStepIndex = index,
                            checkpoint = "Status langkah ${index + 1}/$totalSteps tidak dapat dipastikan",
                            errorSummary = result.message,
                            updatedAt = System.currentTimeMillis()
                        )
                        checkpoint(currentTask)
                        onStepProgress?.invoke(step, index + 1, totalSteps)
                        continue
                    }
                    currentTask = currentTask.copy(
                        status = PlannerStatus.RESULT_UNKNOWN,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Status langkah ${index + 1}/$totalSteps tidak dapat dipastikan",
                        errorSummary = result.message,
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    return@withContext PlanExecutionResult(
                        taskId = currentTask.taskId,
                        status = PlannerStatus.RESULT_UNKNOWN,
                        message = "Hasil langkah ${index + 1} tidak dapat dipastikan: ${result.message}",
                        completedSteps = completedCount,
                        totalSteps = totalSteps,
                        lastStepResult = result
                    )
                }
                ActionStatus.REJECTED -> {
                    step.status = PlannerStatus.BLOCKED
                    step.result = result.message.take(MAX_STEP_RESULT_CHARS)
                    currentTask = currentTask.copy(
                        status = PlannerStatus.BLOCKED,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Langkah ${index + 1}/$totalSteps diblokir kebijakan: ${result.message}",
                        errorSummary = result.message,
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    return@withContext PlanExecutionResult(
                        taskId = currentTask.taskId,
                        status = PlannerStatus.BLOCKED,
                        message = "Aksi dibatalkan oleh kebijakan: ${result.message}",
                        completedSteps = completedCount,
                        totalSteps = totalSteps,
                        lastStepResult = result
                    )
                }
                else -> {
                    // FAILED / DISPATCH_FAILED
                    step.status = PlannerStatus.FAILED
                    step.result = result.message.take(MAX_STEP_RESULT_CHARS)
                    if (MediaPlaybackVerificationPolicy.isMusicVerificationStep(step)) {
                        // Kegagalan verifikasi musik tidak menghentikan aksi mandiri yang
                        // tidak bergantung pada bukti pemutaran. Langkah dependen tetap
                        // diblokir oleh pemeriksaan dependensi, dan rencana tetap berakhir
                        // gagal-tertutup (FAILED) alih-alih menjalankan aksi dependen.
                        currentTask = currentTask.copy(
                            status = PlannerStatus.FAILED,
                            stepsJson = PlannerEntity.serializeSteps(steps),
                            currentStepIndex = index,
                            checkpoint = "Langkah ${index + 1}/$totalSteps gagal: ${result.message}",
                            errorSummary = result.message,
                            updatedAt = System.currentTimeMillis()
                        )
                        checkpoint(currentTask)
                        onStepProgress?.invoke(step, index + 1, totalSteps)
                        continue
                    }
                    currentTask = currentTask.copy(
                        status = PlannerStatus.FAILED,
                        stepsJson = PlannerEntity.serializeSteps(steps),
                        currentStepIndex = index,
                        checkpoint = "Langkah ${index + 1}/$totalSteps gagal: ${result.message}",
                        errorSummary = result.message,
                        updatedAt = System.currentTimeMillis()
                    )
                    checkpoint(currentTask)
                    onStepProgress?.invoke(step, index + 1, totalSteps)
                    return@withContext PlanExecutionResult(
                        taskId = currentTask.taskId,
                        status = PlannerStatus.FAILED,
                        message = "Langkah ${index + 1} gagal dieksekusi: ${result.message}",
                        completedSteps = completedCount,
                        totalSteps = totalSteps,
                        lastStepResult = result
                    )
                }
            }
        }

        val failureStatus = PlannerCompletionPolicy.failureStatus(steps)
        if (failureStatus != null) {
            val msg = if (failureStatus == PlannerStatus.BLOCKED) "Rencana terhenti karena langkah diblokir." else "Rencana gagal pada langkah yang belum terselesaikan."
            currentTask = currentTask.copy(
                status = failureStatus,
                stepsJson = PlannerEntity.serializeSteps(steps),
                checkpoint = msg,
                updatedAt = System.currentTimeMillis()
            )
            checkpoint(currentTask)
            return@withContext PlanExecutionResult(
                taskId = currentTask.taskId,
                status = failureStatus,
                message = msg,
                completedSteps = completedCount,
                totalSteps = totalSteps,
                lastStepResult = lastResult
            )
        }

        // Jangan pernah menutup rencana sebagai SUCCEEDED jika ada langkah yang belum SUCCEEDED.
        val incompleteSteps = steps.filter { it.status != PlannerStatus.SUCCEEDED }
        val unresolvedStatus = PlannerCompletionPolicy.incompleteStatus(incompleteSteps)
        if (unresolvedStatus != null) {
            val unresolvedMessage = "Rencana belum selesai: ${incompleteSteps.size} langkah belum terverifikasi atau belum tuntas."
            currentTask = currentTask.copy(
                status = unresolvedStatus,
                stepsJson = PlannerEntity.serializeSteps(steps),
                checkpoint = unresolvedMessage,
                errorSummary = unresolvedMessage,
                updatedAt = System.currentTimeMillis()
            )
            checkpoint(currentTask)
            return@withContext PlanExecutionResult(
                taskId = currentTask.taskId,
                status = unresolvedStatus,
                message = unresolvedMessage,
                completedSteps = completedCount,
                totalSteps = totalSteps,
                lastStepResult = lastResult
            )
        }

        // Music goals cannot finish on openApp/clickText success alone. A final
        // observation must explicitly prove that Android reports active music audio.
        // (Workstream B) Bukti tersimpan juga wajib SAH untuk konteks saat ini:
        // pemutar target dan judul yang diminta. Bukti basi/wrong-package tidak cukup.
        if (MediaPlaybackVerificationPolicy.requiresPlaybackProofFor(currentTask) &&
            !MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(
                currentTask,
                resolvePlanPlaybackTargetPackage(currentTask, requestedPlayerPackage, context)
            )
        ) {
            val verificationMessage = "MediaSession pemutar target belum terbukti berstatus STATE_PLAYING. Aplikasi/lagu mungkin sudah dibuka, tetapi tujuan memutar musik belum terverifikasi."
            currentTask = currentTask.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = PlannerEntity.serializeSteps(steps),
                currentStepIndex = totalSteps,
                checkpoint = verificationMessage,
                errorSummary = verificationMessage,
                updatedAt = System.currentTimeMillis()
            )
            checkpoint(currentTask)
            return@withContext PlanExecutionResult(
                taskId = currentTask.taskId,
                status = PlannerStatus.RESULT_UNKNOWN,
                message = verificationMessage,
                completedSteps = completedCount,
                totalSteps = totalSteps,
                lastStepResult = lastResult
            )
        }

        // Goal completion is not step completion. Every path that can finish a task
        // must revalidate the requested outcome evidence, including normal plan
        // completion and recovery after a terminal downgrade.
        val stageLedger = MandateEvidence.ledger(currentTask, context)
        val requiredOutcomes = GoalCoveragePolicy.requiredOutcomes(currentTask.userGoal)
        val provenOutcomes = GoalCoveragePolicy.provenOutcomes(
            currentTask.userGoal, steps, currentTask.taskId, priorDraftAvailable = stageLedger.draftProven
        ) + stageLedger.provenOutcomes
        val missingOutcomes = requiredOutcomes - provenOutcomes
        val needsVerification = PlannerCompletionPolicy.pending(context,currentTask,steps) ||
            SearchObligations.verifiedFindings(currentTask,plannerDao) == null

        // A stage that still wants continuation, or still needs a read-only
        // verification step, is progress, not terminal goal completion. Persist the
        // honest non-success state first; the stage result remains successful so the
        // autonomous chain can continue without replaying completed steps. Missing
        // evidence in a preparation stage is expected and must not terminate the chain.
        if (stageLedger.wantsContinue || needsVerification) {
            val progressMessage = if (stageLedger.wantsContinue) {
                "Tahap persiapan selesai; tujuan belum terbukti dan rantai akan dilanjutkan."
            } else {
                "Tahap selesai; verifikasi read-only masih diperlukan sebelum tujuan dinyatakan selesai."
            }
            val provisionalTask = currentTask.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = PlannerEntity.serializeSteps(steps),
                currentStepIndex = totalSteps,
                checkpoint = progressMessage,
                errorSummary = progressMessage,
                updatedAt = System.currentTimeMillis()
            )
            if (!persistGoalStateIfUnchanged(context, currentTask, provisionalTask)) {
                return@withContext resultFromPersistedState(currentTask.taskId, progressMessage, lastResult)
            }
            LocalMetrics.recordUnverifiedSuccessPrevented(context)
            onExecutionEvent?.invoke(PlannerExecutionEvent(
                taskId = currentTask.taskId, status = PlannerStatus.RESULT_UNKNOWN, currentStepIndex = totalSteps,
                completedSteps = totalSteps, totalSteps = totalSteps, checkpoint = progressMessage
            ))
            return@withContext PlanExecutionResult(
                taskId = currentTask.taskId,
                status = PlannerStatus.SUCCEEDED,
                message = progressMessage,
                completedSteps = totalSteps,
                totalSteps = totalSteps,
                lastStepResult = lastResult,
                goalVerified = false,
                goalState = if (needsVerification) {
                    GoalExecutionState.VERIFICATION_PENDING
                } else {
                    GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION
                }
            )
        }

        if (missingOutcomes.isNotEmpty()) {
            val outcomeMessage = GoalCoveragePolicy.incompleteOutcomeMessage(
                currentTask.userGoal,
                missingOutcomes,
                atStageLimit = false
            )
            // The click may have been dispatched, but its intended outcome is unproven.
            // Do not leave that terminal step as SUCCEEDED; the checkpoint must be
            // inspectable without tempting a blind replay of a non-idempotent action.
            val demotedSteps = steps.map { step ->
                val achievesMissing = step.status == PlannerStatus.SUCCEEDED &&
                    GoalCoveragePolicy.outcomesAchievedBy(currentTask.userGoal, step)
                        .any { it in missingOutcomes }
                if (achievesMissing) {
                    step.copy(
                        status = PlannerStatus.RESULT_UNKNOWN,
                        result = listOf(
                            step.result,
                            "Aksi selesai tetapi bukti hasil yang diminta belum terpenuhi."
                        ).filter { it.isNotBlank() }.joinToString(" ")
                    )
                } else {
                    step
                }
            }
            val uncertainTask = currentTask.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                stepsJson = PlannerEntity.serializeSteps(demotedSteps),
                currentStepIndex = totalSteps,
                checkpoint = outcomeMessage,
                errorSummary = outcomeMessage,
                updatedAt = System.currentTimeMillis()
            )
            if (!persistGoalStateIfUnchanged(context, currentTask, uncertainTask)) {
                return@withContext resultFromPersistedState(currentTask.taskId, outcomeMessage, lastResult)
            }
            return@withContext PlanExecutionResult(
                taskId = currentTask.taskId,
                status = PlannerStatus.RESULT_UNKNOWN,
                message = outcomeMessage,
                completedSteps = completedCount,
                totalSteps = totalSteps,
                lastStepResult = lastResult
            )
        }

        // All steps succeeded, but a step reconciled from screen text is a recovery,
        // not proof that the transition happened. Such a plan must never claim the
        // goal is verified, and its completion message must not say "terverifikasi".
        val recoveredCount = steps.count { it.result == RecoveryTextPolicy.recoveredMessage() }
        val goalProven = recoveredCount == 0
        val completionCheckpoint = if (goalProven) {
            "Semua langkah ($totalSteps/$totalSteps) berhasil diselesaikan dan tujuan terverifikasi."
        } else {
            "Semua langkah ($totalSteps/$totalSteps) selesai, tetapi $recoveredCount langkah " +
                "dipulihkan dari pembacaan layar; tujuan tidak dapat diverifikasi."
        }
        val successTask = currentTask.copy(
            status = PlannerStatus.SUCCEEDED,
            stepsJson = PlannerEntity.serializeSteps(steps),
            currentStepIndex = totalSteps,
            checkpoint = completionCheckpoint,
            errorSummary = "",
            updatedAt = System.currentTimeMillis()
        )
        if (stale()) throw LostCheckpoint()
        val managed = SearchObligations.managed(successTask)
        suspend fun stillValid() = !managed || (!stale() && !stopRequested(shouldStopBeforeNextStep) &&
            PlannerCompletionPolicy.publishableSearch(context,successTask,plannerDao))
        if (!persistGoalStateIfUnchanged(context, currentTask, successTask)) {
            if (managed) return@withContext ownerBlocked(currentTask)
            return@withContext resultFromPersistedState(currentTask.taskId, successTask.checkpoint, lastResult)
        }
        // Historical counts belong to the committed task. A concurrent change
        // during validation or recording must not authorize the next observer.
        val unchanged = if (managed) SearchPublication.observe() else null
        if (!stillValid() || unchanged?.invoke() == false) return@withContext ownerBlocked(currentTask)
        LocalMetrics.recordPlannerTaskCompleted(context, successTask.taskId)
        if (unchanged?.invoke() == false) return@withContext ownerBlocked(currentTask)
        onExecutionEvent?.invoke(PlannerExecutionEvent(
            taskId = successTask.taskId, status = successTask.status, currentStepIndex = totalSteps,
            completedSteps = totalSteps, totalSteps = totalSteps, checkpoint = successTask.checkpoint
        ))

        // Observers can revoke permission or change a source before the next boundary.
        if (!stillValid()) return@withContext ownerBlocked(currentTask)
        if (goalProven && !stale() && com.example.asu.ExecutionControl.allowedTask(context, task.taskId))
            persistVerifiedPlannerExperience(context, successTask, steps)

        return@withContext PlanExecutionResult(
            taskId = successTask.taskId,
            status = PlannerStatus.SUCCEEDED,
            message = if (goalProven) {
                "Rencana berhasil diselesaikan dan tujuan terverifikasi ($totalSteps langkah)."
            } else {
                "Rencana selesai ($totalSteps langkah), tetapi $recoveredCount langkah dipulihkan dari " +
                    "pembacaan layar; aSu tidak mengklaim tujuan terverifikasi."
            },
            completedSteps = totalSteps,
            totalSteps = totalSteps,
            lastStepResult = lastResult,
            goalVerified = goalProven
        )
    }

    private suspend fun persistVerifiedPlannerExperience(context: Context, task: PlannerEntity, steps: List<PlanStep>) {
        val memory = memoryManager ?: return
        if (PlannerCompletionPolicy.pending(context,task,steps)) return
        if (GoalCoveragePolicy.requiredOutcomes(task.userGoal).isEmpty()) return
        val scope = try { UserPrefs(context).currentChatHistoryScope() } catch (_: Exception) { null } ?: return
        for (step in steps) {
            if (step.dAttestationAttemptId.isBlank() || step.dAttestationOperationId != task.taskId ||
                step.dAttestationProfileId != scope.profileId || step.dAttestationProfileSessionId != scope.sessionId ||
                step.dAttestationProfileGeneration != scope.generation
            ) continue
            val targetPackage = step.dAttestationTargetPackage.takeIf { it.isNotBlank() }
            val expected = AttemptRequest(
                operationId = step.dAttestationOperationId, taskId = task.taskId, stepId = step.stepId,
                action = step.action, target = step.target, targetPackage = targetPackage,
                grantId = step.dAttestationGrantId.takeIf { it.isNotBlank() },
                authorizationGeneration = step.dAttestationAuthorizationGeneration,
                profileId = step.dAttestationProfileId, profileSessionId = step.dAttestationProfileSessionId,
                profileGeneration = step.dAttestationProfileGeneration
            )
            val attempt = AttestationAuthority.resumeAttempt(context, step.dAttestationAttemptId, expected) ?: continue
            val proof = OutcomeEvidencePolicy.plannerGoalProof(task.userGoal, task.taskId, step, attempt) ?: continue
            val attestation = AttestationAuthority.issue(context, attempt, proof, task.userGoal) ?: continue
            try {
                memory.persistDVerifiedExperience(context, DVerifiedExperienceRequest(
                    handle = attestation.handle, operationId = task.taskId, taskId = task.taskId,
                    stepId = step.stepId, action = step.action, target = step.target, targetPackage = targetPackage,
                    grantId = expected.grantId, authorizationGeneration = expected.authorizationGeneration,
                    profileId = scope.profileId, profileSessionId = scope.sessionId, profileGeneration = scope.generation
                ))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "PLANNER_D_E1_EXPERIENCE_PROJECTION_DEFERRED", error)
            }
        }
    }

    private suspend fun awaitPostActionDigest(observationToken: Long): ScreenDigest? {
        val timeoutMs = ScreenObservationStore.DEFAULT_AWAIT_TIMEOUT_MS
        val waitOverride = observationWaitOverride
        if (waitOverride != null) {
            waitOverride(observationToken, timeoutMs)
            return ScreenObservationStore.latestAfter(observationToken)?.let {
                ScreenDigest(it.packageName, it.lines, it.elements)
            }
        }

        // First wait for a debounced Accessibility event snapshot. If the app emits no
        // usable event (custom canvas/WebView/quiet UI), perform one read-only INSPECT.
        // This fallback never repeats the action and still leaves unchanged outcomes uncertain.
        val eventSnapshot = ScreenObservationStore.awaitNewerThan(
            observationToken,
            timeoutMs = timeoutMs
        )
        if (!ScreenObservationStore.current(observationToken)) return null
        return eventSnapshot?.let { ScreenDigest(it.packageName, it.lines, it.elements) }
            ?: try {
                actionExecutor.observeScreen()
            } catch (error: Exception) {
                Log.w(TAG, "POST_ACTION_INSPECT_FALLBACK_FAILED", error)
                null
            }
    }

    /** A post-action blocker means the action may have run, but the UI chain must stop as uncertain. */
    private fun postActionScreenBlock(
        action: String,
        target: String,
        digest: ScreenDigest
    ): ActionResult? {
        val verdict = ScreenGuard.assess(digest)
        if (!verdict.blocked) return null
        return ActionResult(
            ActionStatus.RESULT_UNKNOWN,
            "Aksi '$action' sudah dipanggil, tetapi layar sesudah aksi terhalang: ${verdict.reason}. aSu menghentikan langkah berikutnya; perlu INSPECT.\n${digest.render()}",
            action = action,
            target = target,
            packageName = digest.packageName
        )
    }

    private fun guardScreen(
        action: String,
        target: String,
        context: Context,
        userGoal: String = ""
    ): ActionResult? {
        var digest = try { actionExecutor.observeScreen() } catch (_: Exception) { null }
            ?: return ActionResult(
                ActionStatus.RESULT_UNKNOWN,
                "Snapshot layar tidak tersedia; aSu tidak menjalankan '$action'. Jalankan observeScreen atau aktifkan kembali Aksesibilitas sebelum melanjutkan.",
                action = action, target = target
            )
        if (digest.packageName.isBlank()) {
            return ActionResult(
                ActionStatus.RESULT_UNKNOWN,
                "Identitas aplikasi aktif tidak dapat dipastikan; aSu tidak menjalankan '$action'. Perlu INSPECT.",
                action = action, target = target, packageName = digest.packageName
            )
        }

        var verdict = ScreenGuard.assess(digest)
        if (verdict.blocked) {
            return ActionResult(
                ActionStatus.RESULT_UNKNOWN,
                "Layar terhalang sebelum '$action': ${verdict.reason}. Aksi tidak dijalankan; perlu INSPECT.\n${digest.render()}",
                action = action, target = target, packageName = digest.packageName
            )
        }

        if (SystemUiQuickSettingsPolicy.isExpandedQuickSettings(digest)) {
            // A single Back is permitted only for a positively identified expanded shade.
            if (action !in setOf(ToolRegistry.OPEN_APP, ToolRegistry.CLICK_TEXT)) {
                return ActionResult(
                    ActionStatus.RESULT_UNKNOWN,
                    "Panel Quick Settings terdeteksi. aSu tidak menjalankan '$action' pada layar sistem; perlu INSPECT.",
                    action = action, target = target, packageName = digest.packageName
                )
            }
            val dismissed = actionExecutor.executeActionAfterScreenGuard(
                action = ToolRegistry.GLOBAL_BACK,
                target = "",
                context = context,
                details = "Menutup panel Quick Settings yang terdeteksi"
            )
            if (dismissed.status != ActionStatus.SUCCEEDED) {
                return ActionResult(
                    ActionStatus.RESULT_UNKNOWN,
                    "Panel Quick Settings terdeteksi, tetapi tidak berhasil ditutup. Tidak ada aksi aplikasi yang dijalankan.",
                    action = action, target = target, packageName = digest.packageName
                )
            }

            digest = try { actionExecutor.observeScreen() } catch (_: Exception) { null }
                ?: return ActionResult(
                    ActionStatus.RESULT_UNKNOWN,
                    "Panel ditutup, tetapi layar aplikasi belum dapat diamati ulang. Aksi tidak diteruskan.",
                    action = action, target = target
                )
            if (digest.packageName.isBlank() ||
                digest.packageName.equals("com.android.systemui", ignoreCase = true)
            ) {
                return ActionResult(
                    ActionStatus.RESULT_UNKNOWN,
                    "Setelah menutup panel, aplikasi tujuan belum kembali menjadi layar depan. Aksi tidak diteruskan.",
                    action = action, target = target, packageName = digest.packageName
                )
            }
            verdict = ScreenGuard.assess(digest)
            if (verdict.blocked) {
                return ActionResult(
                    ActionStatus.RESULT_UNKNOWN,
                    "Setelah panel ditutup, layar masih terhalang: ${verdict.reason}. Perlu INSPECT.",
                    action = action, target = target, packageName = digest.packageName
                )
            }
        }

        if (digest.lines.isEmpty()) {
            if (actionExecutor.allowsOpaqueCameraTap(action, target, userGoal, digest)) return null
            return ActionResult(
                ActionStatus.RESULT_UNKNOWN,
                "Snapshot layar tidak lengkap; aSu tidak menjalankan '$action' demi mencegah salah sasaran. Perlu INSPECT.",
                action = action, target = target, packageName = digest.packageName
            )
        }
        if (action == ToolRegistry.CLICK_TEXT && !ScreenGuard.containsVisibleTarget(digest, target)) {
            return ActionResult(
                ActionStatus.FAILED,
                "Teks \"$target\" tidak ditemukan pada layar aplikasi aktif setelah INSPECT Quick Settings. Gunakan hanya label yang benar-benar terlihat.",
                action = action, target = target, packageName = digest.packageName, failureSignal = FailureSignal.MISSING_LABEL
            )
        }
        return null
    }

    private fun approvalDetails(task: PlannerEntity, step: PlanStep): String =
        GoalCoveragePolicy.approvalDetailsFor(task.userGoal, step,
            if (step.action == ToolRegistry.CLICK_TEXT || step.action == ToolRegistry.TAP_AT)
                MessageContinuation.application(task) else "")

    private suspend fun persistPlannerTask(context: Context, expected: PlannerEntity, task: PlannerEntity) {
        if (plannerDao.updateTaskIfActive(expected, task) != 1) {
            // The only merge permitted is a stop request on the exact dispatched step.
            // Never retry a dispatch or rebase an old checkpoint on an arbitrary row.
            val stopped = expected.withStopRequest()
            if (stopped != null && (task.status != PlannerStatus.RUNNING ||
                    task.currentStepIndex > expected.currentStepIndex)) {
                val next = task.honorStop(stopped)
                if (plannerDao.compareAndSet(stopped, next) == 1) {
                    com.example.asu.monitor.AsuStatusNotifier.publish(context, next.toTaskStatusSnapshot())
                }
            }
            throw LostCheckpoint()
        }
        com.example.asu.monitor.AsuStatusNotifier.publish(context, task.toTaskStatusSnapshot())
    }

    /**
     * Terminal/provisional goal decisions are compare-and-set against the exact row
     * the planner last observed. A newer cancellation or async transition therefore
     * wins and no success notification is published from stale state.
     */
    private suspend fun persistGoalStateIfUnchanged(
        context: Context,
        observed: PlannerEntity,
        next: PlannerEntity
    ): Boolean {
        if (plannerDao.commitDecision(observed,next) != next) return false
        if (next.status == PlannerStatus.SUCCEEDED && SearchObligations.managed(next)) {
            val unchanged = SearchPublication.observe()
            if (!PlannerCompletionPolicy.publishableSearch(context,next,plannerDao) || !unchanged()) return false
        }
        com.example.asu.monitor.AsuStatusNotifier.publish(context, next.toTaskStatusSnapshot())
        return true
    }

    private suspend fun resultFromPersistedState(
        taskId: String,
        fallbackMessage: String,
        lastResult: ActionResult?
    ): PlanExecutionResult {
        val current = plannerDao.getTask(taskId)
        val steps = current?.parseSteps().orEmpty()
        return PlanExecutionResult(
            taskId = taskId,
            status = current?.status ?: PlannerStatus.FAILED,
            message = current?.checkpoint?.ifBlank { fallbackMessage } ?: fallbackMessage,
            completedSteps = steps.count { it.status == PlannerStatus.SUCCEEDED },
            totalSteps = steps.size,
            lastStepResult = lastResult,
            goalVerified = false
        )
    }

    private fun needsScreenObservation(action: String): Boolean = action in setOf(
        ToolRegistry.OPEN_APP,
        ToolRegistry.OPEN_URI,
        ToolRegistry.TAP_AT,
        ToolRegistry.SWIPE,
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TYPE_TEXT,
        ToolRegistry.SCROLL,
        ToolRegistry.GLOBAL_BACK
    )

    /** Aksi UI berdampak tanpa post-condition tidak boleh dilaporkan sebagai terbukti. */
    internal fun isImpactfulUnverified(step: PlanStep): Boolean =
        PlannerImpactPolicy.isImpactfulUnverified(step)

    /** Downgrade hasil klik berdampak tanpa post-condition menjadi RESULT_UNKNOWN. */
    internal fun unverifiedImpactResult(step: PlanStep, result: ActionResult): ActionResult? =
        PlannerImpactPolicy.unverifiedImpactResult(step, result)

    private fun isolateObserver(cb: ((PlanStep, Int, Int) -> Unit)?): ((PlanStep, Int, Int) -> Unit)? =
        cb?.let { real ->
            { step, current, total ->
                try { real(step, current, total) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "Observer progres gagal; eksekusi tetap lanjut", e) }
            }
        }

    @JvmName("isolateAsyncObserver")
    private fun isolateObserver(cb: ((ActionResult) -> Unit)?): ((ActionResult) -> Unit)? =
        cb?.let { real ->
            { result ->
                try { real(result) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "Observer hasil async gagal; eksekusi tetap lanjut", e) }
            }
        }

    @JvmName("isolateEventObserver")
    private fun isolateObserver(cb: ((PlannerExecutionEvent) -> Unit)?): ((PlannerExecutionEvent) -> Unit)? =
        cb?.let { real ->
            { event ->
                try { real(event) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "Observer event gagal; eksekusi tetap lanjut", e) }
            }
        }

    private enum class UncertainResolution { VERIFIED, SAFE_TO_RETRY, STILL_UNKNOWN }

    /**
     * True bila [step] tertahan HANYA oleh verifikasi musik yang TIDAK PASTI
     * (RESULT_UNKNOWN), langsung maupun transitif. Bila ada dependensi lain yang belum
     * terpenuhi (termasuk verifikasi musik yang GAGAL), hasilnya false sehingga blokir
     * dependensi biasa tetap berlaku (gagal-tertutup).
     *
     * Dipakai agar verifikasi musik yang tidak pasti tidak menghentikan aksi mandiri
     * (mis. rana kamera), sementara langkah yang benar-benar bergantung pada bukti itu
     * tetap tidak dieksekusi dan rencana tetap berakhir gagal-tertutup.
     */
    private fun blockedOnlyByUncertainMusicVerification(step: PlanStep, steps: List<PlanStep>): Boolean =
        blockedOnlyByMusicVerificationState(step, steps, terminal = false)

    /**
     * True bila [step] tertahan HANYA oleh verifikasi musik yang GAGAL/DIBATALKAN/DIBLOKIR
     * (langsung maupun transitif). Bila ada dependensi non-musik yang belum terpenuhi,
     * hasilnya false sehingga blokir dependensi biasa tetap menghentikan rencana
     * (gagal-tertutup).
     *
     * Dipakai agar kegagalan verifikasi musik hanya memblokir CABANG yang benar-benar
     * bergantung padanya, bukan seluruh scheduler: cabang mandiri setelahnya (mis. rana
     * kamera) tetap dieksekusi. Status akhir rencana tetap gagal-tertutup lewat
     * pemeriksaan kelengkapan di akhir loop.
     */
    private fun blockedOnlyByMusicVerificationFailure(step: PlanStep, steps: List<PlanStep>): Boolean =
        blockedOnlyByMusicVerificationState(step, steps, terminal = true)

    /**
     * Inti bersama: apakah seluruh dependensi [step] yang belum SUCCEEDED berasal dari
     * keadaan verifikasi musik yang diminta ([terminal] = gagal/dibatalkan/diblokir, atau
     * tidak pasti). Konsumen transitif (langkah non-musik yang belum selesai karena
     * dirinya tertahan oleh verifikasi musik) ikut dihitung, sehingga cabang dependen
     * berantai tidak menghentikan seluruh rencana.
     */
    private fun blockedOnlyByMusicVerificationState(
        step: PlanStep,
        steps: List<PlanStep>,
        terminal: Boolean
    ): Boolean {
        val byId = steps.associateBy { it.stepId }
        val seen = mutableSetOf<String>()

        fun isMusicStateMatch(dep: PlanStep): Boolean {
            if (!MediaPlaybackVerificationPolicy.isMusicVerificationStep(dep)) return false
            return if (terminal) {
                dep.status == PlannerStatus.FAILED ||
                    dep.status == PlannerStatus.CANCELLED ||
                    dep.status == PlannerStatus.BLOCKED
            } else {
                dep.status == PlannerStatus.RESULT_UNKNOWN
            }
        }

        fun evaluate(current: PlanStep): Pair<Boolean, Boolean> {
            var sawMatch = false
            for (depId in current.dependencies) {
                if (!seen.add(depId)) continue
                val dep = byId[depId] ?: return false to false
                if (dep.status == PlannerStatus.SUCCEEDED) continue
                if (isMusicStateMatch(dep)) {
                    sawMatch = true
                    continue
                }
                if (MediaPlaybackVerificationPolicy.isMusicVerificationStep(dep)) return false to false
                // Dependensi non-musik yang belum selesai: sah HANYA bila dependensi itu
                // sendiri tertahan oleh keadaan verifikasi musik (konsumen transitif).
                val transitiveEligible = if (terminal) dep.status == PlannerStatus.BLOCKED else true
                if (!transitiveEligible) return false to false
                val (ok, subMatch) = evaluate(dep)
                if (!ok) return false to false
                sawMatch = sawMatch || subMatch
            }
            return true to sawMatch
        }

        val (ok, sawMatch) = evaluate(step)
        return ok && sawMatch
    }

    /**
     * Ambil ulang baseline MediaSession dari package pemutar aktual yang baru diketahui
     * setelah `openApp`. Dipanggil SEBELUM aksi pemutaran berjalan, sehingga baseline
     * dan observasi akhir terikat pada identitas target yang sama. Baseline yang sudah
     * memuat identitas package yang sama TIDAK diambil ulang (first-wins), agar resume
     * tidak mengubah baseline dan lagu yang sudah diputar tetap terdeteksi.
     */
    private fun rebaselineForResolvedTarget(
        task: PlannerEntity,
        context: Context,
        resolvedPackage: String
    ) {
        val existing = MusicPlaybackBaselineStore.get(task.taskId)
        val existingIdentity = existing?.state?.let { MusicPlaybackEvidence.identityPackage(it) }
        if (existingIdentity != null && existingIdentity.equals(resolvedPackage, ignoreCase = true)) {
            return
        }
        val state = try {
            MediaSessionPlaybackProbe.current(context, resolvedPackage)
        } catch (error: Exception) {
            Log.w(TAG, "MUSIC_REBASELINE_CHECK_FAILED", error)
            MusicPlaybackEvidence.PlaybackState.Unavailable
        }
        // Bila probe tidak terbaca, jangan timpa baseline yang ada: baseline lama
        // (atau tidak ada) tetap membuat verifikasi gagal-tertutup, sementara menimpa
        // dengan Unavailable dapat membuang identitas target yang sudah benar.
        if (MusicPlaybackEvidence.identityPackage(state) == null) return
        MusicPlaybackBaselineStore.replace(
            task.taskId,
            MusicPlaybackBaselineStore.Baseline(
                state = state,
                expectedTitle = existing?.expectedTitle
                    ?: MusicPlaybackEvidence.extractExpectedTitle(task.userGoal),
                expectedPackage = resolvedPackage
            )
        )
    }

    /**
     * Menyelesaikan langkah RESULT_UNKNOWN tanpa eksekusi buta:
     * 1) post-condition UI terlihat -> dianggap berhasil, kecuali langkah outcome
     *    yang hanya boleh dibuktikan oleh structured outcome evidence;
     * 2) aksi idempotent -> boleh diulang;
     * 3) selain itu tetap tidak pasti.
     */
    private suspend fun resolveUncertainStep(step: PlanStep, goal: String): UncertainResolution {
        // (Workstream A) Verifikasi musik TIDAK PERNAH diselesaikan lewat kecocokan teks
        // layar. Bukti sahnya HANYA MediaSession STATE_PLAYING milik pemutar target
        // (lihat MediaPlaybackVerificationPolicy.verifyObservationFor). Sebelumnya
        // langkah verifikasi musik dengan verifyText yang terlihat dinaikkan menjadi
        // VERIFIED -> SUCCEEDED tanpa bukti pemutaran, sehingga gerbang dependensi
        // terbuka. observeScreen bersifat idempotent dan hanya membaca, jadi pemulihan
        // yang aman adalah mengulang observasi (SAFE_TO_RETRY) agar verifikasi
        // MediaSession benar-benar dijalankan; bila bukti tetap tidak ada, langkah tetap
        // RESULT_UNKNOWN dan aksi dependen tetap diblokir.
        if (step.dispatchStarted == false && MessageContinuation.required(goal, step)) {
            return UncertainResolution.SAFE_TO_RETRY
        }
        val isMusicVerification = MediaPlaybackVerificationPolicy.isMusicVerificationStep(step)
        val isTermux = ToolRegistry.isTermuxBacked(step.action)
        val isOutcomeStep = GoalCoveragePolicy.outcomesAchievedBy(goal, step).isNotEmpty()
        if (!isMusicVerification && !isTermux && !isOutcomeStep && step.verifyText.isNotBlank()) {
            val verification = actionExecutor.verifyVisibleText(
                expectedText = step.verifyText,
                expectedPackage = step.verifyPackage,
                timeoutMs = step.verifyTimeoutMs,
                exact = step.verifyExact
            )
            // Teks layar hanya boleh merekonsiliasi hasil bila benar-benar merupakan
            // post-condition, bukan label kontrol yang ditekan atau teks generik yang
            // sudah ada pada permintaan. Pembacaan layar tetap bukan bukti transisi.
            val baseline = step.preScreenText.takeIf { it.isNotBlank() }
            if (verification == VerifyTextResult.FOUND && RecoveryTextPolicy.admits(step, goal, baseline)) {
                return UncertainResolution.VERIFIED
            }
        }
        // Reopening a foreground app or retransmitting a query is observable,
        // even for tools marked idempotent. Resume uncertain local reads only.
        if (step.action in setOf(ToolRegistry.OPEN_APP, ToolRegistry.WEB_OPEN, ToolRegistry.WEB_SEARCH))
            return UncertainResolution.STILL_UNKNOWN
        return if (ToolRegistry.find(step.action)?.retrySafety == ToolRegistry.RetrySafety.IDEMPOTENT) {
            UncertainResolution.SAFE_TO_RETRY
        } else {
            UncertainResolution.STILL_UNKNOWN
        }
    }

    /**
     * Melanjutkan tugas rencana dari checkpoint terakhir yang belum selesai.
     */
    /** Use the exact reviewed version. executeOwned compares it to Room under the
     * queue lock and claims it with CAS before running the remaining steps. */
    internal suspend fun resumeSnapshot(row: PlannerEntity, context: Context, stopped: () -> Boolean) =
        withContext(ExecutionControl.element(context)) {
            queueExecutionMutex.withLock {
                if (stopped()) ownerBlocked(row)
                else executeOwned(row,context,null,null,null,stopped)
            }
        }

    suspend fun resumeTask(
        taskId: String,
        context: Context,
        onStepProgress: ((step: PlanStep, current: Int, total: Int) -> Unit)? = null,
        onAsyncResult: ((ActionResult) -> Unit)? = null,
        onExecutionEvent: ((PlannerExecutionEvent) -> Unit)? = null,
        shouldStopBeforeNextStep: (() -> Boolean)? = null
    ): PlanExecutionResult = withContext(Dispatchers.Default) {
        val task = plannerDao.getTask(taskId) ?: return@withContext PlanExecutionResult(
            taskId = taskId,
            status = PlannerStatus.FAILED,
            message = "Tugas $taskId tidak ditemukan di database.",
            completedSteps = 0,
            totalSteps = 0
        )

        if (!com.example.asu.chat.ManagedPlan.admitted(context, task, terminalRead = true)) return@withContext ownerBlocked(task)
        if (task.status == PlannerStatus.CANCELLED) {
            return@withContext PlanExecutionResult(
                taskId = taskId,
                status = PlannerStatus.CANCELLED,
                message = "Tugas sudah dibatalkan; tidak ada langkah yang dijalankan.",
                completedSteps = task.parseSteps().count { it.status == PlannerStatus.SUCCEEDED },
                totalSteps = task.parseSteps().size
            )
        }

        if (task.status == PlannerStatus.SUCCEEDED) {
            // (Workstream C / T-1) Terminal SUCCEEDED tidak dipercaya tanpa syarat.
            // GRAF RENCANA harus utuh dan valid untuk SEMUA tugas (bukan hanya yang
            // menuntut bukti pemutaran): rencana kosong/rusak tidak boleh mempertahankan
            // SUCCEEDED. Untuk tugas pemutaran, bukti MediaSession tersimpan juga WAJIB
            // sah untuk konteks saat ini. Bila salah satu tidak terpenuhi, kembalikan
            // keadaan jujur non-sukses tanpa menjalankan ulang efek samping.
            val terminalFailure = validateTerminalSuccess(task, context)
            if (terminalFailure != null) return@withContext terminalFailure
            val steps = task.parseStepsStrict().orEmpty()
            // A terminal SUCCEEDED that includes a screen-text recovery is still not
            // proof of the goal; only the execution status may be reused.
            val recoveredCount = steps.count { it.result == RecoveryTextPolicy.recoveredMessage() }
            return@withContext PlanExecutionResult(
                taskId = taskId,
                status = PlannerStatus.SUCCEEDED,
                message = if (recoveredCount == 0) {
                    "Tugas sudah selesai sebelumnya dan bukti tujuan masih sah."
                } else {
                    "Tugas sudah selesai sebelumnya, tetapi $recoveredCount langkah hanya " +
                        "dipulihkan dari pembacaan layar; tujuan tidak dapat diverifikasi."
                },
                completedSteps = steps.size,
                totalSteps = steps.size,
                goalVerified = recoveredCount == 0
            )
        }

        // A complete set of receipts whose source disappeared is not a new stage.
        if (SearchObligations.current(task)?.complete == true && plannerDao.searchSnapshot(task) == null)
            return@withContext resultFromPersistedState(taskId, "Periksa sumber pencarian.", null)
                .copy(status = PlannerStatus.RESULT_UNKNOWN, message = "Bukti sumber belum sah. Pencarian tidak diulang.")
        queueExecutionMutex.withLock {
            executeOwned(task, context, onStepProgress, onAsyncResult, onExecutionEvent, shouldStopBeforeNextStep)
        }
    }

    /**
     * (F1) Bukti pemutaran yang berstatus SUCCEEDED tetapi TIDAK terikat pada generasi
     * rencana/anchor aktif (mis. bukti generasi lama setelah replan, atau bukti legacy
     * tanpa pengikatan) TIDAK boleh dianggap memuaskan dependensi. Langkah verifikasi
     * seperti itu diturunkan ke RESULT_UNKNOWN agar diobservasi ulang secara read-only
     * (`observeScreen` bersifat idempoten) dan langkah dependen tetap digerbang.
     *
     * Aksi pemutaran non-idempoten TIDAK PERNAH dijalankan ulang. Rencana dengan bukti
     * yang sah tidak berubah (idempoten), sehingga resume biasa tidak menambah observasi.
     */
    private fun reconcileStaleMusicVerification(task: PlannerEntity, context: Context): PlannerEntity {
        if (!MediaPlaybackVerificationPolicy.requiresPlaybackProofFor(task)) return task
        val steps = task.parseSteps().toMutableList()
        val verifyIndex = steps.indexOfFirst {
            MediaPlaybackVerificationPolicy.isMusicVerificationStep(it) && it.status == PlannerStatus.SUCCEEDED
        }
        if (verifyIndex < 0) return task
        val requested = MusicPlayerTargetResolver.resolveMentionedPlayer(task.userGoal)
        val targetPackage = resolvePlanPlaybackTargetPackage(task, requested, context)
        if (MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepFor(task, targetPackage)) return task
        val stale = steps[verifyIndex]
        steps[verifyIndex] = stale.copy(
            status = PlannerStatus.RESULT_UNKNOWN,
            evidenceBinding = "",
            result = "Bukti pemutaran sebelumnya tidak terikat pada generasi rencana/anchor saat ini; " +
                "observasi MediaSession diulang sebelum aksi dependen."
        )
        return task.copy(stepsJson = PlannerEntity.serializeSteps(steps))
    }

    private fun resolvePlanPlaybackTargetPackage(
        task: PlannerEntity,
        requestedPackage: String? = null,
        context: Context? = null
    ): String? = requestedPackage?.takeIf { it.isNotBlank() }
        ?: MusicPlayerTargetResolver.resolveMentionedPlayer(task.userGoal)
        ?: MusicPlaybackTargetStore.get(task.taskId)
        ?: MusicPlaybackBaselineStore.get(task.taskId)?.expectedPackage
        ?: MusicPlayerTargetResolver.resolve(
            MusicPlaybackIntent.resolveUniquePlayerTarget(task.parseSteps()) ?: "",
            context
        )

    /**
     * (Workstream C / D-3 §17-18 / T-1) Validasi terminal untuk tugas berstatus
     * SUCCEEDED. Mengembalikan hasil non-sukses bila:
     *  - struktur graf rencana tersimpan tidak valid (universal, SEMUA tugas) — T-1/§18;
     *  - untuk tugas yang menuntut bukti pemutaran: langkah verifikasi MediaSession
     *    hilang, atau bukti tersimpan tidak sah untuk konteks saat ini (target/judul/anchor).
     * Mengembalikan null bila status SUCCEEDED sah.
     *
     * Tidak pernah menjalankan ulang aksi eksternal dan tidak memicu rantai lanjutan;
     * hanya merekonsiliasi status dan mempertahankan riwayat checkpoint/bukti.
     *
     * §17: bila penulisan rekonsiliasi GAGAL, tugas tidak boleh dikembalikan/diklaim
     * SUCCEEDED. Kegagalan dipropagasikan apa adanya (tidak ditelan), sehingga pemanggil
     * melihat kegagalan persistensi, bukan sukses palsu; resume berikutnya memvalidasi
     * ulang status tersimpan alih-alih mempercayai sukses lama.
     */
    internal suspend fun validateTerminalSuccess(
        task: PlannerEntity,
        context: Context
    ): PlanExecutionResult? {
        // (T-1) Integritas graf terminal berlaku untuk SEMUA tugas, bukan hanya yang
        // menuntut bukti pemutaran. Rencana kosong/rusak/terpotong tidak boleh
        // mempertahankan SUCCEEDED, dan data mentah dipertahankan apa adanya (tidak
        // diganti rencana kosong maupun prefiks valid).
        val strictSteps = task.parseStepsStrict()
        if (strictSteps == null) {
            return reconcileTerminalNonSuccess(
                task = task,
                context = context,
                message = "Tugas ditandai selesai, tetapi struktur rencana tersimpan tidak valid " +
                    "(kosong, id/dependensi rusak, atau JSON tidak lengkap). aSu tidak mengklaim sukses tanpa graf yang sah; " +
                    "data mentah dipertahankan untuk pemulihan.",
                reconcileSteps = false
            )
        }

        // A structurally valid graph is not proof that every mandatory step
        // completed. A SUCCEEDED row with PLANNED/RUNNING/WAITING/UNKNOWN/FAILED/
        // BLOCKED/CANCELLED steps is contradictory and must not be published as
        // verified completion. There is no optional-step contract in this repo.
        val incompleteSteps = strictSteps.filter { it.status != PlannerStatus.SUCCEEDED }
        if (incompleteSteps.isNotEmpty()) {
            val detail = incompleteSteps.joinToString(", ") { "${it.stepId}:${it.status}" }
            return reconcileTerminalNonSuccess(
                task = task,
                context = context,
                message = "Tugas ditandai selesai, tetapi langkah wajib belum selesai ($detail). " +
                    "aSu menurunkan status tanpa mengulang aksi; langkah dan evidence dipertahankan untuk pemulihan.",
                reconcileSteps = false
            )
        }

        val stageLedger = MandateEvidence.ledger(task, context)
        if (stageLedger.wantsContinue) {
            return reconcileTerminalNonSuccess(
                task = task,
                context = context,
                message = "Tugas ditandai selesai, tetapi rantai tahap masih ingin melanjutkan. " +
                    "Tahap persiapan bukan penyelesaian tujuan; status diturunkan tanpa mengulang aksi.",
                reconcileSteps = false
            )
        }
        if (PlannerCompletionPolicy.pending(context,task,strictSteps) ||
            !PlannerCompletionPolicy.publishableSearch(context,task,plannerDao)) {
            return reconcileTerminalNonSuccess(
                task = task,
                context = context,
                message = "Tugas ditandai selesai, tetapi tindakan yang mengubah keadaan belum memiliki " +
                    "pemeriksaan read-only akhir. aSu tidak mengklaim sukses tanpa verifikasi.",
                reconcileSteps = false
            )
        }
        val requiredOutcomes = GoalCoveragePolicy.requiredOutcomes(task.userGoal)
        if (requiredOutcomes.isNotEmpty()) {
            val proven = GoalCoveragePolicy.provenOutcomes(
                task.userGoal,
                strictSteps,
                task.taskId,
                priorDraftAvailable = stageLedger.draftProven
            ) + stageLedger.provenOutcomes
            val missing = requiredOutcomes - proven
            if (missing.isNotEmpty()) {
                return reconcileTerminalNonSuccess(
                    task = task,
                    context = context,
                    message = "Tugas ditandai selesai, tetapi tujuan belum terbukti karena bukti hasil terminal tidak sah atau sudah tidak berlaku untuk: " +
                        missing.joinToString(", ") { it.description } +
                        ". aSu menurunkan status ke RESULT_UNKNOWN tanpa mengulang aksi; " +
                        "checkpoint dan riwayat evidence dipertahankan.",
                    reconcileSteps = true
                )
            }
        }

        // Tugas non-pemutaran: cukup lolos integritas graf dan bukti outcome (bila ada).
        if (!MediaPlaybackVerificationPolicy.requiresPlaybackProof(task.userGoal, strictSteps)) return null

        if (!MediaPlaybackVerificationPolicy.hasPlaybackVerificationStep(strictSteps)) {
            return reconcileTerminalNonSuccess(
                task = task,
                context = context,
                message = "Tugas ditandai selesai, tetapi langkah verifikasi MediaSession tidak ada. " +
                    "aSu tidak mengklaim pemutaran berhasil tanpa bukti.",
                reconcileSteps = false
            )
        }
        val targetPackage = resolvePlanPlaybackTargetPackage(task, context = context)
        if (MediaPlaybackVerificationPolicy.hasVerifiedPlaybackStepForTerminal(task, targetPackage)) return null
        val message = "Tugas ditandai selesai, tetapi bukti pemutaran tidak sah untuk konteks saat ini " +
            "(target/judul berubah, bukti tidak terikat pada pemutar target, atau anchor bukan lagi " +
            "anchor tunggal yang dipilih resolver ketat). aSu tidak mengklaim sukses tanpa bukti."
        return reconcileTerminalNonSuccess(
            task = task,
            context = context,
            message = message,
            reconcileSteps = true
        )
    }

    /**
     * (P2-2) Gagal-tertutup untuk rencana tersimpan yang tidak lolos validasi ketat.
     * Tidak ada aksi yang didispatch, tidak ada prefiks valid yang dieksekusi, dan
     * stepsJson ASLI TIDAK PERNAH ditulis ulang (tidak dipangkas/dinormalisasi). Status
     * tugas ditandai FAILED agar rencana rusak tidak dapat dieksekusi ulang.
     */
    private suspend fun failClosedOnInvalidStoredPlan(
        task: PlannerEntity,
        context: Context
    ): PlanExecutionResult {
        val failureMessage = "Data langkah rencana kosong atau rusak; eksekusi dihentikan demi keamanan."
        val rejectedTask = task.copy(
            status = PlannerStatus.FAILED,
            checkpoint = failureMessage,
            errorSummary = failureMessage,
            updatedAt = System.currentTimeMillis()
        )
        persistPlannerTask(context, task, rejectedTask)
        return PlanExecutionResult(
            taskId = task.taskId,
            status = PlannerStatus.FAILED,
            message = failureMessage,
            completedSteps = 0,
            totalSteps = 0
        )
    }

    /**
     * (§17-18) Rekonsiliasi tugas terminal non-sukses: turunkan semua langkah verifikasi
     * musik yang SUCCEEDED ke RESULT_UNKNOWN dan buang pengikatan bukti yang tidak sah,
     * lalu persistkan status non-sukses. Bila [reconcileSteps] false, struktur langkah
     * dibiarkan apa adanya (mis. JSON rusak yang tidak dapat di-parse) dan hanya status
     * tingkat tugas yang direkonsiliasi.
     *
     * Kegagalan persistensi DIPROPAGASIKAN (bukan ditelan): aSu tidak boleh mengembalikan
     * atau mengklaim SUCCEEDED terminal ketika bukti tidak sah dan penulisan rekonsiliasi
     * gagal. Pemanggil melihat kegagalan itu, bukan sukses palsu.
     */
    private suspend fun reconcileTerminalNonSuccess(
        task: PlannerEntity,
        context: Context,
        message: String,
        reconcileSteps: Boolean
    ): PlanExecutionResult {
        val steps = if (reconcileSteps) task.parseStepsStrict().orEmpty() else emptyList()
        val demoted = if (reconcileSteps) {
            steps.map {
                val musicStale = MediaPlaybackVerificationPolicy.isMusicVerificationStep(it) &&
                    it.status == PlannerStatus.SUCCEEDED
                val outcomeStale = it.status == PlannerStatus.SUCCEEDED &&
                    GoalCoveragePolicy.outcomesAchievedBy(task.userGoal, it).isNotEmpty() &&
                    !OutcomeEvidencePolicy.hasVerifiedEvidence(task.userGoal, it, task.taskId)
                when {
                    musicStale || outcomeStale -> it.copy(
                        status = PlannerStatus.RESULT_UNKNOWN,
                        evidenceBinding = if (musicStale) "" else it.evidenceBinding,
                        result = if (outcomeStale) {
                            "Bukti hasil terminal tidak sah, hilang, kedaluwarsa, atau tidak terikat pada tugas/langkah ini; " +
                                "status diturunkan dan evidence dipertahankan untuk audit."
                        } else {
                            "Bukti pemutaran terminal tidak sah untuk konteks saat ini; observasi MediaSession diulang."
                        }
                    )
                    else -> it
                }
            }
        } else {
            emptyList()
        }
        val preservedCheckpoint = if (task.checkpoint.isBlank() || task.checkpoint == message) {
            message
        } else {
            "${task.checkpoint} | $message"
        }
        val reconciled = task.copy(
            status = PlannerStatus.RESULT_UNKNOWN,
            stepsJson = if (reconcileSteps) PlannerEntity.serializeSteps(demoted) else task.stepsJson,
            checkpoint = preservedCheckpoint,
            errorSummary = message,
            updatedAt = System.currentTimeMillis()
        )
        val changed = plannerDao.compareAndSet(task, reconciled)
        if (changed != 1) {
            return resultFromPersistedState(task.taskId, message, null)
        }
        com.example.asu.monitor.AsuStatusNotifier.publish(context, reconciled.toTaskStatusSnapshot())
        return PlanExecutionResult(
            taskId = task.taskId,
            status = PlannerStatus.RESULT_UNKNOWN,
            message = message,
            completedSteps = if (reconcileSteps) demoted.count { it.status == PlannerStatus.SUCCEEDED } else 0,
            totalSteps = if (reconcileSteps) demoted.size else task.parseSteps().size
        )
    }

    /**
     * Persists a terminal result from an asynchronous action after validating
     * the task and step checkpoint identity.
     */
    suspend fun updateStepFromAsyncResult(
        taskId: String,
        stepIndex: Int,
        result: ActionResult,
        expectedStepId: String? = null,
        cancellationRequested: Boolean = false,
        context: Context? = null
    ): PlannerEntity? = asyncResultCoordinator.updateStepFromAsyncResult(
        taskId = taskId,
        stepIndex = stepIndex,
        result = result,
        expectedStepId = expectedStepId,
        cancellationRequested = cancellationRequested,
        context = context
    )


    /** Callback Termux hanya memperbarui checkpoint; antrean utama yang melanjutkan rencana. */
    private fun handleAsyncResult(
        admission: ExecutionControl.Ticket,
        session: com.example.asu.prefs.ChatHistoryScope?,
        taskId: String,
        stepIndex: Int,
        stepId: String,
        result: ActionResult,
        context: Context,
        onStepProgress: ((PlanStep, Int, Int) -> Unit)?,
        onAsyncResult: ((ActionResult) -> Unit)?,
        onExecutionEvent: ((PlannerExecutionEvent) -> Unit)?,
        shouldStopBeforeNextStep: (() -> Boolean)?
    ) {
        val scope = asyncCallbackScopeOverride
            ?: (context.applicationContext as? AsuApplication)?.applicationScope
        if (scope == null) {
            Log.e(TAG, "ASYNC_RESULT_SCOPE_UNAVAILABLE; callback is ignored fail-closed")
            return
        }

        if (!ExecutionControl.valid(context, admission)) return
        scope.launch(ExecutionControl.element(admission)) {
            try {
                // Room invalidation emits the persisted transition; no fixed delay/polling loop.
                // Terminal or superseded tasks also release the waiter without applying stale data.
                val observedTask = withTimeoutOrNull(ASYNC_RESULT_CHECKPOINT_TIMEOUT_MS) {
                    plannerDao.observeTask(taskId).first { candidate ->
                        if (candidate == null) {
                            true
                        } else {
                            val candidateStep = candidate.parseSteps().getOrNull(stepIndex)
                            candidate.status != PlannerStatus.RUNNING ||
                                candidateStep == null ||
                                candidateStep.stepId != stepId ||
                                candidateStep.status == PlannerStatus.WAITING_RESULT ||
                                candidateStep.status == PlannerStatus.RESULT_UNKNOWN
                        }
                    }
                } ?: return@launch

                if (!ExecutionControl.allowed(context) || session != null && UserPrefs(context).recoveryScope() != session) return@launch
                val callbackStep = observedTask.parseSteps().getOrNull(stepIndex) ?: return@launch
                if (callbackStep.stepId != stepId) return@launch
                if (observedTask.status !in listOf(PlannerStatus.WAITING_RESULT, PlannerStatus.RESULT_UNKNOWN) ||
                    callbackStep.status !in listOf(PlannerStatus.WAITING_RESULT, PlannerStatus.RESULT_UNKNOWN)
                ) return@launch

                val cancellationBeforeCommit = stopRequested(shouldStopBeforeNextStep)
                val effectiveResult = PlannerImpactPolicy.unverifiedImpactResult(callbackStep, result) ?: result
                var updated = updateStepFromAsyncResult(
                    taskId = taskId,
                    stepIndex = stepIndex,
                    result = effectiveResult,
                    expectedStepId = stepId,
                    cancellationRequested = cancellationBeforeCommit,
                    context = context
                ) ?: return@launch

                // The stop flag can flip after the first check. Convert the exact READY
                // checkpoint to CANCELLED with a second CAS before considering queue resume.
                if (updated.status == PlannerStatus.READY && stopRequested(shouldStopBeforeNextStep)) {
                    if (plannerDao.cancelObserved(updated) != StopResult.CANCELLED) return@launch
                    updated = plannerDao.getTask(taskId) ?: return@launch
                }

                if (!ExecutionControl.allowed(context)) return@launch
                try {
                    com.example.asu.monitor.AsuStatusNotifier.publish(context, updated.toTaskStatusSnapshot())
                } catch (error: Exception) {
                    Log.w(TAG, "ASYNC_RESULT_STATUS_NOTIFICATION_FAILED taskId=$taskId", error)
                }
                val persistedStep = updated.parseSteps().getOrNull(stepIndex)
                val callbackResult = if (persistedStep?.status == PlannerStatus.RESULT_UNKNOWN &&
                    effectiveResult.status == ActionStatus.SUCCEEDED
                ) {
                    effectiveResult.copy(
                        status = ActionStatus.RESULT_UNKNOWN,
                        message = persistedStep.result
                    )
                } else effectiveResult
                if (!ExecutionControl.allowed(context) || session != null && UserPrefs(context).recoveryScope() != session) return@launch
                onAsyncResult?.invoke(callbackResult)
                if (ExecutionControl.allowed(context) && callbackResult.status == ActionStatus.SUCCEEDED &&
                    updated.status == PlannerStatus.READY &&
                    !stopRequested(shouldStopBeforeNextStep)
                ) {
                    executeQueuedPlan(updated, context, onStepProgress, onAsyncResult, onExecutionEvent, shouldStopBeforeNextStep)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "ASYNC_RESULT_CALLBACK_FAILED taskId=$taskId stepId=$stepId", error)
            }
        }
    }

    /**
     * Recover durable task checkpoints after an app-process interruption.
     * External Termux work is reconciled before a resume decision is persisted.
     */
    suspend fun recoverInterruptedTasks(
        termuxJobLookup: (suspend (taskId: String, stepId: String) -> TermuxJobEntity?)? = null
    ): List<PlannerEntity> = taskRecoveryCoordinator.recoverInterruptedTasks(termuxJobLookup)


    internal suspend fun recoverOwned(context: Context, admitted: (PlannerEntity) -> Boolean,
        lookup: suspend (String, String) -> TermuxJobEntity?) =
        taskRecoveryCoordinator.recoverInterruptedTasks(lookup, admitted, context)

    suspend fun pruneOldHistory(keep: Int = HISTORY_RETENTION): Int =
        queueCoordinator.pruneOldHistory(keep)

    suspend fun enqueueTask(task: PlannerEntity, priority: Int = task.priority): PlannerEntity =
        queueCoordinator.enqueueTask(task, priority)

    suspend fun cancelQueuedTask(taskId: String): Boolean =
        queueCoordinator.cancelQueuedTask(taskId)

    private fun searchChainId(task: PlannerEntity) =
        org.json.JSONObject(task.stageChainState).getString("chainId")

    suspend fun getQueuedTasks(): List<PlannerEntity> = queueCoordinator.getQueuedTasks()

    suspend fun setTaskPriority(taskId: String, priority: Int): PlannerEntity? =
        queueCoordinator.setTaskPriority(taskId, priority)

    suspend fun setTaskPriority(expected: PlannerEntity, priority: Int): PlannerEntity? =
        queueCoordinator.setTaskPriority(expected, priority)

    suspend fun executeQueuedPlan(
        task: PlannerEntity,
        context: Context,
        onStepProgress: ((step: PlanStep, current: Int, total: Int) -> Unit)? = null,
        onAsyncResult: ((ActionResult) -> Unit)? = null,
        onExecutionEvent: ((PlannerExecutionEvent) -> Unit)? = null,
        shouldStopBeforeNextStep: (() -> Boolean)? = null
    ): PlanExecutionResult = withContext(ExecutionControl.element(context)) {
        queueCoordinator.executeQueuedPlan(
            task, context, onStepProgress, onAsyncResult, onExecutionEvent, shouldStopBeforeNextStep
        )
    }

    suspend fun getRecentTasks(limit: Int = 5): List<PlannerEntity> =
        queueCoordinator.getRecentTasks(limit)

    companion object {
        private const val TAG = "MultiStepPlanner"
        private const val MAX_PLAN_STEPS = 50
        private const val HISTORY_RETENTION = 200
        private val UI_GUARDED_ACTIONS = setOf(
            ToolRegistry.OPEN_URI, ToolRegistry.TAP_AT, ToolRegistry.SWIPE,
            ToolRegistry.CLICK_TEXT, ToolRegistry.TYPE_TEXT, ToolRegistry.SCROLL
        )
        private const val MAX_STEP_RESULT_CHARS = 40_000
        private const val ASYNC_RESULT_CHECKPOINT_TIMEOUT_MS = 2_000L
    }
}
