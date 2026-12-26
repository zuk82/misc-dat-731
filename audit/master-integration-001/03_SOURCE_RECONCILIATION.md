# Source reconciliation — CONTINUATION-006
Date: 2026-12-25 | Source HEAD: b5e42a2 (prod source cdc98be) | main unchanged: 51c77df
## P0 (historical, retained)
CI #534 root cause: AsuChatOrchestrator referenced an undeclared TAG; orchestrator and StageChainStore
referenced dAttestationOperationIds absent from the ChainState model. Intervening code supplied the
declarations and preserved serialized operation identity; CI #536 on 6537215f confirmed compile/build.
No identity was deleted to force a green build.
## CP08 durable revocation fence (c0d190c, cdc98be — audited this continuation)
Reuses the existing Room stage_chain_state; no schema bump and no second authority ledger.
- markRevocationPending persists closed=true + revocationPending=true BEFORE any D revoke.
- It unions operation IDs from every persisted snapshot of the logical chain, plus each snapshot taskId,
  plus the caller-supplied IDs.
- latest() blocks every snapshot of a chain when any snapshot carries the marker.
- pendingRevocations() is retried before automatic recovery in resumePendingWork.
- clear() retires ordinary snapshots first and the pending marker last, via CAS ordering, and preserves
  proven-outcome evidence for a SUCCEEDED row.
- Preference cache (StageChainStore) is removed only after the Room CAS succeeds; it is never authoritative.
## Verified-safe design decisions (not changed)
- Eager D revoke on a FAILED fence is safe because revocation is terminal: AttestationAuthority.beginAttempt
  returns null for CANCELLED/REVOKED operations and issue() blocks unconfirmed-cancelled operations, so a
  later resume of that chain cannot mint a false PROVEN.
- pendingRevocations() returning empty on a Room read exception cannot unblock recovery, because latest()
  reads the same table and also returns empty on failure, and any closed+pending row is filtered out of
  latest() regardless.
## Residual source gap found (documented, not patched)
If a pending-marker row's JSON becomes corrupt AFTER fencing, decode() returns null, the row is dropped from
blockedChainIds, and sibling decodable snapshots of that chain would look recoverable. Revocation stays
terminal, so this is a zombie-resume risk, not a false-success risk. Closing it needs a durable chain/task
association outside the JSON. Tracked in 15.
## CP09 / CP10 (confirmed by inspection this continuation)
CP09: TwoBrainRouter -> SpecialistCommandPort -> LocalTextReview -> /cek-teks is read-only; LocalTextReview
calls consultBatch() only and never proposalGate(). ProposalGate/DOperationClaimAuthority/DTaskScopedOpenAppBroker
exist and are fail-closed, but no production caller drives a proposal to the official dispatcher.
CP10: READY-only priority CAS, EV-04 and ResumePolicy remain. No Emergency Stop / global dispatch barrier
exists anywhere in app/src/main (grep returns no match).
## CP11 / CP12
Registers unchanged (see 18). Current SHA has no official CI; #537/#538/#539 and dispatch 51742431616 lacked
runner allocation. #536 applies only to predecessor 6537215f. Local compile/suite/APK evidence is recorded
in 08 and must not be reported as CI.
