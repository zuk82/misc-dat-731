package com.example.asu.specialist

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * E-owned permit adapter. It receives the primary's operation identity and the exact consultation
 * shape, then returns opaque E-issued permits. It does not create grants or relax AgentRegistry.
 */
fun interface SpecialistPermitSource {
    fun permitsFor(operationId: String, task: Consultation): Map<String, Permit>
}

/**
 * G-owned read-only presentation adapter. The returned CostMeter snapshot is passed through;
 * F never recomputes totals or treats a missing/pending value as zero.
 */
fun interface SpecialistCostSnapshotSource {
    fun snapshot(operationId: String): List<String>
}

data class SpecialistExecution(
    val operationId: String,
    val advice: Advice,
    val costSnapshot: List<String>
)

/**
 * Contract consumed by a future primary router. Merely declaring/constructing this adapter does
 * not register it in TwoBrainRouter or activate any provider route.
 */
interface SpecialistRoutePort {
    suspend fun consult(operation: OperationScope, task: Consultation): SpecialistExecution
}

/**
 * Android-hosted, isolated entry point over the EXISTING registry and engine. The primary supplies
 * the OperationScope; E supplies permits; D supplies the proposal broker + durable claim authority;
 * G supplies the masked attempt snapshot. No router, executor, validator, provider, or authority
 * journal is constructed here.
 *
 * Caller cancellation propagates through consult() to the existing engine. Policy invalidation
 * cancels active registry jobs; closing the owning session is irreversible.
 */
class AndroidSpecialistEntryPoint(
    private val registry: AgentRegistry,
    private val engine: ConsultationEngine,
    private val permits: SpecialistPermitSource,
    private val costs: SpecialistCostSnapshotSource,
    private val proposalBroker: AuthorizedBroker? = null,
    private val operationClaims: OperationClaimAuthority? = null
) : SpecialistRoutePort, AutoCloseable {

    init {
        require(engine.registry === registry) { "Entry point and engine must share one AgentRegistry" }
    }

    override suspend fun consult(operation: OperationScope, task: Consultation): SpecialistExecution {
        currentCoroutineContext().ensureActive()
        val issued = permits.permitsFor(operation.id, task).toMap()
        val advice = engine.consult(task.copy(permits = issued))
        currentCoroutineContext().ensureActive()
        val snapshot = costs.snapshot(operation.id).toList()
        return SpecialistExecution(operation.id, advice, snapshot)
    }

    /** Uses the engine's shared admission, concurrency, deadline and budget for a batch. */
    suspend fun consultBatch(operation: OperationScope, tasks: List<Consultation>): List<SpecialistExecution> {
        require(tasks.isNotEmpty())
        currentCoroutineContext().ensureActive()
        val admitted = tasks.map { task ->
            task.copy(permits = permits.permitsFor(operation.id, task).toMap())
        }
        val advice = engine.batch(admitted)
        currentCoroutineContext().ensureActive()
        val snapshot = costs.snapshot(operation.id).toList()
        return advice.map { SpecialistExecution(operation.id, it, snapshot) }
    }

    suspend fun workflow(operation: OperationScope, steps: List<Step>): List<SpecialistExecution> {
        currentCoroutineContext().ensureActive()
        val advice = engine.workflow(steps)
        currentCoroutineContext().ensureActive()
        val snapshot = costs.snapshot(operation.id).toList()
        return advice.map { SpecialistExecution(operation.id, it, snapshot) }
    }

    fun discover(capability: String? = null): List<Registration> = registry.discover(capability)

    /** Gate creation is inert. Without D's authority, propose() returns UNAVAILABLE and never submits. */
    fun proposalGate(operation: OperationScope, proposal: Proposal): ProposalGate =
        ProposalGate(operation, proposal, proposalBroker ?: UnavailableBroker, operationClaims)

    /** Called by E/primary whenever a policy revision or consent decision invalidates permits. */
    fun onPolicyInvalidated() {
        registry.invalidatePolicy()
    }

    /** Called by the owning user-session lifecycle, not an Activity configuration-change callback. */
    fun onSessionEnded() {
        registry.invalidatePolicy(endSession = true)
    }

    override fun close() = onSessionEnded()

    private object UnavailableBroker : AuthorizedBroker {
        override suspend fun submit(request: Proposal): Outcome = Outcome.UNAVAILABLE
    }
}
