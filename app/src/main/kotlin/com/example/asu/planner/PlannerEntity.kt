package com.example.asu.planner

import com.example.asu.core.TaskLifecycleStatus
import com.example.asu.core.TaskStatusSnapshot
import androidx.room.ColumnInfo
import androidx.room.Entity
import com.example.asu.core.DiagnosticLog as Log
import androidx.room.PrimaryKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Status tugas planner menyeluruh dan status individual setiap langkah.
 */
object PlannerStatus {
    const val PLANNED = TaskLifecycleStatus.PLANNED
    const val READY = TaskLifecycleStatus.READY
    const val RUNNING = TaskLifecycleStatus.RUNNING
    const val WAITING_APPROVAL = TaskLifecycleStatus.WAITING_APPROVAL
    const val WAITING_RESULT = TaskLifecycleStatus.WAITING_RESULT
    const val SUCCEEDED = TaskLifecycleStatus.SUCCEEDED
    const val FAILED = TaskLifecycleStatus.FAILED
    const val BLOCKED = TaskLifecycleStatus.BLOCKED
    const val CANCELLED = TaskLifecycleStatus.CANCELLED
    const val RESULT_UNKNOWN = TaskLifecycleStatus.RESULT_UNKNOWN

    fun isTerminal(status: String): Boolean = TaskLifecycleStatus.isTerminal(status)
}

/**
 * Model satu langkah dalam rencana bertahap.
 */
data class PlanStep(
    val stepId: String,
    var description: String,
    val action: String,
    var target: String,
    val details: String = "",
    val dependencies: List<String> = emptyList(),
    var status: String = PlannerStatus.PLANNED,
    var result: String = "",
    var retryCount: Int = 0,
    val maxRetries: Int = if (action == "openApp") 1 else 0,
    /** Teks yang wajib terlihat setelah aksi UI selesai; kosong berarti tidak perlu verifikasi UI. */
    val verifyText: String = "",
    /** Package target verifikasi. Kosong berarti gunakan package hasil aksi/current screen. */
    val verifyPackage: String = "",
    /** true hanya bila seluruh isi node harus sama persis dengan verifyText. */
    val verifyExact: Boolean = false,
    /** Batas waktu verifikasi UI; dibatasi 1–30 detik. */
    val verifyTimeoutMs: Long = 3_000L,
    /**
     * (F1) Pengikatan bukti pemutaran ke generasi rencana + identitas anchor. Hanya
     * diisi pada langkah verifikasi musik ketika buktinya benar-benar dicatat; bukti
     * legacy/kosong atau yang tidak cocok dengan rencana aktif ditolak (gagal-tertutup).
     * Disimpan di dalam `steps_json`, jadi tidak memerlukan migrasi Room.
     */
    var evidenceBinding: String = "",
    /**
     * Structured outcome evidence for goals whose value is an outcome, not an action.
     * JSON: taskId, stepId, outcomes, target, source, observedAt, actionAt,
     * actionFingerprint, valid, reason, detail. Empty means no validated outcome.
     */
    var outcomeEvidence: String = "",
    /** JSON snapshot of the independent pre-action probe; lives in steps_json (no Room migration). */
    var preOutcomeObservation: String = "",
    /**
     * Screen text seen immediately BEFORE this step was dispatched. Recovery may only
     * admit a post-condition that was absent from this baseline: text that was already
     * on screen proves nothing about a transition.
     */
    var preScreenText: String = "",
    // null on older checkpoints means dispatch cannot be ruled out.
    var dispatchStarted: Boolean? = null,
    var stopAfterResult: Boolean = false,
    var dAttestationAttemptId: String = "",
    var dAttestationOperationId: String = "",
    var dAttestationTargetPackage: String = "",
    var dAttestationGrantId: String = "",
    var dAttestationAuthorizationGeneration: Long = 0L,
    var dAttestationProfileId: String = "",
    var dAttestationProfileSessionId: String = "",
    var dAttestationProfileGeneration: Long = 0L,
    /** Scoped cancellation of a pending send. This digest never grants dispatch. */
    var pendingSendScope: String = "",
    var failureSignal: com.example.asu.core.FailureSignal = com.example.asu.core.FailureSignal.UNSPECIFIED
) {
    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("stepId", stepId)
            put("description", description)
            put("action", action)
            put("target", target)
            put("details", details)
            put("dependencies", JSONArray(dependencies))
            put("status", status)
            put("result", result)
            put("retryCount", retryCount)
            put("maxRetries", maxRetries)
            put("verifyText", verifyText)
            put("verifyPackage", verifyPackage)
            put("verifyExact", verifyExact)
            put("verifyTimeoutMs", verifyTimeoutMs)
            put("evidenceBinding", evidenceBinding)
            put("outcomeEvidence", outcomeEvidence)
            put("preOutcomeObservation", preOutcomeObservation)
            put("preScreenText", preScreenText)
            dispatchStarted?.let { put("dispatchStarted", it) }
            if (failureSignal != com.example.asu.core.FailureSignal.UNSPECIFIED) put("failureSignal", failureSignal.name)
            if (pendingSendScope.isNotEmpty()) put("pendingSendScope", pendingSendScope)
            if (stopAfterResult) put("stopAfterResult", true)
            if (dAttestationAttemptId.isNotBlank()) put("dAttestationAttemptId", dAttestationAttemptId)
            if (dAttestationOperationId.isNotBlank()) put("dAttestationOperationId", dAttestationOperationId)
            if (dAttestationTargetPackage.isNotBlank()) put("dAttestationTargetPackage", dAttestationTargetPackage)
            if (dAttestationGrantId.isNotBlank()) put("dAttestationGrantId", dAttestationGrantId)
            if (dAttestationAuthorizationGeneration > 0L) put("dAttestationAuthorizationGeneration", dAttestationAuthorizationGeneration)
            if (dAttestationProfileId.isNotBlank()) put("dAttestationProfileId", dAttestationProfileId)
            if (dAttestationProfileSessionId.isNotBlank()) put("dAttestationProfileSessionId", dAttestationProfileSessionId)
            if (dAttestationProfileGeneration > 0L) put("dAttestationProfileGeneration", dAttestationProfileGeneration)
        }
    }

    companion object {
        fun fromJson(json: JSONObject): PlanStep {
            val depsArray = json.optJSONArray("dependencies")
            val depsList = mutableListOf<String>()
            if (depsArray != null) {
                for (i in 0 until depsArray.length()) {
                    depsList.add(depsArray.getString(i))
                }
            }
            return PlanStep(
                stepId = json.optString("stepId").ifBlank { "step_${java.util.UUID.randomUUID().toString().take(8)}" },
                description = json.optString("description", ""),
                action = json.optString("action", ""),
                target = json.optString("target", ""),
                details = json.optString("details", ""),
                dependencies = depsList,
                status = json.optString("status", PlannerStatus.PLANNED),
                result = json.optString("result", ""),
                retryCount = json.optInt("retryCount", 0),
                maxRetries = json.optInt("maxRetries", if (json.optString("action") == "openApp") 1 else 0).coerceIn(0, 2),
                verifyText = json.optString("verifyText", ""),
                verifyPackage = json.optString("verifyPackage", ""),
                verifyExact = json.optBoolean("verifyExact", false),
                verifyTimeoutMs = json.optLong("verifyTimeoutMs", 3_000L).coerceIn(1_000L, 30_000L),
                evidenceBinding = json.optString("evidenceBinding", ""),
                outcomeEvidence = json.optString("outcomeEvidence", ""),
                preOutcomeObservation = json.optString("preOutcomeObservation", ""),
                preScreenText = json.optString("preScreenText", ""),
                dispatchStarted = json.opt("dispatchStarted") as? Boolean,
                stopAfterResult = json.optBoolean("stopAfterResult"),
                failureSignal = com.example.asu.core.FailureSignal.valueOf(json.optString("failureSignal","UNSPECIFIED")),
                pendingSendScope = json.opt("pendingSendScope") as? String ?: "",
                dAttestationAttemptId = json.optString("dAttestationAttemptId", ""),
                dAttestationOperationId = json.optString("dAttestationOperationId", ""),
                dAttestationTargetPackage = json.optString("dAttestationTargetPackage", ""),
                dAttestationGrantId = json.optString("dAttestationGrantId", ""),
                dAttestationAuthorizationGeneration = json.optLong("dAttestationAuthorizationGeneration", 0L),
                dAttestationProfileId = json.optString("dAttestationProfileId", ""),
                dAttestationProfileSessionId = json.optString("dAttestationProfileSessionId", ""),
                dAttestationProfileGeneration = json.optLong("dAttestationProfileGeneration", 0L)
            )
        }
    }
}

/**
 * Entitas persistensi tugas rencana di Room.
 */
@Entity(tableName = "planner_tasks")
data class PlannerEntity(
    @PrimaryKey
    val taskId: String,
    @ColumnInfo(name = "user_goal")
    val userGoal: String,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "steps_json")
    val stepsJson: String,
    @ColumnInfo(name = "current_step_index")
    val currentStepIndex: Int = 0,
    @ColumnInfo(name = "checkpoint")
    val checkpoint: String = "",
    @ColumnInfo(name = "error_summary")
    val errorSummary: String = "",
    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),
    /** Prioritas antrean: -100 (rendah) sampai 100 (tinggi). */
    @ColumnInfo(name = "priority")
    val priority: Int = 0,
    /** Waktu masuk antrean; lebih lama didahulukan saat prioritas sama. */
    @ColumnInfo(name = "queued_at")
    val queuedAt: Long = createdAt,
    /** Durable autonomous stage-chain metadata used to recover interrupted stage transitions. */
    @ColumnInfo(name = "stage_chain_state")
    val stageChainState: String = ""
) {
    fun parseSteps(): List<PlanStep> {
        val list = mutableListOf<PlanStep>()
        if (stepsJson.isBlank()) return list
        try {
            val array = JSONArray(stepsJson)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(PlanStep.fromJson(obj))
            }
        } catch (e: Exception) { Log.w("aSuPlanner", "PLAN_STEPS_JSON_PARSE_FAILED (${e.javaClass.simpleName})") }
        return list
    }

    /**
     * Structural parser: requires stepsJson to decode FULLY into well-formed steps
     * (1..[PlannerPlanParser.MAX_PLAN_STEPS] entries, each with non-blank stepId/action and
     * string dependencies). It does NOT require the dependency graph to be semantically
     * valid (unique/known ids, acyclic).
     *
     * Use it before any normalization or healing step that re-serializes the plan, so a
     * partially readable payload (truncated tail, malformed entry) is never silently
     * reduced to a valid prefix and persisted. Graph validity is enforced separately by
     * [parseStepsStrict] before dispatch.
     */
    internal fun parseStepsStructural(): List<PlanStep>? {
        if (stepsJson.isBlank()) return null
        return try {
            val array = JSONArray(stepsJson)
            if (array.length() !in 1..PlannerPlanParser.MAX_PLAN_STEPS) return null

            val parsed = ArrayList<PlanStep>(array.length())
            for (i in 0 until array.length()) {
                val json = array.optJSONObject(i) ?: return null
                if (json.optString("stepId").isBlank() || json.optString("action").isBlank()) return null

                if (json.has("dependencies") && json.opt("dependencies") !is JSONArray) return null
                val dependencies = json.optJSONArray("dependencies")
                if (dependencies != null) {
                    for (dependencyIndex in 0 until dependencies.length()) {
                        if (dependencies.opt(dependencyIndex) !is String) return null
                    }
                }
                parsed.add(PlanStep.fromJson(json))
            }
            parsed
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Strict parser used before dispatching persisted plans. Extends
     * [parseStepsStructural] with full dependency-graph validation, so a plan whose ids
     * are blank/duplicated, or whose dependencies are unknown, self-referential, or
     * cyclic, is rejected. Unlike [parseSteps], it rejects empty, truncated, or malformed
     * payloads.
     */
    internal fun parseStepsStrict(): List<PlanStep>? {
        val parsed = parseStepsStructural() ?: return null
        return if (PlannerPlanParser.hasValidStepGraph(parsed)) parsed else null
    }

    companion object {
        fun serializeSteps(steps: List<PlanStep>): String {
            val array = JSONArray()
            steps.forEach { array.put(it.toJson()) }
            return array.toString()
        }
    }
}

fun PlannerEntity.toTaskStatusSnapshot(): TaskStatusSnapshot {
    val steps = parseSteps()
    return TaskStatusSnapshot(
        status = status,
        completedSteps = steps.count { it.status == PlannerStatus.SUCCEEDED },
        totalSteps = steps.size
    )
}
