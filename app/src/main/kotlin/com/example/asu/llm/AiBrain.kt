package com.example.asu.llm

import com.example.asu.BuildConfig
import com.example.asu.prefs.UserPrefs
import com.example.asu.policy.Redactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
private fun UserPrefs.transport(name: String): (java.net.URL) -> java.net.HttpURLConnection {
    requireRemoteConsent()
    val owner = recoveryScope()
    return { url ->
        requireRemoteConsent()
        if (owner != recoveryScope() || name !in providerLimit(owner))
            throw LlmException("Sesi atau izin berubah.")
        (url.openConnection() as java.net.HttpURLConnection).apply { instanceFollowRedirects = false }
    }
}

class AiBrain(
    private val prefs: UserPrefs,
    private val geminiProviderFactory: (String) -> LlmProvider = { GeminiProvider(it, prefs.transport("gemini")) },
    private val groqProviderFactory: (String) -> LlmProvider = { GroqProvider(it, prefs.transport("groq")) },
    private val groqRateLimitFallbackFactory: (String, String) -> LlmProvider = { key, model ->
        GroqProvider(key, prefs.transport("groq"), model = model)
    },
    private val geminiRateLimitFallbackFactory: (String) -> LlmProvider = { key -> GeminiProvider(key) }
) {

    internal fun mandate(text: String, remember: Boolean): Set<String> {
        val owner = prefs.recoveryScope()
        val rule = TurnPolicy.allowed(text)
        val session = Regex("""(?i)\bsesi ini\b""").containsMatchIn(text)
        val persist = Regex("""(?i)\b(mulai sekarang|seterusnya|selalu|mulai hari ini)\b""").containsMatchIn(text)
        if (remember && (session || persist) && rule != TurnPolicy.providers) {
            val narrowed = rule intersect prefs.providerLimit(owner)
            if (!prefs.storeLimit(owner, session, narrowed)) return emptySet()
        }
        return rule intersect prefs.providerLimit(owner)
    }

    fun streamThink(
        prompt: String,
        systemInstruction: String? = null,
        forceJson: Boolean = false,
        meter: ProviderMeter = ProviderMeter(),
        requiredProvider: String? = null
    ): Flow<String> {
        val owner = prefs.recoveryScope()
        val allowed = TurnPolicy.allowed(prompt) intersect prefs.providerLimit(owner) intersect
            (requiredProvider?.let { setOf(it) } ?: TurnPolicy.providers)
        return flow {
            if (allowed.isEmpty()) throw LlmException("Pengiriman ke penyedia dibatasi.")
            val initialGemini = prefs.geminiApiKey
            val initialGroq = prefs.groqApiKey
            fun checkAttempt(name: String) {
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
                    val response = meter.measure {
                        if (forceJson) provider.streamJsonResponse(prompt, systemInstruction)
                        else provider.streamResponse(prompt, systemInstruction)
                    }
                    response.collect { chunk -> emit(chunk) }
                }
                    .onEach { chunk ->
                        if (chunk.isNotEmpty()) geminiProducedOutput = true
                    }
                    .catch { e ->
                        if (e is CancellationException) throw e

                        val safeMsg = Redactor.redact(e.message ?: "Gemini API error")
                        if (geminiProducedOutput || groqKey.isBlank()) {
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
                val response = meter.measure {
                    if (forceJson) provider.streamJsonResponse(prompt, systemInstruction)
                    else provider.streamResponse(prompt, systemInstruction)
                }
                response.collect { chunk ->
                    if (chunk.isNotEmpty()) groqProducedOutput = true
                    emit(chunk)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                val safeMsg = Redactor.redact(e.message ?: "Groq API error")
                if (!groqProducedOutput && isRateLimitFailure(safeMsg)) {
                    var groqFallbackProducedOutput = false
                    var groqFallbackFailure: Throwable? = null
                    flow {
                        checkAttempt("groq")
                        val fallback = groqRateLimitFallbackFactory(groqKey, GroqProvider.RATE_LIMIT_FALLBACK_MODEL)
                        val response = meter.measure {
                            if (forceJson) fallback.streamJsonResponse(prompt, systemInstruction)
                            else fallback.streamResponse(prompt, systemInstruction)
                        }
                        response.collect { emit(it) }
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
                            val response = meter.measure {
                                if (forceJson) fallback.streamJsonResponse(prompt, systemInstruction)
                                else fallback.streamResponse(prompt, systemInstruction)
                            }
                            response.collect { emit(it) }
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
        }.flowOn(Dispatchers.IO)
    }

    private fun isRateLimitFailure(message: String): Boolean =
        message.contains("429") || message.contains("rate limit", ignoreCase = true)

    /** Observations and search snippets cannot revise the user's original selection. */
    internal suspend fun thinkForGoal(goal: String, prompt: String, systemInstruction: String): String {
        val permitted = mandate(goal, remember = false)
        if (permitted.isEmpty()) throw LlmException("Tujuan ini dibatasi ke perangkat.")
        return think(prompt, systemInstruction, requiredProvider = permitted.singleOrNull())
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
