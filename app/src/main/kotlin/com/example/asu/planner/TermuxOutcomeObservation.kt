package com.example.asu.planner

import android.content.Context
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.core.TermuxProbeSnapshot
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.DeveloperWorkspacePolicy
import com.example.asu.executor.ToolRegistry
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * Builds and runs an independent, read-only probe of the actual Termux target.
 *
 * The action's stdout/stderr is never used as proof: a wrapper that prints
 * "deleted" without deleting anything would otherwise be accepted. Only a
 * separate observation of the target path/repository state can prove the outcome.
 */
internal object TermuxOutcomeObservationPolicy {
    enum class Kind { DELETE_FILE, WRITE_FILE, GIT_COMMIT }

    data class Plan(
        val kind: Kind,
        val targetIdentity: String,
        val probeCommand: String,
        val expectedHash: String = "",
        val absenceGuardCommands: List<String> = emptyList()
    )

    private val SHELL_META = Regex("""[;&|$`<>(){}\[\]\\"'\n\r]""")
    private val TARGET_PATH = Regex("""^[A-Za-z0-9_@%+=:,./~ -]+$""")
    private val ALLOWED_ROOTS = listOf(
        "~/", "/storage/", "/sdcard/", "/data/data/com.termux/files/home/"
    )
    private val SENSITIVE = listOf(
        ".ssh", "id_rsa", "id_ed25519", "id_ecdsa", ".gnupg", ".netrc", ".git-credentials",
        ".aws", ".bash_history", ".zsh_history", "shadow", "shared_prefs", "keystore",
        "com.example.asu", ".kube"
    )

    fun planFor(goal: String, step: PlanStep): Plan? {
        if (GoalCoveragePolicy.RequiredOutcome.COMMIT !in GoalCoveragePolicy.requiredOutcomes(goal)) return null
        val plan = when (step.action) {
            ToolRegistry.WRITE_FILE -> writePlan(step)
            ToolRegistry.RUN_TERMUX -> termuxPlan(step)
            ToolRegistry.RUN_TERMUX_SCRIPT -> scriptPlan(step)
            ToolRegistry.GIT -> gitPlan(step)
            else -> null
        } ?: return null
        // Explicit paths in the user mandate override any model-supplied labels.
        val targets = Regex("""(?:~/|/storage/|/sdcard/|/data/data/com[.]termux/files/home/)[^\s,;"'“”]+""")
            .findAll(goal).map { it.value.trimEnd('.','!','?') }.toSet()
        if (targets.isNotEmpty() && targets != setOf(plan.targetIdentity)) return null
        return plan
    }

    fun isAllowedProbeCommand(command: String, plan: Plan): Boolean = when (plan.kind) {
        Kind.DELETE_FILE -> command == "test -e ${plan.targetIdentity}"
        Kind.WRITE_FILE -> command == "sha256sum ${plan.targetIdentity}"
        Kind.GIT_COMMIT -> command == "git -C ${plan.targetIdentity} rev-parse HEAD"
    }

    /** Absence is only accepted when the parent directory is positively accessible. */
    fun isAllowedAbsenceGuardCommand(command: String, plan: Plan): Boolean =
        plan.kind == Kind.DELETE_FILE && command in plan.absenceGuardCommands

    private fun writePlan(step: PlanStep): Plan? {
        val path = validateTargetPath(step.target) ?: return null
        if (path.contains(' ')) return null
        return Plan(
            kind = Kind.WRITE_FILE,
            targetIdentity = path,
            probeCommand = "sha256sum $path",
            expectedHash = sha256(step.details)
        )
    }

    private fun termuxPlan(step: PlanStep): Plan? {
        deletePath(step.target)?.let { path ->
            val parent = parentPath(path) ?: return null
            return Plan(
                kind = Kind.DELETE_FILE,
                targetIdentity = path,
                probeCommand = "test -e $path",
                // -d rejects a non-directory parent; -x proves the directory is searchable,
                // so a failed target probe is not hiding a permission error.
                absenceGuardCommands = listOf("test -d $parent", "test -x $parent")
            )
        }
        gitCommitWorkspace(step.target)?.let { workspace ->
            return Plan(Kind.GIT_COMMIT, workspace, "git -C $workspace rev-parse HEAD")
        }
        return null
    }

    private fun scriptPlan(step: PlanStep): Plan? {
        val lines = step.target.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
        if (lines.size != 1) return null
        return termuxPlan(step.copy(target = lines.single()))
    }

    private fun gitPlan(step: PlanStep): Plan? {
        val command = step.details.trim().removePrefix("confirm:").trim()
        if (!command.startsWith("commit ", ignoreCase = true)) return null
        val workspace = validateWorkspace(step.target) ?: return null
        if (workspace.contains(' ')) return null
        return Plan(Kind.GIT_COMMIT, workspace, "git -C $workspace rev-parse HEAD")
    }

    private fun deletePath(command: String): String? {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || SHELL_META.containsMatchIn(trimmed)) return null
        val tokens = trimmed.split(Regex("\\s+"))
        if (tokens.firstOrNull() !in setOf("rm", "unlink", "rmdir")) return null
        val paths = tokens.drop(1).filter { it != "--" && !it.startsWith("-") }
        if (paths.size != 1) return null
        return validateTargetPath(paths.single())?.takeIf { !it.contains(' ') }
    }

    private fun gitCommitWorkspace(command: String): String? {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || SHELL_META.containsMatchIn(trimmed)) return null
        val tokens = trimmed.split(Regex("\\s+"))
        if (tokens.size < 4 || tokens[0] != "git" || tokens[1] != "-C" || tokens[3] != "commit") return null
        return validateWorkspace(tokens[2])?.takeIf { !it.contains(' ') }
    }

    private fun validateWorkspace(raw: String): String? =
        DeveloperWorkspacePolicy.validateWorkspacePath(raw).takeIf { it.valid }?.normalizedPath

    private fun parentPath(path: String): String? {
        val trimmed = path.trimEnd('/')
        if (trimmed.isEmpty() || trimmed == "~") return null
        val parent = trimmed.substringBeforeLast('/', missingDelimiterValue = "")
        if (parent.isEmpty()) return null
        if (parent != "~" && validateTargetPath(parent) == null) return null
        return parent
    }

    private fun validateTargetPath(raw: String): String? {
        val path = raw.trim()
        if (path.isEmpty() || path.length > 300 || path == "~") return null
        if (!TARGET_PATH.matches(path)) return null
        if (ALLOWED_ROOTS.none { path.startsWith(it) }) return null
        if (path.split('/').any { it == ".." }) return null
        val lower = path.lowercase(Locale.ROOT)
        if (SENSITIVE.any { lower.contains(it) }) return null
        return path
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

internal fun interface TermuxProbeRunner {
    suspend fun run(
        context: Context,
        command: String,
        taskId: String,
        probeStepId: String
    ): ActionResult?
}

internal class TermuxOutcomeObserver(
    private val runner: TermuxProbeRunner
) {
    suspend fun capture(
        context: Context,
        plan: TermuxOutcomeObservationPolicy.Plan,
        taskId: String,
        stepId: String,
        phase: String
    ): TermuxProbeSnapshot? {
        val result = runProbe(context, plan, plan.probeCommand, taskId, stepId, phase) ?: return null
        if (result.status != ActionStatus.SUCCEEDED && result.status != ActionStatus.FAILED) return null
        val exit = result.exitCode ?: return null
        val observedAt = System.currentTimeMillis()
        return when (plan.kind) {
            TermuxOutcomeObservationPolicy.Kind.DELETE_FILE -> {
                // `test` is silent. Any output means the probe is not the expected
                // POSIX predicate and must not be interpreted as absence.
                if (result.stdout.isNotBlank() || result.stderr.isNotBlank()) return null
                when {
                    exit == 0 && result.status == ActionStatus.SUCCEEDED -> TermuxProbeSnapshot(
                        exists = true,
                        value = plan.targetIdentity,
                        exitCode = 0,
                        observedAt = observedAt
                    )
                    exit == 1 && result.status == ActionStatus.FAILED -> {
                        if (plan.absenceGuardCommands.isEmpty()) return null
                        for ((index, guardCommand) in plan.absenceGuardCommands.withIndex()) {
                            val guard = runProbe(
                                context, plan, guardCommand, taskId, stepId, "$phase:guard$index"
                            ) ?: return null
                            if (guard.status != ActionStatus.SUCCEEDED ||
                                guard.exitCode != 0 ||
                                guard.stdout.isNotBlank() ||
                                guard.stderr.isNotBlank()
                            ) return null
                        }
                        TermuxProbeSnapshot(exists = false, value = "", exitCode = 1, observedAt = observedAt)
                    }
                    else -> null
                }
            }
            TermuxOutcomeObservationPolicy.Kind.WRITE_FILE -> {
                // An unreadable file isn't known to be absent. Demand a single exact target receipt.
                if (exit != 0 || !result.isSuccess || result.stderr.isNotBlank()) return null
                val target = plan.targetIdentity.let {
                    if (it.startsWith("~/")) com.example.asu.executor.ReadPathPolicy.TERMUX_HOME + it.drop(1) else it
                }
                val line = result.stdout.removeSuffix("\n").removeSuffix("\r")
                val hash = line.take(64)
                if (!hash.matches(Regex("[a-fA-F0-9]{64}")) || line != "$hash  $target") return null
                TermuxProbeSnapshot(true, hash.lowercase(Locale.ROOT), exit, observedAt)
            }
            TermuxOutcomeObservationPolicy.Kind.GIT_COMMIT -> {
                val head = result.stdout.removeSuffix("\n").removeSuffix("\r")
                if (!result.isSuccess || exit != 0 || result.stderr.isNotBlank() ||
                    !head.matches(Regex("[0-9a-fA-F]{40}|[0-9a-fA-F]{64}"))) return null
                TermuxProbeSnapshot(true, head.lowercase(Locale.ROOT), exit, observedAt)
            }
        }
    }

    private suspend fun runProbe(
        context: Context,
        plan: TermuxOutcomeObservationPolicy.Plan,
        command: String,
        taskId: String,
        stepId: String,
        phase: String
    ): ActionResult? {
        val allowed = TermuxOutcomeObservationPolicy.isAllowedProbeCommand(command, plan) ||
            TermuxOutcomeObservationPolicy.isAllowedAbsenceGuardCommand(command, plan)
        if (!allowed) return null
        return runner.run(context, command, taskId, "${stepId}:probe:$phase")
    }
}

/** Encodes pre-action probe state without adding a Room column (it lives in steps_json). */
internal object TermuxProbeSnapshotJson {
    fun encode(snapshot: TermuxProbeSnapshot?): String {
        if (snapshot == null) return ""
        return JSONObject().apply {
            put("exists", snapshot.exists ?: JSONObject.NULL)
            put("value", snapshot.value)
            put("exitCode", snapshot.exitCode)
            put("observedAt", snapshot.observedAt)
        }.toString()
    }

    fun decode(raw: String): TermuxProbeSnapshot? {
        if (raw.isBlank()) return null
        return try {
            val json = JSONObject(raw)
            TermuxProbeSnapshot(
                exists = if (json.isNull("exists")) null else json.optBoolean("exists"),
                value = json.optString("value", ""),
                exitCode = json.optInt("exitCode", -1),
                observedAt = json.optLong("observedAt", 0L)
            )
        } catch (error: Exception) {
            Log.w("aSuTermuxObserve", "TERMUX_PROBE_JSON_DECODE_FAILED (${error.javaClass.simpleName})")
            null
        }
    }
}
