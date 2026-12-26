package com.example.asu.specialist

import android.content.Context
import com.example.asu.executor.ActionExecutor
import com.example.asu.policy.AttestationAuthority
import com.example.asu.policy.AuthorizationGeneration
import com.example.asu.policy.TaskGrantStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DTaskScopedOpenAppBrokerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        AttestationAuthority.resetForTest(context)
        AuthorizationGeneration.resetForTest()
        TaskGrantStore.clearAllForTest()
    }

    @After
    fun tearDown() {
        AttestationAuthority.resetForTest(context)
        TaskGrantStore.clearAllForTest()
    }

    @Test
    fun productionProposalGateDeniesOpenAppBeforeBrokerWithoutExactTaskGrant() = runBlocking {
        val registry = AgentRegistry()
        val taskId = "no-grant-" + java.util.UUID.randomUUID()
        val runtime = DBackedSpecialistRuntime(
            context = context,
            registry = registry,
            engine = ConsultationEngine(registry),
            executor = ActionExecutor.default,
            taskId = taskId
        )
        try {
            val proposal = Proposal("step-open", "open_app", "com.spotify.music")
            val outcome = runtime.proposalGate(
                OperationScope("operation-no-grant-" + java.util.UUID.randomUUID()),
                proposal
            ).propose(proposal)
            assertEquals(Outcome.DENIED, outcome)
        } finally {
            runtime.close()
        }
    }

    @Test
    fun productionOpenAppBrokerRejectsMissingGrantBeforeCallingExecutor() = runBlocking {
        val broker = DTaskScopedOpenAppBroker(
            context = context,
            executor = ActionExecutor.default,
            taskId = "broker-no-grant-" + java.util.UUID.randomUUID()
        )
        assertEquals(
            Outcome.DENIED,
            broker.submit(Proposal("step-open", "open_app", "com.spotify.music"))
        )
    }
}
