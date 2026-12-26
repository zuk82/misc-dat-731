package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityClickPolicyTest {
    private fun candidate(
        text: String? = "Kirim",
        description: String? = null,
        visible: Boolean = true,
        enabled: Boolean = true,
        editable: Boolean = false,
        className: String = "android.widget.Button",
        clickable: Boolean = true,
        resourceId: String? = null
    ) = AccessibilityClickCandidate(
        text = text,
        contentDescription = description,
        editable = editable,
        className = className,
        visible = visible,
        enabled = enabled,
        clickable = clickable,
        resourceId = resourceId
    )

    @Test
    fun invisibleExactMatchIsRejected() {
        assertNull(AccessibilityClickPolicy.score(candidate(visible = false), "Kirim"))
    }

    @Test
    fun disabledExactMatchIsRejected() {
        assertNull(AccessibilityClickPolicy.score(candidate(enabled = false), "Kirim"))
    }

    @Test
    fun visibleEnabledExactMatchRemainsEligible() {
        assertEquals(110, AccessibilityClickPolicy.score(candidate(), "Kirim"))
    }

    @Test
    fun visibleEnabledDescriptionCanMatchTarget() {
        assertTrue(
            AccessibilityClickPolicy.score(
                candidate(text = null, description = "Tombol Kirim pesan"),
                "Kirim"
            ) != null
        )
    }

    @Test
    fun hiddenExactMatchCannotOutrankVisiblePartialMatch() {
        val hidden = AccessibilityClickPolicy.score(
            candidate(text = "Kirim", visible = false),
            "Kirim"
        )
        val visible = AccessibilityClickPolicy.score(
            candidate(text = "Kirim sekarang"),
            "Kirim"
        )

        assertNull(hidden)
        assertTrue(visible != null)
    }

    @Test
    fun visibleButNonClickableMatchingNodeIsRejected() {
        assertNull(
            AccessibilityClickPolicy.score(
                candidate(editable = true, className = "android.widget.EditText", clickable = false),
                "Kirim"
            )
        )
    }

    @Test
    fun resourceIdMatchesIconOnlyControlButRanksBelowVisibleText() {
        val iconOnly = AccessibilityClickPolicy.score(
            candidate(
                text = null,
                description = null,
                className = "android.widget.ImageButton",
                resourceId = "in.krosbits.musicolet:id/search"
            ),
            "search"
        )
        val visibleText = AccessibilityClickPolicy.score(candidate(text = "Search"), "search")

        assertTrue(iconOnly != null)
        assertTrue(visibleText != null)
        assertTrue(visibleText!! > iconOnly!!)
    }

    @Test
    fun resourceIdMatchStillRequiresVisibleEnabledClickableNode() {
        assertNull(
            AccessibilityClickPolicy.score(
                candidate(
                    text = null,
                    description = null,
                    visible = false,
                    resourceId = "in.krosbits.musicolet:id/search"
                ),
                "search"
            )
        )
        assertNull(
            AccessibilityClickPolicy.score(
                candidate(
                    text = null,
                    description = null,
                    clickable = false,
                    resourceId = "in.krosbits.musicolet:id/search"
                ),
                "search"
            )
        )
    }

    @Test
    fun shortTargetsDoNotMatchArbitraryResourceIds() {
        assertNull(
            AccessibilityClickPolicy.score(
                candidate(
                    text = null,
                    description = null,
                    resourceId = "com.example:id/ok"
                ),
                "ok"
            )
        )
    }
}
