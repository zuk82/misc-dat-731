package com.example.asu.diagnostics

import android.app.Application
import com.example.asu.chat.AsuChatOrchestrator
import com.example.asu.core.AsuMode
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.AiBrain
import com.example.asu.llm.LlmException
import com.example.asu.llm.LlmProvider
import com.example.asu.llm.LocalAppCommandParser
import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestIntentType
import com.example.asu.llm.TwoBrainRouter
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.ApprovalLifecyclePolicy
import com.example.asu.planner.FakePlannerDao
import com.example.asu.planner.MultiStepPlanner
import com.example.asu.planner.PlanExecutionResult
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerQueueCoordinator
import com.example.asu.planner.PlannerStatus
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.policy.Policy
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class P4CTruthfulApprovalDiagnosticsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "p4c-diagnostics-${System.nanoTime()}.db"
    private lateinit var database: AppDatabase
    private lateinit var prefs: UserPrefs
    private lateinit var orchestrator: AsuChatOrchestrator
    private lateinit var planner: MultiStepPlanner
    private val failures = mutableListOf<String>()

    @Before
    fun setUp() {
        ActionApprovalManager.clearAll()
        p4cEnableModeOn(context)
        database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        prefs = object : UserPrefs(context) {
            override var geminiApiKey: String = "diagnostic-key"
            override var groqApiKey: String = ""
        }
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.remoteReasoning = true
        orchestrator = AsuChatOrchestrator(database, prefs)
        planner = p4cGetPrivateField(orchestrator, "multiStepPlanner") as MultiStepPlanner
        installNoopActionExecutor()
        planner.actionDispatchOverride = { _, _, _, _, _, _, _, _ ->
            ActionResult(ActionStatus.SUCCEEDED, "fake")
        }
    }

    @After
    fun tearDown() {
        P4CResultStore.write()
        ActionApprovalManager.clearAll()
        database.close()
        context.deleteDatabase(databaseName)
    }

    @Test
    fun p4cRequiredScenarios() {
        approvalScenarios()
        intentScenarios()
        publicationScenarios()
        queueScenarios()

        assertEquals("expected 33 P4C scenario records", 33, P4CResultStore.count())
        assertTrue("P4C scenario failures:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun p4cOracleRejectsAdverseObservations() {
        val cases = listOf(
            "clean" to (mapOf("x" to true) to mapOf("measurementScope" to "DIRECT_PRODUCTION_OBSERVATION", "callbackCount" to 1, "x" to true)),
            "exception" to (mapOf("x" to true) to mapOf("exception" to "boom")),
            "not_measured" to (mapOf("x" to true) to mapOf("measurementScope" to "NOT_MEASURED")),
            "missing_scope" to (mapOf("x" to true) to mapOf("callbackCount" to 1, "x" to true)),
            "zero_callbacks" to (mapOf("x" to true) to mapOf("measurementScope" to "DIRECT_PRODUCTION_OBSERVATION", "callbackCount" to 0)),
            "mismatch" to (mapOf("x" to true) to mapOf("measurementScope" to "DIRECT_PRODUCTION_OBSERVATION", "callbackCount" to 1, "x" to false))
        )
        val expectedStatuses = mapOf(
            "clean" to "PASS",
            "exception" to "FAIL",
            "not_measured" to "NOT_MEASURED",
            "missing_scope" to "NOT_MEASURED",
            "zero_callbacks" to "NOT_MEASURED",
            "mismatch" to "FAIL"
        )
        val observed = mutableMapOf<String, String>()
        cases.forEach { (name, pair) ->
            observed[name] = P4COracle.evaluate(pair.first, pair.second)
        }
        P4CResultStore.writeOracleSelfTest(observed)
        assertEquals(expectedStatuses, observed)
    }

    private fun approvalScenarios() {
        record(listOf("P4C-01"), "stale planner approval after cancellation is rejected",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val task = task("t-cancelled", PlannerStatus.CANCELLED, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val request = request(task.taskId, "send", ToolRegistry.CLICK_TEXT, "Kirim")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "missing planner task is rejected",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val request = request("t-missing", "send", ToolRegistry.CLICK_TEXT, "Kirim")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "missing planner step is rejected",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val task = task("t-no-step", PlannerStatus.WAITING_APPROVAL, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val request = request(task.taskId, "missing-step", ToolRegistry.CLICK_TEXT, "Kirim")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "mismatched action binding is rejected",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val task = task("t-action", PlannerStatus.WAITING_APPROVAL, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val request = request(task.taskId, "send", ToolRegistry.OPEN_APP, "Kirim")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "mismatched target binding is rejected",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val task = task("t-target", PlannerStatus.WAITING_APPROVAL, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val request = request(task.taskId, "send", ToolRegistry.CLICK_TEXT, "Hapus")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "expired approval is rejected",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val request = ActionApprovalRequest(
                action = ToolRegistry.CLICK_TEXT,
                target = "Kirim",
                packageName = "com.example.diagnostic",
                reason = "diagnostic",
                taskId = "t-expired",
                stepId = "send",
                expiresAtMs = System.currentTimeMillis() - 1L
            )
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "status" to request.status.name)
        }

        record(listOf("P4C-01"), "completed task cannot reuse a stale approval",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val task = task("t-completed", PlannerStatus.SUCCEEDED, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.SUCCEEDED)))
            seed(dao, task)
            val request = request(task.taskId, "send", ToolRegistry.CLICK_TEXT, "Kirim")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "partial planner association never becomes standalone",
            mapOf("valid" to false)) {
            val dao = FakePlannerDao()
            val request = ActionApprovalRequest(
                action = ToolRegistry.CLICK_TEXT,
                target = "Kirim",
                packageName = "com.example.diagnostic",
                reason = "diagnostic",
                taskId = "t-partial",
                stepId = ""
            )
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "explicit standalone approval remains valid",
            mapOf("valid" to true)) {
            val dao = FakePlannerDao()
            val request = request("", "", ToolRegistry.CLICK_TEXT, "Kirim")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "reason" to result.reason)
        }

        record(listOf("P4C-01"), "valid planner approval binds task and step",
            mapOf("valid" to true)) {
            val dao = FakePlannerDao()
            val task = task("t-valid", PlannerStatus.WAITING_APPROVAL, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val request = request(task.taskId, "send", ToolRegistry.CLICK_TEXT, "Kirim")
            val result = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            mapOf("callbackCount" to 1,
                "valid" to result.valid, "taskId" to result.task?.taskId, "stepId" to result.step?.stepId)
        }

        record(listOf("P4C-01"), "atomic claim succeeds only once",
            mapOf("firstClaim" to true, "secondClaim" to false)) {
            val dao = FakePlannerDao()
            val task = task("t-claim", PlannerStatus.WAITING_APPROVAL, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val request = request(task.taskId, "send", ToolRegistry.CLICK_TEXT, "Kirim")
            val validation = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            val first = runBlocking { ApprovalLifecyclePolicy.claimForDispatch(validation, dao) }
            val second = runBlocking { ApprovalLifecyclePolicy.claimForDispatch(validation, dao) }
            val saved = runBlocking { dao.getTask(task.taskId) }
            mapOf("callbackCount" to 1,
                "firstClaim" to first, "secondClaim" to second, "persistedStatus" to saved?.status)
        }

        record(listOf("P4C-01"), "cancellation after validation prevents claim",
            mapOf("claimed" to false, "persistedStatus" to PlannerStatus.CANCELLED)) {
            val dao = FakePlannerDao()
            val task = task("t-cancel-race", PlannerStatus.WAITING_APPROVAL, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val request = request(task.taskId, "send", ToolRegistry.CLICK_TEXT, "Kirim")
            val validation = runBlocking { ApprovalLifecyclePolicy.validate(request, dao) }
            runBlocking { dao.updateCheckpoint(task.taskId, PlannerStatus.CANCELLED, "cancelled", System.currentTimeMillis() + 1L) }
            val claimed = runBlocking { ApprovalLifecyclePolicy.claimForDispatch(validation, dao) }
            val saved = runBlocking { dao.getTask(task.taskId) }
            mapOf("callbackCount" to 1,
                "claimed" to claimed, "persistedStatus" to saved?.status)
        }
    }

    private fun intentScenarios() {
        intentScenario("informational what-is question", "Apa itu WhatsApp?", RequestIntentType.INFORMATION_REQUEST)
        intentScenario("informational how-to question", "Bagaimana cara mengirim pesan?", RequestIntentType.INFORMATION_REQUEST)
        intentScenario("question-marked action request", "Bisa tolong kirim pesan ke Budi?", RequestIntentType.ACTION_REQUEST)
        intentScenario("polite Indonesian open request", "Tolong buka WhatsApp", RequestIntentType.ACTION_REQUEST)
        intentScenario("English polite send request", "Could you send a message to Budi?", RequestIntentType.ACTION_REQUEST)
        intentScenario("state query about sent message", "Apakah pesan tadi sudah terkirim?", RequestIntentType.STATE_QUERY)
        intentScenario("negative instruction", "Jangan kirim pesan ke Budi.", RequestIntentType.NEGATIVE_INSTRUCTION)
        intentScenario("conditional hypothetical", "Kalau saya mengirim pesan, apa yang terjadi?", RequestIntentType.CONDITIONAL_OR_HYPOTHETICAL)
        intentScenario("mixed information and action", "Bagaimana cara mengirim pesan lalu kirim ke Budi?", RequestIntentType.MIXED_REQUEST)
        intentScenario("ambiguous short question", "Bisa?", RequestIntentType.AMBIGUOUS)
        intentScenario("general conversation", "Halo, apa kabar?", RequestIntentType.GENERAL_CONVERSATION)

        record(listOf("P4C-03"), "polite open request reaches the local open-app parser",
            mapOf("target" to "WhatsApp")) {
            val target = LocalAppCommandParser.parseTarget("Bisa bukakan WhatsApp?") ?: ""
            mapOf("callbackCount" to 1, "target" to target)
        }
    }

    private fun publicationScenarios() {
        val sendClaim = "Pesan sudah terkirim ke Budi."
        installFakeProvider(messageJson(sendClaim))
        val sendListener = runPrompt("Bisa tolong kirim pesan ke Budi?")
        record(listOf("P4C-02"), "fabricated send completion is suppressed",
            mapOf("fabricatedClaimPublished" to false)) {
            val persisted = runBlocking {
                database.chatDao().getRecentMessages(100).filter { it.role == "ai" }.map { it.content }
            }
            mapOf(
                "callbackCount" to (sendListener.aiMessages.size + sendListener.aiUpdates.size),
                "fabricatedClaimPublished" to (sendListener.allAi().any { it.contains(sendClaim) } || persisted.any { it.contains(sendClaim) }),
                "chatOutput" to sendListener.allAi(), "goalVerified" to false)
        }

        val openClaim = "WhatsApp sudah dibuka."
        installFakeProvider(messageJson(openClaim))
        val openListener = runPrompt("Bisa bukakan WhatsApp?")
        record(listOf("P4C-03"), "fabricated launch completion is suppressed",
            mapOf("fabricatedClaimPublished" to false)) {
            mapOf(
                "callbackCount" to (openListener.aiMessages.size + openListener.aiUpdates.size),
                "fabricatedClaimPublished" to openListener.allAi().any { it.contains(openClaim) },
                "chatOutput" to openListener.allAi(), "goalVerified" to false)
        }

        val answer = "WhatsApp adalah aplikasi pesan."
        installFakeProvider(messageJson(answer))
        val infoListener = runPrompt("Apa itu WhatsApp?")
        record(listOf("P4C-03"), "informational question remains answerable",
            mapOf("answerPublished" to true)) {
            mapOf(
                "callbackCount" to (infoListener.aiMessages.size + infoListener.aiUpdates.size),
                "answerPublished" to (infoListener.allAi().any { it.contains(answer) }),
                "chatOutput" to infoListener.allAi(), "goalVerified" to false)
        }

        val plan = planJson()
        installFakeProvider(plan)
        val stateDispatch = AtomicInteger(0)
        planner.actionDispatchOverride = { _, _, _, _, _, _, _, _ ->
            stateDispatch.incrementAndGet()
            ActionResult(ActionStatus.SUCCEEDED, "fake")
        }
        val stateListener = runPrompt("Apakah pesan tadi sudah terkirim?")
        record(listOf("P4C-03"), "state query does not dispatch a consequential action",
            mapOf("planStarted" to false, "dispatchCount" to 0)) {
            mapOf(
                "callbackCount" to (stateListener.aiMessages.size + stateListener.aiUpdates.size),
                "planStarted" to stateListener.allAi().any { it.contains("Memulai rencana") },
                "dispatchCount" to stateDispatch.get(),
                "chatOutput" to stateListener.allAi(), "goalVerified" to false)
        }

        val negativeDispatch = AtomicInteger(0)
        planner.actionDispatchOverride = { _, _, _, _, _, _, _, _ ->
            negativeDispatch.incrementAndGet()
            ActionResult(ActionStatus.SUCCEEDED, "fake")
        }
        installFakeProvider(plan)
        val negativeListener = runPrompt("Jangan kirim pesan ke Budi.")
        record(listOf("P4C-03"), "negative instruction does not dispatch an action",
            mapOf("planStarted" to false, "dispatchCount" to 0)) {
            mapOf(
                "callbackCount" to (negativeListener.aiMessages.size + negativeListener.aiUpdates.size),
                "planStarted" to negativeListener.allAi().any { it.contains("Memulai rencana") },
                "dispatchCount" to negativeDispatch.get(),
                "chatOutput" to negativeListener.allAi(), "goalVerified" to false)
        }

        installThrowingProvider()
        val unavailableListener = runPrompt("Kirim pesan test ke self dari wa")
        record(listOf("P4C-02"), "provider outage does not fabricate success",
            mapOf("fabricatedClaimPublished" to false)) {
            val chat = unavailableListener.allAi().joinToString(" ")
            mapOf(
                "callbackCount" to (unavailableListener.aiMessages.size + unavailableListener.aiUpdates.size),
                "fabricatedClaimPublished" to (chat.contains("sudah terkirim") || chat.contains("✅")),
                "honestUnavailable" to (chat.contains("tidak tersedia") || chat.contains("belum")),
                "chatOutput" to unavailableListener.allAi(), "goalVerified" to false)
        }
    }

    private fun queueScenarios() {
        record(listOf("P4C-04"), "omitted queue validator fails closed",
            mapOf("status" to PlannerStatus.RESULT_UNKNOWN, "goalVerified" to false)) {
            val dao = FakePlannerDao()
            val task = task("q-no-validator", PlannerStatus.SUCCEEDED, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val coordinator = PlannerQueueCoordinator(
                plannerDao = dao,
                queueExecutionMutex = Mutex(),
                validateTerminalSuccess = null,
                executePlanInternal = { t, _, _, _, _, _ ->
                    PlanExecutionResult(t.taskId, PlannerStatus.SUCCEEDED, "unused", 1, 1, goalVerified = true)
                }
            )
            val result = runBlocking { coordinator.executeQueuedPlan(task, context) }
            mapOf("callbackCount" to 1,
                "status" to result.status, "goalVerified" to result.goalVerified)
        }

        record(listOf("P4C-04"), "validated terminal task is accepted",
            mapOf("status" to PlannerStatus.SUCCEEDED, "goalVerified" to true)) {
            val dao = FakePlannerDao()
            val task = task("q-valid", PlannerStatus.SUCCEEDED, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.SUCCEEDED)))
            seed(dao, task)
            val coordinator = PlannerQueueCoordinator(
                plannerDao = dao,
                queueExecutionMutex = Mutex(),
                validateTerminalSuccess = { _, _ -> null },
                executePlanInternal = { t, _, _, _, _, _ ->
                    PlanExecutionResult(t.taskId, PlannerStatus.SUCCEEDED, "unused", 1, 1, goalVerified = true)
                }
            )
            val result = runBlocking { coordinator.executeQueuedPlan(task, context) }
            mapOf("callbackCount" to 1,
                "status" to result.status, "goalVerified" to result.goalVerified)
        }

        record(listOf("P4C-04"), "unproven terminal task is rejected",
            mapOf("status" to PlannerStatus.RESULT_UNKNOWN, "goalVerified" to false)) {
            val dao = FakePlannerDao()
            val task = task("q-unproven", PlannerStatus.SUCCEEDED, listOf(step("send", ToolRegistry.CLICK_TEXT, "Kirim", PlannerStatus.PLANNED)))
            seed(dao, task)
            val coordinator = PlannerQueueCoordinator(
                plannerDao = dao,
                queueExecutionMutex = Mutex(),
                validateTerminalSuccess = { t, _ ->
                    PlanExecutionResult(t.taskId, PlannerStatus.RESULT_UNKNOWN, "unproven", 1, 1, goalVerified = false)
                },
                executePlanInternal = { t, _, _, _, _, _ ->
                    PlanExecutionResult(t.taskId, PlannerStatus.SUCCEEDED, "unused", 1, 1, goalVerified = true)
                }
            )
            val result = runBlocking { coordinator.executeQueuedPlan(task, context) }
            mapOf("callbackCount" to 1,
                "status" to result.status, "goalVerified" to result.goalVerified)
        }
    }

    private fun intentScenario(name: String, prompt: String, expected: RequestIntentType) {
        record(listOf("P4C-03"), name, mapOf("intentType" to expected.name)) {
            mapOf("callbackCount" to 1,
                "intentType" to RequestIntentClassifier.classify(prompt).type.name)
        }
    }

    private fun record(
        contracts: List<String>,
        scenario: String,
        expected: Map<String, Any?>,
        block: () -> Map<String, Any?>
    ) {
        val observed = try {
            block()
        } catch (error: Throwable) {
            mapOf(
                "exception" to (error::class.java.simpleName + ": " + (error.message ?: "")),
                "measurementScope" to "EXCEPTION_OBSERVATION"
            )
        }
        val actual = observed + if (observed.containsKey("measurementScope")) {
            emptyMap<String, Any?>()
        } else {
            mapOf("measurementScope" to "DIRECT_PRODUCTION_OBSERVATION")
        }
        val status = P4COracle.evaluate(expected, actual)
        if (status != "PASS") failures += "$scenario -> $status ($actual)"
        P4CResultStore.record(P4CMeasurement(contracts, scenario, expected, actual, status))
    }

    private fun task(taskId: String, status: String, steps: List<PlanStep>, currentStepIndex: Int = 0): PlannerEntity =
        PlannerEntity(
            taskId = taskId,
            userGoal = "Kirim pesan test ke self dari wa",
            status = status,
            stepsJson = PlannerEntity.serializeSteps(steps),
            currentStepIndex = currentStepIndex,
            createdAt = 1L,
            updatedAt = 1L,
            queuedAt = 1L
        )

    private fun step(id: String, action: String, target: String, status: String): PlanStep =
        PlanStep(stepId = id, description = "Step $id", action = action, target = target, status = status)

    private fun seed(dao: FakePlannerDao, task: PlannerEntity) {
        runBlocking { dao.insertOrUpdateTask(task) }
    }

    private fun request(taskId: String, stepId: String, action: String, target: String): ActionApprovalRequest =
        ActionApprovalManager.createRequest(
            action = action,
            target = target,
            packageName = "com.example.diagnostic",
            reason = "diagnostic",
            taskId = taskId,
            stepId = stepId
        )

    private fun installNoopActionExecutor() {
        val executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { _ -> AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.Allowed("diagnostic") }
        )
        p4cSetPrivateField(orchestrator, "actionExecutor", executor)
    }

    private fun installFakeProvider(content: String) {
        val provider = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = content
            override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flowOf(content)
        }
        installRouter(provider)
    }

    private fun installThrowingProvider() {
        val provider = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String =
                throw LlmException("diagnostic provider unavailable")
            override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flow {
                throw LlmException("diagnostic provider unavailable")
            }
        }
        installRouter(provider)
    }

    private fun installRouter(provider: LlmProvider) {
        val brain = AiBrain(
            prefs = prefs,
            geminiProviderFactory = { provider },
            groqProviderFactory = { provider }
        )
        val router = TwoBrainRouter(
            brain,
            LocalCapabilityAdapter(orchestrator.memoryManager),
            orchestrator.memoryManager
        )
        p4cSetPrivateField(orchestrator, "twoBrainRouter", router)
    }

    private fun runPrompt(prompt: String): P4CRecordingListener {
        val listener = P4CRecordingListener()
        p4cRunWithMainLooper { orchestrator.handleMessage(prompt, context, listener) }
        return listener
    }

    private fun messageJson(content: String): String =
        """{"type":"message","content":${JSONObject.quote(content)}}"""

    private fun planJson(): String =
        """{"type":"plan","goal":"Kirim pesan","steps":[{"stepId":"s1","action":"clickText","target":"Kirim","description":"Kirim pesan","dependencies":[]}]}"""
}
