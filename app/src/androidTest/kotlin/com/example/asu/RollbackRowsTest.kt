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
        if (phase != "measured") {
            ExecutionControl.change(ctx,active,paused)
            check(ExecutionControl.state(ctx) == paused)
        }
        db.openHelper.readableDatabase.query("PRAGMA integrity_check").use {
            check(it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext())
        }
    }
}
