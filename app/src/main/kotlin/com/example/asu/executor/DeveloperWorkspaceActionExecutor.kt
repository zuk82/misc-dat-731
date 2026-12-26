package com.example.asu.executor

import android.content.Context
import com.example.asu.core.AsuMode
import com.example.asu.monitor.InteractionSession
import com.example.asu.monitor.ModeGate
import com.example.asu.core.ModeGateDecision

/**
 * Adapter khusus alat developer. ActionExecutor tetap menjadi gerbang Termux/policy;
 * kelas ini hanya memvalidasi input workspace dan membentuk hasil aksi asinkron.
 */
class DeveloperWorkspaceActionExecutor(
    private val modeProvider: (Context) -> AsuMode,
    private val sessionProvider: (Context) -> InteractionSession = { InteractionSession(it) },
    private val oneShotExecutionProvider: (Context) -> Boolean = { false },
    private val dispatchScript: (
        Context,
        String,
        String,
        String,
        String,
        ((ActionResult) -> Unit)?
    ) -> ActionResult
) {
    private fun modeReady(context: Context, action: String, target: String): ActionResult? {
        val mode = try { modeProvider(context) } catch (_: Exception) { AsuMode.OFF }
        val oneShotAllowed = try {
            oneShotExecutionProvider(context) && ModeGate.isScreenInteractive(context)
        } catch (_: Exception) { false }
        if (oneShotAllowed) return null
        val session = try { sessionProvider(context) } catch (_: Exception) { null }
        val decision = ModeGate.authorize(mode, ModeGate.forTool(action), session, ModeGate.isScreenInteractive(context))
        if (decision == ModeGateDecision.ALLOW) return null
        val status = if (decision == ModeGateDecision.SESSION_REQUIRED ||
            decision == ModeGateDecision.SCREEN_REQUIRED) ActionStatus.NEED_APPROVAL
            else ActionStatus.REJECTED
        return ActionResult(status, ModeGate.message(decision), action = action, target = target)
    }

    private fun dispatch(
        action: String,
        target: String,
        built: DeveloperWorkspaceScripts.BuiltScript,
        context: Context,
        taskId: String,
        stepId: String,
        onAsyncResult: ((ActionResult) -> Unit)?
    ): ActionResult {
        val result = dispatchScript(context, built.script, built.description, taskId, stepId) { completed ->
            onAsyncResult?.invoke(completed.copy(action = action, target = target))
        }
        return result.copy(action = action, target = target, message = built.description + ": " + result.message)
    }

    fun executeWrite(
        path: String,
        content: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        modeReady(context, ToolRegistry.WRITE_FILE, path)?.let { return it }
        val built = DeveloperWorkspaceScripts.writeFile(path, content)
            ?: return ActionResult(
                ActionStatus.REJECTED,
                "Penulisan ditolak: path harus berada di workspace yang diizinkan, tanpa file sensitif/symlink, dan isi maksimal 12 KB.",
                action = ToolRegistry.WRITE_FILE,
                target = path
            )
        return dispatch(ToolRegistry.WRITE_FILE, path, built, context, taskId, stepId, onAsyncResult)
    }

    fun executeAppend(
        path: String,
        content: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        modeReady(context, ToolRegistry.APPEND_FILE, path)?.let { return it }
        val built = DeveloperWorkspaceScripts.appendFile(path, content)
            ?: return ActionResult(
                ActionStatus.REJECTED,
                "Penambahan ditolak: path harus di workspace yang diizinkan, tanpa file sensitif/symlink; isi tidak kosong dan maksimal 12 KB per langkah.",
                action = ToolRegistry.APPEND_FILE,
                target = path
            )
        return dispatch(ToolRegistry.APPEND_FILE, path, built, context, taskId, stepId, onAsyncResult)
    }

    fun executeGit(
        workspace: String,
        rawCommand: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        modeReady(context, ToolRegistry.GIT, workspace)?.let { return it }
        val command = rawCommand.trim()
        val confirmed = command.startsWith("confirm:", ignoreCase = true)
        val parsed = DeveloperWorkspacePolicy.parseGitRequest(
            if (confirmed) command.substringAfter(":").trim() else command
        ) ?: return ActionResult(
            ActionStatus.REJECTED,
            "Perintah Git tidak diizinkan. Gunakan status, diff, log, branch, add <path>, commit <pesan>, fetch, pull, atau push.",
            action = ToolRegistry.GIT,
            target = workspace
        )
        if (parsed.mutatesRepository && !confirmed) {
            return ActionResult(
                ActionStatus.NEED_APPROVAL,
                "Perintah Git mengubah repository. Ulangi hanya jika pengguna secara eksplisit meminta tindakan ini, dengan details diawali 'confirm: '.",
                action = ToolRegistry.GIT,
                target = workspace
            )
        }
        val built = DeveloperWorkspaceScripts.git(workspace, parsed)
            ?: return ActionResult(ActionStatus.REJECTED, "Root workspace tidak valid.", action = ToolRegistry.GIT, target = workspace)
        return dispatch(ToolRegistry.GIT, workspace, built, context, taskId, stepId, onAsyncResult)
    }

    fun executeTests(
        workspace: String,
        rawCommand: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        modeReady(context, ToolRegistry.RUN_TESTS, workspace)?.let { return it }
        val confirmed = rawCommand.trim().startsWith("confirm:", ignoreCase = true)
        if (!confirmed) {
            return ActionResult(
                ActionStatus.NEED_APPROVAL,
                "Menjalankan test berarti mengeksekusi kode proyek. Jika pengguna memang meminta tes dijalankan, details harus diawali 'confirm: '.",
                action = ToolRegistry.RUN_TESTS,
                target = workspace
            )
        }
        val testCommand = rawCommand.trim().substringAfter(":").trim()
        val built = DeveloperWorkspaceScripts.tests(workspace, testCommand)
            ?: return ActionResult(
                ActionStatus.REJECTED,
                "Runner tes tidak terdaftar atau root workspace tidak valid.",
                action = ToolRegistry.RUN_TESTS,
                target = workspace
            )
        return dispatch(ToolRegistry.RUN_TESTS, workspace, built, context, taskId, stepId, onAsyncResult)
    }
}
