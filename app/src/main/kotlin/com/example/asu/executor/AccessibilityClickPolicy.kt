package com.example.asu.executor

/** Metadata for one Accessibility node considered as a possible click target. */
internal data class AccessibilityClickCandidate(
    val text: String?,
    val contentDescription: String?,
    val editable: Boolean,
    val className: String,
    val visible: Boolean,
    val enabled: Boolean,
    val clickable: Boolean,
    val resourceId: String? = null
)

/**
 * Scores only actionable nodes that are currently visible and enabled.
 *
 * An inaccessible visibility/enabled state must be represented as false by the caller.
 */
internal object AccessibilityClickPolicy {
    fun score(candidate: AccessibilityClickCandidate, targetText: String): Int? {
        // A text/description match is not clickable evidence. At least the node
        // itself or one of its ancestors must expose a visible enabled click action.
        if (!candidate.visible || !candidate.enabled || !candidate.clickable) return null

        val target = AccessibilityTextMatcher.normalize(targetText)
        if (target.isEmpty()) return null

        val normalizedText = candidate.text?.let(AccessibilityTextMatcher::normalize)
        val normalizedDescription = candidate.contentDescription?.let(AccessibilityTextMatcher::normalize)
        val textMatch = normalizedText != null && normalizedText.contains(target)
        val descriptionMatch = normalizedDescription != null && normalizedDescription.contains(target)

        // Resource IDs are observed, not guessed. They are a lower-priority fallback for
        // controls that expose no text/contentDescription, such as an icon-only search button.
        val resourceTail = candidate.resourceId
            ?.substringAfterLast('/')
            ?.substringAfterLast(':')
            ?.let(AccessibilityTextMatcher::normalize)
            ?.takeIf { target.length >= 3 }
        val resourceMatch = resourceTail != null &&
            (resourceTail == target || resourceTail.contains(target))
        if (!textMatch && !descriptionMatch && !resourceMatch) return null

        var score = 0
        if (textMatch || descriptionMatch) {
            val best = if (textMatch) normalizedText!! else normalizedDescription!!
            if (best == target) score += 100
            else if (best.startsWith(target)) score += 40
            score -= (best.length - target.length).coerceAtMost(200) / 10
        } else {
            score += if (resourceTail == target) 30 else 20
        }

        if (candidate.editable || candidate.className.contains("EditText")) score -= 500
        if (candidate.clickable) score += 10
        return score
    }
}
