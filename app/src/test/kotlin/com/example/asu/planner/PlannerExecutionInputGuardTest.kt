package com.example.asu.planner

import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerExecutionInputGuardTest {
    private fun task(taskId: String, stepsJson: String) = PlannerEntity(
        taskId = taskId,
        userGoal = "Uji validasi data langkah",
        status = PlannerStatus.PLANNED,
        stepsJson = stepsJson
    )

    private val context: Context
        get() = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = "com.example.asu"
        }

    @Test
    fun strictParserRejectsEmptyMalformedAndPartiallyReadablePayloads() {
        assertNull(task("empty", "[]").parseStepsStrict())
        assertNull(task("malformed", "{not-json").parseStepsStrict())

        // The legacy parser could return the first step after failing on the second element.
        val partiallyReadable = """[{"stepId":"s1","action":"openApp","target":"app","dependencies":[]},null]"""
        assertNull(task("partial", partiallyReadable).parseStepsStrict())
    }

    @Test
    fun strictParserAcceptsAValidPersistedPlan() {
        val valid = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("s1", "Open app", "openApp", "com.example.app"),
                PlanStep("s2", "Search", "clickText", "Search", dependencies = listOf("s1"))
            )
        )

        val parsed = task("valid", valid).parseStepsStrict()

        assertNotNull(parsed)
        assertEquals(listOf("s1", "s2"), parsed!!.map { it.stepId })
    }

    @Test
    fun executionFailsClosedInsteadOfMarkingEmptyOrCorruptPlansSuccessful() = runBlocking {
        val dao = FakePlannerDao()
        val planner = MultiStepPlanner(dao)
        val malformed = """[{"stepId":"s1","action":"openApp","target":"app","dependencies":[]},null]"""
        val invalidTasks = listOf(
            task("empty-plan", "[]"),
            task("corrupt-plan", malformed)
        )

        invalidTasks.forEach { invalidTask ->
            val result = planner.executePlan(invalidTask, context)

            assertEquals(PlannerStatus.FAILED, result.status)
            assertEquals(0, result.totalSteps)
            assertEquals(PlannerStatus.FAILED, dao.getTask(invalidTask.taskId)?.status)
            assertEquals(
                "Data langkah rencana kosong atau rusak; eksekusi dihentikan demi keamanan.",
                dao.getTask(invalidTask.taskId)?.errorSummary
            )
        }
    }

    @Test
    fun truncatedTailPlanFailsClosedWithoutExecutingValidPrefixOrRewritingRawJson() = runBlocking {
        val dao = FakePlannerDao()
        val planner = MultiStepPlanner(dao)
        val dispatched = mutableListOf<String>()
        planner.actionDispatchOverride = { _, _, _, _, _, stepId, _, _ ->
            dispatched.add(stepId)
            com.example.asu.core.ActionResult(com.example.asu.core.ActionStatus.SUCCEEDED, "ok")
        }
        // Prefiks valid, ekor rusak: parser permisif lama akan mengeksekusi "s1" lalu berhenti.
        val truncated = """[{"stepId":"s1","action":"openApp","target":"app","dependencies":[]},null]"""
        val invalid = task("truncated-tail", truncated)

        val result = planner.executePlan(invalid, context)

        assertEquals(PlannerStatus.FAILED, result.status)
        assertEquals(0, result.totalSteps)
        assertTrue("Prefiks valid TIDAK boleh dieksekusi; dispatched=$dispatched", dispatched.isEmpty())
        val saved = dao.getTask(invalid.taskId)!!
        assertEquals(PlannerStatus.FAILED, saved.status)
        assertEquals("stepsJson asli harus dipertahankan byte-for-byte", truncated, saved.stepsJson)
    }

    @Test
    fun truncatedTailPlaybackPlanFailsClosedWithoutDroppingCorruptEntry() = runBlocking {
        val dao = FakePlannerDao()
        val planner = MultiStepPlanner(dao)
        val dispatched = mutableListOf<String>()
        planner.actionDispatchOverride = { _, _, _, _, _, stepId, _, _ ->
            dispatched.add(stepId)
            com.example.asu.core.ActionResult(com.example.asu.core.ActionStatus.SUCCEEDED, "ok")
        }
        // Rencana PEMUTARAN dengan ekor terpotong. Jalur lama menyisipkan verifikasi lewat
        // parsing permisif lalu men-serialize ulang, sehingga entri rusak diam-diam hilang
        // dan prefiks valid tetap dieksekusi. Batas struktural harus menolaknya lebih dulu.
        val truncatedPlayback = """[{"stepId":"open","action":"openApp","target":"Musicolet","dependencies":[]},null]"""
        val invalid = PlannerEntity(
            taskId = "truncated-playback",
            userGoal = "Putar lagu Bunga",
            status = PlannerStatus.PLANNED,
            stepsJson = truncatedPlayback
        )

        val result = planner.executePlan(invalid, context)

        assertEquals(PlannerStatus.FAILED, result.status)
        assertEquals(0, result.totalSteps)
        assertTrue("Tidak ada aksi yang boleh dieksekusi; dispatched=$dispatched", dispatched.isEmpty())
        val saved = dao.getTask(invalid.taskId)!!
        assertEquals(PlannerStatus.FAILED, saved.status)
        assertEquals(
            "stepsJson asli harus dipertahankan byte-for-byte (entri rusak tidak dipangkas)",
            truncatedPlayback, saved.stepsJson
        )
    }

    @Test
    fun structurallyValidButUnhealableGraphFailsClosedBeforeAnyDispatch() = runBlocking {
        val dao = FakePlannerDao()
        val planner = MultiStepPlanner(dao)
        val dispatched = mutableListOf<String>()
        planner.actionDispatchOverride = { _, _, _, _, _, stepId, _, _ ->
            dispatched.add(stepId)
            com.example.asu.core.ActionResult(com.example.asu.core.ActionStatus.SUCCEEDED, "ok")
        }
        // Dependensi hantu pada langkah NON-verifikasi: tidak dapat disanitasi oleh
        // penyembuhan verifikasi, sehingga gerbang graf SETELAH penyembuhan menolaknya.
        val unhealable = PlannerEntity.serializeSteps(
            listOf(
                PlanStep("s1", "Buka app", "openApp", "app"),
                PlanStep("s2", "Ketik", "typeText", "halo", dependencies = listOf("ghost"))
            )
        )
        val invalid = task("unhealable-graph", unhealable)

        val result = planner.executePlan(invalid, context)

        assertEquals(PlannerStatus.FAILED, result.status)
        assertTrue("Tidak ada aksi yang boleh dieksekusi; dispatched=$dispatched", dispatched.isEmpty())
        assertEquals(
            "stepsJson asli harus dipertahankan byte-for-byte",
            unhealable, dao.getTask(invalid.taskId)?.stepsJson
        )
    }
}
