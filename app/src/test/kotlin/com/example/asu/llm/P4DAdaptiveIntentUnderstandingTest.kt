package com.example.asu.llm

import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P4DAdaptiveIntentUnderstandingTest {

    @Test
    fun colloquialAndPoliteRequestsPreserveObjectiveAndTarget() {
        val colloquialOpen = RequestIntentClassifier.classify("Bukain WA dong")
        assertEquals(RequestIntentType.ACTION_REQUEST, colloquialOpen.type)
        assertEquals(RequestedAction.OPEN_APP, colloquialOpen.requestedAction)
        assertEquals("WhatsApp", colloquialOpen.targetApplication)

        val implicitMusic = RequestIntentClassifier.classify("Aku pengen dengar lagu Bunga")
        assertEquals(RequestIntentType.ACTION_REQUEST, implicitMusic.type)
        assertEquals(RequestedAction.PLAY_MEDIA, implicitMusic.requestedAction)
        assertEquals("Bunga", implicitMusic.targetObject)

        val informalPhoto = RequestIntentClassifier.classify("Tolong fotoin benda ini")
        assertEquals(RequestIntentType.ACTION_REQUEST, informalPhoto.type)
        assertEquals(RequestedAction.CAPTURE_PHOTO, informalPhoto.requestedAction)
        assertEquals("PHOTO_CAPTURE", informalPhoto.requiredOutcome)

        val englishPolite = RequestIntentClassifier.classify("Please open WhatsApp for me")
        assertEquals(RequestIntentType.ACTION_REQUEST, englishPolite.type)
        assertEquals("WhatsApp", englishPolite.targetApplication)

        val politeApp = RequestIntentClassifier.classify("Tolong buka aplikasi WhatsApp")
        assertEquals(RequestIntentType.ACTION_REQUEST, politeApp.type)
        assertEquals("WhatsApp", politeApp.targetApplication)
    }

    @Test
    fun compoundRequestKeepsBothObjectives() {
        val intent = RequestIntentClassifier.classify("Buka WhatsApp lalu jelaskan apa yang terlihat")
        assertEquals(RequestIntentType.MIXED_REQUEST, intent.type)
        assertEquals(RequestedAction.OPEN_APP, intent.requestedAction)
        assertEquals("WhatsApp", intent.targetApplication)
        assertTrue(intent.informationalComponent.contains("jelaskan"))
        assertTrue(intent.dependencies.contains(RequestedAction.OPEN_APP))
        assertEquals("Buka WhatsApp lalu jelaskan apa yang terlihat", intent.objective)
    }

    @Test
    fun informationalRequestsNeverBecomeConsequentialActions() {
        val howTo = RequestIntentClassifier.classify("Can you tell me how to send a message?")
        assertEquals(RequestIntentType.INFORMATION_REQUEST, howTo.type)
        assertFalse(howTo.requiresExecutablePlan)
        assertTrue(howTo.blocksConsequentialAction)

        val indonesianHowTo = RequestIntentClassifier.classify("Bagaimana cara membuka WhatsApp?")
        assertEquals(RequestIntentType.INFORMATION_REQUEST, indonesianHowTo.type)
        assertFalse(indonesianHowTo.requiresExecutablePlan)
    }

    @Test
    fun negativeConstraintsAreScopedWithoutBlockingPermittedPreparation() {
        val draft = RequestIntentClassifier.classify("Jangan kirim dulu, tunjukkan drafnya")
        assertEquals(RequestIntentType.ACTION_REQUEST, draft.type)
        assertEquals(RequestedAction.SHOW_DRAFT, draft.requestedAction)
        assertTrue(draft.negativeConstraints.contains(RequestedAction.SEND_MESSAGE))

        val contactLookup = RequestIntentClassifier.classify("Cari kontak Budi, tetapi jangan kirim pesan")
        assertEquals(RequestIntentType.ACTION_REQUEST, contactLookup.type)
        assertTrue(contactLookup.negativeConstraints.contains(RequestedAction.SEND_MESSAGE))

        val cameraWithoutPhoto = RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto")
        assertEquals(RequestIntentType.ACTION_REQUEST, cameraWithoutPhoto.type)
        assertTrue(cameraWithoutPhoto.negativeConstraints.contains(RequestedAction.CAPTURE_PHOTO))
        assertEquals("Camera", cameraWithoutPhoto.targetApplication)

        val forbidden = RequestIntentClassifier.classify("Jangan buka kamera")
        assertEquals(RequestIntentType.NEGATIVE_INSTRUCTION, forbidden.type)
        assertTrue(forbidden.blocksConsequentialAction)
    }

    @Test
    fun stateQueryDoesNotAuthorizeAnotherSend() {
        val intent = RequestIntentClassifier.classify("Apakah pesan tadi sudah terkirim?")
        assertEquals(RequestIntentType.STATE_QUERY, intent.type)
        assertTrue(intent.blocksConsequentialAction)
    }

    @Test
    fun messagePayloadAndRecipientArePreserved() {
        val intent = RequestIntentClassifier.classify("Kirim pesan test ke self dari wa")
        assertEquals(RequestedAction.SEND_MESSAGE, intent.requestedAction)
        assertEquals("test", intent.parameters["payload"])
        assertEquals("self", intent.parameters["recipient"])
        assertEquals("WhatsApp", intent.targetApplication)
        assertEquals("MESSAGE_SEND", intent.requiredOutcome)
        assertEquals("Kirim pesan test ke self dari wa", intent.objective)

        val recipientOnly = RequestIntentClassifier.classify("Bisa tolong kirim pesan ke Budi?")
        assertEquals("Budi", recipientOnly.parameters["recipient"])
    }

    @Test
    fun colloquialOpenIsHandledLocallyWithoutOnlineProvider() = runBlocking {
        val adapter = LocalCapabilityAdapter(ActiveMemoryManager(FakeFactDao()))
        val result = adapter.execute("Bukain WA dong", null)
        assertTrue(result.handled)
        assertTrue(result.actionJson.orEmpty().contains("\"action\":\"openApp\""))
        assertTrue(result.actionJson.orEmpty().contains("WhatsApp"))
    }
}
