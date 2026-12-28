package com.example.asu.core

import android.content.Context

object MemoryCategories {
    const val PREFERENCE = "PREFERENCE"
    const val DECISION = "DECISION"
    const val TASK_MEMORY = "TASK_MEMORY"
    const val FACT = "FACT"
}

object MemoryProvenance {
    const val USER_STATED = "USER_STATED"
    const val ACTION_OBSERVED = "ACTION_OBSERVED"
    const val D_ATTESTED_ACTION = "D_ATTESTED_ACTION"
    const val INFERENCE = "INFERENCE"
    const val LEGACY_UNVERIFIED = "LEGACY_UNVERIFIED"
}

object MemoryVerification {
    const val VERIFIED = "VERIFIED"
    const val UNVERIFIED = "UNVERIFIED"
    const val SUPERSEDED = "SUPERSEDED"
    const val REFUTED = "REFUTED"
}

data class DVerifiedExperienceRequest(
    val handle: String, val operationId: String, val taskId: String, val stepId: String,
    val action: String, val target: String, val targetPackage: String?, val grantId: String?,
    val authorizationGeneration: Long, val profileId: String, val profileSessionId: String,
    val profileGeneration: Long
)

data class MemoryFactSummary(
    val factKey: String,
    val factValue: String,
    val category: String,
    val verificationStatus: String
)

/** Safe E read model. Raw task/attempt IDs and D evidence digests never leave the Room boundary. */
data class DVerifiedExperienceSummary(
    val action: String,
    val target: String,
    val targetPackage: String?,
    val providerPackage: String?,
    val providerInstallTime: Long?,
    val providerVersion: String?,
    val verifiedAt: Long
)

/**
 * Application-facing memory contract. Feature layers depend on this interface,
 * never on Room-backed ActiveMemoryManager or its implementation package.
 */
interface ActiveMemoryContext {
    /** Opt-in projection. A local inspection implementation does not imply permission to export. */
    suspend fun retrieveForExport(query: String, limit: Int = 8): String = ""
    suspend fun retrieveRelevantContext(query: String, limit: Int = 8): String
    suspend fun saveStructuredFact(
        key: String,
        value: String,
        category: String = MemoryCategories.FACT,
        source: String = MemoryProvenance.USER_STATED,
        verificationStatus: String = MemoryVerification.VERIFIED,
        confidence: Double = 1.0
    ): MemoryFactSummary
    suspend fun saveStructuredPreference(key: String, value: String): MemoryFactSummary
    suspend fun listMemorySummaries(limit: Int = 100): List<MemoryFactSummary>
    suspend fun isMemoryEnabled(): Boolean
    suspend fun setMemoryEnabled(enabled: Boolean): Boolean
    /** Delete one user-visible memory record from the single Room memory bank. */
    suspend fun deleteMemory(key: String): Boolean
    /** Delete all active-memory records; chat history and task planner records are separate. */
    suspend fun clearMemories(): Int
    suspend fun persistDVerifiedExperience(context: Context, request: DVerifiedExperienceRequest): Boolean = false

    /** Capture E's Room consent epoch before a D attempt is dispatched. */
    suspend fun captureMemoryConsentGeneration(): Long? = null

    /** Persist the pre-dispatch consent epoch against D's opaque attempt handle. */
    suspend fun registerDExperienceConsentSnapshot(attemptId: String, generation: Long): Boolean = false

    /** Returns only current-scope, current-authorization D-attested experience metadata. */
    suspend fun listDVerifiedExperiences(
        providerPackage: String? = null,
        providerInstallTime: Long? = null,
        providerVersion: String? = null,
        action: String? = null,
        targetPackage: String? = null,
        limit: Int = 8
    ): List<DVerifiedExperienceSummary> = emptyList()
}
