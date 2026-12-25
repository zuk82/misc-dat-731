package com.example.asu.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * E's structured projection of a consumed D attestation.
 *
 * Stored in the canonical asu_memory.db. It contains only redacted action metadata
 * and D provenance: no raw evidence, prompt, notification text, route guess,
 * strategy guess, or inferred execution latency.
 */
@Entity(
    tableName = "d_verified_action_experiences",
    indices = [
        Index(value = ["profile_digest", "authorization_generation", "verified_at"]),
        Index(value = ["provider_package", "provider_install_time", "provider_version", "action"])
    ]
)
data class DVerifiedActionExperienceEntity(
    @PrimaryKey
    @ColumnInfo(name = "fact_key")
    val factKey: String,
    /** Stable profile scope; allows learning to continue across conversation sessions. */
    @ColumnInfo(name = "profile_digest")
    val profileDigest: String,
    @ColumnInfo(name = "scope_digest")
    val scopeDigest: String,
    @ColumnInfo(name = "action")
    val action: String,
    @ColumnInfo(name = "target_summary")
    val targetSummary: String,
    @ColumnInfo(name = "target_package")
    val targetPackage: String?,
    @ColumnInfo(name = "provider_package")
    val providerPackage: String?,
    @ColumnInfo(name = "provider_install_time")
    val providerInstallTime: Long?,
    @ColumnInfo(name = "provider_version")
    val providerVersion: String?,
    @ColumnInfo(name = "authorization_generation")
    val authorizationGeneration: Long,
    @ColumnInfo(name = "evidence_digest")
    val evidenceDigest: String,
    @ColumnInfo(name = "verified_at")
    val verifiedAt: Long,
    @ColumnInfo(name = "issued_at")
    val issuedAt: Long,
    /** D ticket expiry metadata, not an E retention deadline. */
    @ColumnInfo(name = "attestation_expires_at")
    val attestationExpiresAt: Long,
    @ColumnInfo(name = "recorded_at")
    val recordedAt: Long
)
