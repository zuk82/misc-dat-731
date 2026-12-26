# CP-08 — D × E1 acceptance matrix — CONTINUATION-006
Date: 2026-12-25 | Source HEAD: b5e42a2 (prod source cdc98be) | Status: PARTIAL
## Production path
MultiStepPlanner creates D attempts for eligible goal-outcome steps, binds identity to PlanStep, derives
proof from canonical OutcomeEvidence, and issues/consumes through D. E1 projects via
ActiveMemoryContext.persistDVerifiedExperience with a Room-backed single-use permit
(DVerifiedMemoryWritePermitEntity) and a PERSISTED acknowledgement inside the pending-projection gate.
Identity is validated field-by-field against D's ConsumedAttestation, including provider package/install
time/version, grant, authorization generation, profile, session and profile generation.
## Revocation fence — now locally tested
Relevant production files: StageChainCheckpointRepository.kt, AsuChatOrchestrator.kt, TaskUiActions.kt,
StageChainStore.kt. Existing Room stage_chain_state is reused; no schema migration, no second authority
ledger. Stop flow stores closed=true + revocationPending=true, unions operation IDs from every persisted
snapshot, blocks all snapshots of the chain from latest(), retries pending revocations before recovery, and
clears only after D confirms all IDs. Preference cache is never authoritative.
| Required property | How proven | Status |
|---|---|---|
| Chain closed+pending before D revoke | markRevocationPending writes marker, then caller revokes | LOCAL PASS |
| All operation IDs from every snapshot retained | pendingRevocationIsRoomDurable... + restart test | LOCAL PASS |
| Pending marker blocks all snapshots of the chain | latest() blockedChainIds | LOCAL PASS |
| Failed Room read never clears fence | roomReadFailureCannotFenceAndKeepsRecoveryBlocked | LOCAL PASS |
| Failed Room write never looks fenced | failedRoomWriteLeavesTheChainUnfencedAndRecoverable | LOCAL PASS |
| Failed/partial D revoke never clears fence | retireStoppedStageChain returns false unless all confirmed | LOCAL PASS (code) |
| Clear only after all D revocations confirmed | identitySetConfirmed + revoked gate | LOCAL PASS |
| CAS conflict cannot silently drop marker | lostCompareAndSetRaceIsRetried... + failedCheckpointClearRetains... | LOCAL PASS |
| Preference cache not authority | removeChain only after Room CAS success | LOCAL PASS |
| Pending retried before recovery after restart | resumePendingWork retry loop precedes latest() | LOCAL PASS |
| Late callback cannot revive revoked attempt | revocation terminal; uiStop... tests | LOCAL PASS |
| Current-stage cancel revokes earlier stages | uiStopRevokesEveryDOperationIdPersistedByStageChain | LOCAL PASS |
| Successful proof survives scheduling cleanup | clearRetiresSchedulingMetadataWithoutDestroyingProvenEvidence | LOCAL PASS |
## Residual gaps (not defects found; coverage still open)
- Eager D revoke on a FAILED fence is retained deliberately. Revocation is terminal
  (beginAttempt refuses CANCELLED/REVOKED), so a later resume cannot mint a false PROVEN. Not changed.
- A marker row whose JSON becomes corrupt after fencing loses its chainId association; other decodable
  snapshots of that chain would then look recoverable. Revocation stays terminal, so this is a zombie-resume
  risk, not a false-success risk. Documented in 15; needs an out-of-band chain/task association to close.
- Positive planner->D->E1 end-to-end, idempotent replay, async callback, approval resume and process-death
  matrix are still NOT_VERIFIED at runtime (they need the official CI runner or a device).
