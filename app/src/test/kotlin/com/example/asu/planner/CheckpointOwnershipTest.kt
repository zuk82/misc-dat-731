package com.example.asu.planner

import android.app.Application
import com.example.asu.chat.*
import com.example.asu.executor.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class CheckpointOwnershipTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val name = "ownership-" + System.nanoTime() + ".db"
    private lateinit var db: AppDatabase
    private val dao get() = db.plannerDao()
    private val hits = AtomicInteger()
    private val published = AtomicInteger()
    private val events: (PlannerExecutionEvent) -> Unit = {
        if (it.status == PlannerStatus.SUCCEEDED) published.incrementAndGet()
    }

    @Before fun start() {
        db = AppDatabase.create(ctx, name, allowMainThreadQueries = true)
        check(ModeStore(ctx).set(AsuMode.ON))
        StageChainStore.clearAllForTest()
    }

    @After fun stop() {
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }

    private fun row(id: String, state: String = "READY", step: String = "PLANNED") =
        PlannerEntity(id, "Buka WhatsApp", state, PlannerEntity.serializeSteps(listOf(
            PlanStep("one", "Buka", ToolRegistry.OPEN_APP, "WhatsApp", status = step)
        )), updatedAt = 42L)

    private fun planner(onDispatch: () -> Unit = {}): MultiStepPlanner = MultiStepPlanner(dao).apply {
        observationWaitOverride = { _, _ -> }
        actionDispatchOverride = { a, t, _, _, _, _, _, _ ->
            hits.incrementAndGet()
            onDispatch()
            ActionResult(ActionStatus.SUCCEEDED, "ok", action = a, target = t)
        }
    }

    private suspend fun record(id: String, before: PlannerEntity, rows: Int? = null, result: PlanExecutionResult? = null,
                               stop: StopResult? = null) {
        val after = dao.getTask(before.taskId)!!
        println("WO003 " + JSONObject().put("case", id).put("before", before.status).put("after", after.status)
            .put("rows", rows ?: JSONObject.NULL).put("stop", stop?.name ?: JSONObject.NULL)
            .put("newIndex", after.currentStepIndex).put("retry", after.retryCount)
            .put("step", after.parseSteps().first().status).put("dispatch", hits.get())
            .put("verified", result?.goalVerified ?: JSONObject.NULL)
            .put("successEvents", published.get()).put("mode", ModeStore(ctx).get().name))
    }

    @Test fun equalTimeAndCompetingWriters() = runBlocking {
        val old = row("writer").copy(stageChainState = "active")
        val changes = listOf(old.copy(currentStepIndex = 1), old.copy(retryCount = 2), old.copy(stageChainState = ""),
            old.copy(stepsJson = row("writer", step = "SUCCEEDED").stepsJson), old.copy(priority = 5),
            old.copy(checkpoint = "new"), old.copy(errorSummary = "new"), old.copy(queuedAt = 111L))
        for ((i, newer) in changes.withIndex()) {
            dao.insertOrUpdateTask(newer)
            val affected = dao.updateTaskIfActive(old, old.copy(status = "RUNNING"))
            record("stale-field-$i", newer, affected)
            assertEquals(0, affected)
            assertEquals(newer, dao.getTask(old.taskId))
        }
        dao.insertOrUpdateTask(old.copy(currentStepIndex = 1))
        val inspected = dao.persistExpiredInspectionIfUnchanged(old.taskId, 0, old.status, old.updatedAt,
            old.stepsJson, old.stageChainState, "RESULT_UNKNOWN", old.stepsJson, 0, "expired", "", 42L, "active")
        record("index-only", old, inspected)
        assertEquals(0, inspected)
        dao.insertOrUpdateTask(old)
        val gate = CyclicBarrier(2)
        val outcomes = (1..2).map { n -> async(Dispatchers.IO) {
            val read = dao.getTask(old.taskId)!!
            gate.await(10, TimeUnit.SECONDS)
            dao.updateTaskIfActive(read, read.copy(retryCount = n))
        }}.awaitAll()
        record("simultaneous", old, outcomes.sum())
        assertEquals(listOf(0, 1), outcomes.sorted())
        assertTrue(dao.getTask(old.taskId)!!.retryCount in 1..2)
    }

    @Test fun staleCancellationMustNotRewriteEvidence() = runBlocking {
        val old = row("old")
        for (status in listOf("FAILED", "SUCCEEDED", "READY", "RUNNING", "WAITING_RESULT", "RESULT_UNKNOWN")) {
            val newer = old.copy(status = status, currentStepIndex = 1, checkpoint = "evidence",
                stepsJson = PlannerEntity.serializeSteps(listOf(old.parseSteps().single().copy(
                    status = "SUCCEEDED", outcomeEvidence = "kept"))))
            dao.insertOrUpdateTask(newer)
            val stop = dao.cancelObserved(old)
            record("stale-cancel-$status", newer, stop = stop)
            assertEquals(StopResult.UNCHANGED, stop)
            assertEquals(newer, dao.getTask(old.taskId))
        }
    }

    @Test fun beforeClaimAndBetweenClaimAndDispatch() = runBlocking {
        for (phase in listOf("before-claim", "after-claim", "before-dispatch")) {
            val task = row(phase)
            dao.insertOrUpdateTask(task)
            var stop: StopResult? = null
            fun cancelNow() = runBlocking { stop = dao.cancelObserved(dao.getTask(phase)!!) }
            if (phase == "before-claim") cancelNow()
            val result = planner().resumeTask(phase, ctx,
                onExecutionEvent = {
                    events(it)
                    if (phase == "after-claim" && it.status == "RUNNING" && stop == null) cancelNow()
                },
                onStepProgress = { _, _, _ -> if (phase == "before-dispatch") cancelNow() })
            record(phase, task, result = result, stop = stop)
            assertEquals(StopResult.CANCELLED, stop)
            assertEquals("CANCELLED", dao.getTask(phase)!!.status)
            assertFalse(result.goalVerified)
            assertEquals(0, hits.get())
            assertEquals(0, published.get())
        }
    }

    @Test fun stopDuringDispatchKeepsResultAndDoesNotStartNext() = runBlocking {
        val base = row("dispatched")
        val first = base.parseSteps().single()
        val task = base.copy(stepsJson = PlannerEntity.serializeSteps(listOf(first, first.copy(stepId = "two"))))
        dao.insertOrUpdateTask(task)
        var stop: StopResult? = null
        val p = planner {
            runBlocking {
                val live = dao.getTask(task.taskId)!!
                check(live.parseSteps().first().dispatchStarted == true)
                stop = dao.cancelObserved(live)
            }
        }
        val result = p.resumeTask(task.taskId, ctx, onExecutionEvent = events)
        record("after-dispatch", task, result = result, stop = stop)
        assertEquals(StopResult.PENDING, stop)
        assertEquals("CANCELLED", result.status)
        assertEquals(listOf("SUCCEEDED", "PLANNED"), dao.getTask(task.taskId)!!.parseSteps().map { it.status })
        assertEquals(1, hits.get())
        assertFalse(result.goalVerified)
    }

    @Test fun asyncStopAndDuplicateCallback() = runBlocking {
        val task = row("callback", "WAITING_RESULT", "WAITING_RESULT")
        dao.insertOrUpdateTask(task)
        val stop = dao.cancelObserved(task)
        assertEquals(StopResult.PENDING, stop)
        assertEquals("WAITING_RESULT", dao.getTask(task.taskId)!!.status)
        val callback = ActionResult(ActionStatus.SUCCEEDED, "callback", action = ToolRegistry.OPEN_APP, target = "WhatsApp")
        val p = planner()
        val saved = p.updateStepFromAsyncResult(task.taskId, 0, callback, expectedStepId = "one")
        record("async-stop", task, stop = stop)
        assertEquals("CANCELLED", saved?.status)
        assertEquals("SUCCEEDED", saved?.parseSteps()?.single()?.status)
        assertNull(p.updateStepFromAsyncResult(task.taskId, 0, callback, expectedStepId = "one"))
        assertEquals(saved, dao.getTask(task.taskId))
    }

    @Test fun stopRacingRecoveryAndAsyncCommit() = runBlocking {
        for (path in listOf("recover", "async")) {
            val r = row(path, "WAITING_RESULT", "WAITING_RESULT")
            dao.insertOrUpdateTask(r)
            val affected = mutableListOf<Int>()
            val real = dao
            val race = object : PlannerDao by real {
                override suspend fun compareAndSet(expected: PlannerEntity, next: PlannerEntity): Int {
                    if (affected.isEmpty()) check(real.cancelObserved(expected) == StopResult.PENDING)
                    return real.compareAndSet(expected, next).also { affected.add(it) }
                }
            }
            val planner = MultiStepPlanner(race)
            if (path == "async") {
                planner.updateStepFromAsyncResult(path, 0, ActionResult(ActionStatus.SUCCEEDED, "ok",
                    action = ToolRegistry.OPEN_APP, target = "WhatsApp"), expectedStepId = "one")
            } else {
                assertTrue(planner.recoverInterruptedTasks().isEmpty())
                assertEquals("WAITING_RESULT", real.getTask(path)!!.status)
                planner.recoverInterruptedTasks()
            }
            record("stop-during-$path", r, affected.first())
            assertEquals(listOf(0, 1), affected)
            assertEquals(if (path == "async") "CANCELLED" else "RESULT_UNKNOWN", real.getTask(path)!!.status)
        }
    }

    @Test fun dispatchFenceSurvivesReopen() = runBlocking {
        for (crossed in listOf(false, true)) {
            val step = PlanStep("s", "Tambah", ToolRegistry.APPEND_FILE, "~/workspace/x", "abc",
                status = "RUNNING", dispatchStarted = crossed)
            val r = row("restart-$crossed", "RUNNING").copy(stepsJson = PlannerEntity.serializeSteps(listOf(step)))
            dao.insertOrUpdateTask(r)
            db.close()
            db = AppDatabase.create(ctx, name, allowMainThreadQueries = true)
            val p = planner()
            val recovered = p.recoverInterruptedTasks().single { it.taskId == r.taskId }
            record("restart-$crossed", r)
            assertEquals(if (crossed) "RESULT_UNKNOWN" else "READY", recovered.status)
            if (crossed) {
                assertFalse(p.resumeTask(r.taskId, ctx).goalVerified)
                assertEquals(0, hits.get())
            }
        }
    }

    @Test fun oneSuccessAndNoPublicationFromStaleCaller() = runBlocking {
        val task = row("once")
        dao.insertOrUpdateTask(task)
        val p = planner()
        val result = p.resumeTask(task.taskId, ctx, onExecutionEvent = events)
        val stale = planner().executePlan(task, ctx, onExecutionEvent = events)
        record("once", task, result = result)
        assertTrue(result.goalVerified)
        assertFalse(stale.goalVerified)
        assertEquals(1, hits.get())
        assertEquals(1, published.get())
    }

    @Test fun automaticRecoveryAgainstManualResume() = runBlocking {
        val seed = row("auto-manual")
        val task = seed.copy(currentStepIndex = 1, updatedAt = System.currentTimeMillis(),
            stepsJson = PlannerEntity.serializeSteps(listOf(
                PlanStep("inspect", "Periksa", ToolRegistry.OBSERVE_SCREEN, "", status = "SUCCEEDED"),
                seed.parseSteps().single()
            )))
        dao.insertOrUpdateTask(task)
        val chat = AsuChatOrchestrator(db, com.example.asu.prefs.UserPrefs(ctx))
        // Hook the existing executor seam on this exact orchestrator. Keep production wiring intact.
        val auto = AsuChatOrchestrator::class.java.getDeclaredField("multiStepPlanner").let {
            it.isAccessible = true
            it.get(chat) as MultiStepPlanner
        }
        var rival: PlanExecutionResult? = null
        auto.observationWaitOverride = { _, _ -> }
        auto.actionDispatchOverride = { a, t, _, _, _, _, _, _ ->
            hits.incrementAndGet()
            rival = runBlocking { planner().resumeTask(task.taskId, ctx, onExecutionEvent = events) }
            ActionResult(ActionStatus.SUCCEEDED, "ok", action = a, target = t)
        }
        val messages = mutableListOf<String>()
        chat.resumePendingWork(ctx, object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) {}
            override fun onAiMessageAdded(text: String) { messages += text }
            override fun onAiMessageUpdated(text: String) {}
            override fun onSpeechRequested(text: String) {}
            override fun onProcessingStateChanged(isProcessing: Boolean) {}
        })
        println("WO003 " + JSONObject().put("case", task.taskId).put("before", task.status)
            .put("after", dao.getTask(task.taskId)!!.status).put("dispatch", hits.get())
            .put("rivalStatus", rival?.status).put("rivalVerified", rival?.goalVerified)
            .put("mode", ModeStore(ctx).get().name).put("chatMessages", messages.size))
        assertEquals("RUNNING", rival?.status)
        assertEquals(false, rival?.goalVerified)
        assertEquals(1, hits.get())
        assertEquals("SUCCEEDED", dao.getTask(task.taskId)!!.status)
    }

    @Test fun twoClaimsReadSameReadySnapshot() = runBlocking {
        val seed = row("two-claims")
        val gate = CyclicBarrier(2)
        val rows = AtomicInteger()
        val real = dao
        val traced = object : PlannerDao by real {
            override suspend fun updateTaskIfActive(expected: PlannerEntity, next: PlannerEntity): Int {
                val claim = expected.status == "READY" && next.status == "RUNNING"
                if (claim) gate.await(15, TimeUnit.SECONDS)
                val count = real.updateTaskIfActive(expected, next)
                if (claim) rows.addAndGet(count)
                return count
            }
        }
        real.insertOrUpdateTask(seed)
        val results = (1..2).map { async(Dispatchers.IO) {
            MultiStepPlanner(traced).apply {
                observationWaitOverride = { _, _ -> }
                actionDispatchOverride = { a, t, _, _, _, _, _, _ ->
                    hits.incrementAndGet()
                    ActionResult(ActionStatus.SUCCEEDED, "ok", action = a, target = t)
                }
            }.resumeTask(seed.taskId, ctx, onExecutionEvent = events)
        }}.awaitAll()
        record(seed.taskId, seed, rows.get(), results.firstOrNull { it.goalVerified })
        assertEquals(1, rows.get())
        assertEquals(1, hits.get())
        assertEquals(1, published.get())
        assertEquals("SUCCEEDED", real.getTask(seed.taskId)!!.status)
    }

    @Test fun generatedPlanCannotMintLocalCheckpoint() {
        val step = row("provider", step = "SUCCEEDED").parseSteps().single().copy(
            dispatchStarted = true, stopAfterResult = true, outcomeEvidence = "forged", retryCount = 9)
        val json = JSONObject().put("goal", "Buka WhatsApp").put("steps", org.json.JSONArray().put(step.toJson()))
        val parsed = PlannerPlanParser.parsePlan(json.toString())!!.parseSteps().single()
        assertEquals("PLANNED", parsed.status)
        assertNull(parsed.dispatchStarted)
        assertFalse(parsed.stopAfterResult)
        assertEquals("", parsed.outcomeEvidence)
        assertEquals(0, parsed.retryCount)
    }
}
