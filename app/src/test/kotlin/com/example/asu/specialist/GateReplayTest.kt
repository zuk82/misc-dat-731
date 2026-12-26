package com.example.asu.specialist

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class GateReplayTest {
    private val proposal = Proposal("goal", "read", "fixture")

    /** Test-only stand-in for D's one journal. Production F has no local replay ledger. */
    private class TestOperationAuthority(private val capacity: Int = 16384) : OperationClaimAuthority {
        private data class Claim(val proposal: Proposal, var outcome: Outcome? = null)
        private val lock = Any()
        private val claims = LinkedHashMap<String, Claim>()

        override suspend fun claim(operationId: String, proposal: Proposal): ClaimDecision = synchronized(lock) {
            val old = claims[operationId]
            when {
                old != null && old.proposal != proposal -> ClaimDecision.DENIED
                old != null -> ClaimDecision.DUPLICATE
                claims.size >= capacity -> ClaimDecision.UNAVAILABLE
                else -> {
                    claims[operationId] = Claim(proposal)
                    ClaimDecision.CLAIMED
                }
            }
        }

        override suspend fun complete(operationId: String, proposal: Proposal, outcome: Outcome) {
            synchronized(lock) {
                val current = claims[operationId] ?: error("claim missing")
                require(current.proposal == proposal)
                if (outcome == Outcome.DENIED) claims.remove(operationId)
                else current.outcome = outcome
            }
        }

        fun size(): Int = synchronized(lock) { claims.size }
        fun outcome(id: String): Outcome? = synchronized(lock) { claims[id]?.outcome }
    }

    private class CountingBroker(
        val reply: Outcome = Outcome.UNKNOWN,
        val entered: CompletableDeferred<Unit>? = null,
        val hold: CompletableDeferred<Unit>? = null
    ) : AuthorizedBroker {
        val calls = AtomicInteger()
        override suspend fun submit(request: Proposal): Outcome {
            calls.incrementAndGet()
            entered?.complete(Unit)
            hold?.await()
            return reply
        }
    }

    @Test fun freshGateCannotReplayAmbiguousOperation() = runBlocking {
        val broker = CountingBroker(Outcome.UNKNOWN)
        val scope = OperationScope("op-replay")
        val authority = TestOperationAuthority()
        assertEquals(Outcome.UNKNOWN, ProposalGate(scope, proposal, broker, authority).propose(proposal))
        assertEquals(1, broker.calls.get())
        assertEquals(Outcome.DUPLICATE, ProposalGate(scope, proposal, broker, authority).propose(proposal))
        val rotatedBroker = CountingBroker()
        assertEquals(Outcome.DUPLICATE, ProposalGate(scope, proposal, rotatedBroker, authority).propose(proposal))
        assertEquals(0, rotatedBroker.calls.get())
    }

    @Test fun cancellationKeepsOperationClaimed() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val broker = CountingBroker(Outcome.VERIFIED, entered, CompletableDeferred())
        val scope = OperationScope("op-cancel")
        val authority = TestOperationAuthority()
        val job = launch { ProposalGate(scope, proposal, broker, authority).propose(proposal) }
        withTimeout(3000) { entered.await() }
        job.cancelAndJoin()
        assertNull(authority.outcome(scope.id))
        val second = CountingBroker(Outcome.VERIFIED)
        assertEquals(Outcome.DUPLICATE, ProposalGate(scope, proposal, second, authority).propose(proposal))
        assertEquals(0, second.calls.get())
        assertEquals(1, broker.calls.get())
    }

    @Test fun timeoutMidFlightIsNotSilentlyReplayed() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val broker = CountingBroker(Outcome.VERIFIED, entered, CompletableDeferred())
        val scope = OperationScope("op-timeout")
        val authority = TestOperationAuthority()
        val result = withTimeoutOrNull(200) { ProposalGate(scope, proposal, broker, authority).propose(proposal) }
        assertNull(result)
        val later = CountingBroker(Outcome.VERIFIED)
        assertEquals(Outcome.DUPLICATE, ProposalGate(scope, proposal, later, authority).propose(proposal))
        assertEquals(0, later.calls.get())
    }

    @Test fun deniedReleasesOperationOnce() = runBlocking {
        val authority = TestOperationAuthority()
        val scope = OperationScope("op-denied")
        assertEquals(Outcome.DENIED, ProposalGate(scope, proposal, CountingBroker(Outcome.DENIED), authority).propose(proposal))
        val second = CountingBroker(Outcome.VERIFIED)
        assertEquals(Outcome.VERIFIED, ProposalGate(scope, proposal, second, authority).propose(proposal))
        assertEquals(1, second.calls.get())
        assertEquals(Outcome.DUPLICATE, ProposalGate(scope, proposal, CountingBroker(), authority).propose(proposal))
    }

    @Test fun concurrentSameScopeSingleDispatch() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        val broker = CountingBroker(Outcome.VERIFIED, entered, hold)
        val scope = OperationScope("op-race")
        val authority = TestOperationAuthority()
        val first = async(Dispatchers.Default) { ProposalGate(scope, proposal, broker, authority).propose(proposal) }
        withTimeout(3000) { entered.await() }
        val second = ProposalGate(scope, proposal, CountingBroker(), authority).propose(proposal)
        hold.complete(Unit)
        assertEquals(Outcome.VERIFIED, first.await())
        assertEquals(Outcome.DUPLICATE, second)
        assertEquals(1, broker.calls.get())
    }

    @Test fun distinctScopesAreIndependent() = runBlocking {
        val broker = CountingBroker(Outcome.VERIFIED)
        val authority = TestOperationAuthority()
        assertEquals(Outcome.VERIFIED, ProposalGate(OperationScope("op-x1"), proposal, broker, authority).propose(proposal))
        assertEquals(Outcome.VERIFIED, ProposalGate(OperationScope("op-x2"), proposal, broker, authority).propose(proposal))
        assertEquals(2, broker.calls.get())
    }

    @Test fun foreignProposalNeverConsumesClaim() = runBlocking {
        val broker = CountingBroker(Outcome.VERIFIED)
        val scope = OperationScope("op-foreign")
        val authority = TestOperationAuthority()
        val gate = ProposalGate(scope, proposal, broker, authority)
        assertEquals(Outcome.DENIED, gate.propose(proposal.copy(target = "other")))
        assertEquals(0, broker.calls.get())
        assertEquals(Outcome.VERIFIED, ProposalGate(scope, proposal, broker, authority).propose(proposal))
        assertEquals(1, broker.calls.get())
    }

    @Test fun operationIdCannotBeReusedForDifferentProposal() = runBlocking {
        val authority = TestOperationAuthority()
        val scope = OperationScope("op-payload-binding")
        assertEquals(Outcome.VERIFIED, ProposalGate(scope, proposal, CountingBroker(Outcome.VERIFIED), authority).propose(proposal))
        val changed = proposal.copy(target = "different")
        assertEquals(Outcome.DENIED, ProposalGate(scope, changed, CountingBroker(), authority).propose(changed))
    }

    @Test fun legacyConstructorsFailClosedWithoutPrimaryScopeAndAuthority() = runBlocking {
        val broker = CountingBroker(Outcome.VERIFIED)
        val scoped = ProposalGate(OperationScope("legacy-scoped"), proposal, broker)
        assertEquals(Outcome.UNAVAILABLE, scoped.propose(proposal))
        val unscoped = ProposalGate(proposal, broker)
        assertEquals(Outcome.UNAVAILABLE, unscoped.propose(proposal))
        assertEquals(Outcome.UNAVAILABLE, unscoped.propose(proposal))
        assertEquals(0, broker.calls.get())
    }

    @Test fun capacityBoundary16383_16384_16385() = runBlocking {
        val authority = TestOperationAuthority(16384)
        repeat(16383) { index ->
            assertEquals(
                "claim#$index",
                ClaimDecision.CLAIMED,
                authority.claim("capacity-$index", proposal)
            )
        }
        assertEquals(16383, authority.size())
        assertEquals(ClaimDecision.CLAIMED, authority.claim("capacity-16383", proposal))
        assertEquals(16384, authority.size())
        assertEquals(ClaimDecision.UNAVAILABLE, authority.claim("capacity-16384", proposal))
        assertEquals(16384, authority.size())
    }

    @Test fun fullCapacityNeverEvictsPendingClaim() = runBlocking {
        val authority = TestOperationAuthority(16384)
        val scope = OperationScope("pending-at-capacity")
        val entered = CompletableDeferred<Unit>()
        val hold = CompletableDeferred<Unit>()
        val broker = CountingBroker(Outcome.VERIFIED, entered, hold)
        val job = launch { ProposalGate(scope, proposal, broker, authority).propose(proposal) }
        withTimeout(3000) { entered.await() }
        repeat(16383) { index ->
            assertEquals(ClaimDecision.CLAIMED, authority.claim("pending-fill-$index", proposal))
        }
        assertEquals(16384, authority.size())
        assertEquals(ClaimDecision.DUPLICATE, authority.claim(scope.id, proposal))
        assertEquals(ClaimDecision.UNAVAILABLE, authority.claim("pending-overflow", proposal))
        job.cancelAndJoin()
        assertEquals(ClaimDecision.DUPLICATE, authority.claim(scope.id, proposal))
        assertEquals(16384, authority.size())
    }

    @Test fun fullCapacityNeverEvictsUnresolvedClaim() = runBlocking {
        val authority = TestOperationAuthority(16384)
        val scope = OperationScope("unresolved-at-capacity")
        assertEquals(Outcome.UNKNOWN, ProposalGate(scope, proposal, CountingBroker(Outcome.UNKNOWN), authority).propose(proposal))
        assertEquals(Outcome.UNKNOWN, authority.outcome(scope.id))
        repeat(16383) { index ->
            assertEquals(ClaimDecision.CLAIMED, authority.claim("unresolved-fill-$index", proposal))
        }
        assertEquals(16384, authority.size())
        assertEquals(ClaimDecision.DUPLICATE, authority.claim(scope.id, proposal))
        assertEquals(ClaimDecision.UNAVAILABLE, authority.claim("unresolved-overflow", proposal))
        assertEquals(16384, authority.size())
    }

    @Test fun scopeValidation() {
        assertThrows(IllegalArgumentException::class.java) { OperationScope(" ") }
        assertThrows(IllegalArgumentException::class.java) { OperationScope("a\nb") }
    }
}
