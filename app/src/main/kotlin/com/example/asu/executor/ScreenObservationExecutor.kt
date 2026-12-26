package com.example.asu.executor

import com.example.asu.core.StructuredErrorLogger
import android.view.accessibility.AccessibilityNodeInfo
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.policy.Redactor
import com.example.asu.observe.ScreenDigest

/**
 * Reads the current Accessibility screen snapshot.
 *
 * Mode gating and action-result reporting remain owned by ActionExecutor.
 * This component only observes; it never dispatches or repeats UI actions.
 */
internal class ScreenObservationExecutor(
    private val serviceProvider: () -> ASuAccessibilityService?
) {
    /** Test seam retained by ActionExecutor for deterministic observation tests. */
    @Volatile
    var observationOverride: (() -> ScreenDigest?)? = null

    /** Returns null when Accessibility is unavailable or no fresh snapshot can be read. */
    fun observeScreen(): ScreenDigest? {
        observationOverride?.let { return it() }
        val service = serviceProvider() ?: return null
        return try {
            val token = ScreenObservationStore.requestObservation()
            service.captureScreenNow()
            ScreenObservationStore.latestAfter(token)?.let {
                ScreenDigest(it.packageName, it.lines, it.elements)
            }
        } catch (_: Exception) {
            null
        }
    }
    /**
     * Returns the freshest published screen lines, falling back to a bounded
     * Accessibility-tree traversal when no recent snapshot is available.
     * Password nodes are never read or traversed; cloned nodes are always recycled.
     */
    fun getCurrentScreenTexts(): List<String> {
        ScreenObservationStore.latest()?.let { snapshot ->
            val foregroundPrefix = "[${snapshot.packageName}]"
            snapshot.lines
                .filter { it.startsWith(foregroundPrefix, ignoreCase = true) }
                .takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        val service = serviceProvider() ?: return emptyList()
        val root = try { service.rootInActiveWindow } catch (_: Exception) { null } ?: return emptyList()

        val texts = mutableListOf<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var count = 0

        try {
            while (queue.isNotEmpty() && count < MAX_TRAVERSAL_NODES) {
                val node = queue.removeFirst()
                count++
                try {
                    val isVisible = try { node.isVisibleToUser } catch (_: Exception) { false }
                    val isPassword = try { node.isPassword } catch (_: Exception) { true }

                    if (isVisible && !isPassword) {
                        val text = try { node.text?.toString() } catch (_: Exception) { null }
                        val desc = try { node.contentDescription?.toString() } catch (_: Exception) { null }

                        if (!text.isNullOrBlank() && text.length < 100) texts.add(Redactor.redact(text))
                        if (!desc.isNullOrBlank() && desc.length < 100) texts.add(Redactor.redact(desc))
                    }

                    if (!isPassword) {
                        val childCount = try { node.childCount } catch (_: Exception) { 0 }
                        for (i in 0 until childCount) {
                            if (count + queue.size >= MAX_TRAVERSAL_NODES) break
                            val child = try { node.getChild(i) } catch (_: Exception) { null }
                            if (child != null) queue.add(child)
                        }
                    }
                } finally {
                    try { node.recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuScreenObserve", "SCREEN_OBSERVATION_NODE_RECYCLE_FAILED", error)
            }
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                try { queue.removeFirst().recycle() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuScreenObserve", "SCREEN_OBSERVATION_QUEUE_NODE_RECYCLE_FAILED", error)
            }
            }
        }
        return texts.distinct()
    }
    companion object {
        const val MAX_TRAVERSAL_NODES = 1500
    }
}
