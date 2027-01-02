package com.example.asu

import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.termux.TermuxJobEntity
import kotlinx.coroutines.runBlocking
import org.junit.Test
import com.example.asu.chat.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.policy.AttestationAuthority

class RollbackRowsTest {
    @Test fun preserve() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = AppDatabase.getInstance(ctx)
        val phase = InstrumentationRegistry.getArguments().getString("fixture")
        check(phase in setOf("prepare","upgrade","reupgrade","measured"))
        // Active startup intentionally retires cancelled chains. Preserve a
        // quiescent snapshot under the real durable owner pause across installs.
        val active = ExecutionControl.State.ACTIVE
        val paused = ExecutionControl.State.PAUSED
        if (phase == "prepare") {
            ExecutionControl.change(ctx,active,paused)
            check(ExecutionControl.state(ctx) == paused)
            return@runBlocking
        }
        check(ExecutionControl.state(ctx) == paused)
        ExecutionControl.change(ctx,paused,active)
        check(ExecutionControl.state(ctx) == active)
        val scope = requireNotNull(UserPrefs(ctx).currentChatHistoryScope())
        val steps = PlannerEntity.serializeSteps(listOf(PlanStep("one","baca","runTermux","pwd",
            status = PlannerStatus.FAILED, dispatchStarted = true),
            PlanStep("two","uji","openApp","app.fixture", dependencies = listOf("one"),
            status = PlannerStatus.CANCELLED, dispatchStarted = false)))
        val prefs = ctx.getSharedPreferences("t40-fixture", 0)
        if (phase == "upgrade") check(prefs.edit().putLong("seed", System.currentTimeMillis()).commit())
        val seed = prefs.getLong("seed", 0)
        check(seed > 0)
        repeat(12) { i ->
            val key = "t40-$i"
            val chain = ChainState(key, "uji $i", false, 1, 0, 0, "", savedAt = seed, chainId = "t40-chain-$i")
            val row = PlannerEntity(key,"uji $i",PlannerStatus.CANCELLED,steps,stageChainState=StageChainStore.toJson(chain).toString(),createdAt=seed,updatedAt=seed+1)
            val job = TermuxJobEntity(key,"test-$i","pwd","FAILED",exitCode=7,taskId=key,stepId="one",createdAt=seed,updatedAt=seed+1)
            if (phase == "upgrade") {
                check(ManagedPlan.publish(db,ctx,row,scope))
                check(db.termuxJobDao().insertJob(job) >= 0)
            }
            check(db.plannerDao().getTask(key) == row) { "T40 $phase task $i changed" }
            check(db.termuxJobDao().getJobById(key) == job)
            // One synthetic companion and eleven unbound legacy jobs travel through
            // the same old APK. No job can become authorized by this fixture.
            if (i == 0 && phase == "upgrade") {
                db.openHelper.writableDatabase.execSQL(
                    "INSERT INTO shell_attempt_v1(job_id,operation_key,attempt_no) VALUES (?,?,1)",
                    arrayOf(key,"fixture-only"))
            }
            val binding = com.example.asu.data.TermuxJobManager.binding(db,job)
            if (i == 0) check(binding?.key=="fixture-only" && binding.attempt==1L)
            else check(binding == null)
            check(AttestationAuthority.binding(ctx,row)?.profile == scope.profileId)
            check(row.parseSteps().last().dependencies.single() == job.stepId)
            check(ManagedPlan.admitted(ctx,row))
            if (phase == "measured") {
                check(StageChainCheckpointRepository(db.plannerDao()).clear(ctx,chain.chainId))
                val retired = row.copy(stageChainState=RETIRED_CHAIN)
                check(db.plannerDao().getTask(key) == retired)
                check(!ManagedPlan.admitted(ctx,retired))
                check(AttestationAuthority.binding(ctx,retired)?.profile == scope.profileId)
                check(db.termuxJobDao().getJobById(key) == job)
            }
        }
        val states = listOf("RUNNING","READY","SUCCEEDED","FAILED","CANCELLED","RESULT_UNKNOWN","WAITING_RESULT")
        val originals = states.associateWith { state ->
            val key = "mixed-$state"
            val chain = ChainState(key,"kontrol $state",false,1,0,0,"", savedAt=seed,chainId="chain-$key")
            val first = PlanStep("audit","cek","runTermux","pwd",status="SUCCEEDED",dispatchStarted=true)
            val next = PlanStep("next","baca","runTermux","uptime",dependencies=listOf("audit"),
                status=if (state == "READY") "PLANNED" else state, dispatchStarted=state != "READY")
            PlannerEntity(key,chain.goal,state,PlannerEntity.serializeSteps(listOf(first,next)),
                currentStepIndex=if (state == "SUCCEEDED") 2 else 1, createdAt=seed,updatedAt=seed+1,
                stageChainState=StageChainStore.toJson(chain).toString())
        }
        for ((state,row) in originals) {
            val job = TermuxJobEntity(row.taskId,"token-${row.taskId}","pwd","SUCCEEDED",exitCode=0,
                taskId=row.taskId,stepId="audit",createdAt=seed,updatedAt=seed+1)
            if (phase == "upgrade") {
                check(ManagedPlan.publish(db,ctx,row,scope))
                check(db.termuxJobDao().insertJob(job) >= 0)
            }
            check(db.plannerDao().getTask(row.taskId) == row) { "T40 mixed $state changed at $phase" }
            check(db.termuxJobDao().getJobById(row.taskId) == job)
            check(com.example.asu.data.TermuxJobManager.binding(db,job) == null)
            check(AttestationAuthority.binding(ctx,row)?.profile == scope.profileId)
            check(row.parseSteps().last().dependencies.single() == job.stepId)
        }
        if (phase == "measured") {
            val chat = AsuChatOrchestrator(db,UserPrefs(ctx))
            chat.recoverInterruptedTasks(ctx)
            chat.recoverInterruptedTasks(ctx)
            for ((state,row) in originals) {
                val actual = requireNotNull(db.plannerDao().getTask(row.taskId))
                val expected = when (state) {
                    "RUNNING" -> PlannerRecoveryPolicy.recoverInterruptedTask(row,actual.updatedAt)
                    "WAITING_RESULT" -> PlannerRecoveryPolicy.recoverWaitingResultTask(row,null,actual.updatedAt)
                    else -> row
                }
                check(actual == expected) { "T40 recovery $state" }
                check(AttestationAuthority.binding(ctx,actual)?.profile == scope.profileId)
                check(db.termuxJobDao().latestForStep(row.taskId,"next") == null)
                // Fence test-owned rows after comparison so no READY fixture can become real work.
                check(StageChainCheckpointRepository(db.plannerDao()).clear(ctx,"chain-${row.taskId}"))
            }
        }
        if (phase != "measured") {
            ExecutionControl.change(ctx,active,paused)
            check(ExecutionControl.state(ctx) == paused)
        }
        db.openHelper.readableDatabase.query("PRAGMA integrity_check").use {
            check(it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext())
        }
    }
}
