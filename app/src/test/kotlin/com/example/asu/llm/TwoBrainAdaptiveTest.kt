package com.example.asu.llm

import android.content.Context
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.FakeFactDao
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.Date
import java.util.TimeZone

private fun createMockPrefs(gemini: String = "", groq: String = ""): UserPrefs {
    val prefsMap = mutableMapOf<String, Any>()
    val sharedPrefs = Proxy.newProxyInstance(
        android.content.SharedPreferences::class.java.classLoader,
        arrayOf(android.content.SharedPreferences::class.java)
    ) { _, method, args ->
        when (method.name) {
            "getString" -> {
                val key = args[0] as String
                val defaultVal = args.getOrNull(1) as? String
                prefsMap[key] as? String ?: defaultVal
            }
            "getBoolean" -> {
                val key = args[0] as String
                val defaultVal = args.getOrNull(1) as? Boolean ?: false
                prefsMap[key] as? Boolean ?: defaultVal
            }
            "contains" -> prefsMap.containsKey(args[0] as String)
            else -> null
        }
    } as android.content.SharedPreferences

    val mockCtx = object : android.content.ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences = sharedPrefs
    }

    return object : UserPrefs(mockCtx) {
        override var geminiApiKey: String = gemini
        override var groqApiKey: String = groq
    }
}

class TwoBrainAdaptiveTest {

    private lateinit var memoryManager: ActiveMemoryManager
    private lateinit var localAdapter: LocalCapabilityAdapter

    @Before
    fun setUp() {
        memoryManager = ActiveMemoryManager(FakeFactDao(), currentHistoryScope = { com.example.asu.prefs.ChatHistoryScope("profile-test-owner","session-1",0L) })
        localAdapter = LocalCapabilityAdapter(memoryManager)
    }

    @Test
    fun mediaAndCaptureCommandsAreClassifiedAsActionsNotConversation() {
        assertTrue(TwoBrainRouter.isActionIntent("Putar lagu Bunga"))
        assertTrue(TwoBrainRouter.isActionIntent("Mainkan lagu Bunga di Musicolet"))
        assertTrue(TwoBrainRouter.isActionIntent("Ambil foto dengan kamera"))
        assertTrue(TwoBrainRouter.isActionIntent("Kirim pesan ke Ali"))
        assertFalse(TwoBrainRouter.isActionIntent("Apa arti kata bunga?"))
    }

    @Test
    fun testLocalAdapterHandlesSimpleDeviceCommands() = runBlocking {
        assertTrue(localAdapter.canHandle("jam berapa sekarang?"))
        val timeResult = localAdapter.execute("jam berapa sekarang?", null)
        assertTrue(timeResult.handled)
        assertTrue(timeResult.responseText.contains("Waktu lokal perangkat"))

        assertTrue(localAdapter.canHandle("hari ini tanggal berapa?"))
        val dateResult = localAdapter.execute("hari ini tanggal berapa?", null)
        assertTrue(dateResult.handled)
        assertTrue(dateResult.responseText.contains("Hari ini adalah"))

        assertTrue(localAdapter.canHandle("kembali"))
        val backResult = localAdapter.execute("kembali", null)
        assertTrue(backResult.handled)
        assertNotNull(backResult.actionJson)
        assertTrue(backResult.actionJson!!.contains("globalBack"))

        assertTrue(localAdapter.canHandle("buka WhatsApp"))
        val openResult = localAdapter.execute("buka WhatsApp", null)
        assertTrue(openResult.handled)
        assertNotNull(openResult.actionJson)
        assertTrue(openResult.actionJson!!.contains("openApp"))
        assertTrue(openResult.actionJson!!.contains("WhatsApp"))
    }


    @Test
    fun explicitReadOnlyInspectionIsDispatchedLocallyWithoutOnlineProvider() = runBlocking {
        val screen = localAdapter.execute("lihat layar sekarang", null)
        assertTrue(screen.handled)
        assertTrue(screen.actionJson.orEmpty().contains("\"action\":\"observeScreen\""))

        val notifications = localAdapter.execute("lihat 5 notifikasi terbaru?", null)
        assertTrue(notifications.handled)
        assertTrue(notifications.actionJson.orEmpty().contains("\"action\":\"observeNotifications\""))
        assertTrue(notifications.actionJson.orEmpty().contains("\"target\":\"5\""))

        val router = TwoBrainRouter(
            AiBrain(createMockPrefs("", "")),
            localAdapter,
            memoryManager
        )
        val routed = router.routeAndExecute("cek notifikasi terbaru")
        assertEquals(BrainSource.LOCAL, routed.source)
        assertEquals(LocalCapabilityAdapter.PROVIDER_NAME, routed.providerName)
        assertTrue(routed.singleActionJson.orEmpty().contains("observeNotifications"))
    }

    @Test
    fun timeAndDateUseTheDeviceTimezoneRatherThanAssumingWib() = runBlocking {
        val adapter = LocalCapabilityAdapter(
            memoryManager = memoryManager,
            clock = { Date(0L) },
            timeZoneProvider = { TimeZone.getTimeZone("Asia/Jakarta") }
        )

        val time = adapter.execute("jam berapa sekarang", null)
        assertTrue(time.handled)
        assertTrue(time.responseText.contains("07:00:00"))
        assertTrue(time.responseText.contains("(Asia/Jakarta)"))
        assertFalse(time.responseText.contains("WIB"))

        val date = adapter.execute("hari ini tanggal berapa", null)
        assertTrue(date.handled)
        assertTrue(date.responseText.contains("Kamis, 01 Januari 1970"))
    }

    @Test
    fun timeFormattingRespectsNonWibDeviceTimezone() = runBlocking {
        val adapter = LocalCapabilityAdapter(
            memoryManager = memoryManager,
            clock = { Date(0L) },
            timeZoneProvider = { TimeZone.getTimeZone("America/Los_Angeles") }
        )

        val result = adapter.execute("jam berapa", null)
        assertTrue(result.responseText.contains("16:00:00"))
        assertTrue(result.responseText.contains("(America/Los_Angeles)"))
    }

    @Test
    fun testAmbiguousKeywordMentionsAreNotHandledLocally() = runBlocking {
        val prompt = "Tolong jelaskan kenapa jam berapa muncul di dokumen ini"
        assertFalse(localAdapter.canHandle(prompt))
        val result = localAdapter.execute(prompt, null)
        assertFalse(result.handled)
        assertEquals(null, result.actionJson)
    }

    @Test
    fun testTermuxSemanticPrefixIsRemovedBeforeDispatch() = runBlocking {
        val result = localAdapter.execute("jalankan termux ls -la", null)
        assertTrue(result.handled)
        assertTrue(result.actionJson!!.contains("\"target\":\"ls -la\""))
    }

    @Test
    fun testLocalAdapterHonestAttributionNoFakeLlm() = runBlocking {
        val result = localAdapter.execute("jam berapa", null)
        assertEquals("Kemampuan Lokal (Berbasis Aturan Android)", result.providerName)
        assertFalse(result.providerName.contains("LLM"))
        assertFalse(result.providerName.contains("On-Device AI"))
    }

    @Test
    fun testRouterDispatchesLocalTaskDirectlyWithoutOnlineCall() = runBlocking {
        val mockPrefs = createMockPrefs("", "")
        val aiBrain = AiBrain(mockPrefs)
        val router = TwoBrainRouter(aiBrain, localAdapter, memoryManager)

        val response = router.routeAndExecute("jam berapa")
        assertEquals(BrainSource.LOCAL, response.source)
        assertEquals("Kemampuan Lokal (Berbasis Aturan Android)", response.providerName)
        assertTrue(response.content.contains("Waktu lokal perangkat"))
    }

    @Test
    fun testRouterOfflineFallbackReportsHonestCapability() = runBlocking {
        val mockPrefs = createMockPrefs("", "")
        val aiBrain = AiBrain(mockPrefs)
        val router = TwoBrainRouter(aiBrain, localAdapter, memoryManager)

        val response = router.routeAndExecute("Buatkan analisis strategi pasar untuk produk saya")
        assertEquals(BrainSource.LOCAL, response.source)
        assertTrue(
            response.content.contains("Otak Online tidak tersedia") &&
                response.content.contains("Kemampuan lokal")
        )
    }

    private fun waitingLlmProvider(entered: CompletableDeferred<Unit>): LlmProvider =
        object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String {
                entered.complete(Unit)
                awaitCancellation()
            }

            override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flow {
                entered.complete(Unit)
                awaitCancellation()
            }
        }

    private fun failingLlmProvider(message: String): LlmProvider =
        object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = "unused"
            override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flow {
                throw IllegalStateException(message)
            }
        }

    private fun successfulLlmProvider(): LlmProvider =
        object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = "fallback"

            override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flow {
                emit("fallback")
            }
        }

    @Test
    fun geminiPartialResponseDoesNotStartGroqOrMixProviderOutput() = runBlocking {
        var groqFactoryCalls = 0
        var geminiSourceEmittedChunk = false
        val partialGeminiProvider = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = "unused"

            override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flow {
                emit("partial Gemini response")
                geminiSourceEmittedChunk = true
                throw IllegalStateException("Gemini stream disconnected")
            }
        }
        val brain = AiBrain(
            prefs = createMockPrefs("gemini-test-key", "groq-test-key"),
            geminiProviderFactory = { partialGeminiProvider },
            groqProviderFactory = {
                groqFactoryCalls++
                successfulLlmProvider()
            }
        )

        var failure: LlmException? = null
        try {
            brain.streamThink("analyze this task").collect { }
        } catch (e: LlmException) {
            failure = e
        }

        assertTrue("The fake Gemini source must emit a partial chunk", geminiSourceEmittedChunk)
        assertNotNull("A partial Gemini response must fail explicitly", failure)
        assertTrue(failure!!.message!!.contains("respons parsial"))
        assertEquals("Groq must not be appended after Gemini emitted content", 0, groqFactoryCalls)
    }

    @Test
    fun groqRateLimitFallsBackToConfiguredGeminiAfterAlternateGroqModelFails() = runBlocking {
        var initialGeminiCalls = 0
        var groqCalls = 0
        var groqAlternateCalls = 0
        var geminiRetryCalls = 0
        val brain = AiBrain(
            prefs = createMockPrefs("gemini-test-key", "groq-test-key"),
            geminiProviderFactory = {
                initialGeminiCalls++
                failingLlmProvider("Gemini temporary outage")
            },
            groqProviderFactory = {
                groqCalls++
                failingLlmProvider("Groq Error: 429 - Rate limit reached")
            },
            groqRateLimitFallbackFactory = { _, _ ->
                groqAlternateCalls++
                failingLlmProvider("Groq alternate Error: 429 - Rate limit reached")
            },
            geminiRateLimitFallbackFactory = {
                geminiRetryCalls++
                successfulLlmProvider()
            }
        )
        // R2-F04. Keep the historic fixture and identity. Both destinations
        // have been attempted, so the apparent success on call four is illegal.
        val failure = runCatching { brain.think("analyze this task", forceJson = true) }.exceptionOrNull()
        assertTrue(failure is LlmException && failure.message.orEmpty().contains("Batas"))
        assertEquals(1, initialGeminiCalls)
        assertEquals(1, groqCalls)
        assertEquals(0, groqAlternateCalls)
        assertEquals(0, geminiRetryCalls)
    }

    @Test
    fun geminiFailureBeforeAnyOutputStillFallsBackToGroq() = runBlocking {
        var groqFactoryCalls = 0
        val failingGeminiProvider = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String = "unused"

            override fun streamResponse(prompt: String, systemInstruction: String?): Flow<String> = flow {
                throw IllegalStateException("Gemini connection failed before output")
            }
        }
        val brain = AiBrain(
            prefs = createMockPrefs("gemini-test-key", "groq-test-key"),
            geminiProviderFactory = { failingGeminiProvider },
            groqProviderFactory = {
                groqFactoryCalls++
                successfulLlmProvider()
            }
        )

        assertEquals("fallback", brain.think("analyze this task"))
        assertEquals(1, groqFactoryCalls)
    }

    @Test
    fun geminiCancellationDoesNotStartGroqFallback() = runBlocking {
        val providerEntered = CompletableDeferred<Unit>()
        var groqFactoryCalls = 0
        val brain = AiBrain(
            prefs = createMockPrefs("gemini-test-key", "groq-test-key"),
            geminiProviderFactory = { waitingLlmProvider(providerEntered) },
            groqProviderFactory = {
                groqFactoryCalls++
                successfulLlmProvider()
            }
        )

        val execution = async { brain.think("analyze this task") }
        withTimeout(2_000L) { providerEntered.await() }
        execution.cancel()

        var cancellationPropagated = false
        try {
            execution.await()
        } catch (_: CancellationException) {
            cancellationPropagated = true
        }

        assertTrue("Cancelling the caller must stop Gemini collection", cancellationPropagated)
        assertEquals("Groq fallback must not run after Gemini cancellation", 0, groqFactoryCalls)
    }

    @Test
    fun groqCancellationIsNotWrappedAsAnLlmFailure() = runBlocking {
        val providerEntered = CompletableDeferred<Unit>()
        val brain = AiBrain(
            prefs = createMockPrefs("", "groq-test-key"),
            groqProviderFactory = { waitingLlmProvider(providerEntered) }
        )

        val execution = async { brain.think("analyze this task") }
        withTimeout(2_000L) { providerEntered.await() }
        execution.cancel()

        var cancellationPropagated = false
        try {
            execution.await()
        } catch (_: CancellationException) {
            cancellationPropagated = true
        }

        assertTrue("Cancelling the caller must remain cancellation, not LlmException", cancellationPropagated)
    }

    @Test
    fun routerPropagatesOnlineCancellationInsteadOfUsingLocalFallback() = runBlocking {
        val providerEntered = CompletableDeferred<Unit>()
        val brain = AiBrain(
            prefs = createMockPrefs("gemini-test-key", ""),
            geminiProviderFactory = { waitingLlmProvider(providerEntered) }
        )
        val router = TwoBrainRouter(brain, localAdapter, memoryManager)

        val execution = async {
            router.routeAndExecute("Buatkan analisis strategi pasar untuk produk saya")
        }
        withTimeout(2_000L) { providerEntered.await() }
        execution.cancel()

        var cancellationPropagated = false
        try {
            execution.await()
        } catch (_: CancellationException) {
            cancellationPropagated = true
        }

        assertTrue("Router must propagate caller cancellation instead of invoking local fallback", cancellationPropagated)
    }

    @Test
    fun generatedMemoryKeysRemainUniqueAcrossRapidSaves() = runBlocking {
        val factOne = localAdapter.execute("ingat bahwa saya suka kopi", null)
        val factTwo = localAdapter.execute("ingat bahwa saya suka teh", null)
        val preferenceOne = localAdapter.execute("preferensi saya suka jawaban ringkas", null)
        val preferenceTwo = localAdapter.execute("preferensi saya suka penjelasan detail", null)

        assertTrue(factOne.handled && factTwo.handled)
        assertTrue(preferenceOne.handled && preferenceTwo.handled)

        val facts = memoryManager.getFactsByCategory(ActiveMemoryManager.Categories.FACT)
        val preferences = memoryManager.getFactsByCategory(ActiveMemoryManager.Categories.PREFERENCE)

        assertEquals(2, facts.size)
        assertEquals(2, facts.map { it.factKey }.toSet().size)
        assertEquals(2, preferences.size)
        assertEquals(2, preferences.map { it.factKey }.toSet().size)
    }

    @Test
    fun testActiveMemoryInjectedIntoContextBeforeOnlineBrain() = runBlocking {
        memoryManager.savePreference("gaya_bahasa", "Sangat santai dan gaul")
        memoryManager.saveStructuredFact("nama_panggilan", "Boss Kecil")

        val retrieved = memoryManager.retrieveRelevantContext("siapa nama_panggilan saya?")
        assertTrue(retrieved.contains("[MEMORI AKTIF aSu]"))
        assertTrue(retrieved.contains("gaya_bahasa: Sangat santai dan gaul"))
        assertTrue(retrieved.contains("nama_panggilan: Boss Kecil"))
    }
}
