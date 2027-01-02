package com.example.asu.planner
import android.content.Context
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.chat.ChainState
import com.example.asu.chat.StageChainStore
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.metrics.LocalMetrics
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.Policy
import com.example.asu.verifier.VerifyTextResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [33])
class ManagedPlannerDispatchTest {
    private val mockContext = org.robolectric.RuntimeEnvironment.getApplication()
    private val plannerDao = FakePlannerDao()
    private val memoryManager = ActiveMemoryManager(FakeFactDao())
    @Before fun setUp() {
        ScreenObservationStore.clearForTest()
        com.example.asu.policy.AttestationAuthority.resetForTest(mockContext)
        check(com.example.asu.monitor.ModeStore(mockContext).set(AsuMode.ON))
    }

    private fun verifiedDraftStage(id: String): String {
        val goal = "Kirim pesan test ke @self"
        val opened = PlanStep("open", "Buka", ToolRegistry.OPEN_APP, "com.whatsapp", status = PlannerStatus.SUCCEEDED)
        return StageChainStore.toJson(ChainState(id, goal, false, 2, 0, 1, "", chainId = "original",
            application = "com.whatsapp", draftProven = true, recipientSelected = true,
            evidenceBinding = MandateEvidence.binding(goal, "original", 1, listOf(opened)))).toString()
    }

    @Test
    fun sendClickWithControlLabelAsEvidenceIsResultUnknown() = runBlocking {
        val executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Aman") }
        )
        executor.screenObserverOverride = {
            com.example.asu.observe.ScreenDigest(
                "com.whatsapp",
                listOf("[com.whatsapp] @self", "[com.whatsapp] test", "[com.whatsapp] Kirim"),
                listOf(
                    com.example.asu.observe.UiElementSnapshot("title", "com.whatsapp", "TEXT", "TextView",
                        text = "@self", resourceId = "com.whatsapp:id/conversation_title",
                        left = 1, top = 1, right = 100, bottom = 60),
                    com.example.asu.observe.UiElementSnapshot("editor", "com.whatsapp", "EDIT_TEXT", "EditText",
                        text = "test", resourceId = "com.whatsapp:id/message_input", editable = true,
                        left = 1, top = 400, right = 100, bottom = 500)
                )
            )
        }
        executor.verifyTextOverride = { _, _, _, _ -> VerifyTextResult.FOUND }
        val planner = MultiStepPlanner(plannerDao, memoryManager, executor)
        planner.actionDispatchOverride = { action, target, _, _, _, _, _, _ ->
            ActionResult(ActionStatus.SUCCEEDED, "Klik telah dikirim", action = action, target = target)
        }
        val task = PlannerEntity(
            taskId = "task_send_control_evidence",
            userGoal = "Kirim pesan test ke @self",
            stageChainState = verifiedDraftStage("task_send_control_evidence"),
            status = PlannerStatus.READY,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep(
                        "s1", "Kirim pesan", "clickText", "Kirim",
                        verifyText = "Kirim"
                    )
                )
            )
        )
        plannerDao.insertOrUpdateTask(task.ownedFixture(mockContext))

        val result = planner.executePlan(task, mockContext)

        assertEquals(PlannerStatus.RESULT_UNKNOWN, result.status)
        val saved = plannerDao.getTask(task.taskId)!!.parseSteps().single()
        assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
        assertTrue(saved.result, saved.result.contains("label kontrol"))
    }

    @Test
    fun sendClickWithNewSentIndicatorEvidenceSucceeds() = runBlocking {
        val executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Aman") }
        )
        executor.screenObserverOverride = {
            com.example.asu.observe.ScreenDigest(
                "com.whatsapp",
                listOf("[com.whatsapp] @self", "[com.whatsapp] test", "[com.whatsapp] Kirim"),
                listOf(
                    com.example.asu.observe.UiElementSnapshot("title", "com.whatsapp", "TEXT", "TextView",
                        text = "@self", resourceId = "com.whatsapp:id/conversation_title",
                        left = 1, top = 1, right = 100, bottom = 60),
                    com.example.asu.observe.UiElementSnapshot("editor", "com.whatsapp", "EDIT_TEXT", "EditText",
                        text = "test", resourceId = "com.whatsapp:id/message_input", editable = true,
                        left = 1, top = 400, right = 100, bottom = 500)
                )
            )
        }
        executor.verifyTextOverride = { _, _, _, _ -> VerifyTextResult.FOUND }
        val planner = MultiStepPlanner(plannerDao, memoryManager, executor)
        planner.actionDispatchOverride = { action, target, _, _, _, _, _, _ ->
            ActionResult(ActionStatus.SUCCEEDED, "Klik telah dikirim", action = action, target = target)
        }
        planner.observationWaitOverride = { _, _ ->
            assertNotNull(
                ScreenObservationStore.publish(
                    packageName = "com.whatsapp",
                    rawLines = listOf("[com.whatsapp] Beranda", "[com.whatsapp] @self: test — Pesan terkirim")
                )
            )
        }
        val task = PlannerEntity(
            taskId = "task_send_new_evidence",
            userGoal = "Kirim pesan test ke @self",
            stageChainState = verifiedDraftStage("task_send_new_evidence"),
            status = PlannerStatus.READY,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep(
                        "body", "Ketik pesan", "typeText", "test",
                        status = PlannerStatus.SUCCEEDED
                    ),
                    PlanStep(
                        "s1", "Kirim pesan", "clickText", "Kirim",
                        verifyText = "Pesan terkirim"
                    )
                )
            )
        )
        plannerDao.insertOrUpdateTask(task.ownedFixture(mockContext))

        val result = planner.executePlan(task, mockContext)

        assertEquals(PlannerStatus.SUCCEEDED, result.status)
        val saved = plannerDao.getTask(task.taskId)!!.parseSteps().last()
        assertEquals(PlannerStatus.SUCCEEDED, saved.status)
        assertTrue(saved.result, saved.result.contains(OutcomeEvidencePolicy.VERIFIED_MARKER))
    }

    @Test
    fun preparationStageWithContinueNeverPersistsTerminalSuccess() = runBlocking {
        val planner = MultiStepPlanner(plannerDao, memoryManager)
        planner.actionDispatchOverride = { action, target, _, _, _, _, _, _ ->
            ActionResult(ActionStatus.SUCCEEDED, "ok", action = action, target = target)
        }
        val taskId = "prep_continue"
        val goal = "Kirim pesan test ke self dari wa"
        val task = PlannerEntity(
            taskId = taskId,
            userGoal = goal,
            status = PlannerStatus.READY,
            stepsJson = PlannerEntity.serializeSteps(
                listOf(
                    PlanStep("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp"),
                    PlanStep("observe", "Amati layar WhatsApp", ToolRegistry.OBSERVE_SCREEN, "")
                )
            ),
            stageChainState = StageChainStore.toJson(
                ChainState(
                    taskId = taskId,
                    goal = goal,
                    wantsContinue = true,
                    stage = 1,
                    repairsLeft = 1,
                    checksLeft = 1,
                    notes = ""
                )
            ).toString()
        )
        plannerDao.insertOrUpdateTask(task.ownedFixture(mockContext))

        val result = planner.executePlan(task, mockContext)

        assertEquals("Stage completion remains successful so the chain can continue", PlannerStatus.SUCCEEDED, result.status)
        assertFalse("Preparation stage is not goal completion", result.goalVerified)
        val saved = plannerDao.getTask(taskId)!!
        assertEquals(PlannerStatus.RESULT_UNKNOWN, saved.status)
        assertTrue(saved.checkpoint.contains("belum terbukti"))
        assertTrue(saved.parseSteps().all { it.status == PlannerStatus.SUCCEEDED })
        assertEquals(1, LocalMetrics.snapshot(mockContext).unverifiedSuccessesPrevented)
    }

}
