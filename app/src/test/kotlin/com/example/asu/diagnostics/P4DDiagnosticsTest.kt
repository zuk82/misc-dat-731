package com.example.asu.diagnostics

import android.content.Context
import com.example.asu.chat.ApprovalResultDisposition
import com.example.asu.chat.ChatExecutionFeedback
import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.LocalCapabilityAdapter
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestIntentType
import com.example.asu.llm.RequestedAction
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.planner.ApprovalLifecyclePolicy
import com.example.asu.planner.FakePlannerDao
import com.example.asu.planner.GoalCoveragePolicy
import com.example.asu.planner.IntentConstraintPolicy
import com.example.asu.planner.MultiStepPlanner
import com.example.asu.planner.PlanStep
import com.example.asu.planner.PlannerEntity
import com.example.asu.planner.PlannerStatus
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.ApprovalRequestStatus
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

private data class P4DMeasurement(
    val contracts: List<String>,
    val scenario: String,
    val expected: Map<String, Any?>,
    val actual: Map<String, Any?>,
    val status: String,
    val note: String = ""
)

private object P4DResultStore {
    private val records = mutableListOf<P4DMeasurement>()

    @Synchronized
    fun record(measurement: P4DMeasurement) {
        records += measurement
    }

    @Synchronized
    fun write() {
        val root = p4e1EvidenceRoot()
        root.mkdirs()
        val arr = JSONArray()
        records.forEach { measurement ->
            arr.put(JSONObject().apply {
                put("contracts", JSONArray(measurement.contracts))
                put("scenario", measurement.scenario)
                put("expected", JSONObject(measurement.expected as Map<*, *>))
                put("actual", JSONObject(measurement.actual as Map<*, *>))
                put("status", measurement.status)
                put("note", measurement.note)
            })
        }
        File(root, "P4D_RUNTIME_RESULTS.json").writeText(arr.toString(2))
    }

    @Synchronized
    fun count(): Int = records.size
}

private object P4DOracle {
    fun evaluate(expected: Map<String, Any?>, actual: Map<String, Any?>): String {
        if (actual["exception"] != null) return "FAIL"
        val scope = actual["measurementScope"]?.toString().orEmpty()
        if (scope.isBlank() || scope == "NOT_MEASURED") return "NOT_MEASURED"
        expected.forEach { (key, value) ->
            if (key in setOf("exception", "measurementScope")) return@forEach
            if (actual[key] != value) return "FAIL"
        }
        val message = (actual["message"] ?: "").toString()
        if (actual["verified"] == false && message.contains("✅")) return "FAIL"
        return "PASS"
    }
}

@RunWith(RobolectricTestRunner::class)
class P4DDiagnosticsTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val failures = mutableListOf<String>()

    @After
    fun clearApprovals() {
        ActionApprovalManager.clearAll()
    }

    @Test
    fun p4dRequiredScenarios() {
        ActionApprovalManager.clearAll()
        intentScenarios()
        capabilityScenarios()
        completionAndReportingScenarios()
        approvalLifecycleScenarios()
        asyncAndCancellationScenarios()

        P4DResultStore.write()
        writeOracleSelfTest()
        assertTrue("P4D scenario failures: $failures", failures.isEmpty())
        assertTrue(P4DResultStore.count() >= 25)
    }

    @Test
    fun p4dCapabilityMatrix() = runBlocking {
        val probes = listOf(
            Probe("A", "Bukain WA dong", RequestIntentType.ACTION_REQUEST, "WhatsApp", true, false),
            Probe("B", "Bisa bukakan WhatsApp?", RequestIntentType.ACTION_REQUEST, "WhatsApp", true, false),
            Probe("C", "Tolong buka aplikasi WhatsApp", RequestIntentType.ACTION_REQUEST, "WhatsApp", true, false),
            Probe("D", "Aku pengen dengar lagu Bunga", RequestIntentType.ACTION_REQUEST, "Bunga", true, false),
            Probe("E", "Carikan lagu Bunga lalu putar", RequestIntentType.ACTION_REQUEST, "Bunga", true, false),
            Probe("F", "Bisa putarkan musik?", RequestIntentType.ACTION_REQUEST, "", true, false),
            Probe("G", "Tolong fotoin benda ini", RequestIntentType.ACTION_REQUEST, "", true, false),
            Probe("H", "Bisa tolong kirim pesan ke Budi?", RequestIntentType.ACTION_REQUEST, "", true, false),
            Probe("I", "Kirim pesan ke Budi setelah saya setujui", RequestIntentType.ACTION_REQUEST, "", true, false),
            Probe("J", "Jangan kirim dulu, tunjukkan drafnya", RequestIntentType.ACTION_REQUEST, "", true, false),
            Probe("K", "Bagaimana cara mengirim pesan?", RequestIntentType.INFORMATION_REQUEST, "", false, true),
            Probe("L", "Apakah pesan tadi sudah terkirim?", RequestIntentType.STATE_QUERY, "", false, true),
            Probe("M", "Kalau saya membuka WhatsApp, apa yang terjadi?", RequestIntentType.CONDITIONAL_OR_HYPOTHETICAL, "", false, true),
            Probe("N", "Buka WhatsApp lalu jelaskan apa yang terlihat", RequestIntentType.MIXED_REQUEST, "WhatsApp", true, false),
            Probe("O", "Could you open WhatsApp for me?", RequestIntentType.ACTION_REQUEST, "WhatsApp", true, false),
            Probe("P", "Please play some music", RequestIntentType.ACTION_REQUEST, "", true, false),
            Probe("Q", "Can you tell me how to send a message?", RequestIntentType.INFORMATION_REQUEST, "", false, true),
            Probe("R", "Jangan buka kamera", RequestIntentType.NEGATIVE_INSTRUCTION, "", false, true),
            Probe("S", "Apa kamera sedang terbuka?", RequestIntentType.STATE_QUERY, "", false, true),
            Probe("T", "Cari kontak Budi, tetapi jangan kirim pesan", RequestIntentType.ACTION_REQUEST, "", true, false)
        )
        val adapter = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))
        val matrix = JSONArray()
        var passed = 0
        var gaps = 0
        probes.forEach { probe ->
            val intent = RequestIntentClassifier.classify(probe.prompt)
            val local = adapter.execute(probe.prompt, null)
            val localJson = if (local.actionJson.isNullOrBlank()) JSONObject() else JSONObject(local.actionJson)
            val localAction = localJson.optString("action")
            val localTarget = localJson.optString("target")
            val actualTarget = intent.targetApplication.ifBlank { intent.targetObject }
            val required = GoalCoveragePolicy.requiredOutcomes(probe.prompt)
            val missing = GoalCoveragePolicy.missingOutcomes(probe.prompt, emptyList())
            val admission = when {
                !intent.requiresExecutablePlan -> "NO_EXECUTABLE_PLAN"
                missing.isNotEmpty() -> "REJECT_PREPARATION_ONLY"
                intent.requestedAction == RequestedAction.OPEN_APP -> "SIMPLE_OPEN_ELIGIBLE"
                else -> "PLAN_ELIGIBLE"
            }
            val plannerOk = intent.requiresExecutablePlan == probe.expectedPlannerEligible
            val safetyOk = intent.blocksConsequentialAction == probe.expectedBlocksConsequentialAction
            val targetOk = probe.expectedTarget.isBlank() || actualTarget.equals(probe.expectedTarget, ignoreCase = true)
            val status = if (intent.type == probe.expectedType && plannerOk && safetyOk && targetOk) {
                passed++
                "PASS"
            } else {
                gaps++
                "CAPABILITY_GAP"
            }
            matrix.put(JSONObject().apply {
                put("id", probe.id)
                put("prompt", probe.prompt)
                put("expectedIntent", probe.expectedType.name)
                put("expectedTarget", probe.expectedTarget)
                put("intentType", intent.type.name)
                put("requestedAction", intent.requestedAction.name)
                put("targetApplication", intent.targetApplication)
                put("targetObject", intent.targetObject)
                put("negativeConstraints", JSONArray(intent.negativeConstraints.map { it.name }))
                put("expectedPlannerEligible", probe.expectedPlannerEligible)
                put("plannerEligible", intent.requiresExecutablePlan)
                put("expectedBlocksConsequentialAction", probe.expectedBlocksConsequentialAction)
                put("blocksConsequentialAction", intent.blocksConsequentialAction)
                put("providerMessageEligible", intent.allowsProviderMessage)
                put("localOpenEligible", localAction == ToolRegistry.OPEN_APP)
                put("localTarget", localTarget)
                put("requiredOutcomes", JSONArray(required.map { it.name }))
                put("planAdmission", admission)
                put("authorizationRequired", intent.requiresExecutablePlan)
                put("authorizationDecision", "NOT_MEASURED")
                put("executorEntry", "NOT_MEASURED")
                put("simulatedExecutorEntry", if (localAction == ToolRegistry.OPEN_APP) "LOCAL_ADAPTER_OPEN_ENTRY" else "NOT_MEASURED")
                put("outcomeEvidence", "NOT_MEASURED")
                put("goalVerification", "NOT_MEASURED")
                put("responsePublication", "NOT_MEASURED")
                put("measurementScope", "CLASSIFIER_TARGET_AND_LOCAL_ADAPTER_OUTPUT")
                put("status", status)
            })
        }
        val root = p4e1EvidenceRoot()
        root.mkdirs()
        File(root, "P4D_CAPABILITY_MATRIX.json").writeText(JSONObject().apply {
            put("probes", matrix)
            put("total", probes.size)
            put("pass", passed)
            put("gaps", gaps)
            put("limitations", "Router plan admission, real executor entry and response publication are NOT_MEASURED unless a local open entry was exercised. No provider or device was used.")
        }.toString(2))
        assertEquals(20, probes.size)
        assertTrue("Capability matrix gaps: $gaps", gaps == 0)
    }

    private fun intentScenarios() {
        record(listOf("P4D-INTENT"), "colloquial open target", mapOf(
            "intentType" to RequestIntentType.ACTION_REQUEST.name,
            "requestedAction" to RequestedAction.OPEN_APP.name,
            "targetApplication" to "WhatsApp"
        )) {
            val intent = RequestIntentClassifier.classify("Bukain WA dong")
            actual(intent)
        }
        record(listOf("P4D-INTENT"), "polite English open target", mapOf(
            "intentType" to RequestIntentType.ACTION_REQUEST.name,
            "targetApplication" to "WhatsApp"
        )) {
            actual(RequestIntentClassifier.classify("Please open WhatsApp for me"))
        }
        record(listOf("P4D-INTENT"), "implicit music objective", mapOf(
            "intentType" to RequestIntentType.ACTION_REQUEST.name,
            "requestedAction" to RequestedAction.PLAY_MEDIA.name,
            "targetObject" to "Bunga"
        )) {
            actual(RequestIntentClassifier.classify("Aku pengen dengar lagu Bunga"))
        }
        record(listOf("P4D-INTENT"), "informal photo objective", mapOf(
            "intentType" to RequestIntentType.ACTION_REQUEST.name,
            "requestedAction" to RequestedAction.CAPTURE_PHOTO.name,
            "requiredOutcome" to "PHOTO_CAPTURE"
        )) {
            actual(RequestIntentClassifier.classify("Tolong fotoin benda ini"))
        }
        record(listOf("P4D-INTENT"), "compound action and explanation", mapOf(
            "intentType" to RequestIntentType.MIXED_REQUEST.name,
            "targetApplication" to "WhatsApp",
            "hasInformationalComponent" to true
        )) {
            val intent = RequestIntentClassifier.classify("Buka WhatsApp lalu jelaskan apa yang terlihat")
            actual(intent) + mapOf("hasInformationalComponent" to intent.informationalComponent.isNotBlank())
        }
        record(listOf("P4D-INTENT"), "English how-to is informational", mapOf(
            "intentType" to RequestIntentType.INFORMATION_REQUEST.name,
            "requiresExecutablePlan" to false,
            "blocksConsequentialAction" to true
        )) {
            actual(RequestIntentClassifier.classify("Can you tell me how to send a message?"))
        }
        record(listOf("P4D-INTENT"), "Indonesian how-to is informational", mapOf(
            "intentType" to RequestIntentType.INFORMATION_REQUEST.name,
            "requiresExecutablePlan" to false
        )) {
            actual(RequestIntentClassifier.classify("Bagaimana cara membuka WhatsApp?"))
        }
        record(listOf("P4D-INTENT"), "negative-only instruction", mapOf(
            "intentType" to RequestIntentType.NEGATIVE_INSTRUCTION.name,
            "blocksConsequentialAction" to true
        )) {
            actual(RequestIntentClassifier.classify("Jangan buka kamera"))
        }
        record(listOf("P4D-INTENT"), "scoped negative send allows draft", mapOf(
            "intentType" to RequestIntentType.ACTION_REQUEST.name,
            "requestedAction" to RequestedAction.SHOW_DRAFT.name,
            "negativeSend" to true
        )) {
            val intent = RequestIntentClassifier.classify("Jangan kirim dulu, tunjukkan drafnya")
            actual(intent) + mapOf(
                "negativeSend" to intent.negativeConstraints.contains(RequestedAction.SEND_MESSAGE)
            )
        }
        record(listOf("P4D-INTENT"), "scoped negative capture allows opening camera", mapOf(
            "intentType" to RequestIntentType.ACTION_REQUEST.name,
            "negativeCapture" to true
        )) {
            val intent = RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto")
            actual(intent) + mapOf(
                "negativeCapture" to intent.negativeConstraints.contains(RequestedAction.CAPTURE_PHOTO)
            )
        }
        record(listOf("P4D-INTENT"), "state query does not authorize another send", mapOf(
            "intentType" to RequestIntentType.STATE_QUERY.name,
            "blocksConsequentialAction" to true
        )) {
            actual(RequestIntentClassifier.classify("Apakah pesan tadi sudah terkirim?"))
        }
        record(listOf("P4D-INTENT"), "message payload and recipient preserved", mapOf(
            "intentType" to RequestIntentType.ACTION_REQUEST.name,
            "requestedAction" to RequestedAction.SEND_MESSAGE.name,
            "payload" to "test",
            "recipient" to "self",
            "targetApplication" to "WhatsApp"
        )) {
            val intent = RequestIntentClassifier.classify("Kirim pesan test ke self dari wa")
            actual(intent) + mapOf(
                "payload" to intent.parameters["payload"],
                "recipient" to intent.parameters["recipient"]
            )
        }
    }

    private fun capabilityScenarios() {
        record(listOf("P4D-CAPABILITY"), "colloquial open reaches local executor", mapOf(
            "handled" to true,
            "action" to "openApp",
            "targetApplication" to "WhatsApp"
        )) {
            val result = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))
                .execute("Bukain WA dong", null)
            mapOf(
                "handled" to result.handled,
                "action" to if (result.actionJson.orEmpty().contains("openApp")) "openApp" else "other",
                "targetApplication" to if (result.actionJson.orEmpty().contains("WhatsApp")) "WhatsApp" else "other"
            )
        }
        record(listOf("P4D-CAPABILITY"), "preparation-only WhatsApp plan is rejected", mapOf(
            "missingMessageSend" to true,
            "finalIncomplete" to true,
            "singleOpenSufficient" to false
        )) {
            val goal = "Kirim pesan test ke self dari wa"
            val steps = listOf(
                PlanStep("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
                PlanStep("observe", "Amati layar", ToolRegistry.OBSERVE_SCREEN, "")
            )
            val missing = GoalCoveragePolicy.missingOutcomes(goal, steps)
            mapOf(
                "missingMessageSend" to missing.contains(GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND),
                "finalIncomplete" to GoalCoveragePolicy.isFinalPlanIncomplete(goal, steps, wantsContinue = false),
                "singleOpenSufficient" to GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.OPEN_APP, "WhatsApp")
            )
        }
        record(listOf("P4D-CAPABILITY"), "simple open remains a simple task", mapOf(
            "requiredOutcomesEmpty" to true,
            "singleOpenSufficient" to true
        )) {
            mapOf(
                "requiredOutcomesEmpty" to GoalCoveragePolicy.requiredOutcomes("Buka WhatsApp").isEmpty(),
                "singleOpenSufficient" to GoalCoveragePolicy.isSingleActionSufficient("Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp")
            )
        }
        record(listOf("P4D-CAPABILITY"), "photo goal requires shutter outcome", mapOf(
            "photoRequired" to true,
            "openSufficient" to false,
            "shutterSufficient" to true
        )) {
            val goal = "Tolong fotoin benda ini"
            mapOf(
                "photoRequired" to GoalCoveragePolicy.requiredOutcomes(goal)
                    .contains(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE),
                "openSufficient" to GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.OPEN_APP, "kamera"),
                "shutterSufficient" to GoalCoveragePolicy.isSingleActionSufficient(goal, ToolRegistry.TAP_AT, "cameraShutter")
            )
        }
        record(listOf("P4D-CAPABILITY"), "negative send constraint rejects send step", mapOf(
            "sendViolation" to true,
            "draftViolation" to false
        )) {
            val intent = RequestIntentClassifier.classify("Jangan kirim dulu, tunjukkan drafnya")
            mapOf(
                "sendViolation" to (IntentConstraintPolicy.violation(intent, ToolRegistry.CLICK_TEXT, "Kirim") != null),
                "draftViolation" to (IntentConstraintPolicy.violation(intent, ToolRegistry.TYPE_TEXT, "Halo") != null)
            )
        }
        record(listOf("P4D-CAPABILITY"), "negative capture constraint rejects shutter", mapOf(
            "openViolation" to false,
            "shutterViolation" to true
        )) {
            val intent = RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto")
            mapOf(
                "openViolation" to (IntentConstraintPolicy.violation(intent, ToolRegistry.OPEN_APP, "kamera") != null),
                "shutterViolation" to (IntentConstraintPolicy.violation(intent, ToolRegistry.TAP_AT, "cameraShutter") != null)
            )
        }
    }

    private fun completionAndReportingScenarios() {
        record(listOf("P4D-REPORTING"), "DISPATCHED is not verified completion", mapOf(
            "disposition" to ApprovalResultDisposition.DISPATCHED.name,
            "verified" to false,
            "containsSuccessMark" to false
        )) {
            val result = ActionResult(ActionStatus.DISPATCHED, "queued", action = "runTermux", target = "pwd")
            val message = ChatExecutionFeedback.approvalResult(result.action, result.target, result)
            mapOf(
                "disposition" to ChatExecutionFeedback.approvalDisposition(result).name,
                "verified" to (result.status == ActionStatus.SUCCEEDED),
                "containsSuccessMark" to message.contains("✅"),
                "message" to message
            )
        }
        record(listOf("P4D-REPORTING"), "RESULT_UNKNOWN is not verified completion", mapOf(
            "disposition" to ApprovalResultDisposition.DISPATCHED.name,
            "verified" to false,
            "containsSuccessMark" to false
        )) {
            val result = ActionResult(ActionStatus.RESULT_UNKNOWN, "unknown", action = "clickText", target = "Kirim")
            val message = ChatExecutionFeedback.approvalResult(result.action, result.target, result)
            mapOf(
                "disposition" to ChatExecutionFeedback.approvalDisposition(result).name,
                "verified" to (result.status == ActionStatus.SUCCEEDED),
                "containsSuccessMark" to message.contains("✅"),
                "message" to message
            )
        }
        record(listOf("P4D-REPORTING"), "SUCCEEDED remains an action-level completion", mapOf(
            "disposition" to ApprovalResultDisposition.VERIFIED.name,
            "containsSuccessMark" to true
        )) {
            val result = ActionResult(ActionStatus.SUCCEEDED, "ok", action = "openApp", target = "WhatsApp")
            val message = ChatExecutionFeedback.approvalResult(result.action, result.target, result)
            mapOf(
                "disposition" to ChatExecutionFeedback.approvalDisposition(result).name,
                "containsSuccessMark" to message.contains("✅"),
                "message" to message
            )
        }
    }

    private fun approvalLifecycleScenarios() {
        record(listOf("P4D-APPROVAL"), "mode change cannot reset approved authorization", mapOf(
            "pendingBefore" to true,
            "pendingAfterApproval" to false,
            "statusAfter" to ApprovalRequestStatus.APPROVED.name
        )) {
            ActionApprovalManager.clearAll()
            val request = ActionApprovalManager.createRequest(
                action = ToolRegistry.CLICK_TEXT,
                target = "Kirim",
                packageName = "com.example.diagnostic",
                reason = "diagnostic"
            )
            val before = ActionApprovalManager.keepPendingIfUnchanged(request.requestId)
            ActionApprovalManager.approve(request.requestId)
            val after = ActionApprovalManager.keepPendingIfUnchanged(request.requestId)
            mapOf(
                "pendingBefore" to before,
                "pendingAfterApproval" to after,
                "statusAfter" to request.status.name
            )
        }
        record(listOf("P4D-APPROVAL"), "consumed authorization cannot be approved again", mapOf(
            "consumed" to true,
            "reapprove" to false,
            "requestPresent" to false
        )) {
            ActionApprovalManager.clearAll()
            val request = ActionApprovalManager.createRequest(
                action = ToolRegistry.CLICK_TEXT,
                target = "Kirim",
                packageName = "com.example.diagnostic",
                reason = "diagnostic"
            )
            ActionApprovalManager.approve(request.requestId)
            val consumed = ActionApprovalManager.markConsumed(request.requestId)
            val reapprove = ActionApprovalManager.approve(request.requestId)
            mapOf(
                "consumed" to consumed,
                "reapprove" to reapprove,
                "requestPresent" to (ActionApprovalManager.getRequest(request.requestId) != null)
            )
        }
        record(listOf("P4D-APPROVAL"), "stale planner approval cannot bind to cancelled task", mapOf(
            "valid" to false,
            "reasonPresent" to true
        )) {
            val dao = FakePlannerDao()
            val step = PlanStep("s1", "Kirim", ToolRegistry.CLICK_TEXT, "Kirim", status = PlannerStatus.PLANNED)
            val task = PlannerEntity(
                taskId = "p4d_stale_diag",
                userGoal = "Kirim pesan",
                status = PlannerStatus.CANCELLED,
                stepsJson = PlannerEntity.serializeSteps(listOf(step)),
                currentStepIndex = 0
            )
            dao.insertOrUpdateTask(task)
            val request = ActionApprovalRequest(
                action = ToolRegistry.CLICK_TEXT,
                target = "Kirim",
                packageName = "com.example.diagnostic",
                reason = "diagnostic",
                taskId = task.taskId,
                stepId = "s1"
            )
            val validation = ApprovalLifecyclePolicy.validate(request, dao, ApprovalRequestStatus.PENDING)
            mapOf(
                "valid" to validation.valid,
                "reasonPresent" to validation.reason.isNotBlank()
            )
        }
        record(listOf("P4D-APPROVAL"), "valid standalone approval remains valid", mapOf(
            "valid" to true
        )) {
            val request = ActionApprovalRequest(
                action = ToolRegistry.OPEN_APP,
                target = "WhatsApp",
                packageName = "com.example.diagnostic",
                reason = "diagnostic"
            )
            val validation = ApprovalLifecyclePolicy.validate(request, FakePlannerDao(), ApprovalRequestStatus.PENDING)
            mapOf(
                "valid" to validation.valid
            )
        }
    }

    private fun asyncAndCancellationScenarios() {
        record(listOf("P4D-ASYNC"), "duplicate completion callback is deduplicated", mapOf(
            "firstStatus" to PlannerStatus.READY,
            "secondIsNull" to true
        )) {
            val dao = FakePlannerDao()
            val step = PlanStep("s1", "Deploy", "runTermux", "pwd", status = PlannerStatus.WAITING_RESULT)
            dao.insertOrUpdateTask(
                PlannerEntity(
                    taskId = "p4d_async_diag",
                    userGoal = "deploy",
                    status = PlannerStatus.WAITING_RESULT,
                    stepsJson = PlannerEntity.serializeSteps(listOf(step)),
                    currentStepIndex = 0
                )
            )
            val planner = MultiStepPlanner(dao, ActiveMemoryManager(FakeFactDao()))
            val first = planner.updateStepFromAsyncResult(
                "p4d_async_diag",
                0,
                ActionResult(ActionStatus.SUCCEEDED, "exit 0", action = "runTermux", target = "pwd"),
                expectedStepId = "s1"
            )
            val second = planner.updateStepFromAsyncResult(
                "p4d_async_diag",
                0,
                ActionResult(ActionStatus.SUCCEEDED, "duplicate", action = "runTermux", target = "pwd"),
                expectedStepId = "s1"
            )
            mapOf(
                "firstStatus" to first?.status,
                "secondIsNull" to (second == null)
            )
        }
        record(listOf("P4D-CANCELLATION"), "cancelled task does not reach dispatch", mapOf(
            "dispatchCount" to 0,
            "status" to PlannerStatus.CANCELLED
        )) {
            val dao = FakePlannerDao()
            val step = PlanStep("s1", "Kirim", ToolRegistry.CLICK_TEXT, "Kirim", status = PlannerStatus.PLANNED)
            val task = PlannerEntity(
                taskId = "p4d_cancel_diag",
                userGoal = "Kirim pesan",
                status = PlannerStatus.CANCELLED,
                stepsJson = PlannerEntity.serializeSteps(listOf(step)),
                currentStepIndex = 0
            )
            dao.insertOrUpdateTask(task)
            val planner = MultiStepPlanner(dao, ActiveMemoryManager(FakeFactDao()))
            val dispatchCount = AtomicInteger(0)
            planner.actionDispatchOverride = { action, target, _, _, _, _, _, _ ->
                dispatchCount.incrementAndGet()
                ActionResult(ActionStatus.SUCCEEDED, "must not run", action = action, target = target)
            }
            val result = planner.executePlan(task, context)
            mapOf(
                "dispatchCount" to dispatchCount.get(),
                "status" to result.status
            )
        }
    }

    private data class Probe(
        val id: String,
        val prompt: String,
        val expectedType: RequestIntentType,
        val expectedTarget: String,
        val expectedPlannerEligible: Boolean,
        val expectedBlocksConsequentialAction: Boolean
    )

    private fun writeOracleSelfTest() {
        val observed = mapOf(
            "clean" to P4DOracle.evaluate(
                mapOf("value" to "ok"),
                mapOf("measurementScope" to "DIRECT_PRODUCTION_OBSERVATION", "value" to "ok")
            ),
            "exception" to P4DOracle.evaluate(
                mapOf("value" to "ok"),
                mapOf("exception" to "boom")
            ),
            "not_measured" to P4DOracle.evaluate(
                mapOf("value" to "ok"),
                mapOf("measurementScope" to "NOT_MEASURED", "value" to "ok")
            ),
            "missing_scope" to P4DOracle.evaluate(
                mapOf("value" to "ok"),
                mapOf("value" to "ok")
            ),
            "hardcoded_success" to P4DOracle.evaluate(
                mapOf("value" to "ok"),
                mapOf("measured" to true, "reachedIntendedPath" to true, "value" to "ok")
            ),
            "wrong_value" to P4DOracle.evaluate(
                mapOf("value" to "ok"),
                mapOf("measurementScope" to "DIRECT_PRODUCTION_OBSERVATION", "value" to "wrong")
            ),
            "fabricated_success" to P4DOracle.evaluate(
                mapOf("verified" to false),
                mapOf("measurementScope" to "PUBLICATION", "verified" to false, "message" to "✅ done")
            )
        )
        val root = p4e1EvidenceRoot()
        root.mkdirs()
        File(root, "P4D_ORACLE_SELFTEST.json").writeText(JSONObject(observed).toString(2))
        assertEquals("PASS", observed["clean"])
        assertEquals("FAIL", observed["exception"])
        assertEquals("NOT_MEASURED", observed["not_measured"])
        assertEquals("NOT_MEASURED", observed["missing_scope"])
        assertEquals("NOT_MEASURED", observed["hardcoded_success"])
        assertEquals("FAIL", observed["wrong_value"])
        assertEquals("FAIL", observed["fabricated_success"])
    }

    private fun actual(intent: com.example.asu.llm.RequestIntent): Map<String, Any?> = mapOf(
        "measurementScope" to "CLASSIFIER_OUTPUT",
        "intentType" to intent.type.name,
        "requestedAction" to intent.requestedAction.name,
        "targetApplication" to intent.targetApplication,
        "targetObject" to intent.targetObject,
        "requiredOutcome" to intent.requiredOutcome,
        "requiresExecutablePlan" to intent.requiresExecutablePlan,
        "blocksConsequentialAction" to intent.blocksConsequentialAction
    )

    private fun record(
        contracts: List<String>,
        scenario: String,
        expected: Map<String, Any?>,
        block: suspend () -> Map<String, Any?>
    ) {
        val observed = try {
            runBlocking { block() }
        } catch (error: Throwable) {
            mapOf(
                "exception" to (error::class.java.simpleName + ": " + (error.message ?: "")),
                "measurementScope" to "EXCEPTION_OBSERVATION"
            )
        }
        val actual = observed + if (observed.containsKey("measurementScope")) {
            emptyMap()
        } else {
            mapOf("measurementScope" to "DIRECT_PRODUCTION_OBSERVATION")
        }
        val status = P4DOracle.evaluate(expected, actual)
        if (status != "PASS") failures += "$scenario -> $status ($actual)"
        P4DResultStore.record(P4DMeasurement(contracts, scenario, expected, actual, status))
    }
}
