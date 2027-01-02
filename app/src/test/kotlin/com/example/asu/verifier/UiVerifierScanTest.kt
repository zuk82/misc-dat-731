package com.example.asu.verifier

import org.junit.Assert.assertEquals
import org.junit.Test

private class Fake(
    override val packageName: CharSequence? = "app.x",
    override val text: CharSequence? = null,
    override val isVisibleToUser: Boolean = true,
    private val kids: List<Fake?> = emptyList(),
    private val description: CharSequence? = null
) : UiNode {
    override val contentDescription: CharSequence? get() = description
    override val childCount get() = kids.size
    override fun child(index: Int): UiNode? = kids[index]
    override fun release() {}
}

private class BrokenNode : UiNode {
    override val packageName: CharSequence? get() = "app.x"
    override val text: CharSequence? get() = throw IllegalStateException("stale node")
    override val contentDescription: CharSequence? get() = null
    override val isVisibleToUser: Boolean get() = true
    override val childCount: Int get() = 0
    override fun child(index: Int): UiNode? = null
    override fun release() {}
}

class UiVerifierScanTest {
    private fun budget(n: Int = 100, until: Long = 1_000, now: () -> Long = { 0 }) =
        ScanBudget(n, until, now)

    @Test fun match() = assertEquals(Scan.MATCH,
        scan(Fake(kids = listOf(Fake(text = "Search results"))), "search", "app.x", budget()))

    @Test fun contentDescriptionCanMatch() = assertEquals(Scan.MATCH,
        scan(Fake(description = "Open search"), "search", "app.x", budget()))

    @Test fun invisibleSubtreeIgnored() = assertEquals(Scan.NO_MATCH,
        scan(Fake(kids = listOf(Fake(text = "Search", isVisibleToUser = false))), "Search", "app.x", budget()))

    @Test fun wrongPackageIgnored() = assertEquals(Scan.NO_MATCH,
        scan(Fake(kids = listOf(Fake(packageName = "evil", text = "Search"))), "Search", "app.x", budget()))

    @Test fun nullChildMeansIncomplete() = assertEquals(Scan.INCOMPLETE,
        scan(Fake(kids = listOf(null, Fake(text = "zzz"))), "Search", "app.x", budget()))

    @Test fun matchSurvivesNullSibling() = assertEquals(Scan.MATCH,
        scan(Fake(kids = listOf(null, Fake(text = "Search"))), "Search", "app.x", budget()))

    @Test fun nodeBudgetExhausted() = assertEquals(Scan.INCOMPLETE,
        scan(Fake(kids = List(10) { Fake(text = "a") }), "Search", "app.x", budget(n = 3)))

    @Test fun deadlinePassed() = assertEquals(Scan.INCOMPLETE,
        scan(Fake(text = "Search"), "Search", "app.x", budget(until = 5, now = { 10 })))

    @Test fun unreadableNodeMeansIncomplete() = assertEquals(Scan.INCOMPLETE,
        scan(BrokenNode(), "Search", "app.x", budget()))

    @Test fun negatedDeliveryStatusDoesNotMatch() = assertEquals(Scan.NO_MATCH,
        scan(Fake(text = "Tidak terkirim"), "terkirim", "app.x", budget()))

    @Test fun positiveStatusAfterNegatedSentenceStillMatches() = assertEquals(Scan.MATCH,
        scan(Fake(text = "Tidak terkirim. Pesan terkirim"), "terkirim", "app.x", budget()))

    @Test fun crossPackageSubtreeIsNotTraversed() = assertEquals(Scan.NO_MATCH,
        scan(Fake(kids = listOf(Fake(packageName = "evil", kids = listOf(Fake(packageName = "app.x", text = "Search"))))),
            "Search", "app.x", budget()))

    @Test fun depthLimitMeansIncomplete() = assertEquals(Scan.INCOMPLETE,
        scan(Fake(text = "Search"), "Search", "app.x", budget(), depth = 256))
    @Test fun negationAfterStatusDoesNotMatch() = assertEquals(Scan.NO_MATCH,
        scan(Fake(text = "Terkirim tidak"), "terkirim", "app.x", budget()))

    @Test fun notSentInEnglishDoesNotMatch() = assertEquals(Scan.NO_MATCH,
        scan(Fake(text = "Message could not be sent"), "sent", "app.x", budget()))

    @Test fun laterPositiveSentenceMatchesAfterEarlierNegation() = assertEquals(Scan.MATCH,
        scan(Fake(text = "Tidak ada masalah. Terkirim"), "terkirim", "app.x", budget()))

    @Test fun exactModeRequiresWholeNodeValue() = assertEquals(Scan.NO_MATCH,
        scan(Fake(text = "Pesan terkirim"), "terkirim", "app.x", budget(), exact = true))

    @Test fun exactModeAcceptsExactNodeValue() = assertEquals(Scan.MATCH,
        scan(Fake(text = "Terkirim"), "terkirim", "app.x", budget(), exact = true))
}
