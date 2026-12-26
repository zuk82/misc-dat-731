package com.example.asu.chat

internal class RemediationFaults {
    internal var beforePlannerRead: suspend () -> Unit = {}
    internal var beforeLedgerRead: suspend () -> Unit = {}
    internal var beforeArchive: suspend () -> Unit = {}
    internal var beforeIntentWrite: suspend () -> Unit = {}
    internal var beforeTransitionRevoking: suspend () -> Unit = {}
    internal var beforeRevoke: suspend (String) -> Unit = {}
    internal var beforeRevocationVerify: suspend () -> Unit = {}
    internal var beforePerOperationPersist: suspend () -> Unit = {}
    internal var beforeRevalidation: suspend () -> Unit = {}
    internal var beforePlannerCas: suspend () -> Unit = {}
    internal var beforeAuditFinal: suspend () -> Unit = {}
    internal var beforeCommit: suspend () -> Unit = {}
}
