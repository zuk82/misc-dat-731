package com.example.asu.chat

internal class RemediationFaults {
    internal fun beforePlannerRead() = Unit
    internal fun beforeLedgerRead() = Unit
    internal fun beforeArchive() = Unit
    internal fun beforeIntentWrite() = Unit
    internal fun beforeTransitionRevoking() = Unit
    internal fun beforeRevoke(@Suppress("UNUSED_PARAMETER") id: String) = Unit
    internal fun beforeRevocationVerify() = Unit
    internal fun beforePerOperationPersist() = Unit
    internal fun beforeRevalidation() = Unit
    internal fun beforePlannerCas() = Unit
    internal fun beforeAuditFinal() = Unit
    internal fun beforeCommit() = Unit
}
