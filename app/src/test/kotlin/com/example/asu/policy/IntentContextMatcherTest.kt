package com.example.asu.policy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentContextMatcherTest {
    @Test
    fun ignoresNegatedKeywordButDetectsPositiveIntentInNextClause() {
        assertFalse(IntentContextMatcher.hasPositiveKeyword("Jangan kirim pesan", """kirim"""))
        assertTrue(IntentContextMatcher.hasPositiveKeyword(
            "Jangan kirim pesan; lanjut bayar pesanan",
            """bayar"""
        ))
    }

    @Test
    fun matchesInflectedIndonesianVerbsAndTheirObjects() {
        assertTrue(IntentContextMatcher.hasPositiveIntent(
            "Membayar pesanan sekarang",
            """bayar|membayar""",
            """pesanan|order"""
        ))
        assertTrue(IntentContextMatcher.hasPositiveIntent(
            "Mengirimkan pesan kepada Alex",
            """kirim|mengirimkan""",
            """pesan|message"""
        ))
    }

    @Test
    fun normalizesEnglishContractionBeforeCheckingNegation() {
        assertFalse(IntentContextMatcher.hasPositiveKeyword("Don't send a message", """send"""))
        assertTrue(IntentContextMatcher.hasPositiveKeyword(
            "Don't send a message. Pay the order",
            """pay"""
        ))
    }
    @Test
    fun recognizesPermissionConsentAndNegationForms() {
        assertTrue(IntentContextMatcher.hasPositiveIntent(
            "Izinkan akses kamera",
            """izinkan|mengizinkan|beri|memberi|allow|grant""",
            """izin|akses|camera|kamera"""
        ))
        assertFalse(IntentContextMatcher.hasPositiveIntent(
            "Jangan izinkan akses kamera",
            """izinkan|mengizinkan|beri|memberi|allow|grant""",
            """izin|akses|camera|kamera"""
        ))
        assertFalse(IntentContextMatcher.hasPositiveKeyword("Tanpa memberi izin kamera", """memberi izin"""))
        assertFalse(IntentContextMatcher.hasPositiveKeyword("No need to grant access", """grant"""))
        assertFalse(IntentContextMatcher.hasPositiveKeyword("Without allowing access", """allowing|allow"""))
    }

    @Test
    fun remembersAffirmativeReminderIdiomsDespiteNegationWord() {
        assertTrue(IntentContextMatcher.hasPositiveKeyword("Jangan lupa kirim pesan", """kirim"""))
        assertTrue(IntentContextMatcher.hasPositiveKeyword("Don't forget to send the message", """send"""))
        assertTrue(IntentContextMatcher.hasPositiveKeyword("Do not forget to pay the order", """pay"""))
    }

}
