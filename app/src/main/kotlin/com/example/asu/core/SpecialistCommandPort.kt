package com.example.asu.core

/** Narrow command boundary for the explicitly selected local specialist route. */
data class SpecialistAnswer(val text: String, val valid: Boolean, val starts: Map<String, Int>? = null)

interface SpecialistCommandPort : AutoCloseable {
    suspend fun respond(message: String): String?
    suspend fun assess(message: String): SpecialistAnswer? =
        respond(message)?.let { SpecialistAnswer(it, false) }
    override fun close()
}
