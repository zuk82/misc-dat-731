package com.example.asu.chat

import com.example.asu.llm.TurnModality

import androidx.room.withTransaction
import com.example.asu.chat.SearchHandoff.Outcome
import com.example.asu.planner.SearchObligations
import android.content.Context
import com.example.asu.ChatOwner
import com.example.asu.core.DeliveryAuthority
import com.example.asu.awareness.DeviceObservation.Use
import kotlinx.coroutines.async
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.AsuApplication
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.AppResolver
import com.example.asu.executor.MusicPlayerTargetResolver
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.GoalAttestation
import com.example.asu.policy.LiveAttempt
import com.example.asu.policy.SingleActionProof
import com.example.asu.policy.AttemptRequest
import com.example.asu.policy.TaskGrantStore
import com.example.asu.policy.AuthorizationGeneration
import com.example.asu.llm.AiBrain
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.ConversationClauses
import kotlinx.coroutines.ensureActive
import com.example.asu.llm.BrainResponse
import com.example.asu.llm.BrainSource
import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.OpeningContext
import com.example.asu.ExecutionControl
import com.example.asu.llm.TwoBrainRouter
import com.example.asu.specialist.LocalTextReview
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.core.DVerifiedExperienceRequest
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ChatDao
import com.example.asu.memory.MessageEntity
import com.example.asu.data.TermuxJobManager
import com.example.asu.core.AsuMode
import com.example.asu.monitor.InteractionSession
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.ModeGate
import com.example.asu.core.ModeGateDecision
import com.example.asu.core.ModeAction
import com.example.asu.monitor.OneShotGrantStore
import com.example.asu.planner.MultiStepPlanner
import com.example.asu.planner.RecoveryPolicy
import com.example.asu.planner.RecoveryLog
import com.example.asu.planner.cancelObserved
import com.example.asu.observe.ScreenGuard
import com.example.asu.observe.MusicPlaybackEvidence
import com.example.asu.observe.MusicPlaybackTargetStore
import com.example.asu.accessibility.MediaSessionPlaybackProbe
import com.example.asu.planner.StopResult
import com.example.asu.planner.GoalCoveragePolicy
import com.example.asu.planner.MandateEvidence
import com.example.asu.planner.GoalExecutionState
import com.example.asu.planner.GoalOutcomeGate
import com.example.asu.planner.IntentConstraintPolicy
import com.example.asu.planner.MediaPlaybackVerificationPolicy
import com.example.asu.planner.OutcomeEvidencePolicy
import com.example.asu.planner.MusicPlanCompletenessPolicy
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerExecutionEvent
import com.example.asu.planner.PlannerResultSemantics
import com.example.asu.planner.PlannerStatus
import com.example.asu.planner.PlannerCompletionPolicy
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalNotifier
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.asContextElement
import org.json.JSONObject
import java.util.Locale
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

interface ChatOrchestratorListener {
    /** Snapshot only. Concrete views also guard the synchronous take on Main. */
    fun readyForResult(): Boolean = true
    fun audioUncertain(): Boolean = (this as? SpeechSink)?.uncertainEnqueue() == true
    fun confirmsAudioQueue(): Boolean = this is SpeechSink
    fun onLocalReady(channel: LocalChannel, take: () -> String?): Boolean {
        if (!readyForResult()) return false
        val binding = if (channel == LocalChannel.SPEECH) MessageBinding() else null
        val text = take() ?: return false
        when (channel) {
            LocalChannel.USER -> onUserMessageAdded(text)
            LocalChannel.CHAT -> onAiMessageAdded(text)
            LocalChannel.UPDATE -> onAiMessageUpdated(text)
            LocalChannel.SPEECH -> if (this is SpeechSink) return enqueue(text, binding!!) else onSpeechRequested(text)
        }
        return true
    }

    fun onUserMessageAdded(text: String)
    fun onAiMessageAdded(text: String)
    fun onAiMessageUpdated(text: String)
    fun onSpeechRequested(text: String)
    fun onProcessingStateChanged(isProcessing: Boolean)
    /** No text crosses the dispatcher boundary as an accepted result. The actual
     * recipient takes a one-use offer synchronously, then renders the accepted text. */
    fun onSearchReady(speech: Boolean, take: () -> String?): Boolean {
        if (!readyForResult()) return false
        val binding = if (speech) MessageBinding() else null
        val text = take() ?: return false
        if (speech && this is SpeechSink) return enqueue(text, binding!!)
        if (speech) onSpeechRequested(text) else onAiMessageAdded(text)
        return true
    }

    fun onChatHistoryScopeChanged() {}
    fun onModeActivationRequested(action: String, target: String, details: String, onActivate: () -> Unit) {}
}

/** A process-owned task chain must never keep a Fragment or Activity alive. */
private class WeakChatOrchestratorListener(delegate: ChatOrchestratorListener) : ChatOrchestratorListener {
    private val delegateRef = WeakReference(delegate)
    override fun audioUncertain() = delegateRef.get()?.audioUncertain() != false
    override fun confirmsAudioQueue() = delegateRef.get()?.confirmsAudioQueue() == true
    override fun readyForResult() = delegateRef.get()?.readyForResult() == true
    override fun onLocalReady(channel: LocalChannel, take: () -> String?) =
        delegateRef.get()?.onLocalReady(channel, take) == true

    override fun onUserMessageAdded(text: String) { delegateRef.get()?.onUserMessageAdded(text) }
    override fun onAiMessageAdded(text: String) { delegateRef.get()?.onAiMessageAdded(text) }
    override fun onAiMessageUpdated(text: String) { delegateRef.get()?.onAiMessageUpdated(text) }
    override fun onSpeechRequested(text: String) { delegateRef.get()?.onSpeechRequested(text) }
    override fun onProcessingStateChanged(isProcessing: Boolean) { delegateRef.get()?.onProcessingStateChanged(isProcessing) }
    override fun onSearchReady(speech: Boolean, take: () -> String?) =
        delegateRef.get()?.onSearchReady(speech, take) == true
    override fun onChatHistoryScopeChanged() { delegateRef.get()?.onChatHistoryScopeChanged() }
    override fun onModeActivationRequested(action: String, target: String, details: String, onActivate: () -> Unit) {
        delegateRef.get()?.onModeActivationRequested(action, target, details, onActivate)
    }
}

/**
 * Orkestrator Alur Chat Utama aSu:
 * Mengintegrasikan Active Memory, Adaptive Two-Brain, Policy Check, ActionExecutor, dan Multi-Step Planner.
 *
 * Alur eksekusi:
 * 1. Pengecekan Perintah Langsung (Approve, Reject, Status Termux, Status Planner).
 * 2. Pengambilan Konteks Memori Aktif (Active Memory Retrieval).
 * 3. Pemilihan Otak & Penalaran (TwoBrainRouter: Local Capability vs Online AiBrain).
 * 4. Perencanaan Bertahap (MultiStepPlanner) atau Aksi Tunggal (ActionExecutor).
 * 5. Pelaporan Status Jujur (Honest Reporting tanpa klaim sukses palsu).
 * 6. Pembaruan Memori Aktif dan Checkpoint Rencana.
 */
class AsuChatOrchestrator(
    private val database: AppDatabase,
    private val prefs: UserPrefs,
    private val actionExecutor: ActionExecutor = ActionExecutor.default
) {
    val chatDao: ChatDao = database.chatDao()
    val plannerDao: PlannerDao = database.plannerDao()
    private val stageChainCheckpoints = StageChainCheckpointRepository(plannerDao)
    private val chatStatusCommandHandler by lazy { ChatStatusCommandHandler(plannerDao) }
    val memoryManager: ActiveMemoryManager = ActiveMemoryManager.fromDatabase(database, { prefs.activeMemoryEnabled }, { prefs.currentChatHistoryScope() })

    private val fileEffects = FileEffects(prefs, actionExecutor, memoryManager, database)
    private val localAdapter = LocalCapabilityAdapter(memoryManager)
    private val exportAllowed = ThreadLocal<Boolean>()
    private val historyScopeLocal = ThreadLocal<com.example.asu.prefs.ChatHistoryScope?>()

    /** Test and internal entrypoint helper matching the scope installed by handleMessage(). */
    internal suspend fun <T> withCurrentConversationScope(block: suspend () -> T): T {
        val scope = requireNotNull(prefs.currentChatHistoryScope()) {
            "Conversation history scope is unavailable"
        }
        return withContext(historyScopeLocal.asContextElement(scope)) { block() }
    }

    private val aiBrain = AiBrain(prefs)
    private val twoBrainRouter = TwoBrainRouter(
        aiBrain, localAdapter, memoryManager,
        specialistCommandFactory = { context ->
            LocalTextReview(
                context = context,
                executor = actionExecutor,
                taskId = "local-text-review",
                profileId = { prefs.currentChatHistoryScope()?.profileId }
            )
        },
        currentScope = { prefs.currentChatHistoryScope() }
    )
    private val multiStepPlanner = MultiStepPlanner(plannerDao, memoryManager, actionExecutor)

    /** Reconcile interrupted work through the same planner instance used by live UI tasks. */
    suspend fun recoverInterruptedTasks(context: Context): List<PlannerEntity> =
        multiStepPlanner.recoverOwned(context, {
            ManagedPlan.admitted(context, it) && !TermuxJobManager.monitoringTask(it.taskId)
        }) { taskId, stepId ->
            val row = plannerDao.getTask(taskId) ?: return@recoverOwned null
            val step = row.parseStepsStructural()?.getOrNull(row.currentStepIndex) ?: return@recoverOwned null
            if (step.stepId != stepId || step.status !in setOf(PlannerStatus.WAITING_RESULT,PlannerStatus.RUNNING) ||
                step.action !in setOf("runTermux", "runTermuxScript") || !ManagedPlan.admitted(context, row))
                return@recoverOwned null
            val ticket = ExecutionControl.ticket(context)
            val key = TermuxJobManager.operationKey(ticket,taskId,stepId,row.userGoal,row.createdAt,
                step.action,step.target,step.details)
            TermuxJobManager.findJobForStep(context,taskId,stepId,key)?.takeIf { job ->
                val now = System.currentTimeMillis()
                job.taskId == taskId && job.stepId == stepId && job.token == "tok_" + job.jobId &&
                    ticket.owner != null && ExecutionControl.valid(context,ticket) &&
                    com.example.asu.termux.TermuxBridge.permissionCurrent(context) &&
                    job.createdAt >= row.createdAt && job.updatedAt in job.createdAt..now &&
                    now - job.updatedAt in 0L..600_000L &&
                    (!job.isPending || TermuxJobManager.monitored(context,job))

            }
        }

    /** Read-only cancellation signal for approval entrypoints that do not own the registry. */
    fun isTaskStopRequested(context: Context, taskId: String): Boolean {
        if (!com.example.asu.ExecutionControl.allowed(context)) return true
        if (taskId.isBlank()) return false
        val chain = StageChainStore.all(context).firstOrNull { it.taskId == taskId } ?: return false
        return stageChainJobs.isStopRequested(chain.chainId)
    }

    /** Meminta AI merevisi SEKALI bila ada langkah berdampak tanpa verifyText, rencana putar-lagu tanpa langkah interaksi UI, atau rencana final yang tidak memuat tindakan akhir tujuan; selain itu rencana apa adanya. */
    private suspend fun refinePlan(
        planJson: String,
        goal: String,
        context: Context,
        requireGoalCoverage: Boolean = false,
        current: () -> Boolean
    ): Pair<PlannerEntity?, String> {
        val first = multiStepPlanner.parsePlan(planJson, goal, context) ?: return Pair(null, planJson)
        val firstSteps = first.parseSteps()
        // Ground an explicitly requested, single publication against the visible draft.
        // Do not widen authority, guess a target or skip additional requested steps.
        val publication = com.example.asu.planner.PublicationIntent.parse(goal)
        if (publication != null && firstSteps.singleOrNull()?.let {
                it.action == ToolRegistry.CLICK_TEXT && it.target.equals("Terbitkan", true)
            } == true) {
            val screen = actionExecutor.observeScreen() ?: return null to planJson
            val pinned = firstSteps.single().verifyPackage
            if (pinned.isNotBlank() && pinned != screen.packageName) return null to planJson
            return publication.plan(context, multiStepPlanner, screen) to planJson
        }
        val missing = PlanRefinement.unverified(firstSteps) { multiStepPlanner.isImpactfulUnverified(it) }
        val musicIncomplete = MusicPlanCompletenessPolicy.isMissingInteraction(goal, firstSteps)
        // A staged plan may observe first; only a FINAL plan must already contain the
        // terminal action. The final follow-up stage is checked when it arrives.
        val coverageGap = if (requireGoalCoverage && !StageFollowUp.planWantsContinue(planJson)) {
            GoalCoveragePolicy.missingOutcomes(goal, firstSteps)
        } else emptySet()
        if (missing.isEmpty() && !musicIncomplete && coverageGap.isEmpty()) return Pair(first, planJson)
        return try {
            val refinementPrompt = when {
                coverageGap.isNotEmpty() -> GoalCoveragePolicy.buildRefinementPrompt(planJson, goal, coverageGap)
                musicIncomplete -> MusicPlanCompletenessPolicy.buildRefinementPrompt(planJson, goal)
                else -> PlanRefinement.buildPrompt(planJson, missing)
            }
            val refinement = GoalFrame.parse(goal)
            val history = buildConversationContext(refinement,refinementPrompt,current).second
            val brain = twoBrainRouter.routeTurn(refinement, refinementPrompt, context, history, mandate = goal, stillCurrent = current)
            val revisedJson = brain.planJson
            val revised = if (brain.isPlan && revisedJson != null) multiStepPlanner.parsePlan(revisedJson, goal, context) else null
            val revisedSteps = revised?.parseSteps()
            val remaining = revisedSteps?.let { steps ->
                PlanRefinement.unverified(steps) { multiStepPlanner.isImpactfulUnverified(it) }.size
            }
            val revisedComplete = revisedSteps != null && MusicPlanCompletenessPolicy.hasUiInteractionStep(revisedSteps)
            val coverageFixed = coverageGap.isEmpty() || (revisedSteps != null &&
                !GoalCoveragePolicy.isFinalPlanIncomplete(goal, revisedSteps, StageFollowUp.planWantsContinue(revisedJson)))
            val improved = if (coverageGap.isNotEmpty()) {
                coverageFixed && (!musicIncomplete || revisedComplete)
            } else {
                (remaining != null && remaining < missing.size) || (musicIncomplete && revisedComplete)
            }
            if (revised != null && revisedJson != null && improved) Pair(revised, revisedJson) else Pair(first, planJson)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            Pair(first, planJson)
        }
    }

    private val stageScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private fun processScope(context: Context): CoroutineScope =
        (context.applicationContext as? AsuApplication)?.applicationScope ?: stageScope

    /**
     * Bounded foreground read after a dispatch. Returns the observed package, or null when
     * Accessibility cannot read the screen. A missing observation is never treated as
     * confirmation, so callers must keep the goal unverified in that case.
     */
    private suspend fun awaitUriDestination(pkg: String?, target: String): com.example.asu.observe.ScreenDigest? {
        if (pkg.isNullOrBlank() || target.isBlank()) return null
        repeat(15) { attempt ->
            val screen = try { actionExecutor.observeScreen() }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { null }
            if (screen != null && GoalOutcomeGate.destinationVisible(screen, pkg, target)) return screen
            if (attempt < 14) kotlinx.coroutines.delay(150L)
        }
        return null
    }

    private fun launchPackage(context: Context, action: String, target: String, details: String, goal: String): String? =
        try {
            when (action) {
                ToolRegistry.OPEN_APP -> MusicPlayerTargetResolver.resolveOpenAppTargetPackage(target, context)
                ToolRegistry.OPEN_URI -> {
                    val named = com.example.asu.executor.UriHandlerPreference.requestedApp(details, goal)
                    if (named != null) AppResolver.resolveAppPackage(named, context)
                    else {
                        val view = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(target))
                            .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                        (com.example.asu.executor.resolveUriHandler(context.packageManager, view)
                            as? com.example.asu.executor.UriHandlerResolution.Resolved)?.packageName
                    }
                }
                else -> null
            }
        } catch (_: Exception) { null }

    /**
     * Shared CHAT/ONE_SHOT completion gate. Synchronous dispatch and late callbacks may race,
     * but D issues at most one attestation for this LiveAttempt; both paths reuse that handle.
     * E1 projection is always performed by ActiveMemoryManager's D pending-projection barrier.
     */
    private suspend fun attestSingleActionOutcome(
        context: Context,
        goal: String,
        action: String,
        target: String,
        verdict: GoalOutcomeGate.Verdict,
        proof: SingleActionProof?,
        attempt: LiveAttempt?,
        operationId: String,
        taskId: String,
        stepId: String,
        targetPackage: String?,
        grantId: String?,
        authorizationGeneration: Long,
        historyScope: com.example.asu.prefs.ChatHistoryScope?,
        attestationRef: AtomicReference<GoalAttestation?>
    ): GoalOutcomeGate.Verdict {
        if (!verdict.goalVerified) return verdict
        val attestation = synchronized(attestationRef) {
            attestationRef.get() ?: if (attempt != null && proof != null) {
                AttestationAuthority.issue(context, attempt, proof, goal)?.also(attestationRef::set)
            } else null
        }
        if (attestation == null) {
            val message = "Aksi telah dipanggil, tetapi otoritas D tidak menerbitkan attestation yang masih sah. Tujuan tidak diklaim berhasil."
            return verdict.copy(
                result = verdict.result.copy(status = ActionStatus.RESULT_UNKNOWN, message = message),
                verification = GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME,
                reason = message
            )
        }

        if (historyScope != null) {
            try {
                val projected = memoryManager.persistDVerifiedExperience(
                    context,
                    DVerifiedExperienceRequest(
                        handle = attestation.handle,
                        operationId = operationId,
                        taskId = taskId,
                        stepId = stepId,
                        action = action,
                        target = target,
                        targetPackage = targetPackage,
                        grantId = grantId,
                        authorizationGeneration = authorizationGeneration,
                        profileId = historyScope.profileId,
                        profileSessionId = historyScope.sessionId,
                        profileGeneration = historyScope.generation
                    )
                )
                if (!projected) Log.w(TAG, "D_TO_E1_EXPERIENCE_PROJECTION_DEFERRED")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "D_TO_E1_EXPERIENCE_PROJECTION_DEFERRED", error)
            }
        }

        val authorityStatus = try {
            AttestationAuthority.statusOf(context, attestation.handle)
        } catch (error: Exception) {
            Log.e(TAG, "D_SINGLE_ACTION_ATTESTATION_STATUS_UNAVAILABLE", error)
            null
        }
        val operationCancelled = AttestationAuthority.isOperationCancelled(context, operationId)
        val consumedByD = authorityStatus == "CONSUMED"
        val stillIssuedAndAuthorized = authorityStatus == "ISSUED" && attempt != null &&
            !attestation.isExpired(System.currentTimeMillis()) &&
            attempt.authorizationGeneration == AuthorizationGeneration.snapshot()
        if (operationCancelled || (!consumedByD && !stillIssuedAndAuthorized)) {
            val message = "Hasil aksi tidak dapat diklaim berhasil karena attestation D telah dicabut, kedaluwarsa, atau otorisasinya berubah."
            return verdict.copy(
                result = verdict.result.copy(status = ActionStatus.RESULT_UNKNOWN, message = message),
                verification = GoalOutcomeGate.Verification.UNVERIFIED_OUTCOME,
                reason = message
            )
        }
        return verdict
    }

    private val links = LinkSequence()

    private suspend fun executeLaunch(ctx: Context, plan: LaunchPlan,
        approval: com.example.asu.policy.ActionApprovalRequest? = null,
        verified: (String) -> Unit = {}): ActionResult {
        if (!launchAdmission.tryLock()) return ActionResult(ActionStatus.REJECTED,
            "Peluncuran lain masih diperiksa. Tidak ada pengiriman baru.", plan.action,plan.target,plan.pkg)
        try {
            return launchOwned(ctx,plan,approval,verified)
        } finally { launchAdmission.unlock() }
    }

    private suspend fun launchOwned(ctx: Context, plan: LaunchPlan,
        approval: com.example.asu.policy.ActionApprovalRequest?, verified: (String) -> Unit): ActionResult {
        val ticket = ExecutionControl.ticket(ctx)
        val owner = prefs.currentChatHistoryScope()
        val id = UUID.randomUUID().toString()
        val step = GoalOutcomeGate.SINGLE_ACTION_STEP_ID
        val goal = "Buka " + plan.target
        val generation = AuthorizationGeneration.snapshot()
        val grant = approval?.requestId
        fun held() = ActionResult(ActionStatus.REJECTED, "Sesi atau pencatatan peluncuran tidak tersedia.",
            plan.action, plan.target, plan.pkg)
        fun uncertain() = held().copy(status = ActionStatus.RESULT_UNKNOWN,
            message = "Hasil peluncuran belum pasti. Periksa tujuan sebelum mencoba lagi.")
        if (owner == null || !ExecutionControl.valid(ctx, ticket)) return held()
        val consent = memoryManager.captureMemoryConsentGeneration()
        val attempt = AttestationAuthority.beginAttempt(ctx, AttemptRequest(id, id, step, plan.action,
            plan.target, plan.pkg, grant, generation, owner.profileId, owner.sessionId, owner.generation)) ?: return held()
        if (consent != null) memoryManager.registerDExperienceConsentSnapshot(attempt.attemptId, consent)
        fun current() = ExecutionControl.valid(ctx, ticket) && prefs.currentChatHistoryScope() == owner &&
            generation == AuthorizationGeneration.snapshot()
        if (!current() || !LaunchHistory.reserve(ctx, ticket, id)) {
            AttestationAuthority.abandonAttempt(ctx, attempt.attemptId)
            return held()
        }
        val result = if (approval != null && plan.action == ToolRegistry.OPEN_APP)
            actionExecutor.resumeOpen(ctx, approval)
        else actionExecutor.executeActionWithRiskContext(plan.action, plan.target, ctx, plan.details,
            riskContext = goal, preResolvedPackage = plan.pkg)
        if (result.status != ActionStatus.SUCCEEDED) {
            AttestationAuthority.abandonAttempt(ctx, attempt.attemptId)
            if (result.status in setOf(ActionStatus.REJECTED, ActionStatus.NEED_APPROVAL, ActionStatus.FAILED))
                LaunchHistory.finish(ctx, id, "blocked")
            return result
        }
        if (!current() || result.packageName != plan.pkg || result.target != plan.target) return uncertain()
        val screen = if (plan.action == ToolRegistry.OPEN_URI) awaitUriDestination(plan.pkg, plan.target) else null
        if (!current()) return uncertain()
        val verdict = GoalOutcomeGate.assessSingleAction(goal, plan.action, plan.target, plan.details, result, screen)
        val proof = GoalOutcomeGate.verifiedSingleActionProof(goal, plan.action, plan.target, plan.pkg,
            attempt.attemptId, id, verdict) ?: return uncertain()
        val final = attestSingleActionOutcome(ctx, goal, plan.action, plan.target, verdict, proof, attempt,
            id, id, step, plan.pkg, grant, generation, owner, AtomicReference(null))
        if (!current() || !final.goalVerified) return uncertain()
        if (LaunchHistory.finish(ctx, id, "verified")) verified(id)
        return final.result
    }

    private val stageChainJobs = StageChainJobRegistry()
    private val initialRequestOrder = AtomicLong(0L)
    private val initialRequestLock = Any()
    // Tracks pending AI planning and the initial planner stage; Room stores durable chain metadata.
    private val activeInitialChains = java.util.concurrent.ConcurrentHashMap<String, ChainState>()
    private val chatApprovalCommandHandler by lazy {
        ChatApprovalCommandHandler(
            plannerDao = plannerDao,
            multiStepPlanner = multiStepPlanner,
            actionExecutor = actionExecutor,
            stageChainJobs = stageChainJobs,
            latestChainStates = { ctx -> stageChainCheckpoints.latest(ctx) },
            launchChain = { chain, status, ctx, listener, goalState ->
                launchChain(chain, status, ctx, listener, goalState)
            },
            removeActiveInitialChainReservation = { chainId ->
                activeInitialChains.remove(chainId)
                Unit
            },
            verifiedLaunch = { ctx, plan, approval -> executeLaunch(ctx, plan, approval) },
            verifiedLink = { ctx, approval ->
                links.approve(ctx, approval) { plan, verified -> executeLaunch(ctx, plan, approval, verified) }
            },
            inspectExpiredTask = { task, ctx, listener, previousChain ->
                inspectExpiredTask(task, ctx, listener, previousChain)
            }
        )
    }

    /**
     * Reserve recovery execution before any suspending UI/Room operation. A stop request
     * racing this reservation is preserved in the registry and must be handled by the caller.
     */
    private fun reserveRecoveryChain(chain: ChainState): Boolean = synchronized(initialRequestLock) {
        if (activeInitialChains.putIfAbsent(chain.chainId, chain) != null) return@synchronized false
        val registered = stageChainJobs.register(chain.chainId)
        if (registered || stageChainJobs.isStopRequested(chain.chainId)) return@synchronized true
        activeInitialChains.remove(chain.chainId, chain)
        false
    }

    private fun releaseRecoveryChain(chain: ChainState, keepReservationForFollowUp: Boolean) {
        synchronized(initialRequestLock) {
            activeInitialChains.remove(chain.chainId, chain)
            if (!keepReservationForFollowUp) stageChainJobs.unregister(chain.chainId)
        }
    }

    /** Menunggu tugas asinkron (Termux) selesai; batas 15 menit lalu dianggap tidak pasti. */
    private suspend fun awaitTaskFinish(taskId: String, shouldStop: () -> Boolean = { false }): String? {
        return TaskWatch.await(plannerDao.observeTask(taskId),shouldStop)
    }

    private suspend fun persistConversationMessage(role: String, content: String, eligible: Boolean = true) {
        val scope = historyScopeLocal.get() ?: return
        if (!prefs.isCurrentChatHistoryScope(scope)) return
        val id = chatDao.insertMessage(
            MessageEntity(role = role, content = content, ownerProfileId = scope.profileId,
                conversationSessionId = scope.sessionId, promptEligible = eligible && exportAllowed.get() == true)
        )
        if (!prefs.isCurrentChatHistoryScope(scope)) chatDao.deleteMessageById(id)
    }

    private fun searchEvent(event:PlannerExecutionEvent):String =
        "🔄 Tugas [${event.status}] — ${event.completedSteps}/${event.totalSteps} langkah tersimpan."

    /** True permits ordinary terminal cleanup. A losing follower must not
     * retire the winning follower's source while it is still delivering.
     * The persisted marker prevents replay. Only the live set inhibits cleanup,
     * so a restart can still finish revocation without publishing again. */
    private suspend fun deliverPartial(
        context: Context, original: PlannerEntity, listener: ChatOrchestratorListener, current: () -> Boolean
    ): Boolean {
        val envelope = JSONObject(original.stageChainState)
        if (envelope.has("partialOffered"))
            return envelope.optString("partialOffered") !in activePartialOffers
        val handoff = claimedHandoff(envelope,original.taskId,partial = true)
        val raw = withContext(Dispatchers.IO) {
            if (!handoff.current() || !current() || !ManagedPlan.admitted(context, original)) null
            else plannerDao.searchSnapshot(original, partial = true)?.takeIf { handoff.current() && current() }
        }
        // A rival may have claimed the row since the caller last read it.
        // A stale follower cannot clean up that newer version either.
        if (raw == null) return withContext(Dispatchers.IO) { plannerDao.getTask(original.taskId) == original }
        // Do not consume the durable opportunity for a missing view.
        if (!listener.readyForResult()) return false
        val claim = java.util.UUID.randomUUID().toString()
        val row = original.copy(stageChainState = envelope.put("partialOffered", claim).toString())
        check(activePartialOffers.add(claim))
        return try {
            if (withContext(Dispatchers.IO) {
                    if (listener.readyForResult() && handoff.current() && current())
                        plannerDao.compareAndSet(original, row) else 0
                } != 1) return false
            deliverSearch(context, row, false, listener, current = current, handoff = handoff, partialRaw = raw)
            true
        } finally {
            activePartialOffers.remove(claim)
        }
    }

    private fun searchHandoff(envelope: JSONObject, taskId: String): SearchHandoff =
        claimedHandoff(envelope,taskId,partial = false)

    private fun claimedHandoff(envelope: JSONObject, taskId: String, partial: Boolean): SearchHandoff {
        val savedAt = envelope.getLong("savedAt")
        val sources = buildSet {
            add(taskId)
            envelope.optJSONArray("dAttestationOperationIds")?.let { ids ->
                for (i in 0 until ids.length()) add(ids.optString(i))
            }
        }
        val evidence = envelope.optJSONObject("obligations")
        if (evidence != null) {
            val id = SearchHandoff.Identity(evidence.getString("owner"), evidence.getString("mandate"),
                envelope.getString("chainId"), taskId, envelope.getInt("stage"), partial)
            return SearchHandoff.claimed(id, sources, savedAt)
        }
        // No durable identity here. Only a typed SearchProgress can enter deliverSearch.
        // Retention uses the existing saved-at policy. Only elapsed time governs O3.
        return SearchHandoff(sources = sources) { System.currentTimeMillis() - savedAt in 0..StageChainStore.MAX_AGE_MS }
    }

    /** Terminal callers own the close CAS. Partial callers own the per-stage
     * offer CAS. Every recipient re-reads that exact row and all its sources. */
    private suspend fun deliverSearch(
        context:Context, original:PlannerEntity, full:Boolean, listener:ChatOrchestratorListener,
        speak:Boolean=false, current:()->Boolean,
        handoff: SearchHandoff = searchHandoff(JSONObject(original.stageChainState),original.taskId),
        partialRaw: List<String>? = null, selectLink: Boolean = true
    ) {
        val progress=SearchObligations.current(original) ?: return
        if (!handoff.beginDelivery()) return
        val clause = ClauseSearch.projected(JSONObject(original.stageChainState).getString("chainId"))
        val row=if (full) original.copy(stageChainState=JSONObject(original.stageChainState)
            .put("closed",true).also { it.remove("revocationPending") }.toString()) else original
        val labels=SearchObligations.labels(row.userGoal,progress)
        if (labels.size!=progress.items.size) return
        val done=labels.indices.filter { progress.items[it].state==com.example.asu.planner.SearchState.VERIFIED }
        fun allowed()=handoff.current() && current() && ExecutionControl.allowedTask(context,row.taskId) &&
            ManagedPlan.admitted(context,row,terminalRead=full) &&
            (!full || row.status==PlannerStatus.SUCCEEDED && !PlannerCompletionPolicy.pending(context,row,row.parseSteps()))
        val (raw, message) = withContext(Dispatchers.IO) {
            if (!allowed()) return@withContext null
            val raw = (if (full) plannerDao.searchSnapshot(row) else partialRaw) ?: return@withContext null
            if (raw.size!=done.size || !allowed()) return@withContext null
            val results=done.mapIndexedNotNull { index,id -> SearchDelivery.extract(labels[id],raw[index]) }
            val missing=labels.filter { label -> results.none { it.label==label } }
            val complete=full && missing.isEmpty() && results.isNotEmpty()
            val selected=if (selectLink && !clause && complete && results.any { it.links.size>1 }) {
                // At most one authorized selection. No observation, snippets, URLs
                // with paths, or results from an unverified operation leave Chat.
                val prompt="HASIL PENCARIAN\n"+results.joinToString("\n") { item ->
                    item.label+" — "+item.links.joinToString(" ") { java.net.URI(it).host }
                }
                val originalFrame=GoalFrame.parse(row.userGoal)
                val turn=aiBrain.authorized(originalFrame.restrictedBy(GoalFrame.parse(prompt)),::allowed)
                if (!turn.scope.documents || !turn.current() || turn.providers.isEmpty()) ""
                else withCancellationSafeFallback(fallback="") {
                    val one=com.example.asu.llm.RemoteTurn(turn.providers,false,turn.scope,turn.budget,turn.current)
                    aiBrain.complete(one,prompt,"Pilih satu nomor situs per baris mulai dari 1. Hanya angka dipisahkan spasi.",
                        false,com.example.asu.llm.ProviderMeter())
                }
            } else ""
            val message=buildList {
                if (results.isNotEmpty()) add(SearchDelivery.format(results,selected))
                if (complete) add(if (clause) "Tautan pencarian terverifikasi."
                    else ChatExecutionFeedback.goalVerified("Semua hasil pencarian terverifikasi."))
                else {
                    val steps=row.parseSteps()
                    val reason=when {
                        clause && row.status == PlannerStatus.RESULT_UNKNOWN ->
                            "Hasil pencarian belum pasti. Tidak diulang otomatis."
                        results.size<done.size -> "Tautan sumber belum dapat ditampilkan dengan aman."
                        steps.any { it.failureSignal==com.example.asu.core.FailureSignal.EMPTY_SEARCH } ->
                            "Pencarian tidak menemukan hasil. Coba kueri alternatif."
                        steps.any { it.action==ToolRegistry.OBSERVE_SCREEN } ->
                            "Kemandirian dari pengamatan layar belum terbukti. Sebutkan kueri terpisah."
                        else -> "Bukti belum lengkap. Periksa prasyarat atau berikan kueri alternatif."
                    }
                    if (missing.isNotEmpty()) add("Bagian yang belum tersedia — "+missing.joinToString())
                    add(reason)
                }
            }.joinToString("\n")
            raw to message
        } ?: return

        // The optional selection, message, original rights and claim are fixed.
        // Each channel arms a new interval BEFORE each exact source read.
        suspend fun deliver(speech: Boolean) = handoff.send { unchanged ->
            val eligible = withContext(Dispatchers.IO) {
                plannerDao.searchSnapshot(row, partial = !full) == raw && allowed()
            }
            if (!eligible) Outcome.STOP else handoff.offer(listener, speech, message, unchanged)
        }

        if (!deliver(speech = false)) return
        if (speak) deliver(speech = true)

        val scope = historyScopeLocal.get() ?: return
        withContext(Dispatchers.IO) {
            val entry = MessageEntity(role = "ai", content = message, ownerProfileId = scope.profileId,
                conversationSessionId = scope.sessionId, promptEligible = !clause && exportAllowed.get() == true)
            handoff.send { unchanged ->
                if (!allowed() || !prefs.isCurrentChatHistoryScope(scope)) return@send Outcome.STOP
                // A new attempt is possible only after the transaction returned
                // without a surviving entry. Exceptions and ambiguous commits propagate.
                var id: Long? = null
                val outcome = database.withTransaction {
                    if (plannerDao.searchSnapshot(row, partial = !full) != raw) return@withTransaction Outcome.STOP
                    if (!unchanged()) return@withTransaction handoff.invalidated()
                    val inserted = chatDao.insertMessage(entry)
                    coroutineContext.ensureActive()
                    if (handoff.current() && unchanged()) {
                        id = inserted
                        Outcome.ACCEPTED
                    } else {
                        check(chatDao.deleteMessageById(inserted) == 1)
                        handoff.invalidated()
                    }
                }
                id?.let { if (!prefs.isCurrentChatHistoryScope(scope)) chatDao.deleteMessageById(it) }
                outcome
            }
        }
    }

    private suspend fun postAi(listener: ChatOrchestratorListener, msg: String, speak: Boolean = false,
                               current: () -> Boolean = { true }) {
        val window = DeliveryAuthority.window() ?: return
        val delivery = LocalDelivery(window, listener, current)
        if (!delivery.send(LocalChannel.CHAT, msg)) return
        if (speak) delivery.send(LocalChannel.SPEECH, msg)
        withContext(Dispatchers.IO) {
            if (window.current() && current()) persistConversationMessage("ai", msg)
        }
    }

    /**
     * Tahap lanjutan otonom: menunggu hasil, lalu (a) melanjutkan ke tahap berikutnya bila AI memintanya,
     * atau (b) memperbaiki dengan cara lain bila gagal. Berhenti pada status tidak pasti/diblokir/menunggu persetujuan.
     */
    internal suspend fun runStageFollowUp(
        chainId: String,
        requestSequence: Long,
        taskId: String,
        initialStatus: String,
        goal: String,
        wantsContinue: Boolean,
        stage: Int,
        repairsLeft: Int,
        checksLeft: Int,
        notes: String,
        context: Context,
        listener: ChatOrchestratorListener,
        initialGoalState: GoalExecutionState? = null,
        dAttestationOperationIds: Set<String> = setOf(chainId),
        publicationOnly: Boolean = false
    ) {
        try {
            if (publicationOnly && (!listener.readyForResult() || stageChainJobs.isStopRequested(chainId) ||
                    initialStatus !in setOf(PlannerStatus.SUCCEEDED, PlannerStatus.FAILED, PlannerStatus.BLOCKED))) return
            if (stageChainJobs.isStopRequested(chainId)) {
                stopStageChain(chainId, goal, context, listener, dAttestationOperationIds.ifEmpty { setOf(taskId.ifBlank { chainId }) })
                return
            }
            var status = initialStatus
            val awaited = !StageFollowUp.isFinished(status)
            if (awaited) {
                val awaitedStatus = awaitTaskFinish(taskId) { stageChainJobs.isStopRequested(chainId) }
                if (awaitedStatus == null) {
                    stopStageChain(chainId, goal, context, listener, dAttestationOperationIds.ifEmpty { setOf(taskId.ifBlank { chainId }) })
                    return
                }
                status = awaitedStatus
            }

            val stageOwner = prefs.recoveryScope()
            val stageTicket = ExecutionControl.ticket(context)
            val stagePermit = aiBrain.capture()
            fun stageCurrent() = !stageChainJobs.isStopRequested(chainId) &&
                ExecutionControl.valid(context,stageTicket) && aiBrain.valid(stagePermit)
            var taskSnapshot = plannerDao.getTask(taskId)
            if (publicationOnly && (taskSnapshot?.status != initialStatus ||
                SearchObligations.current(taskSnapshot)?.owner.isNullOrEmpty())) return
            if (taskSnapshot != null && !ManagedPlan.admitted(context, taskSnapshot)) return
            var effectiveGoalState = if (status == initialStatus) initialGoalState else null

            // A persisted SUCCEEDED row is not terminal proof. Revalidate it before
            // publishing success; safe provisional work may continue, uncertain work
            // must stop with its checkpoint intact.
            if (status == PlannerStatus.SUCCEEDED && taskSnapshot != null) {
                val terminalFailure = multiStepPlanner.validateTerminalSuccess(taskSnapshot, context)
                if (terminalFailure != null) {
                    if (publicationOnly) return
                    val reconciled = plannerDao.getTask(taskId)
                    val reconciledSteps = reconciled?.parseStepsStrict().orEmpty()
                    val allStepsResumable = reconciledSteps.isNotEmpty() &&
                        reconciledSteps.all {
                            it.status == PlannerStatus.SUCCEEDED || it.status == PlannerStatus.PLANNED
                        }
                    val canContinueStage = PlannerResultSemantics.isSafeStageContinuation(reconciled) ||
                        (wantsContinue && allStepsResumable)
                    if (canContinueStage) {
                        status = terminalFailure.status
                        effectiveGoalState = when {
                            reconciled != null && PlannerCompletionPolicy.pending(context,reconciled,reconciledSteps) ->
                                GoalExecutionState.VERIFICATION_PENDING
                            wantsContinue -> GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION
                            else -> PlannerResultSemantics.stateForPersistedTask(reconciled)
                        }
                        taskSnapshot = reconciled
                    } else {
                        postAi(listener, ChatExecutionFeedback.planResult(terminalFailure.status, terminalFailure.message))
                        return
                    }
                } else {
                    effectiveGoalState = when {
                        wantsContinue -> GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION
                        else -> GoalExecutionState.GOAL_VERIFIED
                    }
                }
            }
            if (effectiveGoalState == null) {
                effectiveGoalState = PlannerResultSemantics.stateForPersistedTask(taskSnapshot)
            }

            val steps = taskSnapshot?.parseSteps().orEmpty()
            if (taskSnapshot == null || taskSnapshot.userGoal != goal) return
            val saved = if (taskSnapshot.stageChainState.isBlank()) null else
                stageChainCheckpoints.inspect(taskSnapshot).chain ?: return
            if (saved != null && (System.currentTimeMillis()-saved.savedAt > StageChainStore.MAX_AGE_MS ||
                    saved.chainId != chainId || saved.stage != stage ||
                    saved.requestSequence != requestSequence || saved.wantsContinue != wantsContinue ||
                    saved.repairsLeft > StageFollowUp.MAX_REPAIRS || saved.checksLeft > StageFollowUp.MAX_CHECKS)) return
            val repairBudget = minOf(repairsLeft, saved?.repairsLeft ?: repairsLeft)
            val checkBudget = minOf(checksLeft, saved?.checksLeft ?: checksLeft)
            val ledger = MandateEvidence.ledger(taskSnapshot, context)
            val currentBinding = ledger.current?.takeIf { it.chainId == chainId && it.sourceStage == stage }
            val evidenceMatches = currentBinding != null && ledger.source != null
            val draftAvailable = GoalCoveragePolicy.hasSuccessfulMessageDraft(goal, steps) ||
                (evidenceMatches && ledger.draftProven)
            val recipientAvailable = GoalCoveragePolicy.hasRecipientSelection(goal, steps) ||
                (evidenceMatches && ledger.recipientSelected)
            val stageProven = GoalCoveragePolicy.provenOutcomes(goal, steps, taskId,
                priorDraftAvailable = evidenceMatches && ledger.draftProven)
            val chainProven = stageProven + if (evidenceMatches) ledger.provenOutcomes else emptySet()
            val chainProvenNames = chainProven.map { it.name }.toSet()
            val missingProven = GoalCoveragePolicy.missingProvenOutcomes(goal, chainProven)
            val confirmed = if (status == PlannerStatus.SUCCEEDED)
                SearchObligations.verifiedFindings(taskSnapshot,plannerDao) else emptyList()
            val needsVerification = confirmed == null || PlannerCompletionPolicy.pending(context,taskSnapshot,steps)
            // A successful stage is not a successful goal. The planner persists SUCCEEDED
            // only for a verified terminal goal; provisional stages stay RESULT_UNKNOWN.
            val goalVerified = effectiveGoalState == GoalExecutionState.GOAL_VERIFIED &&
                status == PlannerStatus.SUCCEEDED &&
                taskSnapshot.status == PlannerStatus.SUCCEEDED &&
                !wantsContinue && missingProven.isEmpty() && !needsVerification
            if (plannerDao.getTask(taskId) != taskSnapshot || !ExecutionControl.valid(context,stageTicket) ||
                !ManagedPlan.admitted(context,taskSnapshot) || prefs.recoveryScope() != stageOwner) return
            val publicationRow = taskSnapshot
            fun mayPublish() = ExecutionControl.valid(context,stageTicket) && aiBrain.valid(stagePermit) &&
                !stageChainJobs.isStopRequested(chainId) && ManagedPlan.admitted(context,publicationRow) &&
                (!goalVerified || !PlannerCompletionPolicy.pending(context,publicationRow,steps))
            val consumeTerminal = saved != null && goalVerified
            if (consumeTerminal && saved?.obligations != null && !listener.readyForResult()) return
            if (consumeTerminal && (!mayPublish() ||
                !stageChainCheckpoints.clear(context,chainId,publicationRow))) return
            if (consumeTerminal && saved?.obligations!=null) {
                deliverSearch(context,publicationRow,true,listener,current=::mayPublish,selectLink=!publicationOnly)
                return
            }
            if (publicationOnly) {
                // Only a terminal, unclaimed search with no repair/check budget
                // can have an offline partial result. Never enter the work queue.
                if (saved?.obligations?.complete == false && !saved.recovery.reserved &&
                    !saved.recovery.pending && repairBudget == 0 && checkBudget == 0 &&
                    status in setOf(PlannerStatus.FAILED, PlannerStatus.BLOCKED)) {
                    deliverPartial(context, publicationRow, listener, ::mayPublish)
                }
                return
            }
            if (awaited) {
                val summary = taskSnapshot?.errorSummary.orEmpty()
                postAi(listener, when {
                    goalVerified -> "✅ Tujuan selesai dan bukti hasil terverifikasi."
                    effectiveGoalState == GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ->
                        "⏳ Tahap $stage selesai; tujuan belum terbukti dan akan dilanjutkan."
                    effectiveGoalState == GoalExecutionState.VERIFICATION_PENDING ->
                        "⏳ Tahap $stage selesai; verifikasi hasil masih diperlukan."
                    status == PlannerStatus.SUCCEEDED && (needsVerification || missingProven.isNotEmpty()) ->
                        "⏳ Tahap $stage selesai; bukti hasil belum lengkap."
                    status == PlannerStatus.SUCCEEDED ->
                        "⏳ Tahap $stage selesai; tujuan belum terbukti dan akan dilanjutkan."
                    status == PlannerStatus.FAILED -> "❌ Tahap $stage gagal: ${Redactor.redact(summary)}"
                    status == PlannerStatus.RESULT_UNKNOWN ->
                        "⚠️ Hasil tahap $stage tidak dapat dipastikan; tidak diulang otomatis. ${Redactor.redact(summary)}"
                    else -> "ℹ️ Tahap $stage berhenti dengan status $status."
                }, current = ::mayPublish)
            }
            if (stageChainJobs.isStopRequested(chainId)) {
                stopStageChain(chainId, goal, context, listener, dAttestationOperationIds.ifEmpty { setOf(taskId.ifBlank { chainId }) })
                return
            }
            if (saved?.recovery?.reserved == true) {
                postAi(listener,"Checkpoint dipertahankan. Usulan sudah diminta. Tujuan belum terbukti.")
                return
            }
            val parentPending = saved?.recovery?.pending == true
            val search = saved?.obligations
            val hasRemainder = search!=null && !search.complete && search.items.size>1 &&
                taskSnapshot.status==PlannerStatus.RESULT_UNKNOWN && steps.isNotEmpty() &&
                steps.all { it.status==PlannerStatus.SUCCEEDED } && !PlannerCompletionPolicy.needsVerification(steps,goal,taskId)
            suspend fun mayFinishPartial(): Boolean {
                if (search==null || search.complete || parentPending || publicationRow.status==PlannerStatus.SUCCEEDED)
                    return true
                return deliverPartial(context, publicationRow, listener, ::mayPublish)
            }
            val kind = if (parentPending) {
                // A failed or inconclusive observation never becomes an action repair.
                if (stage >= StageFollowUp.MAX_STAGES || checkBudget <= 0) StageFollowUp.Kind.VERIFY_BLOCKED
                else StageFollowUp.Kind.INSPECT
            } else if (hasRemainder && stage<StageFollowUp.MAX_STAGES) {
                StageFollowUp.Kind.CONTINUE
            } else StageFollowUp.decide(
                status, wantsContinue, stage, repairBudget,
                needsVerification, StageFollowUp.hasUnknownStep(steps), checkBudget,
                effectiveGoalState
            )
            if ((kind==StageFollowUp.Kind.NONE || kind==StageFollowUp.Kind.VERIFY_BLOCKED ||
                publicationRow.status==PlannerStatus.BLOCKED) && !mayFinishPartial()) return
            if (kind == StageFollowUp.Kind.VERIFY_BLOCKED) {
                val message = "⚠️ Tahap $stage selesai, tetapi verifikasi belum tersedia dan batas pemeriksaan habis. " +
                    "Tujuan tidak diklaim selesai."
                postAi(listener, message)
                postAi(listener, "Checkpoint dipertahankan; hasil belum diverifikasi dan aksi tidak diulang otomatis.")
                demoteSucceededTask(taskSnapshot, message)
                return
            }
            if (kind == StageFollowUp.Kind.NONE) {
                val required = GoalCoveragePolicy.requiredOutcomes(goal)
                val stageLimit = stage >= StageFollowUp.MAX_STAGES
                val stageLimitIncomplete = stageLimit && status == PlannerStatus.SUCCEEDED &&
                    (if (required.isEmpty()) wantsContinue else missingProven.isNotEmpty())
                if (stageLimitIncomplete) {
                    val message = if (missingProven.isNotEmpty()) {
                        GoalCoveragePolicy.incompleteOutcomeMessage(goal, missingProven, atStageLimit = true)
                    } else {
                        "⚠️ Batas tahap otomatis tercapai sebelum tugas dinyatakan selesai. " +
                            "Checkpoint dipertahankan; aSu tidak mengklaim selesai."
                    }
                    postAi(listener, message)
                    demoteSucceededTask(taskSnapshot, message)
                    return
                }
                if (stageLimit && status == PlannerStatus.FAILED) {
                    postAi(listener, "⚠️ Batas tahap otomatis tercapai sebelum tugas selesai; checkpoint dipertahankan.")
                    return
                }
                if (stageLimit && status == PlannerStatus.RESULT_UNKNOWN) {
                    postAi(listener, "⚠️ Batas tahap otomatis tercapai; tujuan belum terbukti dan hasil belum pasti. Checkpoint dipertahankan.")
                    return
                }
                // A SUCCEEDED stage is not goal completion when the chain ledger still
                // lacks an outcome the user explicitly asked for.
                if (status == PlannerStatus.SUCCEEDED && missingProven.isNotEmpty()) {
                    val message = GoalCoveragePolicy.incompleteOutcomeMessage(goal, missingProven, atStageLimit = false)
                    postAi(listener, message)
                    demoteSucceededTask(taskSnapshot, message)
                    return
                }
                if (!awaited && goalVerified) {
                    postAi(listener, ChatExecutionFeedback.goalVerified("Tujuan pengguna telah terpenuhi."), current = ::mayPublish)
                }
                // Findings share the verified snapshot and the single publication claim.
                if (consumeTerminal && mayPublish()) {
                    val findings = confirmed.orEmpty().ifEmpty {
                        steps.filter { it.action==ToolRegistry.WEB_SEARCH && it.status==PlannerStatus.SUCCEEDED }
                            .map { it.result }
                    }.joinToString("\n\n")
                    if (findings.isNotBlank()) presentSearchFindings(goal,findings,listener,::mayPublish)
                }
                // Failed/cancelled terminal stages cannot leave an unconsumed D operation spendable.
                if (status in setOf(PlannerStatus.CANCELLED, PlannerStatus.FAILED, PlannerStatus.BLOCKED)) {
                    retireStoppedStageChain(
                        context, chainId, dAttestationOperationIds,
                        "terminal stage ended without verified success"
                    )
                } else if (!consumeTerminal && status != PlannerStatus.WAITING_APPROVAL && status != PlannerStatus.RESULT_UNKNOWN) {
                    stageChainCheckpoints.clear(context, chainId)
                }
                return
            }

            if (taskSnapshot.status in setOf(PlannerStatus.CANCELLED, PlannerStatus.BLOCKED,
                    PlannerStatus.WAITING_APPROVAL, PlannerStatus.WAITING_RESULT)) return
            val history = RecoveryPolicy.collect(saved?.recovery ?: RecoveryLog(),taskSnapshot,
                taskSnapshot.parseStepsStrict() ?: return, needsVerification)
            val compound = search!=null && search.items.size>1 && history?.pending==false &&
                kind in setOf(StageFollowUp.Kind.REPAIR,StageFollowUp.Kind.CONTINUE)
            val residual = if (compound && history!=null && search!=null)
                SearchObligations.remaining(taskSnapshot,search,history,steps) else null
            if (history==null || (compound && residual==null) ||
                (residual==null && !RecoveryPolicy.canPlan(context,goal,history,steps)) ||
                (search!=null && !history.pending && !search.complete && steps.none { it.action==ToolRegistry.WEB_SEARCH })) {
                if (kind!=StageFollowUp.Kind.NONE && publicationRow.status!=PlannerStatus.BLOCKED && !mayFinishPartial()) return
                val detail = if (needsVerification || history?.pending==true)
                    " Verifikasi belum lengkap. Tindakan yang mengubah keadaan ditahan." else " Periksa prasyarat atau hasil sebelumnya."
                postAi(listener,"Checkpoint dipertahankan. Tujuan belum terbukti."+detail)
                return
            }
            // A one-step REPAIR must not silently discard unattempted work.
            val needsTail = kind==StageFollowUp.Kind.REPAIR && !history.pending &&
                steps.any { it.status==PlannerStatus.PLANNED }
            val retained = residual ?: if (needsTail && !wantsContinue && search==null)
                RecoveryPolicy.retainedRetry(goal,history,steps) else null
            if (needsTail && retained==null) {
                postAi(listener,"Masih ada langkah yang belum dijalankan. Periksa sisa tugas sebelum melanjutkan. Checkpoint dipertahankan.")
                return
            }
            val isUiRecovery = kind == StageFollowUp.Kind.INSPECT && StageFollowUp.hasUnknownUiStep(steps)
            val recoveryDigest = if (isUiRecovery) {
                try { actionExecutor.observeScreen() } catch (error: Exception) {
                    Log.w("aSuStageChain", "UI_RECOVERY_INSPECT_FAILED taskId=$taskId", error)
                    null
                }
            } else null

            if (isUiRecovery) {
                val digest = recoveryDigest
                val blocker = ScreenGuard.assess(digest)
                val hasEvidence = digest != null &&
                    (digest.lines.isNotEmpty() || digest.elements.isNotEmpty())
                if (digest == null || digest.packageName.isBlank() || !hasEvidence ||
                    digest.packageName.equals("com.android.systemui", ignoreCase = true) ||
                    blocker.blocked
                ) {
                    val reason = when {
                        digest == null -> "snapshot layar tidak tersedia"
                        digest.packageName.isBlank() -> "identitas aplikasi depan tidak diketahui"
                        !hasEvidence -> "tidak ada elemen layar yang dapat dibaca"
                        digest.packageName.equals("com.android.systemui", ignoreCase = true) -> "SystemUI sedang berada di depan"
                        else -> blocker.reason
                    }
                    postAi(listener, "⚠️ Pemulihan ditahan: $reason. Aksi yang hasilnya tidak pasti tidak diulang.")
                    postAi(listener, "Checkpoint tetap disimpan; aSu akan melanjutkan setelah layar aplikasi tujuan dapat diamati.")
                    return
                }
                postAi(listener, "🔎 INSPECT berhasil membaca aplikasi depan: ${digest.packageName}. Menilai ulang keadaan dan menyusun kelanjutan tanpa mengulang aksi lama.")
            }

            val isCheck = kind == StageFollowUp.Kind.VERIFY || (kind == StageFollowUp.Kind.INSPECT && !isUiRecovery)
            val nextRepairs = repairBudget - if (kind == StageFollowUp.Kind.REPAIR) 1 else 0
            val nextChecks = checkBudget - if (isCheck || isUiRecovery) 1 else 0
            if (nextRepairs < 0 || nextChecks < 0 || !stageCurrent()) return
            // The Room winner alone owns this proposal, including refinement and any fallback.
            // No refund on cancellation, malformed response, rejected plan or process death.
            if (saved != null) {
                val debit = saved.copy(repairsLeft=nextRepairs, checksLeft=nextChecks,
                    recovery=history.copy(reserved=true))
                val spent = taskSnapshot.copy(stageChainState=stageChainCheckpoints.encode(debit))
                if (plannerDao.compareAndSet(taskSnapshot,spent)!=1) return
                taskSnapshot = spent
                StageChainStore.save(context,debit)
            } else if (kind == StageFollowUp.Kind.REPAIR || followUpBrainOverride == null) {
                // An unmanaged legacy row cannot publish a successor. Only local
                // conclusion fixtures can evaluate their supplied response here.
                postAi(listener,"Checkpoint tidak tersedia. Tujuan belum terbukti.")
                return
            }
            val prompt = if (residual != null) "" else (if (isUiRecovery && recoveryDigest != null) {
                StageFollowUp.buildUiRecoveryPrompt(goal, steps, recoveryDigest, notes)
            } else {
                StageFollowUp.buildPrompt(goal, steps, status, kind, stage, notes, effectiveGoalState)
            }) + RecoveryPolicy.prompt(history)
            postAi(listener, when (kind) {
                StageFollowUp.Kind.REPAIR -> "🔧 Mencoba memperbaiki dengan cara lain..."
                StageFollowUp.Kind.VERIFY -> "🔍 Membuktikan hasil dengan pemeriksaan nyata..."
                StageFollowUp.Kind.INSPECT -> "🔎 Hasil tidak pasti; memeriksa keadaan sebenarnya tanpa mengulang..."
                else -> "➡️ Melanjutkan ke tahap berikutnya..."
            })

            if (!stageCurrent() || plannerDao.getTask(taskId)!=taskSnapshot ||
                !ManagedPlan.admitted(context,taskSnapshot) || prefs.recoveryScope()!=stageOwner) return
            val localLaunch = if (kind==StageFollowUp.Kind.REPAIR) RecoveryPolicy.restoredLaunch(goal,steps) else null
            val localRetry = retained?.let { """{"type":"plan","steps":${PlannerEntity.serializeSteps(it)}}""" }
            val brain = (localRetry ?: localLaunch)?.let { BrainResponse(BrainSource.LOCAL,"Android","",true,planJson=it) }
                ?: followUpBrainOverride?.invoke(prompt)
                ?: run {
                val followUp = GoalFrame.parse(goal)
                val conversation = buildConversationContext(followUp,prompt,::stageCurrent).second
                twoBrainRouter.routeTurn(followUp, prompt, context, conversation, mandate = goal, stillCurrent = ::stageCurrent)
            }
            if (stageChainJobs.isStopRequested(chainId)) {
                stopStageChain(chainId, goal, context, listener, dAttestationOperationIds.ifEmpty { setOf(taskId.ifBlank { chainId }) })
                return
            }
            val nextPlanJson = brain.planJson
            if (!brain.isPlan || nextPlanJson == null) {
                // Provider-authored prose is not outcome evidence. Evaluate the
                // authoritative goal state first, and publish the prose only when the
                // goal is already verified. Unresolved actions get application-owned
                // progress/uncertainty messages instead of provider success claims.
                if (isUiRecovery) {
                    postAi(listener, "Checkpoint RESULT_UNKNOWN dipertahankan. Pesan AI tidak cukup untuk membuktikan tugas selesai; aksi lama tidak diulang.")
                    return
                }
                if (StageFollowUp.isTransientAiUnavailable(brain.content)) {
                    postAi(listener, "Checkpoint tugas dipertahankan. aSu tidak mengulang aksi sebelumnya; pemulihan dapat dilanjutkan saat provider AI tersedia.")
                    val demoted = when {
                        isCheck -> demoteSucceededTask(
                            taskSnapshot,
                            "Verifikasi wajib belum dapat dijalankan karena provider AI tidak tersedia."
                        )
                        demoteUnprovenSuccess(taskSnapshot, goal) -> true
                        wantsContinue -> demoteSucceededTask(
                            taskSnapshot,
                            "Tahap selesai, tetapi tujuan belum terbukti; kelanjutan tidak dapat disusun."
                        )
                        else -> false
                    }
                    if (demoted || !goalVerified) {
                        postAi(listener, "Tujuan belum terbukti; status SUCCEEDED dari tahap persiapan tidak dipertahankan.")
                    }
                    return
                }
                // A plain-text summary is not outcome evidence. The chain ledger is the
                // only source of truth, including after a read-only check or recovery.
                val unproven = GoalCoveragePolicy.unprovenConclusionOutcomes(goal, chainProven)
                if (unproven.isNotEmpty()) {
                    val message = GoalCoveragePolicy.conclusionNotProvenMessage(goal, unproven)
                    postAi(listener, message)
                    postAi(listener, "Checkpoint dipertahankan; tujuan belum terbukti dan tidak diklaim selesai.")
                    persistNonSuccessCheckpoint(taskSnapshot, message)
                    return
                }
                if (!goalVerified) {
                    val demoted = demoteSucceededTask(
                        taskSnapshot,
                        "Kesimpulan teks belum membuktikan tujuan selesai; checkpoint dipertahankan."
                    )
                    if (demoted || !goalVerified) {
                        postAi(listener, "Tujuan belum terbukti; status SUCCEEDED dari tahap persiapan tidak dipertahankan.")
                    }
                    return
                }
                if (plannerDao.getTask(taskId) != taskSnapshot) return
                // The receipt belongs to this goal only. It cannot authenticate
                // an unrelated assertion added by a model at the last stage.
                if (!stageCurrent()) return
                val conclusion = if (com.example.asu.llm.ReplyEvidence.unsupported(goal,brain.content))
                    "Bukti tujuan tahap ini telah diperiksa. Lihat rincian di Aktivitas."
                else brain.content
                postAi(listener, conclusion, speak = true)
                stageChainCheckpoints.clear(context, chainId)
                return
            }
            if (!stageCurrent()) return
            fun allowedProposal(proposal: List<PlanStep>): Boolean {
                if (residual!=null && search!=null) return proposal==residual &&
                    SearchObligations.permits(taskSnapshot,search,history,proposal.first())
                if (retained!=null) return proposal==retained &&
                    RecoveryPolicy.permits(context,goal,history,proposal.first())
                if (history.entries.isNotEmpty() && (history.pending || history.entries.any {
                        it.proof == com.example.asu.planner.Proof.UNPROVEN }) && proposal.size!=1) return false
                return proposal.all { RecoveryPolicy.permits(context,goal,history,it) }
            }
            val candidate = com.example.asu.planner.PlannerPlanParser.parsePlan(nextPlanJson)
            if (candidate != null && isCheck && !StageFollowUp.isReadOnlyPlan(candidate.parseSteps())) {
                val message = "Rencana pemeriksaan memuat aksi yang mengubah keadaan. Usulan ditahan."
                postAi(listener,message)
                demoteSucceededTask(taskSnapshot,message)
                return
            }
            if (candidate != null && !allowedProposal(candidate.parseSteps())) {
                postAi(listener,"Usulan ditahan. Metode, sasaran atau bukti tidak sesuai. Tujuan belum terbukti.")
                return
            }
            val (next, nextJson) = if (residual != null)
                multiStepPlanner.parsePlan(nextPlanJson,goal,context) to nextPlanJson
            else refinePlan(nextPlanJson, goal, context, current = ::stageCurrent)
            if (!stageCurrent() && !stageChainJobs.isStopRequested(chainId)) return
            if (stageChainJobs.isStopRequested(chainId)) {
                stopStageChain(chainId, goal, context, listener, dAttestationOperationIds.ifEmpty { setOf(taskId.ifBlank { chainId }) })
                return
            }
            if (next == null) {
                postAi(listener, "⚠️ Rencana lanjutan dari AI tidak valid; berhenti di sini.")
                val demoted = when {
                    isCheck -> demoteSucceededTask(
                        taskSnapshot,
                        "Rencana verifikasi lanjutan tidak valid; hasil mutasi belum terbukti."
                    )
                    demoteUnprovenSuccess(taskSnapshot, goal) -> true
                    wantsContinue -> demoteSucceededTask(
                        taskSnapshot,
                        "Tahap selesai, tetapi rencana lanjutan tidak valid; tujuan belum terbukti."
                    )
                    else -> false
                }
                if (demoted || !goalVerified) {
                    postAi(listener, "Checkpoint dipertahankan; tujuan belum terbukti dan tidak diklaim selesai.")
                } else if (!isUiRecovery && goalVerified) {
                    stageChainCheckpoints.clear(context, chainId)
                }
                return
            }
            if (!allowedProposal(next.parseSteps())) {
                postAi(listener,"Revisi ditahan. Tujuan belum terbukti.")
                return
            }
            if (isUiRecovery && !StageFollowUp.isValidUiRecoveryPlan(steps, next.parseSteps())) {
                postAi(listener, "⚠️ Rencana pemulihan ditolak karena mengulang operasi yang hasilnya masih tidak pasti. Checkpoint dipertahankan; tidak ada aksi baru dijalankan.")
                return
            }
            if (isCheck && !StageFollowUp.isReadOnlyPlan(next.parseSteps())) {
                val message = "⚠️ Rencana pemeriksaan memuat aksi yang mengubah keadaan; dibatalkan demi keamanan."
                postAi(listener, message)
                if (demoteSucceededTask(taskSnapshot, message)) {
                    postAi(listener, "Checkpoint dipertahankan; hasil verifikasi belum terbukti.")
                }
                return
            }
            val nextNotes = StageFollowUp.planNotes(nextJson).ifBlank { notes }
            val nextWants = isCheck || isUiRecovery || StageFollowUp.planWantsContinue(nextJson)
            // A FINAL follow-up stage must still contain the terminal action the user
            // asked for. Verification/inspection stages are read-only by design and are
            // exempt, but a new final stage that only prepares cannot complete the goal.
            if (!nextWants && !isCheck && !isUiRecovery) {
                // Only outcomes not already proven by ANY earlier stage must appear in
                // the final plan. This keeps a three-or-more-stage compound goal intact
                // without hardcoding a two-stage window.
                val coverageGap = GoalCoveragePolicy.missingOutcomes(
                    goal,
                    next.parseSteps(),
                    alreadyProven = chainProven,
                    priorDraftAvailable = draftAvailable
                )
                if (coverageGap.isNotEmpty()) {
                    val blockedMessage = GoalCoveragePolicy.rejectionMessage(goal, coverageGap)
                    postAi(listener, blockedMessage)
                    postAi(listener, "Checkpoint dipertahankan; tujuan belum tercapai dan tidak diklaim selesai.")
                    persistNonSuccessCheckpoint(taskSnapshot, blockedMessage)
                    return
                }
                val constraintViolations = IntentConstraintPolicy.violations(
                    RequestIntentClassifier.classify(goal),
                    next.parseSteps(),
                    priorDraftAvailable = draftAvailable,
                    priorRecipientAvailable = recipientAvailable
                )
                if (constraintViolations.isNotEmpty()) {
                    val blockedMessage = IntentConstraintPolicy.rejectionMessage(constraintViolations)
                    postAi(listener, blockedMessage)
                    postAi(listener, "Checkpoint dipertahankan; batasan pengguna tetap berlaku.")
                    persistNonSuccessCheckpoint(taskSnapshot, blockedMessage)
                    return
                }
            }
            val nextChain = ChainState(
                next.taskId, goal, nextWants, stage + 1, nextRepairs, nextChecks, nextNotes,
                chainId = chainId,
                requestSequence = requestSequence,
                provenOutcomes = if (evidenceMatches) chainProvenNames else stageProven.map { it.name }.toSet(),
                draftProven = draftAvailable,
                recipientSelected = recipientAvailable,
                application = currentBinding?.appIdentity.orEmpty(),
                attachmentHash = currentBinding?.attachmentHash.orEmpty(),
                evidenceBinding = currentBinding,
                recovery = history,
                obligations = search,
                dAttestationOperationIds = (saved?.dAttestationOperationIds ?: dAttestationOperationIds) + chainId + next.taskId
            )
            // Room durably links the parsed plan to its chain before queue execution can advance.
            val persistedNext = next.copy(stageChainState = stageChainCheckpoints.encode(nextChain))
            if (!stageCurrent() || currentBinding == null || !ManagedPlan.publish(database, context, persistedNext, stageOwner, taskSnapshot)) {
                postAi(listener, "Tahap ditahan. Periksa profil pemilik dan status tugas sebelum melanjutkan.")
                return
            }
            // The user's package authorization follows the logical task across inspect,
            // verification, recovery, retry and resume stage task IDs.
            TaskGrantStore.copyGrants(context, taskId, next.taskId)
            grantFromGoal(next, goal, context)
            StageChainStore.save(context, nextChain)
            StageChainStore.remove(context, taskId)
            if (stageChainJobs.isStopRequested(chainId)) {
                plannerDao.cancelObserved(persistedNext)
                stopStageChain(chainId, goal, context, listener, dAttestationOperationIds.ifEmpty { setOf(taskId.ifBlank { chainId }) })
                return
            }
            postAi(listener, "📋 Tahap ${stage + 1}: ${next.userGoal}\nJumlah langkah: ${next.parseSteps().size}")
            if (stageChainJobs.isStopRequested(chainId)) {
                plannerDao.cancelObserved(persistedNext)
                stopStageChain(chainId, goal, context, listener, dAttestationOperationIds.ifEmpty { setOf(taskId.ifBlank { chainId }) })
                return
            }
            val result = multiStepPlanner.executeQueuedPlan(
                task = persistedNext,
                context = context,
                onStepProgress = { step, current, total ->
                    listener.onAiMessageAdded("Langkah $current/$total: ${step.description.ifBlank { step.action }} [${step.status}]")
                },
                onAsyncResult = { asyncRes -> listener.onAiMessageAdded("Hasil asinkron: ${asyncRes.message}") },
                onExecutionEvent = { event -> listener.onAiMessageAdded(if (search!=null) searchEvent(event) else PlannerExecutionEventFormatter.format(event)) },
                shouldStopBeforeNextStep = { stageChainJobs.isStopRequested(chainId) }
            )
            runStageFollowUp(
                chainId, requestSequence, next.taskId, result.status, goal, nextWants, stage + 1,
                nextRepairs, nextChecks, nextNotes, context, listener, result.goalState,
                nextChain.dAttestationOperationIds
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Pertahankan checkpoint agar gangguan jaringan/provider sementara dapat dipulihkan.
            postAi(listener, Redactor.redact("Tahap lanjutan tertunda dan checkpoint dipertahankan: ${e.message}"))
        }
    }

    /** Izin implisit: hanya aplikasi yang namanya DISEBUT PENGGUNA di perintahnya yang diizinkan untuk tugas ini. */
    private fun grantFromGoal(task: PlannerEntity, userText: String, context: Context) {
        val packages = task.parseSteps()
            .filter { it.action == ToolRegistry.OPEN_APP && AppResolver.isAppMentioned(userText, it.target) }
            .mapNotNull { AppResolver.resolveAppPackage(it.target, context) }
        if (packages.isNotEmpty()) TaskGrantStore.grant(context, task.taskId, packages)
    }

    /**
     * A preparation stage can be SUCCEEDED while the requested outcome is still unproven.
     * If the chain cannot continue, the task must not keep that step-level success.
     * Returns true when the task was demoted and its checkpoint should be preserved.
     */
    private suspend fun demoteUnprovenSuccess(current: PlannerEntity, goal: String): Boolean {
        if (current.status != PlannerStatus.SUCCEEDED) return false
        val proven = GoalCoveragePolicy.provenOutcomes(goal, current.parseSteps(), current.taskId)
        val missing = GoalCoveragePolicy.missingProvenOutcomes(goal, proven)
        if (missing.isEmpty()) return false
        return demoteSucceededTask(current, GoalCoveragePolicy.incompleteOutcomeMessage(goal, missing, atStageLimit = false))
    }

    private suspend fun demoteSucceededTask(current: PlannerEntity, message: String): Boolean =
        current.status == PlannerStatus.SUCCEEDED && persistNonSuccessCheckpoint(current, message)

    /** Never rebase an earlier follow-up decision on a fresher task. */
    private suspend fun persistNonSuccessCheckpoint(current: PlannerEntity, message: String): Boolean {
        if (current.status !in listOf(PlannerStatus.SUCCEEDED, PlannerStatus.RESULT_UNKNOWN)) return false
        return plannerDao.compareAndSet(current, current.copy(status = PlannerStatus.RESULT_UNKNOWN,
            checkpoint = message, errorSummary = message, updatedAt = System.currentTimeMillis())) == 1
    }

    private fun launchChain(
        chain: ChainState,
        status: String,
        context: Context,
        listener: ChatOrchestratorListener,
        goalState: GoalExecutionState? = null
    ) {
        // The autonomous chain is process-owned; UI callbacks are best-effort and weakly held.
        val taskListener = WeakChatOrchestratorListener(listener)
        val inheritedScope = historyScopeLocal.get()
        val scopedProcess = CoroutineScope(processScope(context).coroutineContext + historyScopeLocal.asContextElement(inheritedScope) + com.example.asu.ExecutionControl.element(context))
        stageChainJobs.launch(scopedProcess, chain.chainId) {
            runStageFollowUp(
                chain.chainId, chain.requestSequence, chain.taskId, status, chain.goal, chain.wantsContinue, chain.stage,
                chain.repairsLeft, chain.checksLeft, chain.notes, context.applicationContext, taskListener,
                goalState, chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) }
            )
        }
    }

    /** Stop only the follow-up chain; the current external action/step is never interrupted mid-flight. */
    private suspend fun stopStageChain(
        chainId: String,
        goal: String,
        context: Context,
        listener: ChatOrchestratorListener,
        operationIds: Set<String>
    ) {
        // Keep a Room-backed closed/pending checkpoint until every D operation is revoked.
        val retired = retireStoppedStageChain(context, chainId, operationIds, "stage chain stopped")
        if (!retired) {
            Log.e("aSuStageChain", "STOP_REVOCATION_PENDING chain=$chainId")
        }
        postAi(
            listener,
            "⏸️ Rantai lanjutan untuk \"${Redactor.redact(goal)}\" dihentikan karena ada permintaan baru. " +
                "Tahap yang sudah dimulai tidak diputus paksa; hanya kelanjutan rantainya yang dihentikan."
        )
    }

    /**
     * Fence automatic recovery in the existing Room checkpoint before revoking every D
     * operation. If D is unavailable, the closed checkpoint remains for retry after restart.
     */
    private suspend fun retireStoppedStageChain(
        context: Context,
        chainId: String,
        operationIds: Set<String>,
        reason: String
    ): Boolean {
        val ids = operationIds.filter { it.isNotBlank() }.toSortedSet()
        val fence = stageChainCheckpoints.markRevocationPending(context, chainId, ids)
        val durablePending = if (fence == StageChainCheckpointRepository.RevocationFence.FENCED) {
            stageChainCheckpoints.pendingRevocations().chains.firstOrNull { it.chainId == chainId }
        } else null
        val identitySetConfirmed = fence != StageChainCheckpointRepository.RevocationFence.FENCED ||
            durablePending != null
        val idsToRevoke = durablePending?.dAttestationOperationIds ?: ids
        val revoked = revokeChainAttestations(context, idsToRevoke, reason)
        if (!identitySetConfirmed || !revoked) {
            Log.e("aSuStageChain", "D_REVOCATION_PENDING chain=$chainId fence=$fence reason=$reason")
            return false
        }
        return when (fence) {
            StageChainCheckpointRepository.RevocationFence.FENCED -> try {
                stageChainCheckpoints.clear(context, chainId)
            } catch (error: Exception) {
                Log.e("aSuStageChain", "D_REVOKED_CHECKPOINT_CLEANUP_PENDING chain=$chainId", error)
                false
            }
            StageChainCheckpointRepository.RevocationFence.NO_DURABLE_CHECKPOINT -> {
                // A not-yet-persisted initial chain has no Room recovery owner to fence.
                try {
                    StageChainStore.removeChain(context, chainId)
                } catch (error: Exception) {
                    Log.w("aSuStageChain", "No Room recovery owner; preference cache cleanup deferred", error)
                }
                true
            }
            StageChainCheckpointRepository.RevocationFence.FAILED -> {
                Log.e("aSuStageChain", "D_REVOKED_BUT_CHECKPOINT_FENCE_FAILED chain=$chainId")
                false
            }
        }
    }

    /** Revoke every D operation allocated by this logical chain, including prior stages. */
    private suspend fun revokeChainAttestations(context: Context, chain: ChainState, reason: String): Boolean =
        revokeChainAttestations(
            context,
            chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) },
            reason
        )

    /** The operation-ID form is shared by restored chains and active stop boundaries. */
    private suspend fun revokeChainAttestations(
        context: Context,
        operationIds: Set<String>,
        reason: String
    ): Boolean {
        var confirmed = true
        for (operationId in operationIds.filter { it.isNotBlank() }.distinct()) {
            val revoked = try {
                AttestationAuthority.cancelWithProjectionBarrier(context, operationId, reason)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("aSuStageChain", "D cancellation barrier failed for operation=$operationId reason=$reason", error)
                false
            }
            if (!revoked) confirmed = false
        }
        return confirmed
    }
    /** Request cooperative interruption only for a clearly superseded active chain. */
    private suspend fun requestStopForSupersededChains(
        message: String,
        context: Context,
        currentRequestSequence: Long
    ): Int {
        // Compare persisted and in-flight requests by their original user-message order.
        // An older handler finishing late must never stop a newer request.
        val latestChains = (stageChainCheckpoints.latest(context) + activeInitialChains.values)
            .filter { InitialRequestOrdering.isOlder(it.requestSequence, currentRequestSequence) }
            .associateBy { it.chainId }
            .values
        var stopped = 0

        for (chain in latestChains) {
            if (!StageChainInterruptionPolicy.supersedes(message, chain.goal, chain.notes)) continue

            // A blank taskId represents a request still being reasoned about by the AI.
            // No Room checkpoint exists yet, but its registry reservation is already stoppable.
            val task = if (chain.taskId.isBlank()) null else try {
                plannerDao.getTask(chain.taskId)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("aSuStageChain", "Cannot inspect persisted chain state; preserving checkpoint", error)
                continue
            }
            if (task != null && !ManagedPlan.admitted(context, task)) continue
            if (task?.status == PlannerStatus.WAITING_APPROVAL) continue

            val (isActive, newlyStopped) = synchronized(initialRequestLock) {
                val hasInitialReservation = activeInitialChains.containsKey(chain.chainId)
                val registered = stageChainJobs.isActive(chain.chainId)
                when {
                    hasInitialReservation -> true to stageChainJobs.requestStop(chain.chainId)
                    registered -> true to stageChainJobs.requestStopIfActive(chain.chainId)
                    else -> false to false
                }
            }
            if (isActive) {
                if (newlyStopped) {
                    stopped++
                    // Fence the checkpoint before revoking all stage operation identities.
                    retireStoppedStageChain(
                        context, chain.chainId,
                        chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) },
                        "superseded"
                    )
                }
                continue
            }
            if (chain.taskId.isBlank()) continue

            // A prior provider/network error can leave a persisted checkpoint without a live Job.
            // Clear that stale auto-resume path when the user has moved to a different goal.
            try {
                // Never erase the operation IDs before all D revocations are confirmed.
                if (retireStoppedStageChain(
                    context, chain.chainId,
                    chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) },
                    "stale checkpoint"
                )) stopped++
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Preserve the user's new request even when stale checkpoint cleanup cannot reach Room.
                Log.w("aSuStageChain", "Cannot clear superseded stale checkpoint; keeping it for safe recovery", error)
            }
        }
        return stopped
    }

    /**
     * Continue a safely completed stage after an approval was processed outside chat
     * (for example from the notification receiver). Completed steps are never replayed.
     */
    suspend fun resumeStageChainForTask(
        taskId: String,
        context: Context,
        listener: ChatOrchestratorListener
    ) {
        val task = plannerDao.getTask(taskId) ?: return
        if (!ManagedPlan.admitted(context, task)) return
        if (!PlannerResultSemantics.isSafeStageContinuation(task)) return
        val chain = stageChainCheckpoints.latest(context).firstOrNull { it.taskId == taskId } ?: return
        if (!reserveRecoveryChain(chain)) return
        if (stageChainJobs.isStopRequested(chain.chainId)) {
            releaseRecoveryChain(chain, keepReservationForFollowUp = false)
            retireStoppedStageChain(
                context, chain.chainId,
                chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) },
                "stage continuation resume stopped"
            )
            return
        }
        releaseRecoveryChain(chain, keepReservationForFollowUp = true)
        launchChain(chain, task.status, context, listener, PlannerResultSemantics.stateForPersistedTask(task))
    }

    /** A returning view may request publication, never recovery of execution.
     * No extra history grant. Only original, scoped Room evidence may be used. */
    internal suspend fun publishWaitingResults(context: Context, listener: ChatOrchestratorListener) =
        withContext(Dispatchers.IO) {
            if (!ChatOwner.acquire(context) || !listener.readyForResult()) return@withContext
            PendingWorkResumer.awaitCurrentScan()
            val ticket = ExecutionControl.ticket(context)
            if (!ExecutionControl.valid(context, ticket)) return@withContext
            val owner = prefs.recoveryScope() ?: return@withContext
            if (stageChainCheckpoints.pendingRevocations().blocked) return@withContext
            for (chain in stageChainCheckpoints.latest(context)) {
                if (chain.obligations?.owner.isNullOrEmpty() || chain.wantsContinue ||
                    chain.recovery.reserved || chain.recovery.pending) continue
                val task = plannerDao.getTask(chain.taskId) ?: continue
                if (task.status !in setOf(PlannerStatus.SUCCEEDED, PlannerStatus.FAILED, PlannerStatus.BLOCKED) ||
                    task.parseStepsStrict()?.all { it.action == ToolRegistry.WEB_SEARCH } != true ||
                    !ManagedPlan.admitted(context, task) || JSONObject(task.stageChainState).has("partialOffered")) continue
                if (!listener.readyForResult() || prefs.recoveryScope() != owner ||
                    !ExecutionControl.valid(context, ticket)) return@withContext
                withContext(ExecutionControl.element(ticket) + historyScopeLocal.asContextElement(null)) {
                    runStageFollowUp(chain.chainId, chain.requestSequence, chain.taskId, task.status,
                        chain.goal, false, chain.stage, chain.repairsLeft, chain.checksLeft, chain.notes,
                        context, listener, PlannerResultSemantics.stateForPersistedTask(task),
                        chain.dAttestationOperationIds, publicationOnly = true)
                }
            }
        }

    /**
     * Setelah proses aSu mati/dibuka ulang: melanjutkan tugas READY yang sudah berprogres dan rantai tahap otonom
     * tanpa menunggu tombol Resume. Pemulihan planner harus sudah dijalankan lebih dulu.
     */
    suspend fun resumePendingWork(context: Context, listener: ChatOrchestratorListener) {
        if (!ChatOwner.acquire(context)) return
        // Retry Room-backed pending revocations before considering any automatic recovery.
        val pendingScan = stageChainCheckpoints.pendingRevocations()
        for (pending in pendingScan.chains) {
            retireStoppedStageChain(
                context, pending.chainId,
                pending.dAttestationOperationIds.ifEmpty { setOf(pending.dAttestationOperationId) },
                "retry pending stage-chain revocation"
            )
        }
        if (pendingScan.blocked) {
            // A corrupt checkpoint may hide a closed marker whose D operations are still live.
            // Auto-resuming anything here could replay a chain that should stay stopped.
            Log.e("aSuStageChain", "D_REVOCATION_STATE_UNCERTAIN; automatic recovery blocked")
            return
        }
        val chains = stageChainCheckpoints.latest(context)
        val handled = mutableSetOf<String>()
        val ready = ResumePolicy.progressedQueue(plannerDao.getTasksByStatus(PlannerStatus.READY))
        for (task in ready) {
            if (!ManagedPlan.admitted(context, task)) continue
            handled.add(task.taskId)
            val ageMs = System.currentTimeMillis() - task.updatedAt
            val chain = chains.firstOrNull { it.taskId == task.taskId }
            if (task.stageChainState.isNotBlank() && chain == null) continue
            if (!ResumePolicy.shouldAutoResume(task.parseSteps(), ageMs)) {
                inspectExpiredTask(task, context, listener, chain)
                continue
            }
            val reserved = chain == null || reserveRecoveryChain(chain)
            if (!reserved) continue
            try {
                postAi(listener, "▶️ Melanjutkan tugas yang terputus: ${Redactor.redact(task.userGoal)}")
                if (chain != null && stageChainJobs.isStopRequested(chain.chainId)) {
                    val stopped = plannerDao.cancelObserved(task)
                    releaseRecoveryChain(chain, keepReservationForFollowUp = false)
                    if (stopped != StopResult.UNCHANGED) {
                        retireStoppedStageChain(
                            context, chain.chainId,
                            chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) },
                            "recovered task stop request"
                        )
                    }
                    postAi(listener, stopped.message)
                    continue
                }
                val result = multiStepPlanner.resumeTask(
                    taskId = task.taskId,
                    context = context,
                    shouldStopBeforeNextStep = { chain?.let { stageChainJobs.isStopRequested(it.chainId) } == true }
                )
                if (chain != null) {
                    if (result != null) {
                        releaseRecoveryChain(chain, keepReservationForFollowUp = true)
                        launchChain(chain, result.status, context, listener, result.goalState)
                    } else {
                        releaseRecoveryChain(chain, keepReservationForFollowUp = false)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                if (chain != null) releaseRecoveryChain(chain, keepReservationForFollowUp = false)
                throw cancelled
            } catch (_: Exception) {
                if (chain != null) releaseRecoveryChain(chain, keepReservationForFollowUp = false)
            }
        }
        // Tugas tidak pasti akibat proses mati/layar kedaluwarsa juga harus INSPECT,
        // meskipun rencana awal tidak pernah membuat rantai tahap lanjutan.
        val unknownTasks = plannerDao.getTasksByStatus(PlannerStatus.RESULT_UNKNOWN)
        for (task in unknownTasks) {
            if (!ManagedPlan.admitted(context, task)) continue
            if (task.taskId in handled || !StageFollowUp.hasUnknownStep(task.parseSteps())) continue
            val saved = chains.firstOrNull { it.taskId == task.taskId }
            if (saved == null && task.stageChainState.isNotBlank()) continue
            val inspectionChain = saved ?: ChainState(
                taskId = task.taskId,
                goal = task.userGoal,
                wantsContinue = false,
                stage = 1,
                repairsLeft = 0,
                checksLeft = StageFollowUp.MAX_CHECKS,
                notes = "",
                provenOutcomes = GoalCoveragePolicy.provenOutcomes(task.userGoal, task.parseSteps(), task.taskId)
                    .map { it.name }.toSet(),
                draftProven = GoalCoveragePolicy.hasSuccessfulMessageDraft(task.userGoal, task.parseSteps()),
                recipientSelected = GoalCoveragePolicy.hasRecipientSelection(task.userGoal, task.parseSteps()),
                evidenceBinding = MandateEvidence.binding(
                    task.userGoal, task.taskId, 1, task.parseSteps(), context
                )
            )
            if (saved == null) {
                val encoded = stageChainCheckpoints.encode(inspectionChain)
                val persisted = plannerDao.compareAndSet(task, task.copy(stageChainState = encoded))
                if (persisted != 1) continue
                StageChainStore.save(context, inspectionChain)
            }
            handled.add(task.taskId)
            if (reserveRecoveryChain(inspectionChain)) {
                if (stageChainJobs.isStopRequested(inspectionChain.chainId)) {
                    releaseRecoveryChain(inspectionChain, keepReservationForFollowUp = false)
                    retireStoppedStageChain(
                        context, inspectionChain.chainId,
                        inspectionChain.dAttestationOperationIds.ifEmpty { setOf(inspectionChain.dAttestationOperationId) },
                        "unknown-task recovery stopped"
                    )
                } else {
                    releaseRecoveryChain(inspectionChain, keepReservationForFollowUp = true)
                    launchChain(
                        inspectionChain, task.status, context, listener,
                        PlannerResultSemantics.stateForPersistedTask(task)
                    )
                }
            }
        }

        // A stage that completed every step but left the goal pending is safe to
        // continue after process death: no external action is replayed, and the
        // chain resumes with a continuation or read-only verification stage.
        for (task in unknownTasks) {
            if (!ManagedPlan.admitted(context, task)) continue
            if (task.taskId in handled) continue
            if (!PlannerResultSemantics.isSafeStageContinuation(task)) continue
            val saved = chains.firstOrNull { it.taskId == task.taskId } ?: continue
            handled.add(task.taskId)
            if (!reserveRecoveryChain(saved)) continue
            if (stageChainJobs.isStopRequested(saved.chainId)) {
                releaseRecoveryChain(saved, keepReservationForFollowUp = false)
                retireStoppedStageChain(
                    context, saved.chainId,
                    saved.dAttestationOperationIds.ifEmpty { setOf(saved.dAttestationOperationId) },
                    "unknown continuation recovery stopped"
                )
                continue
            }
            releaseRecoveryChain(saved, keepReservationForFollowUp = true)
            launchChain(saved, task.status, context, listener, PlannerResultSemantics.stateForPersistedTask(task))
        }

        for (chain in chains) {
            if (chain.taskId in handled) continue
            val task = plannerDao.getTask(chain.taskId)
            if (task != null && !ManagedPlan.admitted(context, task)) continue
            if (task == null) {
                retireStoppedStageChain(
                    context, chain.chainId,
                    chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) },
                    "orphaned stage-chain checkpoint"
                )
            } else if (task.status in listOf(PlannerStatus.PLANNED, PlannerStatus.READY) && task.currentStepIndex == 0) {
                // Queued stages also need age checks: otherwise a stale first UI step bypasses
                // the 10-minute limit because it has not yet reached the step-level RUNNING checkpoint.
                if (!ResumePolicy.shouldAutoResume(task)) {
                    inspectExpiredTask(task, context, listener, chain)
                    continue
                }
                // Reserve before posting UI or entering the queue so new intent can stop recovery at a safe boundary.
                if (!reserveRecoveryChain(chain)) continue
                try {
                    postAi(listener, "▶️ Memulihkan tahap ${chain.stage}: ${Redactor.redact(chain.goal)}")
                    if (stageChainJobs.isStopRequested(chain.chainId)) {
                        val stopped = plannerDao.cancelObserved(task)
                        releaseRecoveryChain(chain, keepReservationForFollowUp = false)
                        if (stopped != StopResult.UNCHANGED) {
                            retireStoppedStageChain(
                                context, chain.chainId,
                                chain.dAttestationOperationIds.ifEmpty { setOf(chain.dAttestationOperationId) },
                                "queued stage recovery stopped"
                            )
                        }
                        postAi(listener, stopped.message)
                        continue
                    }
                    val result = multiStepPlanner.executeQueuedPlan(
                        task = task,
                        context = context,
                        onStepProgress = { step, current, total ->
                            listener.onAiMessageAdded("Langkah $current/$total: ${step.description.ifBlank { step.action }} [${step.status}]")
                        },
                        onAsyncResult = { asyncRes -> listener.onAiMessageAdded("Hasil asinkron: ${asyncRes.message}") },
                        onExecutionEvent = { event -> listener.onAiMessageAdded(if (chain.obligations!=null) searchEvent(event) else PlannerExecutionEventFormatter.format(event)) },
                        shouldStopBeforeNextStep = { stageChainJobs.isStopRequested(chain.chainId) }
                    )
                    releaseRecoveryChain(chain, keepReservationForFollowUp = true)
                    launchChain(chain, result.status, context, listener, result.goalState)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    releaseRecoveryChain(chain, keepReservationForFollowUp = false)
                    throw cancelled
                } catch (error: Exception) {
                    releaseRecoveryChain(chain, keepReservationForFollowUp = false)
                    Log.w("aSuStageChain", "Cannot resume queued stage ${task.taskId}", error)
                }
            } else {
                launchChain(chain, task.status, context, listener, PlannerResultSemantics.stateForPersistedTask(task))
            }
        }
    }

    /**
     * Checkpoint kedaluwarsa tidak pernah dieksekusi ulang. Tandai langkah pertama
     * yang bisa diperiksa sebagai RESULT_UNKNOWN lalu jalankan INSPECT baca-saja.
     */
    private suspend fun inspectExpiredTask(
        task: PlannerEntity,
        context: Context,
        listener: ChatOrchestratorListener,
        previousChain: ChainState? = null
    ) {
        // (F-2 sweep) Jalur ini juga men-serialisasi ulang rencana. Bila payload tersimpan
        // tidak ter-decode PENUH, JANGAN menulis ulang: parsing permisif akan memangkas entri
        // rusak dan menghancurkan data. Tetap aman & baca-saja: tandai RESULT_UNKNOWN dengan
        // stepsJson ASLI dipertahankan, dan JANGAN memulai rantai INSPECT (tidak dapat
        // diandalkan dari rencana yang rusak). Tidak ada aksi yang didispatch dari sini.
        val structuralSteps = task.parseStepsStructural()
        if (structuralSteps == null) {
            val note = "Checkpoint kedaluwarsa dan struktur rencana tersimpan tidak valid. " +
                "aSu tidak menulis ulang data mentah; aksi tidak diulang."
            val demoted = task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                errorSummary = note,
                checkpoint = note,
                updatedAt = System.currentTimeMillis()
            )
            // (WO#8) CAS: a newer cancellation or progress wins; on loss do not post or launch.
            if (persistExpiredInspection(task, demoted) != 1) return
            postAi(listener, "⏸️ ${Redactor.redact(task.userGoal)}\n$note Perlu ditinjau sebelum dilanjutkan.")
            return
        }
        val steps = structuralSteps.toMutableList()
        val expiredUi = ResumePolicy.hasRemainingUiSteps(steps)
        val inspectionIndex = steps.indexOfFirst { step ->
            step.status != PlannerStatus.SUCCEEDED &&
                (if (expiredUi) ResumePolicy.isUiAction(step.action) else ToolRegistry.isTermuxBacked(step.action))
        }
        val note = when {
            System.currentTimeMillis() - task.updatedAt < 0L ->
                "Waktu checkpoint tidak valid. aSu tidak akan mengulangi aksi tanpa pemeriksaan."
            expiredUi ->
                "Checkpoint UI berumur 10 menit atau lebih. Aksi UI tidak diulang; aSu akan mengamati layar dahulu."
            else ->
                "Checkpoint Termux/developer/baca berumur lebih dari 24 jam. Perintah tidak dilanjutkan otomatis; aSu akan memeriksa keadaan dahulu."
        }
        if (inspectionIndex >= 0) {
            val uncertainStep = steps[inspectionIndex]
            uncertainStep.status = PlannerStatus.RESULT_UNKNOWN
            uncertainStep.result = "Konteks checkpoint kedaluwarsa. Jangan ulangi aksi ini; periksa keadaan aktual dengan INSPECT baca-saja."
        }
        val inspectionChain = if (inspectionIndex >= 0 && StageFollowUp.hasUnknownStep(steps)) {
            previousChain?.copy(
                goal = task.userGoal,
                wantsContinue = false,
                repairsLeft = 0,
                checksLeft = previousChain.checksLeft,
                savedAt = System.currentTimeMillis()
            ) ?: ChainState(
                taskId = task.taskId,
                goal = task.userGoal,
                wantsContinue = false,
                stage = 1,
                repairsLeft = 0,
                checksLeft = StageFollowUp.MAX_CHECKS,
                notes = "",
                provenOutcomes = GoalCoveragePolicy.provenOutcomes(task.userGoal, steps, task.taskId)
                    .map { it.name }.toSet(),
                draftProven = GoalCoveragePolicy.hasSuccessfulMessageDraft(task.userGoal, steps),
                recipientSelected = GoalCoveragePolicy.hasRecipientSelection(task.userGoal, steps),
                evidenceBinding = MandateEvidence.binding(
                    task.userGoal, task.taskId, 1, steps, context
                )
            )
        } else null
        val uncertainTask = task.copy(
            status = PlannerStatus.RESULT_UNKNOWN,
            stepsJson = PlannerEntity.serializeSteps(steps),
            currentStepIndex = if (inspectionIndex >= 0) inspectionIndex else task.currentStepIndex,
            errorSummary = note,
            checkpoint = note,
            updatedAt = System.currentTimeMillis(),
            stageChainState = inspectionChain?.let { stageChainCheckpoints.encode(it) } ?: task.stageChainState
        )
        // (WO#8) Single CAS: demotion + stage-chain checkpoint persisted atomically.
        // A newer cancellation or progress wins; on loss do not save, post, or launch.
        if (persistExpiredInspection(task, uncertainTask) != 1) return

        if (inspectionChain != null) {
            StageChainStore.save(context, inspectionChain)
            onExpiredInspectionChainSaved?.invoke(inspectionChain)
            postAi(listener, "🔎 ${Redactor.redact(task.userGoal)}\n$note Pemeriksaan INSPECT dimulai tanpa mengulangi aksi lama.")
            val launcher = expiredInspectionChainLauncher
            if (launcher != null) {
                launcher(inspectionChain)
            } else {
                launchChain(
                    inspectionChain, PlannerStatus.RESULT_UNKNOWN, context, listener,
                    GoalExecutionState.UNCERTAIN_DISPATCH
                )
            }
        } else {
            val chainCheck = stageChainCheckpoints.inspect(task)
            val chainId = previousChain?.chainId ?: chainCheck.chain?.chainId
            if (chainId != null) {
                val chain = previousChain ?: chainCheck.chain
                val operationIds = chain?.dAttestationOperationIds ?: setOf(task.taskId)
                retireStoppedStageChain(
                    context, chainId, operationIds.ifEmpty { setOf(task.taskId) },
                    "expired inspection was not launched"
                )
            } else if (chainCheck.state == StageChainCheckpointRepository.RowState.CORRUPT) {
                // Never drop unreadable durable evidence silently: revoke the observed
                // identity and leave the row for inspection instead of clearing it.
                retireStoppedStageChain(
                    context, task.taskId, setOf(task.taskId),
                    "expired inspection with unreadable stage-chain checkpoint"
                )
            } else {
                StageChainStore.remove(context, task.taskId)
            }
            postAi(listener, "⏸️ ${Redactor.redact(task.userGoal)}\n$note Perlu ditinjau sebelum dilanjutkan.")
        }
    }

    /**
     * (WO#8) Persist an expired-checkpoint inspection only while the stored row still matches
     * the snapshot inspected. A newer cancellation or async-result transition therefore wins:
     * the CAS updates zero rows, and the caller must not post messages or launch a chain.
     */
    private suspend fun persistExpiredInspection(observed: PlannerEntity, result: PlannerEntity): Int {
        beforeExpiredInspectionPersist?.invoke()
        return plannerDao.compareAndSet(observed, result)
    }

    /** Test seam: replaces the follow-up AI response. Null in production. */
    internal var followUpBrainOverride: (suspend (String) -> BrainResponse)? = null

    /** Test seam: invoked immediately before the F-2 CAS. Null in production. */
    internal var beforeExpiredInspectionPersist: (suspend () -> Unit)? = null

    /** Test seam: observes the committed inspection right after its chain snapshot is saved. Null in production. */
    internal var onExpiredInspectionChainSaved: ((ChainState) -> Unit)? = null

    /** Test seam: replaces the real stage-chain launch for committed inspections. Null in production. */
    internal var expiredInspectionChainLauncher: ((ChainState) -> Unit)? = null

    /** Legacy results cannot authorize a second model request. Display only
     * checked links under a query label actually present in the original goal. */
    private suspend fun presentSearchFindings(goal: String, rawResults: String, listener: ChatOrchestratorListener,
                                              current: () -> Boolean) {
        if (!current()) return
        val results = rawResults.split("\n\n").mapNotNull { section ->
            val label = section.substringBefore('\n').removePrefix("Hasil pencarian \"").removeSuffix("\":")
            if (label.isBlank() || !goal.contains(label, ignoreCase = true)) null
            else SearchDelivery.extract(label,section)
        }.distinctBy { it.label }
        if (results.isEmpty() || !current()) return
        val msg = SearchDelivery.format(results)
        val displayed = withContext(Dispatchers.Main) {
            if (!current() || !listener.readyForResult()) false
            else { listener.onAiMessageAdded(msg); true }
        }
        if (displayed && current()) persistConversationMessage("ai",msg,eligible=false)
    }

    @Suppress("UNUSED_PARAMETER") // Preserve existing caller signatures, never project stored context.
    private suspend fun buildConversationContext(original: GoalFrame, prompt: String,
                                                 current: () -> Boolean): Pair<String, String> {
        // Room 18 cannot attest source permissions. Cross-turn topics are
        // projected in RAM by the router, bound to their original epoch.
        return original.objective to ""
    }

    private val review = WorkReview()
    internal val readiness = ReadyReminder()
    private val inquiries = LocalInquiry()
    // One-turn context only. A dispatch with uncertain effect is never a
    // substitute request. It requires a fresh independent explicit goal.
    private data class FailedOpen(val ticket: ExecutionControl.Ticket, val at: Long,
                                  val unresolved: String? = null, val pkg: String? = null)
    private val failedOpen = java.util.concurrent.atomic.AtomicReference<FailedOpen?>()
    private val launchAdmission = kotlinx.coroutines.sync.Mutex()
    private val opening = kotlinx.coroutines.sync.Mutex()
    private val focus = FocusSession()

    private suspend fun brief(plan: BriefPlan, context: Context,
                              identity: com.example.asu.prefs.ChatHistoryScope?): String {
        val ticket = ExecutionControl.ticket(context)
        fun current() = identity != null && prefs.recoveryScope() == identity && ExecutionControl.valid(context, ticket)
        if (!current()) return "Periksa sesi dan kontrol di Aktivitas."
        return plan.compose { topic ->
            check(current())
            when (topic) {
                BriefPlan.Topic.BATTERY -> com.example.asu.awareness.DeviceAwareness(context, memoryManager)
                    .batteryReport(false, true).let { report ->
                        val reading = report.text
                        if (!plan.focus) reading else {
                            val actual = report.sample.forUse(Use.DECISION)?.percent
                            val low = listOfNotNull(actual, plan.reported).minOrNull()?.let { it <= 20 } == true
                            reading + (plan.reported?.let { " Perkiraanmu $it%." } ?: "") +
                                if (low) " Dahulukan kegiatan wajib secara luring. Tunda sinkronisasi sampai ada daya." else ""
                        }
                    }
                BriefPlan.Topic.SHELL -> if (plan.yesterday) {
                    val period = YesterdayWork.period()
                    val receipt = com.example.asu.data.TermuxJobManager.latestReport(context, period)
                    when {
                        period != YesterdayWork.period() -> "Tanggal berubah. Minta pemeriksaan baru."
                        receipt.observed -> "Catatan proses kemarin • " + receipt.text
                        else -> "Status Termux kemarin belum dapat diverifikasi. " + receipt.text +
                            " Periksa riwayat proses bertanggal di Termux tanpa mengulang perintah."
                    }
                } else com.example.asu.data.TermuxJobManager.latestStatus(context)
                BriefPlan.Topic.EXPERIENCE -> LocalAdvice.Experience(false).recommend(memoryManager)
                BriefPlan.Topic.WORK -> if (plan.needsSubject) "Pekerjaan mana yang ingin diperiksa?"
                    else review.inspect(context, plannerDao, plan.filters, plan.recoverYesterday)
                BriefPlan.Topic.PLAN -> {
                    if (plan.unclearBudget) return@compose "Pilih satu durasi untuk menyusun agenda. Draf tetap."
                    val turn = drafts.preview(identity, plan.minutes)
                    val result = drafts.evaluate(turn) { command ->
                        val answer = twoBrainRouter.routeAndExecute(command, context, operation = com.example.asu.llm.ModelOperation())
                        com.example.asu.core.SpecialistAnswer(answer.content, answer.specialistAccepted, answer.agendaStarts)
                    }
                    if (!drafts.fresh(turn)) "Draf berubah. Silakan periksa agenda terkini."
                    else (plan.deadline?.let { "Target $it. Pastikan masih tersedia ${plan.minutes} menit. " } ?: "") + "Usulan dari draf sesi ini. Jadwal tetap.\n" + result.text
                }
            }
        }
    }

    private val drafts = com.example.asu.specialist.DraftConversation()
    internal val countdown = Countdown()
    private val draftChoice = DraftChoice()
    internal fun isLocalConsultation(text: String) =
        ConversationClauses.requestsPreview(text) || StrategyBook.matches(text) || draftChoice.isReply(text) ||
        com.example.asu.llm.ReplyEvidence.statusInquiry(text) ||
        GoalFrame.parse(text).let { it.localPlan || ConversationClauses.parse(it) != null } ||
        focus.choice(text,prefs.currentChatHistoryScope()) != null || readiness.matches(text) || inquiries.answer(text,prefs.currentChatHistoryScope(),false) != null || focus.needsTime(text,prefs.currentChatHistoryScope()) || focus.parse(text, prefs.currentChatHistoryScope()) != null || RecoveryTurn.parse(text) != null ||
        LinkSequence.matches(text.trim()) || review.boundary(text) != null || LocalReceipt.matches(text) || DeviceRoutes.matches(text) || FileGoal.suggestion(text) != null || FileGoal.parse(text) != null || ShellInspection.parse(text) != null || review.needsSelection(text) || review.quoted(text) || review.parse(text, prefs.recoveryScope()) != null || (!com.example.asu.llm.SemanticConstraintPolicy.isTranslation(text) && drafts.interpret(text, prefs.recoveryScope()) != null) || LocalAdvice.parse(text) != null

    private val consulting = java.util.concurrent.atomic.AtomicBoolean()

    /** Isolated route before history, follow-up expansion, memory and remote routing. */
    private suspend fun consultLocal(turn: com.example.asu.specialist.DraftConversation.Turn,
                                     context: Context, listener: ChatOrchestratorListener) {
        val job = requireNotNull(kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job])
        if (!consulting.compareAndSet(false, true)) {
            withContext(Dispatchers.Main) { listener.onAiMessageAdded("Konsultasi masih berjalan. Tunggu atau batalkan dahulu.") }
            return
        }
        try {
            withContext(Dispatchers.Main) {
                listener.onProcessingStateChanged(true)
                listener.onAiMessageAdded("Memeriksa permintaan dengan spesialis lokal…")
            }
            if (!com.example.asu.ExecutionControl.attach(context, job)) {
                withContext(Dispatchers.Main) { listener.onAiMessageUpdated("Konsultasi ditahan. Periksa Aktivitas.") }
                return
            }
            val result = drafts.evaluate(turn) { command ->
                val reply = twoBrainRouter.routeAndExecute(command, context, operation = com.example.asu.llm.ModelOperation())
                com.example.asu.core.SpecialistAnswer(reply.content, reply.specialistAccepted, reply.agendaStarts)
            }
            withContext(Dispatchers.Main) {
                val completed = drafts.finish(prefs.recoveryScope(), turn, result)
                val label = when (completed.outcome) {
                    com.example.asu.specialist.DraftConversation.Outcome.UPDATED -> "Draf lokal • belum dijalankan"
                    com.example.asu.specialist.DraftConversation.Outcome.CLARIFY -> "Perlu keterangan"
                    else -> ""
                }
                listener.onAiMessageUpdated(if (label.isEmpty()) completed.text else label + "\n" + completed.text)
            }
        } finally {
            try {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { listener.onProcessingStateChanged(false) }
            } finally { com.example.asu.ExecutionControl.detach(job); consulting.set(false) }
        }
    }

    suspend fun handleMessage(
        text: String,
        context: Context,
        listener: ChatOrchestratorListener
    ) {
        val admission = DeliveryAuthority.window() ?: return
        withContext(Dispatchers.IO) {
            if (ChatOwner.acquire(context) && admission.current()) handleOnWorker(text, context, listener)
        }
    }

    internal suspend fun handleVoice(text: String, context: Context, listener: ChatOrchestratorListener,
                                     admission: DeliveryAuthority.Window) {
        withContext(Dispatchers.IO) {
            if (!admission.current() || !ChatOwner.acquire(context)) return@withContext
            val ticket = ExecutionControl.ticket(context)
            if (admission.current() && ExecutionControl.valid(context, ticket))
                withContext(ExecutionControl.element(ticket)) { handleOnWorker(text, context, listener, admission) }
        }
    }

    private suspend fun handleOnWorker(text: String, context: Context, listener: ChatOrchestratorListener,
                                       voice: DeliveryAuthority.Window? = null) {
        val scope = prefs.currentChatHistoryScope()
        val window = DeliveryAuthority.window() ?: return
        val identity = scope ?: prefs.recoveryScope()
        val entryTicket = ExecutionControl.ticket(context)
        val entryGeneration = AuthorizationGeneration.snapshot()
        if (voice?.current() == false) return
        TurnModality.localReply(text)?.let { answer ->
            countdown.observer?.frame(GoalFrame.parse(text).copy(planOnly=true, providers=emptySet()))
            val delivery = LocalDelivery(window, listener) {
                identity == prefs.recoveryScope() && ExecutionControl.valid(context, entryTicket) &&
                    entryGeneration == AuthorizationGeneration.snapshot()
            }
            if (delivery.send(LocalChannel.USER, text)) delivery.send(LocalChannel.CHAT, answer)
            return
        }
        val localDraft = Regex("""(?i)^(?:buat(?:kan)?|tulis(?:kan)?)\s+draf[t]?\s+lokal\s+(.+)$""")
            .matchEntire(text.trim())
        if (localDraft != null) {
            val delivery = LocalDelivery(window, listener) {
                identity == prefs.recoveryScope() && ExecutionControl.valid(context,entryTicket)
            }
            val body = localDraft.groupValues[1]
            if (delivery.send(LocalChannel.USER,text)) delivery.send(LocalChannel.CHAT,
                "Draf lokal • $body\nBelum dikirim atau disimpan ke aplikasi lain.")
            return
        }
        val choice = draftChoice.begin(text,scope,entryTicket,entryGeneration)
        if (choice.reply) {
            fun validChoice() = draftChoice.current(choice) && scope == prefs.currentChatHistoryScope() &&
                ExecutionControl.valid(context,entryTicket) && entryGeneration == AuthorizationGeneration.snapshot()
            val draft = countdown.resumeDraft(choice.selected, ::validChoice)
            val delivery = LocalDelivery(window, listener, ::validChoice)
            if (delivery.send(LocalChannel.USER, text)) delivery.send(LocalChannel.CHAT, draft.text)
            return
        }
        suspend fun hold(frame: GoalFrame, reason: String) {
            failedOpen.set(null)
            countdown.observer?.frame(frame)
            val delivery = LocalDelivery(window, listener) {
                identity == prefs.recoveryScope() && ExecutionControl.valid(context, entryTicket) &&
                    entryGeneration == AuthorizationGeneration.snapshot()
            }
            val parts = frame.graph.joinToString(" ") { "Bagian ${it.id} ditahan." }
            val message = "$reason. " + parts.ifEmpty { "Permintaan ditahan." }
            if (delivery.send(LocalChannel.USER, text)) delivery.send(LocalChannel.CHAT, message)
        }
        if (StrategyBook.matches(text)) {
            val ticket = ExecutionControl.ticket(context)
            val result = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                AdaptiveReads(context,database,prefs,scope,ticket).control(text)
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(if (scope==prefs.currentChatHistoryScope() && ExecutionControl.valid(context,ticket))
                    result else "Sesi berubah.")
            }
            return
        }
        // Only a fresh user turn can establish durable restrictions.
        val original = GoalFrame.parse(text)
        val conversation = ConversationClauses.parse(original)
        val parsed = conversation ?: original
        if (!parsed.localPlan && ConversationClauses.containsCalculation(text)) {
            hold(parsed.copy(providers = emptySet(), planOnly = true),
                "Pisahkan hitungan lokal dari permintaan lain")
            return
        }
        if (conversation != null && parsed.planOnly) {
            hold(parsed.copy(providers = emptySet()), "Syarat, aturan atau metode belum jelas")
            return
        }
        val frame = parsed.copy(providers = aiBrain.mandate(parsed, remember = true))
        val permit = aiBrain.capture()
        val failed = failedOpen.getAndSet(null)?.takeIf {
            ExecutionControl.valid(context,it.ticket) &&
                android.os.SystemClock.elapsedRealtime()-it.at in 0L..120_000L
        }
        countdown.observer?.frame(frame)
        // Preserve the existing read-only advice surface when execution is off.
        // Only a closed, unqualified battery query can take that route.
        val adviceOnly = frame.tasks.singleOrNull() == GoalFrame.Task(GoalFrame.Op.POWER) &&
            !frame.planOnly && ModeStore(context).get() != AsuMode.ON && LocalAdvice.parse(text) is LocalAdvice.Battery
        val budgetCorrection = focus.budgetCorrection(frame,scope)
        val timerAtEntry = countdown.reference(entryTicket)
        val ambiguousTimer = timerAtEntry != null && frame.tasks.singleOrNull()?.let {
            it.op == GoalFrame.Op.REPLACE && it.reference == "previous" && !it.denied && !frame.planOnly
        } == true
        val persistent = ambiguousTimer && withContext(Dispatchers.IO) {
            runCatching { Reminders.last(context,entryTicket,true) == Reminders.Delivery.SCHEDULED }.getOrDefault(true)
        }
        if (ambiguousTimer && (budgetCorrection != null || persistent)) {
            withContext(Dispatchers.Main) {
                if (ExecutionControl.valid(context,entryTicket))
                    listener.onAiMessageAdded("Durasi yang ingin diubah milik " +
                        listOfNotNull("timer Chat","agenda fokus".takeIf { budgetCorrection != null },
                            "timer persisten".takeIf { persistent }).joinToString(" atau ") + "?")
            }
            return
        }
        // A profile report is text-only even when another clause normally speaks.
        // Keep private rows out of the single aggregate TTS callback.
        val privateReport = frame.tasks.any {
            it.op == GoalFrame.Op.WORK || it.op == GoalFrame.Op.SHELL_STATUS
        }
        val powerReport = frame.tasks.size > 1 && frame.tasks.any { it.op == GoalFrame.Op.POWER } &&
            frame.tasks.all { it.op == GoalFrame.Op.POWER || it.op == GoalFrame.Op.OTHER }
        val extendedBrief = (privateReport || powerReport) && BriefPlan.coversRemainder(frame)
        if (frame.localPlan && !adviceOnly && budgetCorrection == null && !extendedBrief) {
            // A new timer turn supersedes an earlier focus referent even if
            // the requested change is held. Do not fall back to the old object.
            if (frame.tasks.any { it.op in setOf(GoalFrame.Op.START, GoalFrame.Op.READ,
                    GoalFrame.Op.REPLACE, GoalFrame.Op.STOP, GoalFrame.Op.EXTEND) }) focus.remember(null)
            val generation = AuthorizationGeneration.snapshot()
            val job = kotlinx.coroutines.currentCoroutineContext()
            fun current() = ExecutionControl.valid(context,entryTicket) && identity == prefs.recoveryScope() &&
                generation == AuthorizationGeneration.snapshot()
            job.ensureActive()
            fun permitted(task: GoalFrame.Task): Boolean {
                job.ensureActive()
                return task.op in setOf(GoalFrame.Op.WORK,GoalFrame.Op.SHELL_STATUS,GoalFrame.Op.POWER,GoalFrame.Op.CALC,GoalFrame.Op.NOTE) ||
                    ModeStore(context).get() == AsuMode.ON
            }
            val outcomes = withContext(Dispatchers.IO + ExecutionControl.element(entryTicket)) {
                val strategy = if (frame.payload.memory) countdown.strategy else ReadStrategy()
                countdown.execute(entryTicket,frame,::current,timerAtEntry,::permitted) { task ->
                    fun allowed() = current() && permitted(task)
                    if (task.op == GoalFrame.Op.SHELL_STATUS) {
                        val held = Countdown.Outcome(Countdown.State.HELD,"Status pekerjaan Termux belum tersedia.")
                        if (identity == null || !allowed()) held else withCancellationSafeFallback(held) {
                            val report = com.example.asu.data.TermuxJobManager.latestReport(context)
                            when {
                                !allowed() -> held
                                !report.observed -> held.copy(text=report.text)
                                report.uncertain -> Countdown.Outcome(Countdown.State.UNKNOWN,report.text)
                                else -> Countdown.Outcome(Countdown.State.VERIFIED,report.text)
                            }
                        }
                    } else if (task.op == GoalFrame.Op.WORK) {
                        val held = Countdown.Outcome(Countdown.State.HELD,"Pekerjaan profil belum dapat diperiksa.")
                        if (identity == null || !allowed()) held else withCancellationSafeFallback(held) {
                            val filters = if (task.qualifier.isEmpty()) setOf(WorkFilter.ALL)
                                else WorkFilter.matches(task.qualifier)
                            if (filters.isEmpty()) return@withCancellationSafeFallback held
                            val result = review.inspect(context,plannerDao,filters)
                            if (!allowed()) held else {
                                review.remember(scope)
                                Countdown.Outcome(Countdown.State.VERIFIED,result)
                            }
                        }
                    } else if (task.op in setOf(GoalFrame.Op.POWER,GoalFrame.Op.STORAGE)) {
                        AdaptiveReads(context,database,prefs,scope,entryTicket)
                            .read(task,frame.payload.memory,countdown.observer,strategy,::allowed)
                    } else if (task.op != GoalFrame.Op.OPEN) {
                        DeviceRoutes.perform(context,entryTicket,task,::allowed,countdown.observer,strategy)
                    } else if (scope == null || !opening.tryLock()) {
                        Countdown.Outcome(Countdown.State.HELD,"Peluncuran ditahan. Periksa sesi dan tugas aktif.")
                    } else try {
                        val request = DeviceRequest(listOf(task.value),false)
                        val plan = request.select(context)
                        if (plan == null || request.select(context) != plan || !allowed()) {
                            Countdown.Outcome(Countdown.State.HELD,"Aplikasi belum unik atau izin berubah.")
                        } else {
                            var proof: String? = null
                            val result = executeLaunch(context,plan) { proof = it }
                            val verified = proof != null && result.status == ActionStatus.SUCCEEDED && allowed()
                            Countdown.Outcome(if (verified) Countdown.State.VERIFIED else Countdown.State.UNKNOWN,
                                ChatExecutionFeedback.singleAction(plan.action,plan.target,result),true)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: RuntimeException) {
                        Countdown.Outcome(Countdown.State.UNKNOWN,"Peluncuran belum pasti. Periksa aplikasi.",true)
                    } finally { opening.unlock() }
                }
            }
            val search = outcomes.indices.singleOrNull { outcomes[it].searchReady }
            val projected = search?.let { ClauseSearch.project(frame,frame.graph[it]) }
            val hold = when {
                search == null -> null
                projected == null -> "Kueri web bagian ${search+1} belum jelas. Pencarian ditahan."
                projected.providers.isEmpty() || !prefs.remoteReasoning || identity == null ->
                    "Pencarian bagian ${search+1} ditahan karena izin ekspor dibatasi."
                else -> null
            }
            // Computation has already completed. Sequence only the presentation
            // of a leading web clause followed by independent local arithmetic.
            val webFirst = search == 0 && frame.tasks.drop(1).isNotEmpty() &&
                frame.tasks.drop(1).all { it.op == GoalFrame.Op.CALC }
            val parts = outcomes.map { it.text }.filter(String::isNotEmpty)
            val delivery = LocalDelivery(window, listener, ::current)
            if (!delivery.send(LocalChannel.USER, text)) return
            suspend fun publishSearch(): Boolean {
                if (projected == null || hold != null || !window.current() || !current() ||
                    !aiBrain.valid(permit) || !prefs.remoteReasoning || ModeStore(context).get() != AsuMode.ON)
                    return false
                withContext(historyScopeLocal.asContextElement(scope) + ExecutionControl.element(entryTicket) +
                    exportAllowed.asContextElement(false)) {
                    handleMessageInHistoryScope(projected,context,listener,permit,clause=true)
                }
                return true
            }
            val messages = if (webFirst) {
                val status = if (publishSearch()) null else hold ?: "Pencarian ditahan."
                listOfNotNull(status) + parts
            } else parts + listOfNotNull(hold)
            val reply = messages.joinToString("\n")
            if (!delivery.send(LocalChannel.CHAT, reply)) return
            // Only a missing draft source can create a pending choice. The
            // delivery checks for CHAT, SPEECH and WEB remain independent.
            if (conversation != null && outcomes.lastOrNull()?.hold == GoalEvent.Hold.MISSING &&
                window.current() && current()) {
                job.ensureActive()
                draftChoice.offered(choice, scope, entryTicket, generation, frame, outcomes, window)
            }
            if (!privateReport && !powerReport) delivery.send(LocalChannel.SPEECH, reply)
            if (!webFirst) publishSearch()
            return
        }
        val localGoal = com.example.asu.llm.LocalGoal.parse(text)
        if (localGoal?.capability in setOf("missing","note","cancel")) {
            val ticket = ExecutionControl.ticket(context)
            val answer = when (localGoal?.capability) {
                "note" -> "Draf di Chat saja • ${localGoal.value}\nBelum disimpan ke aplikasi catatan atau dikirim."
                "missing" -> "Untuk siapa dan apa isi pesannya? Belum ada yang dikirim."
                else -> "Permintaan dalam pesan ini tidak saya jalankan. Status tugas sebelumnya tidak berubah oleh pesan ini."
            }
            withContext(Dispatchers.Main) {
                if (ExecutionControl.valid(context,ticket)) listener.onAiMessageAdded(answer)
            }
            return
        }
        if (com.example.asu.llm.ReplyEvidence.statusInquiry(text)) {
            val ticket = ExecutionControl.ticket(context)
            withContext(Dispatchers.Main) {
                if (ExecutionControl.valid(context,ticket)) listener.onAiMessageAdded(
                    "Saya belum bisa memastikan hasilnya dari pesan ini. Periksa riwayat transaksi atau status pengiriman di aplikasi tujuan sebelum mencoba lagi.")
            }
            return
        }
        val redirect = DeviceRequest.redirect(text)
        val replacement = DeviceRequest.replacementName(text)
        val chosenTime = focus.beginTurn(text,scope)
        val focusPlan = focus.parse(text, scope)
        val yesterdayPlan = focusPlan?.takeIf { it.recoverYesterday }
        val checkedFile = FileGoal.withVerification(text)
        val fileRequest = checkedFile ?: FileGoal.parse(text)
        if (fileRequest == null) fileEffects.clearPreview()
        val suggestion = if (fileRequest == null) FileGoal.suggestion(text) else null
        if (suggestion != null) {
            val ticket = ExecutionControl.ticket(context)
            fun valid() = scope != null && scope == prefs.currentChatHistoryScope() && ExecutionControl.valid(context,ticket)
            val answer = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                withCancellationSafeFallback("Pratinjau tidak tersedia.") {
                    if (!valid()) "Periksa sesi terlebih dahulu." else fileEffects.handle(context,suggestion)
                }
            }
            withContext(Dispatchers.Main) {
                if (valid()) {
                    listener.onUserMessageAdded(text)
                    listener.onAiMessageAdded("Usulan penyedia • home privat Termux. Belum ada perubahan. Persetujuan hanya untuk lokasi ini. " + answer)
                } else listener.onAiMessageAdded("Sesi berubah. Tidak ada perubahan berkas.")
            }
            return
        }
        if (readiness.matches(text)) {
            withContext(Dispatchers.Main) {
                if (identity != null && prefs.recoveryScope() == identity) {
                    listener.onUserMessageAdded(text)
                    listener.onAiMessageAdded(readiness.handle(context,text))
                } else listener.onAiMessageAdded("Periksa sesi terlebih dahulu.")
            }
            return
        }
        inquiries.answer(text,scope,true)?.let { answer ->
            withContext(Dispatchers.Main) {
                if (identity == prefs.recoveryScope()) {
                    listener.onUserMessageAdded(text)
                    val prior = if (failed?.unresolved != null && text.trimStart().startsWith("batal",true) &&
                        ExecutionControl.valid(context,failed.ticket) && ActionApprovalManager.getPendingRequests().isEmpty())
                        "Peluncuran sebelumnya belum terverifikasi. Tidak ada persetujuan yang menunggu. " else ""
                    listener.onAiMessageAdded(prior + answer)
                }
            }
            return
        }
        if (redirect != null && (failed?.unresolved?.equals(redirect.first,true) != true ||
                failed.pkg == null || ActionApprovalManager.getPendingRequests().isNotEmpty())) {
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded("Saya belum bisa memastikan aksi sebelumnya. Periksa Aktivitas. Tidak ada peluncuran tambahan.")
            }
            return
        }
        if (replacement != null && (failed == null || failed.unresolved != null)) {
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded("Sebutkan tindakan untuk aplikasi pengganti. Hasil sebelumnya tidak saya ulangi.")
            }
            return
        }
        ((redirect?.second ?: replacement)?.let { DeviceRequest(listOf(it),false) } ?: DeviceRequest.parse(text))?.let { request ->
            val ticket = ExecutionControl.ticket(context)
            fun current() = scope != null && prefs.currentChatHistoryScope() == scope && ExecutionControl.valid(context,ticket)
            val reply = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                if (!current()) return@withContext "Periksa sesi dan kontrol sebelum melanjutkan."
                // Catalog lookup and battery observation are independent. Only a
                // selected target may enter the existing foreground admission path.
                val candidate = async { withCancellationSafeFallback<LaunchPlan?>(null) { request.select(context) } }
                val report = if (request.readPower && current())
                    com.example.asu.awareness.DeviceAwareness(context,memoryManager).batteryReport(false,true) else null
                val power = report?.text.orEmpty()
                val chosen = candidate.await()
                val level = report?.sample?.forUse(Use.DECISION)?.percent
                val launchReport = when {
                    !current() -> "Sesi berubah."
                    request.names.isEmpty() -> com.example.asu.termux.TermuxReadiness.inspect(context)
                    request.threshold != null && level == null -> "Daya belum pasti. Peluncuran ditahan."
                    request.threshold != null && (level ?: 0) <= request.threshold -> "Syarat daya tidak terpenuhi. Peluncuran dilewati."
                    ModeStore(context).get() != AsuMode.ON -> "Mode OFF. Peluncuran ditahan."
                    chosen == null -> "Aplikasi tujuan belum terlihat atau belum unik. Periksa nama dan izin."
                    redirect != null && chosen.pkg == failed?.pkg -> "Target sama. Saya tidak mengulangi peluncuran yang belum pasti."
                    !opening.tryLock() -> "Ada peluncuran lain. Tunggu hasilnya dahulu."
                    else -> try {
                        val fresh = withCancellationSafeFallback<LaunchPlan?>(null) { request.select(context) }
                        if (!current() || fresh != chosen ||
                            ((replacement != null || redirect != null) && failed?.ticket != ticket)) {
                            "Tujuan atau izin berubah. Periksa ulang sebelum membuka."
                        } else {
                            val generation = AuthorizationGeneration.snapshot()
                            var proof: String? = null
                            val result = executeLaunch(context,chosen) { proof = it }
                            val first = "Pilihan tersedia • ${chosen.pkg}\n" +
                                ChatExecutionFeedback.singleAction(chosen.action,chosen.target,result)
                            val next = request.next
                            when {
                                next == null -> first
                                proof == null || result.status != ActionStatus.SUCCEEDED || !current() ->
                                    first + "\nLangkah berikut ditahan sampai tujuan pertama terverifikasi."
                                else -> {
                                    val leg = DeviceRequest(listOf(next),false)
                                    val selected = withCancellationSafeFallback<LaunchPlan?>(null) { leg.select(context) }
                                    if (selected == null || selected.pkg == chosen.pkg || !current() ||
                                        generation != AuthorizationGeneration.snapshot() ||
                                        AttestationAuthority.isOperationCancelled(context,requireNotNull(proof)))
                                        first + "\nTujuan lanjutan atau bukti berubah. Langkah kedua ditahan."
                                    else first + "\n" + ChatExecutionFeedback.singleAction(selected.action,selected.target,
                                        executeLaunch(context,selected))
                                }
                            }
                        }
                    } finally { opening.unlock() }
                }
                val previous = if (redirect != null) "Hasil awal belum pasti. Saya tidak mengulangi atau menarik efek sebelumnya." else ""
                listOf(previous,power,launchReport).filter(String::isNotBlank).joinToString("\n")
            }
            withContext(Dispatchers.Main) {
                listener.onUserMessageAdded(text)
                listener.onAiMessageAdded(if (current()) reply else "Periksa sesi dan kontrol.")
            }
            return
        }
        RecoveryTurn.parse(text)?.let { turn ->
            val ticket = ExecutionControl.ticket(context)
            val reply = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                withCancellationSafeFallback(fallback = "Periksa status di Aktivitas. Hasil belum pasti.") {
                    if (identity == null || prefs.recoveryScope() != identity || !ExecutionControl.valid(context, ticket))
                        "Periksa sesi dan kontrol di Aktivitas."
                    else turn.run(context, database, identity, links) { brief(it, context, identity) }
                }
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(if (identity == prefs.recoveryScope() && ExecutionControl.valid(context, ticket))
                    reply else "Kontrol atau sesi berubah. Periksa hasil di Aktivitas.")
            }
            return
        }
        if (LocalReceipt.matches(text)) {
            val ticket = ExecutionControl.ticket(context)
            val reply = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) { LocalReceipt.run(context, text) }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(if (ExecutionControl.valid(context, ticket)) reply else "Kontrol atau sesi berubah.")
            }
            return
        }
        if (DeviceRoutes.matches(text)) {
            val reply = withContext(Dispatchers.IO) { DeviceRoutes.inspect(context) }
            withContext(Dispatchers.Main) {
                listener.onUserMessageAdded(text)
                listener.onAiMessageAdded(if (prefs.recoveryScope() == identity) reply else "Sesi berubah. Periksa kembali.")
            }
            return
        }
        if (yesterdayPlan != null) {
            val ticket = ExecutionControl.ticket(context)
            val answer = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                val gate = yesterdayPlan.powerRecovery
                suspend fun continueWork(): String {
                    val reviewText = brief(yesterdayPlan,context,identity)
                    val recovery = if (yesterdayPlan.continueReads && scope != null &&
                        prefs.currentChatHistoryScope() == scope && ExecutionControl.valid(context,ticket))
                        withCancellationSafeFallback("\nPemulihan belum pasti. Tinjau Aktivitas.") {
                            "\n" + YesterdayWork.continueChecks(context,plannerDao,multiStepPlanner,database.termuxJobDao()) {
                                isTaskStopRequested(context,it) || !ExecutionControl.valid(context,ticket) ||
                                    (gate != null && !gate.permits(PowerRecovery.read(context)))
                            }
                        }
                        else ""
                    val files = if (fileRequest != null && scope != null && prefs.currentChatHistoryScope() == scope &&
                        ExecutionControl.valid(context,ticket)) withCancellationSafeFallback("\nHasil berkas belum pasti.") {
                        "\nPemeriksaan berkas Termux · " + fileEffects.handle(context,fileRequest)
                    } else ""
                    return reviewText + recovery + files
                }
                if (gate == null) continueWork() else gate.run(PowerRecovery.read(context)) { continueWork() }
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(if (identity == prefs.recoveryScope() && ExecutionControl.valid(context,ticket))
                    answer else "Kontrol atau sesi berubah. Periksa Aktivitas.")
            }
            return
        }
        fileRequest?.let { request ->
            val ticket = ExecutionControl.ticket(context)
            val reply = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                withCancellationSafeFallback(fallback = "Efek berkas belum pasti. Jangan ulangi otomatis.") {
                    if (identity == null || prefs.recoveryScope() != identity) "Periksa sesi terlebih dahulu."
                    else {
                        val verification = if (checkedFile == null) ""
                            else if (text.contains("hash",true) || text.contains("sha",true))
                                "Penyalinan dan perbandingan hash sumber serta salinan. "
                            else "Penulisan dan baca ulang melalui verifikasi SHA-256. "
                        verification + fileEffects.handle(context,request)
                    }
                }
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(if (identity == prefs.recoveryScope() && ExecutionControl.valid(context, ticket))
                    reply else "Kontrol atau sesi berubah. Hasil tidak digunakan.")
            }
            return
        }
        ShellInspection.parse(text)?.let { request ->
            val ticket = ExecutionControl.ticket(context)
            val reply = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                withCancellationSafeFallback(fallback = "Pemeriksaan Termux belum dapat dipastikan.") {
                    if (identity == null || prefs.recoveryScope() != identity) "Periksa sesi terlebih dahulu."
                    else ShellInspection.inspect(context, request, actionExecutor) {
                        identity == prefs.recoveryScope() && ExecutionControl.valid(context, ticket)
                    }
                }
            }
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(if (identity == prefs.recoveryScope() && ExecutionControl.valid(context, ticket))
                    reply else "Kontrol atau sesi berubah. Hasil tidak digunakan.")
            }
            return
        }
        review.boundary(text)?.let { answer ->
            withContext(Dispatchers.Main) { listener.onAiMessageAdded(answer) }
            return
        }
        if (review.quoted(text)) {
            withContext(Dispatchers.Main) { listener.onAiMessageAdded("Teks itu dibaca sebagai kutipan. Tidak ada data perangkat yang diperiksa.") }
            return
        }
        if (LinkSequence.matches(text.trim())) {
            val ticket = ExecutionControl.ticket(context)
            val reply = withContext(Dispatchers.IO + ExecutionControl.element(ticket)) {
                if (scope == null || prefs.currentChatHistoryScope() != scope) "Periksa sesi terlebih dahulu."
                else links.turn(context, text.trim())
            }
            withContext(Dispatchers.Main) {
                if (identity == prefs.recoveryScope() && prefs.currentChatHistoryScope() == scope && ExecutionControl.valid(context, ticket)) {
                    listener.onUserMessageAdded(text)
                    listener.onAiMessageAdded(reply)
                }
            }
            return
        }
        if (review.needsSelection(text)) {
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded("Pilih tugas tertentu di Aktivitas dan periksa statusnya. Tidak ada tugas yang diubah.")
            }
            return
        }
        if (focus.needsTime(text,scope)) {
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded(focus.timeQuestion(text))
            }
            return
        }
        (budgetCorrection ?: chosenTime ?: focusPlan ?: review.parse(text, scope))?.let { plan ->
            val ticket = ExecutionControl.ticket(context)
            val answer = withContext(ExecutionControl.element(ticket)) { brief(plan, context, identity) }
            withContext(Dispatchers.Main) {
                if (identity == prefs.recoveryScope() && ExecutionControl.valid(context, ticket)) {
                    listener.onUserMessageAdded(text)
                    if (plan.focus) focus.remember(scope,plan.topics)
                    if (BriefPlan.Topic.WORK in plan.topics && !plan.needsSubject && "pekerjaan profil" in answer)
                        review.remember(scope)
                    listener.onAiMessageAdded(answer)
                } else listener.onAiMessageAdded("Sesi atau kontrol berubah. Hasil tidak ditampilkan.")
            }
            return
        }
        val turn = if (com.example.asu.llm.SemanticConstraintPolicy.isTranslation(text)) null else drafts.interpret(text, identity)
        if (turn != null) {
            kotlinx.coroutines.coroutineScope { consultLocal(turn, context, listener) }
            return
        }
        LocalAdvice.parse(text)?.let { advice ->
            val ticket = ExecutionControl.ticket(context)
            val reply = if (!ExecutionControl.valid(context, ticket)) null else withContext(Dispatchers.IO) {
                withCancellationSafeFallback(fallback = "Data lokal belum tersedia. Coba lagi nanti.") {
                    when (advice) {
                        LocalAdvice.TermuxStatus -> com.example.asu.data.TermuxJobManager.latestStatus(context)
                        is LocalAdvice.Battery -> com.example.asu.awareness.DeviceAwareness(context, memoryManager)
                            .batteryReply(advice.concise, advice.suggest)
                        is LocalAdvice.Experience -> advice.recommend(memoryManager)
                        is LocalAdvice.Clarify -> advice.message
                    }
                }
            }
            withContext(Dispatchers.Main) {
                if (identity == prefs.recoveryScope()) {
                    listener.onUserMessageAdded(text)
                    listener.onAiMessageAdded(if (reply != null && ExecutionControl.valid(context, ticket)) reply
                        else "Permintaan ditahan. Periksa kontrol di Aktivitas.")
                }
            }
            return
        }
        withContext(historyScopeLocal.asContextElement(scope) + ExecutionControl.element(entryTicket) +
            exportAllowed.asContextElement(frame.exportable && com.example.asu.llm.OnlineProjection.active(frame))) {
            val searchGoal = com.example.asu.llm.OnlineProjection.searchGoal(text)
            val outbound = if (searchGoal == text) frame else frame.projectRequest(searchGoal)
            handleMessageInHistoryScope(outbound, context, listener, permit)
        }
    }

    private suspend fun handleMessageInHistoryScope(
        outbound: GoalFrame,
        context: Context,
        listener: ChatOrchestratorListener,
        initialPermit: Pair<com.example.asu.prefs.ChatHistoryScope?,String>,
        clause: Boolean = false
    ) {
        val text = outbound.objective
        val requestHistoryScope = historyScopeLocal.get()
        val initialOwner = requestHistoryScope ?: prefs.recoveryScope()
        if (initialOwner != initialPermit.first) return
        val ticketAtEntry = ExecutionControl.ticket(context)
        // Run privacy/session commands first. Normal turns recover only within the
        // currently active profile/session; D discards projections from stale scopes.
        if (!clause && !text.trimStart().startsWith("/konteks", ignoreCase = true)) {
            try {
                memoryManager.recoverDVerifiedExperienceOutbox(context)
            } catch (error: Exception) {
                Log.e("aSuChat", "D_EXPERIENCE_OUTBOX_RECOVERY_DEFERRED", error)
            }
        }
        if (text.trimStart().startsWith("/konteks", ignoreCase = true)) {
            var scopeChanged = false
            val reply = when (text.trim().lowercase(Locale.ROOT)) {
                "/konteks nonaktif" -> {
                    val wasEnabled = prefs.currentChatHistoryScope() != null
                    if (prefs.setChatHistoryContextPermission(false)) {
                        scopeChanged = wasEnabled
                        if (wasEnabled) "Konteks percakapan dinonaktifkan. Riwayat sesi lama tidak akan dibaca."
                        else "Konteks percakapan sudah nonaktif."
                    } else "Izin konteks gagal diperbarui; akses tetap dibatasi."
                }
                "/konteks aktif" -> {
                    if (prefs.currentChatHistoryScope() != null) "Konteks percakapan sudah aktif pada sesi ini."
                    else if (prefs.setChatHistoryContextPermission(true)) {
                        scopeChanged = true
                        "Konteks percakapan diaktifkan untuk sesi baru."
                    } else "Izin konteks gagal diperbarui."
                }
                "/konteks hapus" -> {
                    val active = prefs.currentChatHistoryScope()
                    val deleted = if (active != null) chatDao.clearMessagesForScope(active.profileId, active.sessionId) else 0
                    val rotated = prefs.rotateChatHistorySession()
                    if (active != null) FileHistory(database).clear(context, active)
                    scopeChanged = deleted > 0 || rotated
                    if (rotated) "Riwayat sesi aktif dihapus ($deleted pesan)." else "Riwayat dihapus, tetapi sesi tidak dapat dirotasi."
                }
                "/konteks hapus semua" -> {
                    chatDao.clearAllMessages()
                    val rotated = prefs.rotateChatHistorySession()
                    FileHistory(database).clear(context, null)
                    scopeChanged = true
                    if (rotated) "Seluruh riwayat percakapan dihapus." else "Riwayat dihapus, tetapi sesi tidak dapat dirotasi."
                }
                else -> "Format: /konteks aktif, /konteks nonaktif, /konteks hapus, atau /konteks hapus semua"
            }
            withContext(Dispatchers.Main) {
                if (scopeChanged) listener.onChatHistoryScopeChanged()
                listener.onAiMessageAdded(reply)
            }
            return
        }
        // Only ChatFragment's local keyboard path may process adaptive memory commands.
        if (text.trimStart().startsWith("/memori", ignoreCase = true)) {
            withContext(Dispatchers.Main) {
                listener.onAiMessageAdded("Ketik perintah memori langsung di chat.")
            }
            return
        }
        // Assign order and publish a temporary reservation before the first suspension.
        // Special control/status commands keep their existing behavior and do not supersede plans.
        val trimmed = text.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        val isApproveCmd = ChatCommandParser.isApproveCmd(trimmed)
        val isRejectCmd = ChatCommandParser.isRejectCmd(trimmed)
        val isTermuxStatusCmd = ChatCommandParser.isTermuxStatusCmd(lower)
        val isPlannerStatusCmd = ChatCommandParser.isPlannerStatusCmd(lower)
        val isRegularMessage = ChatCommandParser.isRegularMessage(trimmed)
        val requestSequence = if (isRegularMessage) {
            initialRequestOrder.updateAndGet { previous ->
                InitialRequestOrdering.nextSequence(previous, System.currentTimeMillis())
            }
        } else null
        val initialChainId = when {
            !isRegularMessage -> null
            clause -> ClauseSearch.id(initialPermit.second)
            else -> UUID.randomUUID().toString()
        }

        if (initialChainId != null && requestSequence != null) {
            val pendingChain = ChainState(
                taskId = "",
                goal = text,
                wantsContinue = false,
                stage = 1,
                repairsLeft = 0,
                checksLeft = StageFollowUp.MAX_CHECKS,
                notes = "",
                chainId = initialChainId,
                requestSequence = requestSequence
            )
            synchronized(initialRequestLock) {
                activeInitialChains[initialChainId] = pendingChain
                stageChainJobs.register(initialChainId)
            }
        }

        try {
            withContext(Dispatchers.Default) {
                val currentMode = try { ModeStore(context).get() } catch (_: Exception) { AsuMode.OFF }
                if (currentMode == AsuMode.MONITOR) {
                    val started = try { InteractionSession(context).start() } catch (_: Exception) { false }
                    if (!started) Log.w("aSuModeGate", "MONITOR_SESSION_START_FAILED")
                }

        // 1. Perintah Persetujuan (Approve)
        if (isApproveCmd) {
            chatApprovalCommandHandler.handleApprovalCommand(trimmed, context, listener)
            return@withContext
        }

        // 2. Perintah Penolakan (Reject)
        if (isRejectCmd) {
            chatApprovalCommandHandler.handleRejectCommand(trimmed, context, listener)
            return@withContext
        }

        val options = LaunchPlan.alternatives(trimmed)
        val launch = if (options == null) LaunchPlan.parse(trimmed) else null
        if (requestHistoryScope == null && (options != null || launch != null ||
                lower in setOf("status peluncuran", "cabut bukti peluncuran terakhir"))) {
            withContext(Dispatchers.Main) {
                if (initialOwner == prefs.recoveryScope()) {
                    listener.onAiMessageAdded("Periksa sesi dan konteks percakapan sebelum memakai riwayat atau tujuan peluncuran.")
                }
            }
            return@withContext
        }
        if (options != null) {
            val selected = if (requestHistoryScope != null && currentMode != AsuMode.OFF)
                LaunchPlan.available(context, options) else null
            val answer = when {
                currentMode == AsuMode.OFF -> "Mode OFF. Tidak ada aplikasi yang dibuka."
                requestHistoryScope == null || prefs.currentChatHistoryScope() != requestHistoryScope ->
                    "Periksa sesi sebelum membuka aplikasi."
                selected == null -> "Tidak ada tujuan yang dapat dikonfirmasi. Periksa aplikasi dan izin profil ini."
                else -> "Tujuan yang tersedia • ${selected.pkg}\n" +
                    ChatExecutionFeedback.singleAction(selected.action, selected.target, executeLaunch(context, selected))
            }
            withContext(Dispatchers.Main) {
                if (prefs.currentChatHistoryScope() == requestHistoryScope) {
                    listener.onUserMessageAdded(text)
                    listener.onAiMessageAdded(answer)
                }
            }
            return@withContext
        }
        if (requestHistoryScope != null && ((launch != null && currentMode != AsuMode.OFF) ||
                lower in setOf("status peluncuran", "cabut bukti peluncuran terakhir"))) {
            if (prefs.currentChatHistoryScope() != requestHistoryScope) return@withContext
            val reply = if (launch == null) LaunchHistory.read(context, lower.startsWith("cabut"))
                else ChatExecutionFeedback.singleAction(launch.action, launch.target, executeLaunch(context, launch))
            withContext(Dispatchers.Main) {
                if (prefs.currentChatHistoryScope() == requestHistoryScope) {
                    listener.onUserMessageAdded(text)
                    listener.onAiMessageAdded(reply)
                }
            }
            return@withContext
        }

        // 3. Perintah Status Termux
        if (lower == "status termux" || lower == "job termux" || lower == "jobs termux" || lower == "termux jobs") {
            handleTermuxStatusCommand(context, listener)
            return@withContext
        }

        // 4. Perintah Status Planner
        if (lower == "status planner" || lower == "status tugas" || lower == "rencana" || lower == "status rencana") {
            handlePlannerStatusCommand(listener, context)
            return@withContext
        }

        // 5. Pesan Reguler -> Alur Two-Brain + Planner
        withContext(Dispatchers.Main) {
            if (!clause) listener.onUserMessageAdded(text)
            listener.onProcessingStateChanged(true)
            if (!clause) listener.onAiMessageAdded("") // placeholder loading
        }

        if (!clause) persistConversationMessage("user", text, outbound.exportable)

        // Resolve short replies using the immediately preceding clarification before
        // asking either brain to reason. The raw user message remains unchanged in history.
        val openClarification = if (clause) null else com.example.asu.discovery.LocalRequests.clarification(text)
            ?: if (trimmed.endsWith('?') && Regex("""(?i)^(buka|open|launch|start)\s+""").containsMatchIn(trimmed))
                "Apakah kamu ingin aku membuka aplikasi itu sekarang? Sebutkan perintahnya tanpa tanda tanya."
            else null
        openClarification?.let { clarification ->
            withContext(Dispatchers.Main) { listener.onProcessingStateChanged(false) }
            postAi(listener, clarification, speak = true)
            return@withContext
        }
        val (effectiveRequestText, conversationHistory) =
            if (outbound.providers.isEmpty() || !outbound.payload.history) text to ""
            else buildConversationContext(outbound,text) {
                aiBrain.valid(initialPermit) && ExecutionControl.valid(context,ticketAtEntry)
            }

        val activeRequestSequence = requestSequence ?: return@withContext
        val activeChainId = initialChainId ?: return@withContext
        val interruptedChains = requestStopForSupersededChains(text, context, activeRequestSequence)
        if (interruptedChains > 0) {
            postAi(
                listener,
                "⏸️ Permintaan baru terdeteksi. ${interruptedChains} rencana/rantai otonom akan berhenti pada batas aman; " +
                    "pesan tindak lanjut atau koreksi yang masih terkait tidak menghentikan rantai."
            )
        }

        try {
            // Evaluasi via TwoBrainRouter. A superseded request must not dispatch stale output.
            if (stageChainJobs.isStopRequested(activeChainId)) return@withContext
            fun currentTurn() = !stageChainJobs.isStopRequested(activeChainId) &&
                ExecutionControl.valid(context,ticketAtEntry) && prefs.recoveryScope() == initialOwner &&
                (!clause || aiBrain.valid(initialPermit) && prefs.remoteReasoning && ModeStore(context).get() == AsuMode.ON)
            val searchScope = SearchObligations.scope(text)
            val clarifySearch = "Pencarian belum dijalankan. Sebutkan kueri untuk tiap bagian secara terpisah dan jelaskan urutan atau syaratnya."
            if (searchScope == com.example.asu.planner.SearchScope.UNRESOLVED ||
                SearchObligations.ambiguous(effectiveRequestText) ||
                searchScope == com.example.asu.planner.SearchScope.MAPPED && text != effectiveRequestText) {
                if (currentTurn()) postAi(listener,clarifySearch,current=::currentTurn)
                return@withContext
            }
            val brainResponse = if (clause) {
                ClauseSearch.propose(aiBrain,outbound,::currentTurn) ?: run {
                    postAi(listener,"Pencarian ditahan. Penyedia daring tidak tersedia.",current=::currentTurn)
                    return@withContext
                }
            } else twoBrainRouter.routeTurn(outbound,effectiveRequestText,context,conversationHistory,
                stillCurrent = { currentTurn() && aiBrain.valid(initialPermit) })
            if (!currentTurn() || brainResponse.source == BrainSource.ONLINE && !aiBrain.valid(initialPermit))
                return@withContext
            if (requestHistoryScope != null && !prefs.isCurrentChatHistoryScope(requestHistoryScope)) return@withContext
            if (stageChainJobs.isStopRequested(activeChainId)) return@withContext
            val requestIntent = if (text == effectiveRequestText) outbound.intent
                else RequestIntentClassifier.classify(effectiveRequestText)

            // A question, state query, negation, hypothetical or ambiguous request must not
            // execute a consequential action merely because the provider returned JSON.
            if (requestIntent.blocksConsequentialAction &&
                (brainResponse.isPlan || brainResponse.singleActionJson != null)
            ) {
                postAi(listener, requestIntent.safeMessage, speak = true)
                return@withContext
            }

            // A single provider proposal stays on webSearch. Give it the same
            // original mandate, queue, policy and completion gates as a plan.
            val single = brainResponse.singleActionJson
            val wrapped = if (single != null && searchScope == com.example.asu.planner.SearchScope.MAPPED) {
                val action = JSONObject(single)
                val step = PlanStep("search1","Pencarian","webSearch",action.optString("target"))
                if (action.optString("action")!=ToolRegistry.WEB_SEARCH || action.optString("details").isNotBlank() ||
                    action.optBoolean("stopAfterResult") || action.optString("verifyText").isNotBlank() ||
                    action.optString("verifyPackage").isNotBlank() || action.has("dependencies") ||
                    !SearchObligations.accepts(text,listOf(step)) ||
                    !GoalCoveragePolicy.isSingleActionSufficient(text,step.action,step.target) ||
                    IntentConstraintPolicy.violation(requestIntent,step.action,step.target,"")!=null) {
                    postAi(listener,clarifySearch,current=::currentTurn)
                    return@withContext
                }
                JSONObject().put("type","plan").put("goal",text)
                    .put("steps",org.json.JSONArray().put(step.toJson())).toString()
            } else null
            val initialPlanJson = wrapped ?: brainResponse.planJson
            if ((brainResponse.isPlan || wrapped!=null) && initialPlanJson != null) {
                // Eksekusi Rencana Bertahap (Multi-Step Planner)
                // A projected proposal contains only the locally wrapped, validated web step.
                // Never ask a model to repair it or expand it into another action.
                val (task, refinedJson) = if (clause)
                    multiStepPlanner.parsePlan(initialPlanJson,effectiveRequestText,context) to initialPlanJson
                else refinePlan(
                    initialPlanJson, effectiveRequestText, context, requireGoalCoverage = true,
                    current = { currentTurn() && aiBrain.valid(initialPermit) }
                )
                if (!currentTurn() || !aiBrain.valid(initialPermit)) return@withContext
                if (task != null) {
                    if (!SearchObligations.accepts(effectiveRequestText,task.parseSteps())) {
                        postAi(listener,clarifySearch,current=::currentTurn)
                        return@withContext
                    }
                    val wantsContinue = StageFollowUp.planWantsContinue(refinedJson)
                    // Goal Coverage Gate: a FINAL plan for a goal that needs an outcome
                    // (send a message, take a photo, commit an action) must contain the
                    // terminal step. Preparation-only plans are rejected before dispatch,
                    // so step completion is never reported as goal completion.
                    val coverageGap = GoalCoveragePolicy.missingOutcomes(effectiveRequestText, task.parseSteps())
                    if (!wantsContinue && coverageGap.isNotEmpty()) {
                        postAi(listener, GoalCoveragePolicy.rejectionMessage(effectiveRequestText, coverageGap), speak = true)
                        return@withContext
                    }
                    // Planner Completeness Gate: rencana awal "putar lagu" tanpa satu pun
                    // langkah interaksi UI tidak mungkin mencapai tujuannya; setelah satu
                    // percobaan revisi di refinePlan, tolak secara jujur tanpa mengeksekusi.
                    if (MusicPlanCompletenessPolicy.isMissingInteraction(effectiveRequestText, task.parseSteps())) {
                        postAi(listener, MusicPlanCompletenessPolicy.rejectionMessage(), speak = true)
                        return@withContext
                    }
                    val constraintViolations = IntentConstraintPolicy.violations(
                        requestIntent,
                        task.parseSteps(),
                        finalPlan = !wantsContinue
                    )
                    if (constraintViolations.isNotEmpty()) {
                        postAi(listener, IntentConstraintPolicy.rejectionMessage(constraintViolations), speak = true)
                        return@withContext
                    }
                    val firstChain = ChainState(
                        taskId = task.taskId,
                        goal = effectiveRequestText,
                        wantsContinue = wantsContinue,
                        stage = 1,
                        repairsLeft = if (clause) 0 else StageFollowUp.MAX_REPAIRS,
                        checksLeft = if (clause) 0 else StageFollowUp.MAX_CHECKS,
                        notes = StageFollowUp.planNotes(refinedJson),
                        chainId = activeChainId,
                        requestSequence = activeRequestSequence,
                        obligations = SearchObligations.start(effectiveRequestText,activeChainId,activeRequestSequence,initialOwner),
                        evidenceBinding = MandateEvidence.binding(
                            effectiveRequestText, activeChainId, 1, task.parseSteps(), context
                        ),
                        dAttestationOperationIds = setOf(activeChainId, task.taskId)
                    )
                    // Promote the pending AI request into its durable plan using the same reservation.
                    val mayStartPlan = synchronized(initialRequestLock) {
                        if (stageChainJobs.isStopRequested(activeChainId)) {
                            false
                        } else {
                            activeInitialChains[activeChainId] = firstChain
                            true
                        }
                    }
                    if (!mayStartPlan) return@withContext

                    val persistedInitial = task.copy(stageChainState = stageChainCheckpoints.encode(firstChain))
                    if (!ManagedPlan.publish(database, context, persistedInitial, initialOwner)) {
                        postAi(listener, "Rencana ditahan. Periksa profil pemilik dan penyimpanan sebelum mencoba lagi.")
                        return@withContext
                    }
                    if (!clause) grantFromGoal(task, effectiveRequestText, context)
                    if (!clause) withContext(Dispatchers.Main) {
                        val message = "📋 Memulai rencana bertahap: ${task.userGoal}\nJumlah langkah: ${task.parseSteps().size}"
                        listener.onAiMessageUpdated(message)
                        listener.onSpeechRequested(message)
                    }
                    StageChainStore.save(context, firstChain)
                    if (stageChainJobs.isStopRequested(firstChain.chainId)) {
                        plannerDao.cancelObserved(persistedInitial)
                        synchronized(initialRequestLock) {
                            activeInitialChains.remove(firstChain.chainId)
                            stageChainJobs.unregister(firstChain.chainId)
                        }
                        retireStoppedStageChain(
                            context, firstChain.chainId,
                            firstChain.dAttestationOperationIds.ifEmpty { setOf(firstChain.dAttestationOperationId) },
                            "initial plan stop request"
                        )
                        return@withContext
                    }

                    val planResult = try {
                        multiStepPlanner.executeQueuedPlan(
                            task = persistedInitial,
                            context = context,
                            onStepProgress = { step, current, total ->
                                if (clause) return@executeQueuedPlan
                                val progressMsg = "Langkah $current/$total: ${step.description.ifBlank { step.action }} [${step.status}]"
                                listener.onAiMessageAdded(progressMsg)
                                listener.onSpeechRequested(progressMsg)
                            },
                            onAsyncResult = { asyncRes ->
                                if (clause) return@executeQueuedPlan
                                val asyncMsg = "Hasil asinkron: ${asyncRes.message}"
                                listener.onAiMessageAdded(asyncMsg)
                                listener.onSpeechRequested(asyncMsg)
                            },
                            onExecutionEvent = { event ->
                                if (!clause) listener.onAiMessageAdded(if (firstChain.obligations!=null) searchEvent(event)
                                    else PlannerExecutionEventFormatter.format(event))
                            },
                            shouldStopBeforeNextStep = { stageChainJobs.isStopRequested(firstChain.chainId) ||
                                clause && !currentTurn() }
                        )
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        synchronized(initialRequestLock) {
                            activeInitialChains.remove(firstChain.chainId)
                            stageChainJobs.unregister(firstChain.chainId)
                        }
                        throw cancelled
                    } catch (error: Exception) {
                        synchronized(initialRequestLock) {
                            activeInitialChains.remove(firstChain.chainId)
                            stageChainJobs.unregister(firstChain.chainId)
                        }
                        throw error
                    }

                    val completedRow = plannerDao.getTask(task.taskId)
                    val doneSteps = completedRow?.parseStepsStrict().orEmpty()
                    val pendingProof = completedRow == null || doneSteps.isEmpty() ||
                        PlannerCompletionPolicy.pending(context,completedRow,doneSteps)
                    val goalVerified = planResult.goalState == GoalExecutionState.GOAL_VERIFIED &&
                        planResult.status == PlannerStatus.SUCCEEDED && planResult.goalVerified &&
                        completedRow?.status == PlannerStatus.SUCCEEDED && completedRow.userGoal == task.userGoal &&
                        !pendingProof && doneSteps.all { it.status == PlannerStatus.SUCCEEDED } &&
                        ManagedPlan.admitted(context,completedRow) && currentTurn()
                    val finalMsg = when {
                        planResult.goalVerified && !goalVerified ->
                            ChatExecutionFeedback.planAwaitingVerification("Bukti atau izin tidak lagi sesuai.")
                        goalVerified ->
                            ChatExecutionFeedback.goalVerified(planResult.message)
                        planResult.goalState == GoalExecutionState.STAGE_COMPLETED_PENDING_CONTINUATION ->
                            ChatExecutionFeedback.planStageCompleted(planResult.message)
                        planResult.goalState == GoalExecutionState.VERIFICATION_PENDING ->
                            ChatExecutionFeedback.planAwaitingVerification(planResult.message)
                        planResult.status == PlannerStatus.SUCCEEDED ->
                            ChatExecutionFeedback.planStageCompleted(planResult.message)
                        else ->
                            ChatExecutionFeedback.planResult(planResult.status, planResult.message)
                    }

                    fun publishable() = currentTurn() && aiBrain.valid(initialPermit) && (!goalVerified ||
                        (completedRow != null && ManagedPlan.admitted(context,completedRow) &&
                            !PlannerCompletionPolicy.pending(context,completedRow,doneSteps)))
                    val claimSearch = goalVerified && firstChain.obligations!=null
                    val ownsPublication = !claimSearch || (listener.readyForResult() && publishable() && completedRow!=null &&
                        stageChainCheckpoints.clear(context,firstChain.chainId,completedRow))
                    if (ownsPublication && claimSearch && completedRow!=null)
                        deliverSearch(context,completedRow,true,listener,speak=true,current=::publishable)
                    else if (ownsPublication && !clause) postAi(listener, finalMsg, speak = true, current = ::publishable)
                    if (ownsPublication && !claimSearch && goalVerified && publishable()) {
                        val findings = plannerDao.getTask(task.taskId)?.parseSteps().orEmpty()
                            .filter { it.action == ToolRegistry.WEB_SEARCH && it.status == PlannerStatus.SUCCEEDED && it.result.isNotBlank() }
                            .joinToString("\n\n") { it.result }
                        if (findings.isNotBlank()) presentSearchFindings(task.userGoal, findings, listener, ::publishable)
                    }
                    val needsFollowUp = planResult.status == PlannerStatus.WAITING_RESULT ||
                        planResult.status == PlannerStatus.WAITING_APPROVAL ||
                        StageFollowUp.decide(
                            planResult.status, wantsContinue, 1, firstChain.repairsLeft,
                            pendingProof, StageFollowUp.hasUnknownStep(doneSteps),
                            firstChain.checksLeft, planResult.goalState
                        ) != StageFollowUp.Kind.NONE

                    val mayRetire = if (!needsFollowUp && !goalVerified && completedRow!=null &&
                        SearchObligations.current(completedRow)?.complete==false &&
                        planResult.status in setOf(PlannerStatus.BLOCKED,PlannerStatus.FAILED,PlannerStatus.RESULT_UNKNOWN))
                        deliverPartial(context, completedRow, listener, ::publishable) else true
                    if (needsFollowUp) {
                        // Persist before handing the same reservation to the autonomous follow-up job.
                        synchronized(initialRequestLock) {
                            activeInitialChains.remove(firstChain.chainId)
                            if (planResult.status == PlannerStatus.WAITING_APPROVAL) {
                                // Approval is a deliberate user decision point; clear only the in-memory stop signal.
                                stageChainJobs.unregister(firstChain.chainId)
                            } else {
                                launchChain(firstChain, planResult.status, context, listener, planResult.goalState)
                            }
                        }
                    } else {
                        synchronized(initialRequestLock) {
                            activeInitialChains.remove(firstChain.chainId)
                            stageChainJobs.unregister(firstChain.chainId)
                        }
                        if (!mayRetire) return@withContext
                        if (planResult.status in setOf(PlannerStatus.CANCELLED, PlannerStatus.FAILED, PlannerStatus.BLOCKED)) {
                            retireStoppedStageChain(
                                context, firstChain.chainId,
                                firstChain.dAttestationOperationIds.ifEmpty { setOf(firstChain.dAttestationOperationId) },
                                "initial planner stage ended without verified success"
                            )
                        } else if (!claimSearch && planResult.status != PlannerStatus.WAITING_APPROVAL &&
                            planResult.status != PlannerStatus.RESULT_UNKNOWN
                        ) {
                            stageChainCheckpoints.clear(context, firstChain.chainId)
                        }
                    }
                    return@withContext
                }
            }

            if (searchScope == com.example.asu.planner.SearchScope.MAPPED) {
                postAi(listener,clarifySearch,current=::currentTurn)
                return@withContext
            }
            if (brainResponse.singleActionJson != null) {
                val json = JSONObject(brainResponse.singleActionJson)
                val action = json.optString("action")
                val target = json.optString("target")
                val details = json.optString("details", "")

                // A goal whose value is an outcome cannot be satisfied by one preparation
                // action (e.g. "openApp WhatsApp" for "kirim pesan ..."). Refuse to dispatch
                // instead of reporting an action-level success as goal completion.
                val approvalDetails = GoalCoveragePolicy.approvalDetailsFor(
                    effectiveRequestText, action, target, details
                )
                val constraintViolation = IntentConstraintPolicy.violation(
                    requestIntent, action, target, approvalDetails
                )
                val singleActionSufficient =
                    GoalCoveragePolicy.isSingleActionSufficient(effectiveRequestText, action, target) &&
                        constraintViolation == null
                val localOpen = action == ToolRegistry.OPEN_APP && brainResponse.source == BrainSource.LOCAL
                val mayDispatchAction = synchronized(initialRequestLock) {
                    if (stageChainJobs.isStopRequested(activeChainId) || !singleActionSufficient) {
                        if (!singleActionSufficient) {
                            activeInitialChains.remove(activeChainId)
                            stageChainJobs.unregister(activeChainId)
                        }
                        false
                    } else {
                        // Local resolution can suspend in PackageManager. Keep cancellation live
                        // up to the port call. The outer finally releases this reservation.
                        if (!localOpen) {
                            activeInitialChains.remove(activeChainId)
                            stageChainJobs.unregister(activeChainId)
                        }
                        true
                    }
                }
                if (!mayDispatchAction) {
                    if (!singleActionSufficient) {
                        if (constraintViolation != null) {
                            postAi(listener, IntentConstraintPolicy.rejectionMessage(listOf(constraintViolation)), speak = true)
                        } else {
                            val gap = GoalCoveragePolicy.missingOutcomes(effectiveRequestText, emptyList())
                            postAi(listener, GoalCoveragePolicy.singleActionRejectionMessage(effectiveRequestText, gap), speak = true)
                        }
                    }
                    return@withContext
                }

                // Eksekusi Aksi Tunggal

                // Kunci state package pemutar target untuk aksi tunggal ini. activeChainId
                // unik per pesan reguler, sehingga target tidak bocor antar-tugas.
                val musicTargetKey = activeChainId
                // Target PELUNCURAN aplikasi (openApp). Ini BUKAN otomatis target musik:
                // aplikasi apa pun bisa dibuka lewat openApp (mis. WhatsApp).
                val launchTargetPackage = launchPackage(context, action, target, approvalDetails, effectiveRequestText)
                val mentionedPlayerPackage =
                    MusicPlayerTargetResolver.resolveMentionedPlayer(effectiveRequestText)
                // Target VERIFIKASI musik diturunkan terpisah dan hanya menerima pemutar
                // audio tepercaya (label pemutar dikenal, package peluncuran yang lolos
                // deteksi pemutar, atau permintaan generik lewat kategori APP_MUSIC).
                // Package non-pemutar (mis. WhatsApp) tidak pernah menjadi target hanya
                // karena berhasil dibuka -> gagal-tertutup. Store hanya sebagai fallback.
                val musicExpectedPackage = MediaPlaybackVerificationPolicy
                    .resolveMusicVerificationTargetPackage(effectiveRequestText, launchTargetPackage, context)
                    ?: MusicPlaybackTargetStore.get(musicTargetKey)
                // Snapshot MediaSession sebelum aksi musik agar pemutaran yang sudah
                // berjalan sebelumnya tidak disalahartikan sebagai hasil aksi ini.
                val musicBaselineState = if (MediaPlaybackVerificationPolicy.requiresPlaybackProof(effectiveRequestText)) {
                    try {
                        MediaSessionPlaybackProbe.current(context, musicExpectedPackage)
                    } catch (error: Exception) {
                        Log.w("aSuChat", "MUSIC_BASELINE_CHECK_FAILED", error)
                        MusicPlaybackEvidence.PlaybackState.Unavailable
                    }
                } else null
                val musicExpectedTitle = MusicPlaybackEvidence.extractExpectedTitle(effectiveRequestText)
                if (mentionedPlayerPackage != null) {
                    MusicPlaybackTargetStore.record(musicTargetKey, mentionedPlayerPackage)
                }
                // Bind the attempt to the exact grant the dispatcher will consume.
                // Task grants are preferred; approved single-use requests are the fallback.
                val attemptTargetPackage = musicExpectedPackage ?: launchTargetPackage
                val attemptGrantId = attemptTargetPackage?.let { pkg ->
                    TaskGrantStore.authorizationGrantId(context, activeChainId, pkg)
                        ?: ActionApprovalManager.authorizationGrantId(
                            action, target, pkg, approvalDetails,
                            activeChainId, GoalOutcomeGate.SINGLE_ACTION_STEP_ID
                        )
                }
                val authorizationGeneration = AuthorizationGeneration.snapshot()
                val memoryConsentGeneration = if (requestHistoryScope != null) {
                    memoryManager.captureMemoryConsentGeneration()
                } else null
                // Attempt ini didaftarkan SEBELUM aksi dieksekusi. Attestation hanya dapat
                // diterbitkan untuk attempt yang benar-benar dimulai dispatcher ini, dan
                // satu attempt hanya dapat menopang satu attestation.
                val liveAttempt = AttestationAuthority.beginAttempt(
                    context,
                    AttemptRequest(
                        operationId = activeChainId,
                        taskId = activeChainId,
                        stepId = GoalOutcomeGate.SINGLE_ACTION_STEP_ID,
                        action = action,
                        target = target,
                        targetPackage = attemptTargetPackage,
                        grantId = attemptGrantId,
                        authorizationGeneration = authorizationGeneration,
                        profileId = requestHistoryScope?.profileId,
                        profileSessionId = requestHistoryScope?.sessionId,
                        profileGeneration = requestHistoryScope?.generation ?: 0L,
                        requiresPlayback = MediaPlaybackVerificationPolicy
                            .requiresPlaybackProof(effectiveRequestText),
                        requiresCamera = GoalCoveragePolicy.requiredOutcomes(effectiveRequestText) ==
                            setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE)
                    )
                )
                if (liveAttempt != null && memoryConsentGeneration != null) {
                    val registered = memoryManager.registerDExperienceConsentSnapshot(
                        liveAttempt.attemptId, memoryConsentGeneration
                    )
                    if (!registered) Log.w(TAG, "E_MEMORY_CONSENT_SNAPSHOT_NOT_REGISTERED")
                }
                val attemptId = liveAttempt?.attemptId.orEmpty()
                val goalAttestationRef = AtomicReference<GoalAttestation?>(null)
                val asyncListenerRef = WeakReference(listener)
                val dispatchJob = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
                val dispatchedActionResult = if (localOpen) {
                    actionExecutor.openLocal(context, effectiveRequestText, target, approvalDetails) {
                        dispatchJob?.isActive != false && !stageChainJobs.isStopRequested(activeChainId)
                    }
                } else actionExecutor.executeActionWithRiskContext(
                    action = action,
                    target = target,
                    context = context,
                    details = approvalDetails,
                    taskId = activeChainId,
                    stepId = GoalOutcomeGate.SINGLE_ACTION_STEP_ID,
                    riskContext = effectiveRequestText,
                    preResolvedPackage = launchTargetPackage
                ) { asyncResult ->
                    processScope(context).launch(historyScopeLocal.asContextElement(requestHistoryScope)) {
                        try {
                            MediaPlaybackVerificationPolicy
                                .resolveMusicVerificationTargetPackage(
                                    effectiveRequestText, asyncResult.packageName, context
                                )
                                ?.let { MusicPlaybackTargetStore.record(musicTargetKey, it) }
                            val asyncPlayback = if (
                                MediaPlaybackVerificationPolicy.requiresPlaybackProof(effectiveRequestText) &&
                                asyncResult.status == ActionStatus.SUCCEEDED
                            ) {
                                val observed = if (action == ToolRegistry.OBSERVE_SCREEN) asyncResult
                                    else actionExecutor.executeObserveScreen(context, musicExpectedPackage)
                                MediaPlaybackVerificationPolicy.verifySingleActionWithProof(
                                    goal = effectiveRequestText,
                                    action = ToolRegistry.OBSERVE_SCREEN,
                                    result = observed,
                                    attemptId = attemptId,
                                    operationId = activeChainId,
                                    target = target,
                                    proofAction = action,
                                    before = musicBaselineState
                                        ?: MusicPlaybackEvidence.PlaybackState.Unavailable,
                                    expectedTitle = musicExpectedTitle,
                                    expectedPackage = musicExpectedPackage,
                                    baselineExpectedPackage = musicExpectedPackage
                                )
                            } else MediaPlaybackVerificationPolicy.PlaybackVerification(asyncResult, null)
                            val asyncResultChecked = asyncPlayback.result
                            val asyncProof = asyncPlayback.proof ?: OutcomeEvidencePolicy.cameraProof(
                                goal = effectiveRequestText,
                                action = action,
                                target = target,
                                result = asyncResultChecked,
                                attemptId = attemptId,
                                operationId = activeChainId
                            )
                            val asyncForeground = if (
                                asyncResultChecked.status == ActionStatus.SUCCEEDED && action == ToolRegistry.OPEN_URI
                            ) awaitUriDestination(asyncResultChecked.packageName, target) else null
                            val asyncVerdict = GoalOutcomeGate.assessSingleAction(
                                goal = effectiveRequestText,
                                action = action,
                                target = target,
                                details = details,
                                result = asyncResultChecked,
                                foreground = asyncForeground,
                                proof = asyncProof
                            )
                            val asyncAttestationProof = asyncProof ?: GoalOutcomeGate.verifiedSingleActionProof(
                                goal = effectiveRequestText,
                                action = action,
                                target = target,
                                targetPackage = attemptTargetPackage,
                                attemptId = attemptId,
                                operationId = activeChainId,
                                verdict = asyncVerdict
                            )
                            val finalAsyncVerdict = attestSingleActionOutcome(
                                context = context,
                                goal = effectiveRequestText,
                                action = action,
                                target = target,
                                verdict = asyncVerdict,
                                proof = asyncAttestationProof,
                                attempt = liveAttempt,
                                operationId = activeChainId,
                                taskId = activeChainId,
                                stepId = GoalOutcomeGate.SINGLE_ACTION_STEP_ID,
                                targetPackage = attemptTargetPackage,
                                grantId = attemptGrantId,
                                authorizationGeneration = authorizationGeneration,
                                historyScope = requestHistoryScope,
                                attestationRef = goalAttestationRef
                            )
                            val asyncMsg = if (finalAsyncVerdict.verification == GoalOutcomeGate.Verification.ACTION_ONLY) {
                                finalAsyncVerdict.result.message
                            } else {
                                ChatExecutionFeedback.asyncResult(
                                    finalAsyncVerdict.result, includeExitCodeOnFailure = true
                                )
                            }
                            asyncListenerRef.get()?.onAiMessageAdded(asyncMsg)
                            try { persistConversationMessage("ai", asyncMsg) }
                            catch (error: Exception) { Log.e("aSuChat", "ASYNC_RESULT_MESSAGE_PERSIST_FAILED", error) }
                            asyncListenerRef.get()?.onSpeechRequested(asyncMsg)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.e("aSuChat", "ASYNC_D_VERIFICATION_FAILED", error)
                            val message = "Hasil aksi asinkron belum dapat diverifikasi; aSu tidak mengklaim berhasil."
                            asyncListenerRef.get()?.onAiMessageAdded(message)
                            try { persistConversationMessage("ai", message) }
                            catch (persistError: Exception) { Log.e("aSuChat", "ASYNC_RESULT_MESSAGE_PERSIST_FAILED", persistError) }
                            asyncListenerRef.get()?.onSpeechRequested(message)
                        }
                    }
                }
                // Rekam target verifikasi musik tepercaya (bukan package peluncuran mentah)
                // agar observasi berikutnya memverifikasi pemutar TARGET (mis. Spotify),
                // bukan aplikasi yang di-hardcode maupun non-pemutar.
                MediaPlaybackVerificationPolicy
                    .resolveMusicVerificationTargetPackage(effectiveRequestText, dispatchedActionResult.packageName, context)
                    ?.let { MusicPlaybackTargetStore.record(musicTargetKey, it) }
                // Verifikasi SELALU memakai target musik tepercaya (musicExpectedPackage),
                // bukan package peluncuran apa pun. Bila target tidak dapat dipastikan,
                // package bernilai null -> verifikasi gagal-tertutup (TARGET_UNRESOLVED).
                // Baseline, hasil peluncuran, observasi, dan verifikasi final karena itu
                // merujuk pada identitas package yang SAMA.
                val resolvedForVerify = musicExpectedPackage
                // Verifikasi musik aksi tunggal harus berbasis bukti MediaSession nyata.
                // Bila aksi bukan observasi (mis. openApp/clickText), ambil observasi
                // sungguhan SETELAH aksi dengan package pemutar target yang sama seperti
                // baseline, lalu verifikasi terhadap observasi itu. Tidak ada bukti buatan:
                // observasi membaca keadaan perangkat sebenarnya, dan target tak pasti
                // tetap gagal-tertutup.
                val needsPostActionObservation =
                    MediaPlaybackVerificationPolicy.requiresPlaybackProof(effectiveRequestText) &&
                        action != ToolRegistry.OBSERVE_SCREEN &&
                        dispatchedActionResult.status == ActionStatus.SUCCEEDED
                val verifiedAction = if (needsPostActionObservation) ToolRegistry.OBSERVE_SCREEN else action
                val verifiedResult = if (needsPostActionObservation) {
                    actionExecutor.executeObserveScreen(context, resolvedForVerify)
                } else {
                    dispatchedActionResult
                }
                val musicVerification = MediaPlaybackVerificationPolicy.verifySingleActionWithProof(
                    goal = effectiveRequestText,
                    action = verifiedAction,
                    result = verifiedResult,
                    attemptId = attemptId,
                    operationId = activeChainId,
                    target = target,
                    proofAction = action,
                    before = musicBaselineState ?: MusicPlaybackEvidence.PlaybackState.Unavailable,
                    expectedTitle = musicExpectedTitle,
                    expectedPackage = resolvedForVerify,
                    baselineExpectedPackage = musicExpectedPackage
                )
                val musicCheckedResult = musicVerification.result
                // Bukti untuk gerbang tujuan: proof MediaSession dari verifier, atau
                // proof kamera dari kebijakan bukti yang sama. Tidak ada boolean pemanggil.
                val actionProof = musicVerification.proof
                    ?: OutcomeEvidencePolicy.cameraProof(
                        goal = effectiveRequestText,
                        action = action,
                        target = target,
                        result = musicCheckedResult,
                        attemptId = attemptId,
                        operationId = activeChainId
                    )
                // Satu gerbang tujuan untuk semua kanal aksi tunggal (CHAT/ONE_SHOT).
                // Gesture, penyerahan URI, atau klik kontrol final bukan bukti tujuan;
                // hanya bukti yang dibawa hasil eksekusi yang boleh disebut berhasil.
                val foregroundAfterAction = if (musicCheckedResult.status == ActionStatus.SUCCEEDED &&
                    action == ToolRegistry.OPEN_URI
                ) awaitUriDestination(musicCheckedResult.packageName, target) else null
                val goalVerdict = GoalOutcomeGate.assessSingleAction(
                    goal = effectiveRequestText,
                    action = action,
                    target = target,
                    details = approvalDetails,
                    result = musicCheckedResult,
                    foreground = foregroundAfterAction,
                    proof = actionProof
                )
                val attestationProof = actionProof ?: GoalOutcomeGate.verifiedSingleActionProof(
                    goal = effectiveRequestText, action = action, target = target,
                    targetPackage = attemptTargetPackage, attemptId = liveAttempt?.attemptId.orEmpty(),
                    operationId = activeChainId, verdict = goalVerdict
                )
                val finalGoalVerdict = attestSingleActionOutcome(
                    context = context,
                    goal = effectiveRequestText,
                    action = action,
                    target = target,
                    verdict = goalVerdict,
                    proof = attestationProof,
                    attempt = liveAttempt,
                    operationId = activeChainId,
                    taskId = activeChainId,
                    stepId = GoalOutcomeGate.SINGLE_ACTION_STEP_ID,
                    targetPackage = attemptTargetPackage,
                    grantId = attemptGrantId,
                    authorizationGeneration = authorizationGeneration,
                    historyScope = requestHistoryScope,
                    attestationRef = goalAttestationRef
                )
                val actionResult = finalGoalVerdict.result
                // A substitution turn may follow only a failure to resolve before
                // dispatch. Keep no grant or replayable operation. The separate
                // UNKNOWN branch remembers only identity for a fresh distinct goal.
                if (action == ToolRegistry.OPEN_APP && actionResult.status == ActionStatus.FAILED &&
                    actionResult.packageName == null && requestHistoryScope != null &&
                    prefs.currentChatHistoryScope() == requestHistoryScope && launchTargetPackage == null &&
                    actionResult.missingBeforeLaunch) {
                    failedOpen.set(FailedOpen(ExecutionControl.ticket(context),android.os.SystemClock.elapsedRealtime()))
                }
                if (action == ToolRegistry.OPEN_APP && actionResult.status == ActionStatus.RESULT_UNKNOWN &&
                    requestHistoryScope != null && prefs.currentChatHistoryScope() == requestHistoryScope &&
                    actionResult.packageName != null && target.length in 1..64) {
                    failedOpen.set(FailedOpen(ExecutionControl.ticket(context),android.os.SystemClock.elapsedRealtime(),
                        target,actionResult.packageName))
                }
                val feedback = if (finalGoalVerdict.verification == GoalOutcomeGate.Verification.ACTION_ONLY) {
                    actionResult.message
                } else {
                    ChatExecutionFeedback.singleAction(action, target, actionResult)
                }

                withContext(Dispatchers.Main) feedbackUi@{
                    listener.onAiMessageUpdated(feedback)
                    if (actionResult.modeGateDecision == ModeGateDecision.MODE_OFF &&
                        ModeGate.forTool(action) != ModeAction.UNKNOWN
                    ) {
                        val activation = DeliveryAuthority.window() ?: return@feedbackUi
                        val activationStarted = AtomicBoolean(false)
                        val activationContext = context.applicationContext
                        val activationTaskListener = WeakChatOrchestratorListener(listener)
                        val activationListenerRef = WeakReference(listener)
                        listener.onModeActivationRequested(action, target, details) {
                            if (activation.current() && activationStarted.compareAndSet(false, true)) {
                                processScope(activationContext).launch(historyScopeLocal.asContextElement(requestHistoryScope)) {
                                    if (requestHistoryScope != null && !prefs.isCurrentChatHistoryScope(requestHistoryScope)) return@launch
                                    if (!activation.current() || !currentTurn() || !aiBrain.valid(initialPermit)) return@launch
                                    val grantId = try {
                                        OneShotGrantStore(activationContext).issue(action, target, details)
                                    } catch (_: Exception) { null }
                                    if (grantId == null) {
                                        postAi(activationTaskListener, "Izin satu-kali gagal dibuat. Mode mungkin sudah berubah; tidak ada aksi yang dijalankan.")
                                    } else {
                                        val oneShotListenerRef = activationListenerRef
                                        // Baseline MediaSession sebelum aksi satu-kali: pemutaran
                                        // yang sudah berjalan sebelumnya tidak boleh menjadi bukti.
                                        val oneShotPlaybackGoal = MediaPlaybackVerificationPolicy
                                            .requiresPlaybackProof(effectiveRequestText)
                                        val oneShotExpectedPackage = if (oneShotPlaybackGoal) {
                                            MusicPlaybackTargetStore.get(musicTargetKey)
                                                ?: MediaPlaybackVerificationPolicy
                                                    .resolveMusicVerificationTargetPackage(
                                                        effectiveRequestText, null, activationContext
                                                    )
                                        } else null
                                        val oneShotBaselineState = if (oneShotPlaybackGoal) {
                                            try {
                                                MediaSessionPlaybackProbe.current(
                                                    activationContext, oneShotExpectedPackage
                                                )
                                            } catch (error: Exception) {
                                                Log.w("aSuChat", "ONE_SHOT_MUSIC_BASELINE_FAILED", error)
                                                MusicPlaybackEvidence.PlaybackState.Unavailable
                                            }
                                        } else null
                                        // One-shot issue advances the authorization epoch. Capture it
                                        // before the dispatcher consumes the single-use grant.
                                        val oneShotAuthorizationGeneration = AuthorizationGeneration.snapshot()
                                        // Attempt satu-kali terpisah dari attempt CHAT: attestation
                                        // hanya sah untuk operasi, tindakan dan target yang sama.
                                        val oneShotAttemptTargetPackage = oneShotExpectedPackage ?: launchTargetPackage
                                        val oneShotAttempt = AttestationAuthority.beginAttempt(
                                            activationContext,
                                            AttemptRequest(
                                                operationId = activeChainId,
                                                taskId = activeChainId,
                                                stepId = "one-shot",
                                                action = action,
                                                target = target,
                                                targetPackage = oneShotAttemptTargetPackage,
                                                grantId = grantId,
                                                authorizationGeneration = oneShotAuthorizationGeneration,
                                                profileId = requestHistoryScope?.profileId,
                                                profileSessionId = requestHistoryScope?.sessionId,
                                                profileGeneration = requestHistoryScope?.generation ?: 0L,
                                                requiresPlayback = MediaPlaybackVerificationPolicy
                                                    .requiresPlaybackProof(effectiveRequestText),
                                                requiresCamera = GoalCoveragePolicy
                                                    .requiredOutcomes(effectiveRequestText) ==
                                                    setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE)
                                            )
                                        )
                                        val oneShotAttemptId = oneShotAttempt?.attemptId.orEmpty()
                                        val oneShotAttestationRef = AtomicReference<GoalAttestation?>(null)
                                        if (!activation.current() || !currentTurn() || !aiBrain.valid(initialPermit)) return@launch
                                        val oneShotResult = actionExecutor.executeActionWithOneShot(
                                            action = action,
                                            target = target,
                                            context = activationContext,
                                            details = details,
                                            grantId = grantId
                                        ) { asyncResult ->
                                            processScope(activationContext).launch(historyScopeLocal.asContextElement(requestHistoryScope)) callback@{
                                                if (!activation.current() || !currentTurn()) return@callback
                                                try {
                                                    val asyncPlayback = if (
                                                        MediaPlaybackVerificationPolicy.requiresPlaybackProof(effectiveRequestText) &&
                                                        asyncResult.status == ActionStatus.SUCCEEDED
                                                    ) {
                                                        val observed = if (action == ToolRegistry.OBSERVE_SCREEN) asyncResult
                                                            else actionExecutor.executeObserveScreen(activationContext, oneShotExpectedPackage)
                                                        MediaPlaybackVerificationPolicy.verifySingleActionWithProof(
                                                            goal = effectiveRequestText,
                                                            action = ToolRegistry.OBSERVE_SCREEN,
                                                            result = observed,
                                                            attemptId = oneShotAttemptId,
                                                            operationId = activeChainId,
                                                            target = target,
                                                            proofAction = action,
                                                            before = oneShotBaselineState
                                                                ?: MusicPlaybackEvidence.PlaybackState.Unavailable,
                                                            expectedTitle = MusicPlaybackEvidence.extractExpectedTitle(effectiveRequestText),
                                                            expectedPackage = oneShotExpectedPackage,
                                                            baselineExpectedPackage = oneShotExpectedPackage
                                                        )
                                                    } else MediaPlaybackVerificationPolicy.PlaybackVerification(asyncResult, null)
                                                    val asyncResultChecked = asyncPlayback.result
                                                    val asyncProof = asyncPlayback.proof ?: OutcomeEvidencePolicy.cameraProof(
                                                        goal = effectiveRequestText,
                                                        action = action,
                                                        target = target,
                                                        result = asyncResultChecked,
                                                        attemptId = oneShotAttemptId,
                                                        operationId = activeChainId
                                                    )
                                                    val asyncForeground = if (
                                                        asyncResultChecked.status == ActionStatus.SUCCEEDED && action == ToolRegistry.OPEN_URI
                                                    ) awaitUriDestination(asyncResultChecked.packageName, target) else null
                                                    val asyncVerdict = GoalOutcomeGate.assessSingleAction(
                                                        goal = effectiveRequestText,
                                                        action = action,
                                                        target = target,
                                                        details = details,
                                                        result = asyncResultChecked,
                                                        foreground = asyncForeground,
                                                        proof = asyncProof
                                                    )
                                                    val asyncAttestationProof = asyncProof ?: GoalOutcomeGate.verifiedSingleActionProof(
                                                        goal = effectiveRequestText,
                                                        action = action,
                                                        target = target,
                                                        targetPackage = oneShotAttemptTargetPackage,
                                                        attemptId = oneShotAttemptId,
                                                        operationId = activeChainId,
                                                        verdict = asyncVerdict
                                                    )
                                                    val finalAsyncVerdict = attestSingleActionOutcome(
                                                        context = activationContext,
                                                        goal = effectiveRequestText,
                                                        action = action,
                                                        target = target,
                                                        verdict = asyncVerdict,
                                                        proof = asyncAttestationProof,
                                                        attempt = oneShotAttempt,
                                                        operationId = activeChainId,
                                                        taskId = activeChainId,
                                                        stepId = "one-shot",
                                                        targetPackage = oneShotAttemptTargetPackage,
                                                        grantId = grantId,
                                                        authorizationGeneration = oneShotAuthorizationGeneration,
                                                        historyScope = requestHistoryScope,
                                                        attestationRef = oneShotAttestationRef
                                                    )
                                                    val asyncMsg = if (finalAsyncVerdict.verification == GoalOutcomeGate.Verification.ACTION_ONLY) {
                                                        finalAsyncVerdict.result.message
                                                    } else {
                                                        ChatExecutionFeedback.asyncResult(
                                                            finalAsyncVerdict.result, includeExitCodeOnFailure = false
                                                        )
                                                    }
                                                    oneShotListenerRef.get()?.onAiMessageAdded(asyncMsg)
                                                    try { persistConversationMessage("ai", asyncMsg) }
                                                    catch (error: Exception) { Log.e("aSuChat", "ONE_SHOT_ASYNC_RESULT_MESSAGE_PERSIST_FAILED", error) }
                                                    oneShotListenerRef.get()?.onSpeechRequested(asyncMsg)
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    Log.e("aSuChat", "ONE_SHOT_ASYNC_D_VERIFICATION_FAILED", error)
                                                    val message = "Hasil aksi satu-kali asinkron belum dapat diverifikasi; aSu tidak mengklaim berhasil."
                                                    oneShotListenerRef.get()?.onAiMessageAdded(message)
                                                    try { persistConversationMessage("ai", message) }
                                                    catch (persistError: Exception) { Log.e("aSuChat", "ONE_SHOT_ASYNC_RESULT_MESSAGE_PERSIST_FAILED", persistError) }
                                                    oneShotListenerRef.get()?.onSpeechRequested(message)
                                                }
                                            }
                                        }
                                        // Jalur satu-kali memakai aturan tujuan yang sama
                                        // dengan CHAT/PLANNER: izin satu-kali membuka
                                        // eksekusi, bukan membuktikan hasil. Observasi
                                        // OBSERVE_SCREEN juga WAJIB melewati verifikasi
                                        // MediaSession: status SUCCEEDED sebuah observasi
                                        // hanya berarti layar terbaca, bukan lagu diputar.
                                        val oneShotVerification = if (oneShotBaselineState != null &&
                                            oneShotResult.status == ActionStatus.SUCCEEDED
                                        ) {
                                            val observed = if (action == ToolRegistry.OBSERVE_SCREEN) {
                                                oneShotResult
                                            } else {
                                                actionExecutor.executeObserveScreen(
                                                    activationContext, oneShotExpectedPackage
                                                )
                                            }
                                            MediaPlaybackVerificationPolicy.verifySingleActionWithProof(
                                                goal = effectiveRequestText,
                                                action = ToolRegistry.OBSERVE_SCREEN,
                                                result = observed,
                                                attemptId = oneShotAttemptId,
                                                operationId = activeChainId,
                                                target = target,
                                                proofAction = action,
                                                before = oneShotBaselineState,
                                                expectedTitle = MusicPlaybackEvidence
                                                    .extractExpectedTitle(effectiveRequestText),
                                                expectedPackage = oneShotExpectedPackage,
                                                baselineExpectedPackage = oneShotExpectedPackage
                                            )
                                        } else MediaPlaybackVerificationPolicy.PlaybackVerification(
                                            oneShotResult, null
                                        )
                                        val oneShotChecked = oneShotVerification.result
                                        val oneShotProof = oneShotVerification.proof
                                            ?: OutcomeEvidencePolicy.cameraProof(
                                                goal = effectiveRequestText,
                                                action = action,
                                                target = target,
                                                result = oneShotChecked,
                                                attemptId = oneShotAttemptId,
                                                operationId = activeChainId
                                            )
                                        val oneShotForeground = if (oneShotChecked.status == ActionStatus.SUCCEEDED &&
                                            action == ToolRegistry.OPEN_URI
                                        ) awaitUriDestination(oneShotChecked.packageName, target) else null
                                        val oneShotVerdict = GoalOutcomeGate.assessSingleAction(
                                            goal = effectiveRequestText,
                                            action = action,
                                            target = target,
                                            details = details,
                                            result = oneShotChecked,
                                            foreground = oneShotForeground,
                                            proof = oneShotProof
                                        )
                                        val oneShotAttestationProof = oneShotProof ?: GoalOutcomeGate.verifiedSingleActionProof(
                                            goal = effectiveRequestText, action = action, target = target,
                                            targetPackage = oneShotAttemptTargetPackage,
                                            attemptId = oneShotAttempt?.attemptId.orEmpty(), operationId = activeChainId,
                                            verdict = oneShotVerdict
                                        )
                                        val finalOneShotVerdict = attestSingleActionOutcome(
                                            context = activationContext,
                                            goal = effectiveRequestText,
                                            action = action,
                                            target = target,
                                            verdict = oneShotVerdict,
                                            proof = oneShotAttestationProof,
                                            attempt = oneShotAttempt,
                                            operationId = activeChainId,
                                            taskId = activeChainId,
                                            stepId = "one-shot",
                                            targetPackage = oneShotAttemptTargetPackage,
                                            grantId = grantId,
                                            authorizationGeneration = oneShotAuthorizationGeneration,
                                            historyScope = requestHistoryScope,
                                            attestationRef = oneShotAttestationRef
                                        )
                                        val oneShotFeedback =
                                            if (finalOneShotVerdict.verification == GoalOutcomeGate.Verification.ACTION_ONLY) {
                                                finalOneShotVerdict.result.message
                                            } else {
                                                ChatExecutionFeedback.oneShot(
                                                    action, target, finalOneShotVerdict.result
                                                )
                                            }
                                        postAi(listener, oneShotFeedback, speak = true)
                                    }
                                }
                            }
                        }
                    }
                    listener.onSpeechRequested(feedback)
                }
                persistConversationMessage("ai", feedback)
                if (action == ToolRegistry.WEB_SEARCH && actionResult.status == ActionStatus.SUCCEEDED) {
                    presentSearchFindings(effectiveRequestText, actionResult.message, listener) { currentTurn() && aiBrain.valid(initialPermit) }
                }
                return@withContext
            }

            // Claim a normal response once it is ready so a later message cannot hide a completed answer.
            val mayPresentResponse = synchronized(initialRequestLock) {
                if (stageChainJobs.isStopRequested(activeChainId)) {
                    false
                } else {
                    activeInitialChains.remove(activeChainId)
                    stageChainJobs.unregister(activeChainId)
                    true
                }
            }
            if (!mayPresentResponse) return@withContext

            // A free-text answer is not evidence that an external outcome happened.
            // Informational, conditional and ordinary conversation remain answerable;
            // action-bearing, state, negative and ambiguous requests cannot use prose
            // as a substitute for execution or proof.
            if (!requestIntent.allowsProviderMessage && !(brainResponse.source == BrainSource.LOCAL && brainResponse.providerInvocations > 0)) {
                val message = requestIntent.safeMessage
                withContext(Dispatchers.Main) {
                    listener.onAiMessageUpdated(message)
                    listener.onSpeechRequested(message)
                }
                persistConversationMessage("ai", message)
                return@withContext
            }

            // Respons Teks Biasa (Percakapan / Info Lokal)
            val attribution = if (brainResponse.source == BrainSource.LOCAL) {
                "[${brainResponse.providerName}]\n"
            } else ""

            val fullText = attribution + brainResponse.content
            val responseWindow = DeliveryAuthority.window() ?: return@withContext
            fun stillAllowed() = currentTurn() &&
                (brainResponse.source == BrainSource.LOCAL || aiBrain.valid(initialPermit))
            val response = LocalDelivery(responseWindow, listener, ::stillAllowed)
            if (!response.send(LocalChannel.UPDATE, fullText)) return@withContext
            response.send(LocalChannel.SPEECH, fullText)
            if (responseWindow.current() && stillAllowed())
                persistConversationMessage("ai", fullText,outbound.exportable)

        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val safeErr = Redactor.redact("Error: ${e.message}")
            if (!clause) withContext(Dispatchers.Main) { listener.onAiMessageUpdated(safeErr) }
            else DeliveryAuthority.window()?.let { window ->
                LocalDelivery(window, listener) {
                    ExecutionControl.valid(context,ticketAtEntry) && aiBrain.valid(initialPermit)
                }.send(LocalChannel.CHAT, "Hasil pencarian belum pasti. Periksa status tanpa mengulang.")
            }
        } finally {
            withContext(Dispatchers.Main) {
                listener.onProcessingStateChanged(false)
            }
        }
            }
        } finally {
            if (initialChainId != null) {
                synchronized(initialRequestLock) {
                    activeInitialChains.remove(initialChainId)
                    stageChainJobs.unregister(initialChainId)
                }
                // Jangan biarkan package pemutar target tertinggal untuk kunci tugas ini.
                MusicPlaybackTargetStore.clear(initialChainId)
            }
        }
    }

    private suspend fun handleTermuxStatusCommand(
        context: Context,
        listener: ChatOrchestratorListener
    ) {
        chatStatusCommandHandler.handleTermuxStatusCommand(context, listener)
    }

    private suspend fun handlePlannerStatusCommand(listener: ChatOrchestratorListener, context: Context) {
        chatStatusCommandHandler.handlePlannerStatusCommand(listener, context)
    }

    companion object {
        private val activePartialOffers = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        private const val TAG = "aSuChatOrchestrator"
    }
}
