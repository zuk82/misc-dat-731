package com.example.asu.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalAppCommandParserTest {
    @Test
    fun jalankanAppRemovesTheWholePrefix() {
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("jalankan app WhatsApp"))
    }

    @Test
    fun matchingIsCaseInsensitiveAndPreservesTargetText() {
        assertEquals("WhatsApp Business", LocalAppCommandParser.parseTarget("JALANKAN APP WhatsApp Business"))
    }

    @Test
    fun supportsSpecificAndCommonOpenPrefixes() {
        assertEquals("Office", LocalAppCommandParser.parseTarget("buka app Office"))
        assertEquals("Office", LocalAppCommandParser.parseTarget("jalankan aplikasi Office"))
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("buka aplikasi WhatsApp"))
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("buka WhatsApp"))
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("open app WhatsApp"))
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("open WhatsApp"))
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("start WhatsApp"))
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("launch WhatsApp"))
    }

    @Test
    fun trimsCommandAndTargetWhitespace() {
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("  jalankan app   WhatsApp  "))
    }

    @Test
    fun rejectsMissingTarget() {
        assertNull(LocalAppCommandParser.parseTarget("jalankan app "))
        assertNull(LocalAppCommandParser.parseTarget("buka "))
    }

    @Test
    fun rejectsSpecificPrefixesWhenTheirTargetIsMissing() {
        assertNull(LocalAppCommandParser.parseTarget("buka aplikasi"))
        assertNull(LocalAppCommandParser.parseTarget("buka aplikasi?"))
        assertNull(LocalAppCommandParser.parseTarget("open app"))
        assertNull(LocalAppCommandParser.parseTarget("launch"))
    }

    @Test
    fun stripsTrailingSentencePunctuationFromTarget() {
        assertEquals("WhatsApp", LocalAppCommandParser.parseTarget("buka aplikasi WhatsApp?"))
    }

    @Test
    fun doesNotTreatTermuxCommandsAsAppTargets() {
        assertNull(LocalAppCommandParser.parseTarget("termux ls"))
        assertNull(LocalAppCommandParser.parseTarget("jalankan termux ls"))
    }

    @Test
    fun launchPrefixAcceptsMixedCaseAndPreservesFullTarget() {
        assertEquals("WhatsApp Business", LocalAppCommandParser.parseTarget("LaUnCh WhatsApp Business"))
    }

    @Test
    fun compoundOpenAndFollowUpCommandsAreLeftForTheOnlinePlanner() {
        val commands = listOf(
            "buka WhatsApp dan kirim pesan ke Ali",
            "buka app Office bacakan file di situ",
            "buka aplikasi kamera dan ambil foto",
            "buka app Shopee lalu belikan barang itu",
            "buka WhatsApp lalu kirim pesan ke Ali",
            "buka Chrome untuk mencari dokumentasi",
            "buka WhatsApp, kirim pesan ke Ali",
            "buka WhatsApp & kirim pesan ke Ali",
            "open WhatsApp and send a message",
            "start Chrome then search for documentation",
            "open WhatsApp to message Ali",
            "Buka app GitHub, repo aSuu v3 cek build apk nya",
            "Open GitHub app, repository aSuu v3 check Actions and find APK build"
        )

        commands.forEach { command ->
            assertNull("Parser must not truncate: $command", LocalAppCommandParser.parseTarget(command))
            assertNull("Classifier must leave compound intent to planner: $command", LocalIntentClassifier.classify(command))
        }
    }

    @Test
    fun rejectsUnrelatedCommands() {
        assertNull(LocalAppCommandParser.parseTarget("apa kabar"))
    }
}
