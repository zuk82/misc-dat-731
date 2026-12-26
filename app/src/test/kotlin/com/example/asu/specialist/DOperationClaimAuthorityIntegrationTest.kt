package com.example.asu.specialist

import android.content.Context
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AuthorizationGeneration
import com.example.asu.policy.SpecialistOperationClaimBinding
import com.example.asu.policy.TaskGrantStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DOperationClaimAuthorityIntegrationTest {
    private lateinit var context: Context
    private val taskId = "specialist-task"
    private val packageName = "com.spotify.music"
    private lateinit var grantId: String
    private var generation: Long = 0L

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        AttestationAuthority.resetForTest(context)
        TaskGrantStore.clearAllForTest()
        AuthorizationGeneration.resetForTest()
        assertEquals(1, TaskGrantStore.grant(context, taskId, listOf(packageName)))
        grantId = TaskGrantStore.authorizationGrantId(context, taskId, packageName)!!
        generation = AuthorizationGeneration.snapshot()
    }

    @After fun tearDown() {
        AttestationAuthority.resetForTest(context)
        TaskGrantStore.clearAllForTest()
    }

    private fun authority() = DOperationClaimAuthority(context) { _, proposal ->
        if (proposal.capability != "open_app" || proposal.target != packageName) return@DOperationClaimAuthority null
        SpecialistOperationClaimBinding(
            taskId = taskId,
            stepId = proposal.goalId,
            action = ToolRegistry.OPEN_APP,
            targetPackage = packageName,
            grantId = grantId,
            authorizationGeneration = generation,
            profileId = "profile-test",
            requiresTaskGrant = true
        )
    }

    @Test fun validProposalUsesRealDJournalAndCannotReplayAfterAdapterRecreation() = runBlocking {
        val proposal = Proposal("open-music", "open_app", packageName)
        val calls = AtomicInteger()
        val first = ProposalGate(
            OperationScope("operation-durable-1"),
            proposal,
            AuthorizedBroker { calls.incrementAndGet(); Outcome.UNKNOWN },
            authority()
        )
        assertEquals(Outcome.UNKNOWN, first.propose(proposal))
        assertEquals(1, calls.get())

        // A newly-created adapter still reads the same durable D SQLite operation claim.
        val second = ProposalGate(
            OperationScope("operation-durable-1"),
            proposal,
            AuthorizedBroker { error("a duplicate operation must never dispatch") },
            authority()
        )
        assertEquals(Outcome.DUPLICATE, second.propose(proposal))
        assertEquals(1, calls.get())
    }

    @Test fun invalidCapabilityNeverReachesBroker() = runBlocking {
        val proposal = Proposal("bad-capability", "run_shell", packageName)
        val calls = AtomicInteger()
        val gate = ProposalGate(
            OperationScope("operation-invalid-capability"),
            proposal,
            AuthorizedBroker { calls.incrementAndGet(); Outcome.UNKNOWN },
            authority()
        )
        assertEquals(Outcome.DENIED, gate.propose(proposal))
        assertEquals(0, calls.get())
    }

    @Test fun proposalPayloadCannotReuseAnExistingOperationId() = runBlocking {
        val original = Proposal("step-one", "open_app", packageName)
        val changed = original.copy(goalId = "step-two")
        assertEquals("CLAIMED", AttestationAuthority.claimSpecialistOperation(
            context, "operation-payload", "a".repeat(64),
            binding(original)
        ))
        assertEquals(ClaimDecision.DENIED, authority().claim("operation-payload", changed))
    }

    @Test fun deniedAndUnknownClaimsAreTerminalAndVerifiedCannotBeCallerMinted() = runBlocking {
        val denied = Proposal("denied-step", "open_app", packageName)
        val deniedGate = ProposalGate(OperationScope("operation-denied"), denied, AuthorizedBroker { Outcome.DENIED }, authority())
        assertEquals(Outcome.DENIED, deniedGate.propose(denied))
        assertEquals(ClaimDecision.DUPLICATE, authority().claim("operation-denied", denied))

        val verified = Proposal("verified-step", "open_app", packageName)
        val verifiedGate = ProposalGate(OperationScope("operation-caller-verified"), verified, AuthorizedBroker { Outcome.VERIFIED }, authority())
        // D rejects caller-supplied VERIFIED; the gate truthfully reports UNKNOWN and leaves the claim non-replayable.
        assertEquals(Outcome.UNKNOWN, verifiedGate.propose(verified))
        assertEquals(ClaimDecision.DUPLICATE, authority().claim("operation-caller-verified", verified))
    }

    @Test fun authorizationRevocationPreventsClaimCompletion() = runBlocking {
        val proposal = Proposal("revoke-step", "open_app", packageName)
        assertEquals(ClaimDecision.CLAIMED, authority().claim("operation-revoke", proposal))
        TaskGrantStore.revokeTask(context, taskId)
        assertFalse(AttestationAuthority.completeSpecialistOperation(
            context,
            "operation-revoke",
            "unused-digest-is-not-the-claim",
            binding(proposal),
            "UNKNOWN"
        ))
        assertEquals(ClaimDecision.DENIED, authority().claim("operation-revoke-new", proposal))
    }

    private fun binding(proposal: Proposal) = SpecialistOperationClaimBinding(
        taskId = taskId,
        stepId = proposal.goalId,
        action = ToolRegistry.OPEN_APP,
        targetPackage = packageName,
        grantId = grantId,
        authorizationGeneration = generation,
        profileId = "profile-test",
        requiresTaskGrant = true
    )
}
