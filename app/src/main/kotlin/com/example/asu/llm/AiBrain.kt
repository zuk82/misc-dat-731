package com.example.asu.llm

import com.example.asu.BuildConfig
import com.example.asu.prefs.UserPrefs
import com.example.asu.policy.Redactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach

private fun UserPrefs.requireRemoteConsent() {
    if (!remoteReasoning) throw LlmException("Aktifkan izin AI daring di Pengaturan untuk mengirim konteks.")
}

// Network flows are cold. Check again when the transport actually opens,
// including the alternate model. Never follow a redirect with context or keys.
internal class GuardedTransport(
    private val connect: (java.net.URL) -> java.net.HttpURLConnection = { it.openConnection() as java.net.HttpURLConnection },
    private val verify: () -> Unit
) : (java.net.URL) -> java.net.HttpURLConnection {
    suspend fun check() {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (kotlinx.coroutines.currentCoroutineContext()[RemoteTurn]?.current?.invoke() == false)
            throw LlmException("Otorisasi pengiriman berubah.")
        verify()
    }
    override fun invoke(url: java.net.URL): java.net.HttpURLConnection {
        verify()
        return connect(url).apply { instanceFollowRedirects = false }
    }
}

private fun UserPrefs.transport(name: String, key: String): GuardedTransport {
    requireRemoteConsent()
    val owner = recoveryScope() ?: throw LlmException("Profil tidak tersedia.")
    val revision = remoteRevision
    val configured = if (name == "gemini") geminiApiKey else groqApiKey
    if (configured.isNotBlank() && configured != key) throw LlmException("Konfigurasi penyedia berubah.")
    return GuardedTransport {
        requireRemoteConsent()
        if (revision != remoteRevision || owner != recoveryScope() || name !in providerLimit(owner) ||
            configured != (if (name == "gemini") geminiApiKey else groqApiKey))
            throw LlmException("Sesi atau izin berubah.")
    }
}

class AiBrain(
    private val prefs: UserPrefs,
    private val geminiProviderFactory: (String) -> LlmProvider = { GeminiProvider(it, prefs.transport("gemini", it)) },
    private val groqProviderFactory: (String) -> LlmProvider = { GroqProvider(it, prefs.transport("groq", it)) },
    private val groqRateLimitFallbackFactory: (String, String) -> LlmProvider = { key, model ->
        GroqProvider(key, prefs.transport("groq", key), model = model)
    },
    private val geminiRateLimitFallbackFactory: (String) -> LlmProvider = { key -> GeminiProvider(key, prefs.transport("gemini", key)) }
) {

    internal fun capture() = prefs.recoveryScope() to prefs.remoteRevision
    internal fun valid(permit: Pair<com.example.asu.prefs.ChatHistoryScope?,String>) = permit == capture()

    internal fun mandate(text: String, remember: Boolean): Set<String> {
        return mandate(GoalFrame.parse(text),remember)
    }

    internal fun mandate(frame: GoalFrame, remember: Boolean): Set<String> {
        val owner = prefs.recoveryScope()
        val rule = frame.providers
        val instruction = frame.payload.instruction
        val session = Regex("""(?i)\bsesi ini\b""").containsMatchIn(instruction)
        val persist = Regex("""(?i)\b(mulai sekarang|seterusnya|selalu|mulai hari ini)\b""").containsMatchIn(instruction)
        if (remember && (session || persist) && rule != TurnPolicy.providers) {
            val narrowed = rule intersect prefs.providerLimit(owner)
            if (!prefs.storeLimit(owner, session, narrowed)) return emptySet()
        }
        return rule intersect prefs.providerLimit(owner)
    }

    internal fun authorized(frame: GoalFrame, current: () -> Boolean = { true }): RemoteTurn {
        val stamp = capture()
        val names = frame.providers intersect TurnPolicy.allowed(frame.payload) intersect
            TurnPolicy.allowed(frame.objective) intersect prefs.providerLimit(stamp.first)
        val payload = if (!frame.payload.memory || prefs.activeMemoryEnabled) frame.payload
            else frame.payload.copy(memory=false)
        return RemoteTurn(names,payload.fallback,payload) {
            current() && valid(stamp) && (stamp.first == null || prefs.remoteReasoning)
        }
    }

    fun streamThink(
        prompt: String,
        systemInstruction: String? = null,
        forceJson: Boolean = false,
        meter: ProviderMeter = ProviderMeter(),
        requiredProvider: String? = null
    ): Flow<String> = stream(prompt,systemInstruction,forceJson,meter,requiredProvider,
        authorized(GoalFrame.parse(prompt)))

    private fun stream(prompt: String, systemInstruction: String?, forceJson: Boolean, meter: ProviderMeter,
                       requiredProvider: String?, turn: RemoteTurn, retryRateLimit: Boolean = true): Flow<String> {
        if (turn.providers.isEmpty() || !turn.current()) return flow { throw LlmException("Pengiriman dibatasi.") }
        val owner = prefs.recoveryScope()
        val revision = prefs.remoteRevision
        val initialGemini = prefs.geminiApiKey
        val initialGroq = prefs.groqApiKey
        val allowed = turn.providers intersect TurnPolicy.allowed(prompt) intersect prefs.providerLimit(owner) intersect
            (requiredProvider?.let { setOf(it) } ?: TurnPolicy.providers)
        return flow {
            if (allowed.isEmpty()) throw LlmException("Pengiriman ke penyedia dibatasi.")
            suspend fun checkAttempt(name: String) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!turn.current() || revision != prefs.remoteRevision || owner != null && !prefs.remoteReasoning)
                    throw LlmException("Izin penyedia berubah.")
                if (owner != prefs.recoveryScope() || name !in allowed || name !in prefs.providerLimit(owner) ||
                    (if (name == "groq") initialGroq != prefs.groqApiKey else initialGemini != prefs.geminiApiKey))
                    throw LlmException("Izin penyedia berubah. Permintaan dihentikan.")
            }
            val geminiKey = if ("gemini" !in allowed) "" else initialGemini.ifBlank {
                BuildConfig.GEMINI_API_KEY.takeIf {
                    it.isNotBlank() && !it.startsWith("DEFAULT_") && it != "your_api_key_here" && !it.startsWith("AQ.")
                } ?: ""
            }
            val groqKey = if ("groq" !in allowed) "" else initialGroq.ifBlank {
                BuildConfig.GROQ_API_KEY.takeIf {
                    it.isNotBlank() && !it.startsWith("DEFAULT_") && it != "your_api_key_here"
                } ?: ""
            }

            if (geminiKey.isNotBlank()) Redactor.registerSecret(geminiKey)
            if (groqKey.isNotBlank()) Redactor.registerSecret(groqKey)

            if (geminiKey.isBlank() && groqKey.isBlank()) {
                throw LlmException("API Key kosong. Buka Pengaturan aSu dan masukkan kunci Gemini atau Groq.")
            }

            if (geminiKey.isNotBlank()) {
                var geminiProducedOutput = false
                var shouldUseGroqFallback = false

                // Keep the provider flow upstream of catch so downstream collector failures
                // are never mistaken for Gemini transport failures.
                flow {
                    checkAttempt("gemini")
                    val provider = geminiProviderFactory(geminiKey)
                    checkAttempt("gemini")
                    val response = meter.measure {
                        if (forceJson) provider.streamJsonResponse(prompt, systemInstruction)
                        else provider.streamResponse(prompt, systemInstruction)
                    }
                    response.collect { chunk -> checkAttempt("gemini"); emit(chunk) }
                }
                    .onEach { chunk ->
                        if (chunk.isNotEmpty()) geminiProducedOutput = true
                    }
                    .catch { e ->
                        if (e is CancellationException) throw e

                        val safeMsg = Redactor.redact(e.message ?: "Gemini API error")
                        if (!turn.fallback || geminiProducedOutput || groqKey.isBlank()) {
                            if (geminiProducedOutput) {
                                throw LlmException(
                                    "Gemini stream terputus setelah respons parsial; respons provider tidak digabung. $safeMsg"
                                )
                            }
                            throw LlmException(safeMsg)
                        }

                        // Fallback is safe only before Gemini emits any content.
                        shouldUseGroqFallback = true
                    }
                    .collect { chunk -> emit(chunk) }

                if (!shouldUseGroqFallback) return@flow
            }

            var groqProducedOutput = false
            try {
                checkAttempt("groq")
                val provider = groqProviderFactory(groqKey)
                checkAttempt("groq")
                val response = meter.measure {
                    if (forceJson) provider.streamJsonResponse(prompt, systemInstruction)
                    else provider.streamResponse(prompt, systemInstruction)
                }
                response.collect { chunk ->
                    checkAttempt("groq")
                    if (chunk.isNotEmpty()) groqProducedOutput = true
                    emit(chunk)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                val safeMsg = Redactor.redact(e.message ?: "Groq API error")
                if (retryRateLimit && !groqProducedOutput && isRateLimitFailure(safeMsg) && turn.fallback && PayloadScope.of(prompt).fallback) {
                    var groqFallbackProducedOutput = false
                    var groqFallbackFailure: Throwable? = null
                    flow {
                        checkAttempt("groq")
                        val fallback = groqRateLimitFallbackFactory(groqKey, GroqProvider.RATE_LIMIT_FALLBACK_MODEL)
                        checkAttempt("groq")
                        val response = meter.measure {
                            if (forceJson) fallback.streamJsonResponse(prompt, systemInstruction)
                            else fallback.streamResponse(prompt, systemInstruction)
                        }
                        response.collect { checkAttempt("groq"); emit(it) }
                    }.onEach { if (it.isNotEmpty()) groqFallbackProducedOutput = true }
                        .catch { error ->
                            if (error is CancellationException) throw error
                            groqFallbackFailure = error
                        }.collect { emit(it) }

                    if (groqFallbackFailure == null) return@flow
                    if (groqFallbackProducedOutput) {
                        throw LlmException("Model alternatif Groq terputus setelah respons parsial; output tidak digabung.")
                    }

                    if (geminiKey.isNotBlank()) {
                        var geminiFallbackProducedOutput = false
                        var geminiFallbackFailure: Throwable? = null
                        flow {
                            checkAttempt("gemini")
                            val fallback = geminiRateLimitFallbackFactory(geminiKey)
                            checkAttempt("gemini")
                            val response = meter.measure {
                                if (forceJson) fallback.streamJsonResponse(prompt, systemInstruction)
                                else fallback.streamResponse(prompt, systemInstruction)
                            }
                            response.collect { checkAttempt("gemini"); emit(it) }
                        }.onEach { if (it.isNotEmpty()) geminiFallbackProducedOutput = true }
                            .catch { error ->
                                if (error is CancellationException) throw error
                                geminiFallbackFailure = error
                            }.collect { emit(it) }

                        if (geminiFallbackFailure == null) return@flow
                        if (geminiFallbackProducedOutput) {
                            throw LlmException("Gemini fallback terputus setelah respons parsial; output tidak digabung.")
                        }
                    }
                    // Gemini hanya disebut gagal bila benar-benar dikonfigurasi dan dicoba.
                    throw LlmException(
                        if (geminiKey.isNotBlank()) {
                            "Batas penggunaan Groq tercapai. Model alternatif Groq dan Gemini yang tersedia juga gagal; tugas kompleks belum dijalankan."
                        } else {
                            "Batas penggunaan Groq tercapai. Model alternatif Groq juga gagal; Gemini belum dikonfigurasi sehingga tidak dicoba. Tugas kompleks belum dijalankan."
                        }
                    )
                } else {
                    throw LlmException(
                        if (isRateLimitFailure(safeMsg)) "Batas penggunaan AI online sedang tercapai. Coba lagi setelah kuota tersedia."
                        else "Provider AI online sedang tidak tersedia."
                    )
                }
            }
        }.flowOn(Dispatchers.IO + turn)
    }

    private fun isRateLimitFailure(message: String): Boolean =
        message.contains("429") || message.contains("rate limit", ignoreCase = true)

    /** Observations and search snippets cannot revise the user's original selection. */
    internal suspend fun thinkForGoal(goal: String, prompt: String, systemInstruction: String,
                                      current: () -> Boolean = { true }): String {
        if (!PayloadScope.of(goal).documents && prompt != goal)
            throw LlmException("Dokumen dibatasi. Tidak mengirim konteks tambahan.")
        val original = GoalFrame.parse(goal)
        val turn = authorized(original.restrictedBy(GoalFrame.parse(prompt)),current)
        if (turn.providers.isEmpty() || !turn.current()) throw LlmException("Tujuan ini dibatasi ke perangkat.")
        return complete(turn,prompt,systemInstruction,false,ProviderMeter())
    }

    internal suspend fun complete(turn: RemoteTurn, prompt: String, system: String?, json: Boolean,
                                  meter: ProviderMeter, retryRateLimit: Boolean = true): String {
        val answer = StringBuilder()
        stream(prompt,system,json,meter,null,turn,retryRateLimit).collect { answer.append(it) }
        if (!turn.current()) throw LlmException("Izin atau sesi berubah.")
        return answer.toString()
    }

    suspend fun think(
        prompt: String,
        systemInstruction: String? = null,
        forceJson: Boolean = false,
        meter: ProviderMeter = ProviderMeter(),
        requiredProvider: String? = null
    ): String {
        val sb = StringBuilder()
        streamThink(prompt, systemInstruction, forceJson, meter, requiredProvider).collect { chunk ->
            sb.append(chunk)
        }
        return sb.toString()
    }
}


// Carries the original restriction across cold flows, derived prompts and alternate models.
internal class RemoteTurn(val providers: Set<String>, val fallback: Boolean, val scope: PayloadScope, val current: () -> Boolean) :
    kotlin.coroutines.AbstractCoroutineContextElement(Key) {
    fun mayRetrieveMemory() = providers.isNotEmpty() && !scope.local && scope.memory && current()
    companion object Key : kotlin.coroutines.CoroutineContext.Key<RemoteTurn>
}
