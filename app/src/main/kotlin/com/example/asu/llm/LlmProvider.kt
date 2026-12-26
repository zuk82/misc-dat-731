package com.example.asu.llm

import kotlinx.coroutines.flow.Flow

interface LlmProvider {
    suspend fun generateResponse(prompt: String, systemInstruction: String? = null): String
    fun streamResponse(prompt: String, systemInstruction: String? = null): Flow<String>

    /** Native JSON mode where supported; compatibility providers may use their normal stream. */
    fun streamJsonResponse(prompt: String, systemInstruction: String? = null): Flow<String> =
        streamResponse(prompt, systemInstruction)
}

class LlmException(message: String) : Exception(message)
