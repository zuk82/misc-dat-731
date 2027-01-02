package com.example.asu.llm

/**
 * A capability for one model objective, independent of the wording or wrapper.
 * Keep this object when rebuilding a prompt. A new user turn, or a separately
 * authorized planning stage, owns a new operation. Never key requests by text.
 */
class ModelOperation {
    private var root: GoalFrame? = null

    @Synchronized internal fun frame(text: String): GoalFrame {
        val original = root ?: return GoalFrame.parse(text).also { root = it }
        return if (original.objective == text) original else original.projectRequest(text)
    }
}
