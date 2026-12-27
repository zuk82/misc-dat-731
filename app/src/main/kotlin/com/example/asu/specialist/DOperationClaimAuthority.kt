package com.example.asu.specialist

import android.content.Context
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AuthorizationGeneration
import com.example.asu.policy.Policy
import com.example.asu.policy.SpecialistOperationClaimBinding
import com.example.asu.policy.TaskGrantStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/** F-to-D bridge: proposal claims are stored only in D's existing SQLite authority. */
internal class DOperationClaimAuthority(
    context: Context,
    private val bindingFor: (String, Proposal) -> SpecialistOperationClaimBinding?
) : OperationClaimAuthority {
    private val appContext = context.applicationContext ?: context

    private fun digest(operationId: String, proposal: Proposal): String {
        val material = listOf(operationId, proposal.goalId, proposal.capability, proposal.target)
            .joinToString("\u001f")
        return MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    override suspend fun claim(operationId: String, proposal: Proposal): ClaimDecision = withContext(Dispatchers.IO) {
        val binding = bindingFor(operationId, proposal) ?: return@withContext ClaimDecision.DENIED
        if (binding.requiresTaskGrant && binding.targetPackage != proposal.target) return@withContext ClaimDecision.DENIED
        when (AttestationAuthority.claimSpecialistOperation(appContext, operationId, digest(operationId, proposal), binding)) {
            "CLAIMED" -> ClaimDecision.CLAIMED
            "DUPLICATE" -> ClaimDecision.DUPLICATE
            "DENIED" -> ClaimDecision.DENIED
            else -> ClaimDecision.UNAVAILABLE
        }
    }

    override suspend fun complete(operationId: String, proposal: Proposal, outcome: Outcome) = withContext(Dispatchers.IO) {
        val binding = bindingFor(operationId, proposal) ?: throw IllegalStateException("D authorization binding unavailable at completion")
        check(AttestationAuthority.completeSpecialistOperation(
            appContext, operationId, digest(operationId, proposal), binding, outcome.name
        )) { "D did not persist the terminal specialist claim" }
    }
}

/** First production broker is deliberately limited to an exact task-granted OPEN_APP. */
class DTaskScopedOpenAppBroker(
    context: Context,
    private val executor: ActionExecutor,
    private val taskId: String
) : AuthorizedBroker {
    private val appContext = context.applicationContext ?: context

    private val ticket = com.example.asu.ExecutionControl.ticket(appContext)
    override suspend fun submit(request: Proposal): Outcome = withContext(Dispatchers.Main.immediate) {
        if (!com.example.asu.ExecutionControl.valid(appContext, ticket)) return@withContext Outcome.DENIED
        val packageName = request.target.trim().lowercase(java.util.Locale.ROOT)
        if (request.capability != "open_app" || !Policy.isValidPackageName(packageName)) {
            return@withContext Outcome.DENIED
        }
        if (TaskGrantStore.authorizationGrantId(appContext, taskId, packageName) == null) {
            return@withContext Outcome.DENIED
        }
        val result = executor.executeOpenApp(
            appName = packageName,
            details = "",
            context = appContext,
            taskId = taskId,
            stepId = request.goalId,
            preResolvedPackage = packageName
        )
        when (result.status) {
            ActionStatus.REJECTED, ActionStatus.NEED_APPROVAL -> Outcome.DENIED
            // Dispatcher acknowledgement is not a verified goal outcome.
            else -> Outcome.UNKNOWN
        }
    }
}

/** Primary-owned composition: F registry/engine + D operation authority + existing ActionExecutor. */
class DBackedSpecialistRuntime(
    context: Context,
    registry: AgentRegistry,
    engine: ConsultationEngine,
    executor: ActionExecutor,
    private val taskId: String,
    profileId: () -> String? = { null },
    permits: SpecialistPermitSource = SpecialistPermitSource { _, _ -> emptyMap() },
    costs: SpecialistCostSnapshotSource = SpecialistCostSnapshotSource { emptyList() }
) : SpecialistRoutePort, AutoCloseable {
    private val appContext = context.applicationContext ?: context
    private val broker = DTaskScopedOpenAppBroker(appContext, executor, taskId)
    private val claims = DOperationClaimAuthority(appContext) { _, proposal ->
        if (proposal.capability != "open_app") {
            null
        } else {
            val pkg = proposal.target.trim().lowercase(java.util.Locale.ROOT)
            if (!Policy.isValidPackageName(pkg)) {
                null
            } else {
                val grant = TaskGrantStore.authorizationGrantId(appContext, taskId, pkg)
                if (grant == null) null else SpecialistOperationClaimBinding(
                    taskId = taskId,
                    stepId = proposal.goalId,
                    action = ToolRegistry.OPEN_APP,
                    targetPackage = pkg,
                    grantId = grant,
                    authorizationGeneration = AuthorizationGeneration.snapshot(),
                    profileId = profileId(),
                    requiresTaskGrant = true
                )
            }
        }
    }
    private val entry = AndroidSpecialistEntryPoint(registry, engine, permits, costs, broker, claims)

    override suspend fun consult(operation: OperationScope, task: Consultation): SpecialistExecution =
        entry.consult(operation, task)

    suspend fun consultBatch(operation: OperationScope, tasks: List<Consultation>): List<SpecialistExecution> =
        entry.consultBatch(operation, tasks)

    suspend fun workflow(operation: OperationScope, steps: List<Step>): List<SpecialistExecution> =
        entry.workflow(operation, steps)

    fun discover(capability: String? = null): List<Registration> = entry.discover(capability)

    fun proposalGate(operation: OperationScope, proposal: Proposal): ProposalGate =
        entry.proposalGate(operation, proposal)

    fun onPolicyInvalidated() = entry.onPolicyInvalidated()
    fun onSessionEnded() = entry.onSessionEnded()
    override fun close() = entry.close()
}
