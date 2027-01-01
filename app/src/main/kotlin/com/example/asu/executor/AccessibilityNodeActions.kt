package com.example.asu.executor

import com.example.asu.core.DiagnosticLog as Log
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

/**
 * Operasi pencarian node Accessibility yang dibatasi agar traversal tidak berjalan tanpa batas.
 * Helper ini tidak mengubah kebijakan aksi; pemanggil tetap memeriksa izin sebelum dispatch.
 */
internal object AccessibilityNodeActions {

    fun findEditableNodeBounded(
        root: AccessibilityNodeInfo,
        maxNodes: Int,
        maxDepth: Int
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visitedCount = 0

        while (queue.isNotEmpty() && visitedCount < maxNodes) {
            val (current, depth) = queue.removeFirst()
            visitedCount++

            val isEditable = try { current.isEditable } catch (_: Exception) { false }
            val isFocused = try { current.isFocused } catch (_: Exception) { false }

            if (isEditable || isFocused) {
                return current
            }

            if (depth < maxDepth && visitedCount < maxNodes) {
                val childCount = try { current.childCount } catch (_: Exception) { 0 }
                for (i in 0 until childCount) {
                    if (visitedCount + queue.size >= maxNodes) break
                    val child = try { current.getChild(i) } catch (_: Exception) { null } ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }
        return null
    }

    fun findScrollableNodeBounded(
        root: AccessibilityNodeInfo,
        maxNodes: Int,
        maxDepth: Int
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visitedCount = 0

        while (queue.isNotEmpty() && visitedCount < maxNodes) {
            val (current, depth) = queue.removeFirst()
            visitedCount++

            val isScrollable = try { current.isScrollable } catch (_: Exception) { false }
            if (isScrollable) {
                return current
            }

            if (depth < maxDepth && visitedCount < maxNodes) {
                val childCount = try { current.childCount } catch (_: Exception) { 0 }
                for (i in 0 until childCount) {
                    if (visitedCount + queue.size >= maxNodes) break
                    val child = try { current.getChild(i) } catch (_: Exception) { null } ?: continue
                    queue.add(child to (depth + 1))
                }
            }
        }
        return null
    }

    fun performClickOnNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var visited = 0
        while (current != null && visited < 6) {
            visited++
            val isVisible = try { current.isVisibleToUser } catch (_: Exception) { false }
            val isEnabled = try { current.isEnabled } catch (_: Exception) { false }
            val isClickable = try { current.isClickable } catch (_: Exception) { false }
            if (isVisible && isEnabled && isClickable) {
                return try {
                    current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } catch (e: Exception) {
                    Log.e("ActionExecutor", "Error performing ACTION_CLICK", e)
                    false
                }
            }
            current = try { current.parent } catch (_: Exception) { null }
        }
        // Never call ACTION_CLICK on an arbitrary visible node. A non-clickable
        // node can report the action handled without activating any control.
        return false
    }
}
