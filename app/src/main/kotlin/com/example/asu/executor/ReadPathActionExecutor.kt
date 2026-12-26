package com.example.asu.executor

import android.content.Context

/**
 * Owns the read-only file and directory action adapter.
 *
 * Path validation and command construction remain centralized in ReadPathPolicy;
 * actual execution is delegated to the existing Termux action path, preserving
 * its ModeGate, approval, global lock, timeout, and asynchronous result handling.
 */
internal class ReadPathActionExecutor(
    private val modeGateResult: (Context, String, String) -> ActionResult?,
    private val dispatchTermux: (
        Context,
        String,
        String,
        String,
        String,
        ((ActionResult) -> Unit)?
    ) -> ActionResult
) {
    fun executeReadPath(
        action: String,
        path: String,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        modeGateResult(context, action, path)?.let { return it }
        val check = ReadPathPolicy.validate(path)
        if (!check.valid) {
            return ActionResult(
                ActionStatus.REJECTED,
                "Ditolak: ${check.reason}",
                action = action,
                target = path
            )
        }
        val command = if (action == ToolRegistry.READ_FILE) {
            val page = ReadPathPolicy.parsePage(details)
                ?: return ActionResult(
                    ActionStatus.REJECTED,
                    "Ditolak: details harus 'page=N' dengan N 1-${ReadPathPolicy.MAX_PAGES} (1 halaman = 32 KB).",
                    action = action,
                    target = path
                )
            ReadPathPolicy.buildReadCommand(check.path, page)
        } else {
            "ls -laR ${ReadPathPolicy.encodeSpaces(ReadPathPolicy.expandHome(check.path))}"
        }
        return dispatchTermux(context, command, "", taskId, stepId, onAsyncResult)
    }
}
