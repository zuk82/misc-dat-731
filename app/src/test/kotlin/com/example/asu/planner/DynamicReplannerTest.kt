package com.example.asu.planner

import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicReplannerTest {
    private fun step(
        action: String = ToolRegistry.CLICK_TEXT,
        retryCount: Int = 0
    ) = PlanStep(
        stepId = "s1",
        description = "Buka menu pencarian",
        action = action,
        target = "Cari",
        retryCount = retryCount
    )

    @Test
    fun onlyMissingClickTargetCanBeReplanned() {
        val failure = ActionResult(
            ActionStatus.FAILED,
            "Teks \"Cari\" tidak ditemukan pada layar aktif setelah menunggu."
        )
        assertTrue(DynamicReplanner.canReplan(step(), failure))
        assertFalse(DynamicReplanner.canReplan(step(ToolRegistry.TYPE_TEXT), failure))
        assertFalse(DynamicReplanner.canReplan(step(retryCount = 1), failure))
    }

    @Test
    fun uncertainOrSideEffectingFailuresAreNeverReplanned() {
        assertFalse(DynamicReplanner.canReplan(
            step(), ActionResult(ActionStatus.RESULT_UNKNOWN, "Tidak diketahui")
        ))
        assertFalse(DynamicReplanner.canReplan(
            step(), ActionResult(ActionStatus.FAILED, "Gagal mengetuk elemen teks")
        ))
    }

    @Test
    fun onlyAnExactVisibleAlternativeIsAccepted() {
        val visible = listOf("Beranda", "Cari produk", "Keranjang")
        val accepted = DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"Cari produk\"}",
            "Cari",
            visible
        )
        assertEquals("Cari produk", accepted)

        assertNull(DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"Hapus akun\"}",
            "Cari",
            visible
        ))
        assertNull(DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"runTermux\",\"target\":\"ls\"}",
            "Cari",
            visible
        ))
    }


    @Test
    fun localFallbackUsesOnlyObservedEquivalentSearchLabels() {
        assertEquals("Cari", DynamicReplanner.localAlternativeTarget(
            "Search", listOf("[com.musicolet.android] Cari", "[com.musicolet.android] Playlist")
        ))
        assertNull(DynamicReplanner.localAlternativeTarget("Search", listOf("Beranda", "Keranjang")))
        assertNull(DynamicReplanner.localAlternativeTarget("Buy", listOf("Cari", "Keranjang")))
    }

    @Test
    fun modelAlternativeMatchesObservedLabelsWithPackagePrefix() {
        assertEquals("Cari", DynamicReplanner.parseAlternativeTarget(
            """{"decision":"retry","action":"clickText","target":"Cari"}""",
            "Search",
            listOf("[com.musicolet.android] Cari", "[com.musicolet.android] Playlist")
        ))
    }

    @Test
    fun potentiallyDestructiveVisibleLabelsAreRejected() {
        assertNull(DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"Kirim pesan\"}",
            "Cari",
            listOf("Cari", "Kirim pesan")
        ))
        assertNull(DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"Hapus akun\"}",
            "Cari",
            listOf("Cari", "Hapus akun")
        ))
    }

    @Test
    fun originalTargetCannotBeSuggestedAgain() {
        assertNull(DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\" cari \"}",
            "Cari",
            listOf("Cari")
        ))
    }

    @Test
    fun consentAndPermissionChoicesAreNeverAcceptedAsNavigationFallbacks() {
        val consentLabels = listOf(
            "Allow", "Allow all the time", "Grant access", "Accept", "I agree",
            "Authorize", "Izinkan", "Beri izin", "Beri akses", "Only this time",
            "While using the app", "Don't allow"
        )
        consentLabels.forEach { label ->
            assertNull(
                "Consent label '$label' must never be selected as a navigation fallback",
                DynamicReplanner.parseAlternativeTarget(
                    "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"$label\"}",
                    "Cari",
                    listOf("Beranda", label)
                )
            )
        }
    }

    @Test
    fun IndonesianConsentAndAcceptanceLabelsAreNeverNavigationFallbacks() {
        val consentLabels = listOf(
            "Setuju",
            "Setuju semua",
            "Saya setuju",
            "Setuju dan lanjut",
            "Menyetujui",
            "Saya menyetujui",
            "Terima",
            "Terima semua",
            "Saya terima",
            "Menerima",
            "Menerima semua",
            "Saya menerima",
            "Sepakat",
            "Saya sepakat"
        )

        consentLabels.forEach { label ->
            assertNull(
                "Indonesian consent label '$label' must never be selected as a navigation fallback",
                DynamicReplanner.parseAlternativeTarget(
                    "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"$label\"}",
                    "Cari",
                    listOf("Beranda", label)
                )
            )
        }
    }

    @Test
    fun safeNavigationAlternativesRemainAvailableAlongsideConsentControls() {
        val visible = listOf("Beranda", "Allow access", "Cari produk", "Beli sekarang")
        val accepted = DynamicReplanner.parseAlternativeTarget(
            "{\"decision\":\"retry\",\"action\":\"clickText\",\"target\":\"Cari produk\"}",
            "Cari",
            visible
        )
        assertEquals("Cari produk", accepted)
    }

}
