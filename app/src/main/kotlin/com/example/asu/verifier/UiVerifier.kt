package com.example.asu.verifier

import com.example.asu.core.StructuredErrorLogger
import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class VerifyTextResult { FOUND, NOT_FOUND, UNKNOWN }

interface UiNode {
    val packageName: CharSequence?
    val text: CharSequence?
    val contentDescription: CharSequence?
    val isVisibleToUser: Boolean
    val childCount: Int
    fun child(index: Int): UiNode?
    fun release()
}

internal enum class Scan { MATCH, NO_MATCH, INCOMPLETE }

internal class ScanBudget(
    var remaining: Int,
    private val deadlineMs: Long,
    private val clock: () -> Long
) {
    fun exhausted(): Boolean = remaining <= 0 || clock() >= deadlineMs
    fun take(): Boolean {
        if (exhausted()) return false
        remaining--
        return true
    }
}

private fun CharSequence?.has(q: String, exact: Boolean = false): Boolean {
    val value = this?.toString() ?: return false
    if (q.isBlank()) return false
    return TextMatcher.matches(value, q, exact)
}

/** Token-aware matcher; nearby negations reject false-positive completion states. */
internal object TextMatcher {
    private val tokenPattern = Regex("""[\p{L}\p{N}_']+""")
    private val sentenceBoundaries = charArrayOf('.', '!', '?', ';', '\n')
    private val negations = setOf(
        "tidak", "tak", "belum", "bukan", "gagal", "not", "no", "never",
        "failed", "unable", "cannot", "can't", "isn't", "wasn't", "didn't", "don't",
        "couldn't", "won't", "unsuccessful",
    )

    fun matches(text: String, expected: String, exact: Boolean = false): Boolean {
        if (expected.isBlank()) return false
        if (exact) return text.trim().equals(expected.trim(), ignoreCase = true)

        val textTokens = tokenPattern.findAll(text).toList()
        val expectedTokens = tokenPattern.findAll(expected.lowercase()).map { it.value }.toList()
        if (expectedTokens.isEmpty() || textTokens.size < expectedTokens.size) return false
        val expectedContainsNegation = expectedTokens.any { it in negations }

        for (i in 0..(textTokens.size - expectedTokens.size)) {
            val window = textTokens.subList(i, i + expectedTokens.size).map { it.value.lowercase() }
            if (window != expectedTokens) continue
            if (expectedContainsNegation) return true

            val matchStart = textTokens[i].range.first
            val matchEnd = textTokens[i + expectedTokens.size - 1].range.last + 1
            val prev = text.lastIndexOfAny(sentenceBoundaries, startIndex = (matchStart - 1).coerceAtLeast(0))
            val sentenceStart = prev + 1
            val next = text.indexOfAny(sentenceBoundaries, startIndex = matchEnd).let {
                if (it < 0) text.length else it
            }
            val before = tokenPattern.findAll(text.substring(sentenceStart, matchStart))
                .map { it.value.lowercase() }.toList().takeLast(3)
            val after = tokenPattern.findAll(text.substring(matchEnd, next))
                .map { it.value.lowercase() }.toList().take(2)
            if ((before + after).any { it in negations }) continue
            return true
        }
        return false
    }
}

private fun UiNode.releaseQuietly() {
    try { release() } catch (error: Exception) {
                StructuredErrorLogger.warn("aSuUiVerifier", "UI_VERIFIER_NODE_RELEASE_FAILED", error)
            }
}

internal fun scan(
    node: UiNode, expected: String, pkg: String, budget: ScanBudget,
    depth: Int = 0, exact: Boolean = false,
): Scan {
    if (depth >= 256) return Scan.INCOMPLETE
    if (!budget.take()) return Scan.INCOMPLETE

    val visible = try { node.isVisibleToUser } catch (_: Exception) { return Scan.INCOMPLETE }
    if (!visible) return Scan.NO_MATCH

    val nodePackage = try { node.packageName?.toString() } catch (_: Exception) {
        return Scan.INCOMPLETE
    } ?: return Scan.INCOMPLETE
    // Ignore any descendant from another app, including its entire subtree.
    if (nodePackage != pkg) return Scan.NO_MATCH

    val ownMatch = try {
        node.text.has(expected, exact) || node.contentDescription.has(expected, exact)
    } catch (_: Exception) { return Scan.INCOMPLETE }
    if (ownMatch) return Scan.MATCH

    val count = try { node.childCount } catch (_: Exception) { return Scan.INCOMPLETE }

    var incomplete = false
    for (i in 0 until count) {
        val child = try { node.child(i) } catch (_: Exception) {
            incomplete = true; continue
        }
        if (child == null) { incomplete = true; continue }
        val result = try {
            scan(child, expected, pkg, budget, depth + 1, exact)
        } finally {
            child.releaseQuietly()
        }
        when (result) {
            Scan.MATCH -> return Scan.MATCH
            Scan.INCOMPLETE -> {
                incomplete = true
                if (budget.exhausted()) return Scan.INCOMPLETE
            }
            Scan.NO_MATCH -> Unit
        }
    }
    return if (incomplete) Scan.INCOMPLETE else Scan.NO_MATCH
}

private class A11yNode(private val n: AccessibilityNodeInfo) : UiNode {
    override val packageName: CharSequence? get() = n.packageName
    override val text: CharSequence? get() = n.text
    override val contentDescription: CharSequence? get() = n.contentDescription
    override val isVisibleToUser: Boolean get() = n.isVisibleToUser
    override val childCount: Int get() = n.childCount
    override fun child(index: Int): UiNode? = n.getChild(index)?.let(::A11yNode)

    override fun release() {
        // No-op: manual recycle() is deprecated and can cause IllegalStateException
    }
}

suspend fun verifyTextVisible(
    service: AccessibilityService,
    expected: String,
    expectedPackage: String,
    timeoutMs: Long = 3_000L,
    maxNodes: Int = 500,
    pollMs: Long = 250L,
    /** Critical transitions can require the entire text node to equal [expected]. */
    exact: Boolean = false,
): VerifyTextResult {
    require(expected.isNotBlank()) { "expected kosong" }
    require(expectedPackage.isNotBlank()) { "expectedPackage kosong" }
    require(timeoutMs in 1L..30_000L)
    require(maxNodes in 1..5_000)
    require(pollMs in 1L..5_000L)

    val deadline = SystemClock.elapsedRealtime() + timeoutMs
    var last = Scan.INCOMPLETE
    while (SystemClock.elapsedRealtime() < deadline) {
        currentCoroutineContext().ensureActive()
        last = withContext(Dispatchers.Default) {
            val root = try { service.rootInActiveWindow } catch (_: Exception) {
                return@withContext Scan.INCOMPLETE
            } ?: return@withContext Scan.INCOMPLETE
            val rootNode = A11yNode(root)
            try {
                val rootPackage = try { rootNode.packageName?.toString() } catch (_: Exception) { null }
                if (rootPackage == null) Scan.INCOMPLETE
                else if (rootPackage != expectedPackage) Scan.INCOMPLETE
                else scan(rootNode, expected, expectedPackage,
                    ScanBudget(maxNodes, deadline) { SystemClock.elapsedRealtime() }, exact = exact)
            } finally {
                rootNode.releaseQuietly()
            }
        }
        if (last == Scan.MATCH) return VerifyTextResult.FOUND
        delay(pollMs)
    }
    return if (last == Scan.NO_MATCH) VerifyTextResult.NOT_FOUND else VerifyTextResult.UNKNOWN
}
