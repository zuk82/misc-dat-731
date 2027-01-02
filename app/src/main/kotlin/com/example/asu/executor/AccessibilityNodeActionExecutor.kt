package com.example.asu.executor

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Bundle
import com.example.asu.core.DiagnosticLog as Log
import android.view.accessibility.AccessibilityNodeInfo
import com.example.asu.accessibility.ASuAccessibilityService
import java.util.Locale

/**
 * Handles semantic Accessibility-node actions (click/type/scroll/back).
 * Global ModeGate, execution lock, and policy checks remain centralized in
 * ActionExecutor and are injected so all actions share the same protections.
 */
internal class AccessibilityNodeActionExecutor(
    private val runGuarded: (String, (ASuAccessibilityService) -> ActionResult) -> ActionResult?,
    private val policyCheck: (
        String, String, String?, Context, String, String, String, String
    ) -> ActionResult?
) {
    private fun runGuardedActionResult(
        action: String,
        block: (ASuAccessibilityService) -> ActionResult
    ): ActionResult? = runGuarded(action, block)

    private fun verifyPolicy(
        action: String,
        target: String,
        packageName: String?,
        context: Context,
        details: String,
        taskId: String,
        stepId: String,
        riskContext: String = ""
    ): ActionResult? = policyCheck(action, target, packageName, context, details, taskId, stepId, riskContext)

    fun executeClickText(text: String, details: String = "", taskId: String = "", stepId: String = "", riskContext: String = ""): ActionResult {
        if (text.isBlank()) {
            return ActionResult(ActionStatus.FAILED, "Teks klik tidak boleh kosong.", action = "clickText", target = text)
        }
        return runGuardedActionResult(ToolRegistry.CLICK_TEXT) { service ->
            var lastPackage: String? = null
            var foundButNotClickable = false
            val ticket = com.example.asu.ExecutionControl.ticket(service)
            var checkedPackage: String? = null

            for (attempt in 1..CLICK_MAX_ATTEMPTS) {
                val root = try { service.rootInActiveWindow } catch (e: Exception) {
                    Log.e(TAG, "Gagal mendapatkan rootInActiveWindow", e)
                    null
                }
                if (root != null) {
                    val packageName = try { root.packageName?.toString() } catch (_: Exception) { null }
                    lastPackage = packageName
                    if (checkedPackage != null && checkedPackage != packageName)
                        return@runGuardedActionResult ActionResult(ActionStatus.REJECTED, "Aplikasi aktif berubah. Klik dibatalkan.")
                    if (checkedPackage == null) {
                        checkedPackage = packageName
                        val context = service.applicationContext ?: service
                        val policyViolation = verifyPolicy("clickText", text, packageName, context, details, taskId, stepId, riskContext)
                        if (policyViolation != null) {
                            return@runGuardedActionResult policyViolation.copy(action = "clickText", target = text)
                        }
                    }

                    val candidates = findClickCandidates(root, text)
                    if (candidates.isNotEmpty()) foundButNotClickable = true
                    for (candidate in candidates) {
                        if (!com.example.asu.ExecutionControl.valid(service, ticket) ||
                            service.rootInActiveWindow?.packageName?.toString() != checkedPackage)
                            return@runGuardedActionResult ActionResult(ActionStatus.REJECTED, "Akses atau aplikasi berubah. Klik dibatalkan.")
                        if (AccessibilityNodeActions.performClickOnNodeOrParent(candidate)) {
                            return@runGuardedActionResult ActionResult(
                                ActionStatus.SUCCEEDED, "Aksi berhasil: clickText ($text)",
                                action = "clickText", target = text, packageName = packageName
                            )
                        }
                    }
                }
                
                if (attempt < CLICK_MAX_ATTEMPTS) {
                    // PERBAIKAN POIN 1: Gunakan delay coroutine, bukan Thread.sleep
                    kotlinx.coroutines.runBlocking { 
                        kotlinx.coroutines.delay(CLICK_RETRY_DELAY_MS) 
                    }
                }
            }

            val reason = if (foundButNotClickable) {
                "Gagal mengetuk elemen teks \"$text\"."
            } else {
                "Teks \"$text\" tidak ditemukan pada layar aktif setelah menunggu."
            }
            ActionResult(ActionStatus.FAILED, reason, action = "clickText", target = text, packageName = lastPackage)
        } ?: ActionResult(ActionStatus.FAILED, "Service aksesibilitas tidak aktif atau mode bukan ON.", action = "clickText", target = text)
    }



    /**
     * Mencari semua elemen yang cocok lalu mengurutkannya: teks persis lebih utama,
     * kolom isian (EditText) paling akhir, elemen terlihat dan bisa diketuk lebih utama.
     */
    private fun findClickCandidates(root: AccessibilityNodeInfo, targetText: String): List<AccessibilityNodeInfo> {
        val target = AccessibilityTextMatcher.normalize(targetText)
        if (target.isEmpty()) return emptyList()

        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visitedCount = 0
        val scored = mutableListOf<Pair<Int, AccessibilityNodeInfo>>()

        while (queue.isNotEmpty() && visitedCount < MAX_TRAVERSAL_NODES) {
            val (current, depth) = queue.removeFirst()
            visitedCount++

            val nodeText = try { current.text?.toString() } catch (_: Exception) { null }
            val contentDesc = try { current.contentDescription?.toString() } catch (_: Exception) { null }

            val visible = try { current.isVisibleToUser } catch (_: Exception) { false }
            val enabled = try { current.isEnabled } catch (_: Exception) { false }
            val editable = try { current.isEditable } catch (_: Exception) { false }
            val className = try { current.className?.toString() ?: "" } catch (_: Exception) { "" }
            val resourceId = try { current.viewIdResourceName } catch (_: Exception) { null }
            val score = AccessibilityClickPolicy.score(
                AccessibilityClickCandidate(
                    text = nodeText,
                    contentDescription = contentDesc,
                    editable = editable,
                    className = className,
                    visible = visible,
                    enabled = enabled,
                    clickable = hasClickableSelfOrAncestor(current),
                    resourceId = resourceId
                ),
                target
            )
            if (score != null) scored.add(score to current)

            if (depth < MAX_TRAVERSAL_DEPTH) {
                val childCount = try { current.childCount } catch (_: Exception) { 0 }
                for (i in 0 until childCount) {
                    if (visitedCount + queue.size >= MAX_TRAVERSAL_NODES) break
                    val child = try { current.getChild(i) } catch (_: Exception) { null } ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }
        return scored.sortedByDescending { it.first }.take(6).map { it.second }
    }

    private fun hasClickableSelfOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var steps = 0
        while (current != null && steps < 6) {
            val visible = try { current.isVisibleToUser } catch (_: Exception) { false }
            val enabled = try { current.isEnabled } catch (_: Exception) { false }
            val clickable = try { current.isClickable } catch (_: Exception) { false }
            if (visible && enabled && clickable) return true
            current = try { current.parent } catch (_: Exception) { null }
            steps++
        }
        return false
    }

    fun executeTypeText(text: String, details: String = "", taskId: String = "", stepId: String = ""): ActionResult {
        return runGuardedActionResult(ToolRegistry.TYPE_TEXT) { service ->
            val root = try { service.rootInActiveWindow } catch (e: Exception) {
                Log.e(TAG, "Gagal mendapatkan rootInActiveWindow", e)
                null
            } ?: return@runGuardedActionResult ActionResult(ActionStatus.FAILED, "Gagal mengakses jendela layar aktif.", action = "typeText", target = text)

            val packageName = try { root.packageName?.toString() } catch (_: Exception) { null }
            val context = service.applicationContext ?: service
            val policyViolation = verifyPolicy("typeText", text, packageName, context, details, taskId, stepId)
            if (policyViolation != null) {
                return@runGuardedActionResult policyViolation.copy(action = "typeText", target = text)
            }

            var target: AccessibilityNodeInfo? = try {
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            } catch (_: Exception) {
                null
            }

            if (target == null) {
                target = AccessibilityNodeActions.findEditableNodeBounded(root, MAX_TRAVERSAL_NODES, MAX_TRAVERSAL_DEPTH)
            }

            if (target == null) {
                Log.w(TAG, "Tidak ditemukan kolom input yang fokus atau editable.")
                return@runGuardedActionResult ActionResult(ActionStatus.FAILED, "Tidak ditemukan kolom input yang fokus atau editable.", action = "typeText", target = text, packageName = packageName)
            }

            try {
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                val typed = com.example.asu.ExecutionControl.allowed(context) && target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
                if (typed) {
                    ActionResult(ActionStatus.SUCCEEDED, "Aksi berhasil: typeText", action = "typeText", target = text, packageName = packageName)
                } else {
                    ActionResult(ActionStatus.FAILED, "Gagal mengetik teks ke kolom input.", action = "typeText", target = text, packageName = packageName)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gagal mengetik teks via ACTION_SET_TEXT", e)
                ActionResult(ActionStatus.FAILED, "Error saat mengetik teks: ${e.message}", action = "typeText", target = text, packageName = packageName)
            }
        } ?: ActionResult(ActionStatus.FAILED, "Service aksesibilitas tidak aktif atau mode bukan ON.", action = "typeText", target = text)
    }

    fun executeScroll(direction: String, details: String = "", taskId: String = "", stepId: String = ""): ActionResult {
        return runGuardedActionResult(ToolRegistry.SCROLL) { service ->
            val root = try { service.rootInActiveWindow } catch (e: Exception) {
                Log.e(TAG, "Gagal mendapatkan rootInActiveWindow", e)
                null
            } ?: return@runGuardedActionResult ActionResult(ActionStatus.FAILED, "Gagal mengakses jendela layar aktif.", action = "scroll", target = direction)

            val packageName = try { root.packageName?.toString() } catch (_: Exception) { null }
            val context = service.applicationContext ?: service
            val policyViolation = verifyPolicy("scroll", direction, packageName, context, details, taskId, stepId)
            if (policyViolation != null) {
                return@runGuardedActionResult policyViolation.copy(action = "scroll", target = direction)
            }

            val scrollableNode = AccessibilityNodeActions.findScrollableNodeBounded(root, MAX_TRAVERSAL_NODES, MAX_TRAVERSAL_DEPTH) ?: run {
                Log.w(TAG, "Tidak ada container scrollable ditemukan di layar.")
                return@runGuardedActionResult ActionResult(ActionStatus.FAILED, "Tidak ada container scrollable ditemukan di layar.", action = "scroll", target = direction, packageName = packageName)
            }

            try {
                val isForward = when (direction.trim().lowercase(Locale.ROOT)) {
                    "down", "bawah", "forward", "next" -> true
                    "up", "atas", "backward", "back", "prev" -> false
                    else -> true
                }
                val action = if (isForward) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                val scrolled = com.example.asu.ExecutionControl.allowed(context) && scrollableNode.performAction(action)
                if (scrolled) {
                    ActionResult(ActionStatus.SUCCEEDED, "Aksi berhasil: scroll ($direction)", action = "scroll", target = direction, packageName = packageName)
                } else {
                    ActionResult(ActionStatus.FAILED, "Gagal menggulir layar.", action = "scroll", target = direction, packageName = packageName)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gagal melakukan aksi scroll", e)
                ActionResult(ActionStatus.FAILED, "Error saat scroll: ${e.message}", action = "scroll", target = direction, packageName = packageName)
            }
        } ?: ActionResult(ActionStatus.FAILED, "Service aksesibilitas tidak aktif atau mode bukan ON.", action = "scroll", target = direction)
    }

    fun executeGlobalBack(taskId: String = "", stepId: String = ""): ActionResult {
        return runGuardedActionResult(ToolRegistry.GLOBAL_BACK) { service ->
            val root = try { service.rootInActiveWindow } catch (e: Exception) { null }
            val packageName = try { root?.packageName?.toString() } catch (_: Exception) { null }
            val context = service.applicationContext ?: service
            val policyViolation = verifyPolicy("globalBack", "", packageName, context, "", taskId, stepId)
            if (policyViolation != null) {
                return@runGuardedActionResult policyViolation.copy(action = "globalBack")
            }
            try {
                val success = com.example.asu.ExecutionControl.allowed(context) && service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                if (success) {
                    ActionResult(ActionStatus.SUCCEEDED, "Aksi berhasil: globalBack", action = "globalBack", packageName = packageName)
                } else {
                    ActionResult(ActionStatus.FAILED, "Gagal melakukan aksi back sistem.", action = "globalBack", packageName = packageName)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gagal melakukan aksi GLOBAL_ACTION_BACK", e)
                ActionResult(ActionStatus.FAILED, "Error saat back sistem: ${e.message}", action = "globalBack", packageName = packageName)
            }
        } ?: ActionResult(ActionStatus.FAILED, "Service aksesibilitas tidak aktif atau mode bukan ON.", action = "globalBack")
    }



    companion object {
        private const val TAG = "AccessibilityNodeExecutor"
        private const val MAX_TRAVERSAL_NODES = 1500
        private const val MAX_TRAVERSAL_DEPTH = 32
        private const val CLICK_MAX_ATTEMPTS = 10
        private const val CLICK_RETRY_DELAY_MS = 700L
    }
}
