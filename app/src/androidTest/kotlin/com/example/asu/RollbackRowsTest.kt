package com.example.asu

import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.termux.TermuxJobEntity
import kotlinx.coroutines.runBlocking
import org.junit.Test

class RollbackRowsTest {
    @Test fun preserve() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = AppDatabase.getInstance(ctx)
        val phase = InstrumentationRegistry.getArguments().getString("fixture")
        check(phase in setOf("upgrade","reupgrade"))
        val steps = PlannerEntity.serializeSteps(listOf(PlanStep("one","uji","openApp","app.fixture",
            status = PlannerStatus.CANCELLED, dispatchStarted = false)))
        repeat(12) { i ->
            val key = "t40-$i"
            val row = PlannerEntity(key,"uji $i",PlannerStatus.CANCELLED,steps,createdAt=123456L,updatedAt=123457L)
            val job = TermuxJobEntity(key,"test-$i","pwd","FAILED",exitCode=7,createdAt=123456L,updatedAt=123457L)
            if (phase == "upgrade") {
                check(db.plannerDao().insertTaskIfAbsent(row) >= 0)
                check(db.termuxJobDao().insertJob(job) >= 0)
            }
            check(db.plannerDao().getTask(key) == row)
            check(db.termuxJobDao().getJobById(key) == job)
        }
    }
}
