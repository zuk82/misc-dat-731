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
        check(phase in setOf("upgrade","reupgrade"))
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
            check(db.plannerDao().getTask(key) == row)
            check(db.termuxJobDao().getJobById(key) == job)
            check(AttestationAuthority.binding(ctx,row)?.profile == scope.profileId)
            check(row.parseSteps().last().dependencies.single() == job.stepId)
            check(ManagedPlan.admitted(ctx,row))
        }
        db.openHelper.readableDatabase.query("PRAGMA integrity_check").use {
            check(it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext())
        }
    }
}
