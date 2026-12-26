package com.example.asu.core

/** Narrow command boundary for the explicitly selected local specialist route. */
interface SpecialistCommandPort : AutoCloseable {
    suspend fun respond(message: String): String?
    override fun close()
}
