package com.example.asu.specialist

import kotlinx.coroutines.CancellationException

/** Proposed data carries no approval or execution credentials. */
data class Proposal(val goalId: String, val capability: String, val target: String)
enum class Outcome { DENIED, DUPLICATE, UNKNOWN, FAILED, VERIFIED, UNAVAILABLE }

/** Atomic claim decisions returned by the operation journal owner (D). */
enum class ClaimDecision { CLAIMED, DUPLICATE, DENIED, UNAVAILABLE }

/**
 * D-owned authority for the single durable operation journal.
 *
 * claim() MUST persist an operationId + proposal binding before returning CLAIMED. It must return
 * DUPLICATE for an existing same-payload claim, DENIED for an operationId reused with a different
 * proposal, and UNAVAILABLE when persistence/capacity cannot safely accept a new claim.
 * complete() only records non-success terminal outcomes. VERIFIED is deliberately rejected:
 * only D's verifier/attestation path may establish goal success. DENIED remains terminal and
 * does not release the operation ID for a blind retry. Cancellation between claim and complete
 * intentionally leaves an unresolved claim. This interface is a port, not a second F
 * journal; the production implementation and restart durability belong exclusively to D.
 */
interface OperationClaimAuthority {
    suspend fun claim(operationId: String, proposal: Proposal): ClaimDecision
    suspend fun complete(operationId: String, proposal: Proposal, outcome: Outcome)
}

/** Owned by the primary application. Must resolve, authorize, execute and verify the original goal. */
fun interface AuthorizedBroker {
    suspend fun submit(request: Proposal): Outcome
}

/**
 * Immutable identity of one user operation. The primary application creates a unique ID (UUID
 * recommended) once and passes the same scope to every gate/retry/view recreation for that
 * operation. F never derives it from object identity or proposal hashes.
 */
class OperationScope(val id: String) {
    init { require(id.isNotBlank() && id.length <= 128 && id.none { it.isISOControl() }) }
}

/**
 * Thin F-side adapter to D's one durable operation authority. No process-local LRU or shadow
 * journal exists here. Without an injected authority the gate fails closed and NEVER calls broker.
 */
class ProposalGate(
    private val scope: OperationScope?,
    private val allowed: Proposal,
    private val broker: AuthorizedBroker,
    private val authority: OperationClaimAuthority?
) {
    /**
     * Source-compatible legacy constructor. It is deliberately fail-closed until a primary-owned
     * OperationScope and D's OperationClaimAuthority are supplied.
     */
    @Deprecated("Inject the primary OperationScope and D OperationClaimAuthority; this overload fails closed")
    constructor(scope: OperationScope, allowed: Proposal, broker: AuthorizedBroker) :
        this(scope as OperationScope?, allowed, broker, null)

    /**
     * Source-compatible legacy constructor. No stable primary identity or durable authority is
     * available, therefore this overload never dispatches.
     */
    @Deprecated("Inject the primary OperationScope and D OperationClaimAuthority; this overload fails closed")
    constructor(allowed: Proposal, broker: AuthorizedBroker) : this(null, allowed, broker, null)

    init {
        require(allowed.goalId.isNotBlank() && allowed.capability.isNotBlank())
        require(allowed.target.isNotBlank() && allowed.target.length <= 256 && allowed.target.none { it.isISOControl() })
    }

    suspend fun propose(request: Proposal): Outcome {
        // Foreign data cannot consume or poison an operation identity.
        if (request != allowed) return Outcome.DENIED
        val operation = scope ?: return Outcome.UNAVAILABLE
        val claims = authority ?: return Outcome.UNAVAILABLE

        val decision = try {
            claims.claim(operation.id, allowed)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A failed claim RPC may have persisted remotely. Do not dispatch or retry automatically.
            return Outcome.UNAVAILABLE
        }

        when (decision) {
            ClaimDecision.DUPLICATE -> return Outcome.DUPLICATE
            ClaimDecision.DENIED -> return Outcome.DENIED
            ClaimDecision.UNAVAILABLE -> return Outcome.UNAVAILABLE
            ClaimDecision.CLAIMED -> Unit
        }

        val result = try {
            broker.submit(allowed)
        } catch (cancelled: CancellationException) {
            // D's persisted claim remains unresolved; cancellation is not proof of no side effect.
            throw cancelled
        } catch (_: Exception) {
            Outcome.UNKNOWN
        }

        return try {
            claims.complete(operation.id, allowed, result)
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Broker may have acted. Keep the authority's claim unresolved and forbid a replay.
            Outcome.UNKNOWN
        }
    }
}
