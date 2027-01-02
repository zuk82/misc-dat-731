package com.example.asu.planner

import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.policy.Redactor
import org.json.JSONObject
import java.util.UUID

/**
 * Parser murni untuk format rencana AI.
 *
 * Memisahkan decoding JSON dan validasi dependency graph dari mesin eksekusi,
 * sehingga perubahan format rencana tidak perlu menyentuh state/queue planner.
 */
internal object PlannerPlanParser {
    private const val TAG = "PlannerPlanParser"
    internal const val MAX_PLAN_STEPS = 50

    fun isPlanJson(response: String): Boolean {
        val clean = response.trim().removePrefix("```json").removeSuffix("```").trim()
        if (!clean.startsWith("{") || !clean.endsWith("}")) return false
        return try {
            val json = JSONObject(clean)
            json.optString("type") == "plan" && json.has("steps")
        } catch (_: Exception) {
            false
        }
    }

    fun parsePlan(jsonString: String): PlannerEntity? {
        val clean = jsonString.trim().removePrefix("```json").removeSuffix("```").trim()
        return try {
            val json = JSONObject(clean)
            val goal = json.optString("goal", "Tugas Multi-Langkah")
            val stepsArray = json.optJSONArray("steps") ?: return null

            val steps = mutableListOf<PlanStep>()
            for (i in 0 until stepsArray.length()) {
                // Only local checkpoints can assert execution or outcome evidence.
                steps.add(PlanStep.fromJson(stepsArray.getJSONObject(i).apply { remove("failureSignal") }).copy(
                    status = PlannerStatus.PLANNED, result = "", retryCount = 0,
                    evidenceBinding = "", outcomeEvidence = "", preOutcomeObservation = "",
                    dispatchStarted = if (stepsArray.getJSONObject(i).optString("action") == "runTermux") false else null, stopAfterResult = false, pendingSendScope = ""
                ))
            }

            if (steps.isEmpty() || steps.size > MAX_PLAN_STEPS) return null
            if (!hasValidStepGraph(steps)) return null
            val orderedSteps = orderStepsByDependencies(steps)

            val taskId = "plan_${UUID.randomUUID().toString().take(8)}"
            PlannerEntity(
                taskId = taskId,
                userGoal = Redactor.redact(goal),
                status = PlannerStatus.PLANNED,
                stepsJson = PlannerEntity.serializeSteps(orderedSteps),
                currentStepIndex = 0,
                checkpoint = "Direncanakan: ${orderedSteps.size} langkah",
                errorSummary = "",
                retryCount = 0,
                priority = json.optInt("priority", 0).coerceIn(-100, 100)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Gagal mengurai JSON plan", e)
            null
        }
    }

    internal fun orderStepsByDependencies(steps: List<PlanStep>): List<PlanStep> {
        val remaining = steps.toMutableList()
        val placed = mutableSetOf<String>()
        val result = mutableListOf<PlanStep>()
        while (remaining.isNotEmpty()) {
            val next = remaining.firstOrNull { step -> step.dependencies.all { it in placed } } ?: break
            remaining.remove(next)
            placed.add(next.stepId)
            result.add(next)
        }
        result.addAll(remaining)
        return result
    }

    internal fun hasValidStepGraph(steps: List<PlanStep>): Boolean {
        val ids = steps.map { it.stepId }
        if (ids.any { it.isBlank() } || ids.toSet().size != ids.size) return false
        if (steps.any { it.action.isBlank() || it.dependencies.size != it.dependencies.toSet().size }) return false

        val idSet = ids.toSet()
        if (steps.any { step -> step.dependencies.any { dep -> dep !in idSet || dep == step.stepId } }) return false

        val byId = steps.associateBy { it.stepId }
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        fun visit(id: String): Boolean {
            if (id in visiting) return false
            if (id in visited) return true
            visiting.add(id)
            val node = byId[id] ?: return false
            for (dependency in node.dependencies) if (!visit(dependency)) return false
            visiting.remove(id)
            visited.add(id)
            return true
        }
        return ids.all { visit(it) }
    }
}
