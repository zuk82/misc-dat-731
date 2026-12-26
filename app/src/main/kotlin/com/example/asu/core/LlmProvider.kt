package com.example.asu.core

import kotlinx.coroutines.flow.Flow

/** Provider-neutral contract shared by the LLM router and specialist runtime. */
interface LlmProvider {
    suspend fun generateResponse(prompt: String, systemInstruction: String? = null): String
    fun streamResponse(prompt: String, systemInstruction: String? = null): Flow<String>

    /** Native JSON mode where supported; compatibility providers may use their normal stream. */
    fun streamJsonResponse(prompt: String, systemInstruction: String? = null): Flow<String> =
        streamResponse(prompt, systemInstruction)
}
