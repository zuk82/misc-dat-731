# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08D — COMPLETE (source + tests + CI)

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD | `f0fc1164c298c7f69132d8486e82f5d906656a6e` |
| CI run | [#7](https://github.com/zuk82/misc-dat-731/actions/runs/51823666732) — **SUCCESS** on `f0fc116` |
| Tests (CI + local) | 85 tests / 9 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17863750377`, 31,420,324 bytes, SHA-256 `576a652cbdd9eae2133b3790c703e410818bca9c1a9f223511e89219907ea012` |
| Physical device | NOT_RUN |

## CP-08D status: PASS_LOCAL + PASS_CI (not independently accepted)

Root cause: every method dropped rows with `mapNotNull` when the non-empty checkpoint
could not be decoded or its identity disagreed with the owning Room row. A valid sibling of
the same chain therefore stayed eligible for automatic resume, `pendingRevocations()` could
read as "nothing to revoke", `markRevocationPending()` could answer
`NO_DURABLE_CHECKPOINT`, and `clear()` could return `true` over unreadable evidence.

Fix (`f0fc116`): one integrity classifier (`Absent` / `Valid` / `Corrupt`) shared by
`latest()`, `pendingRevocations()`, `markRevocationPending()` and `clear()`.

| Method | Corrupt non-empty row | Durable read/write failure |
|---|---|---|
| `latest()` | empty result; pref pruning skipped | empty result |
| `pendingRevocations()` | `PendingRevocationScan(blocked = true)` | `blocked = true` |
| `markRevocationPending()` | `FAILED` | `FAILED` |
| `clear()` | `false`; rows preserved | `false`; CAS exceptions no longer escape |

`resumePendingWork()` retries readable revocations, then returns before any automatic
recovery while `blocked` is set. The old heuristic comparing planner `taskId` against the D
operation-id set (`undecodableOwner`) is removed; the barrier no longer depends on that
namespace overlap.

Regression tests (`StageChainCheckpointRepositoryTest`, real Room database, 11 cases):

1. `normalValidCheckpointsSelectLatestStage`
2. `malformedSiblingBlocksRecoveryOfOtherwiseValidChain`
3. `malformedPendingRevocationIsNotSilentlySkipped`
4. `plannerRowTaskIdentityMismatchBlocksRecovery`
5. `goalMismatchBlocksRecovery`
6. `clearCannotReportSuccessWhileCorruptEvidenceRemains`
7. `blankCheckpointIsTreatedAsAbsentNotCorrupt`
8. `validCheckpointStillFencesEveryPersistedOperationId`
9. `blockedCheckpointIsNotOfferedForAutomaticContinuation`
10. `daoReadFailureNeverBecomesFalseRecoveryOrRevocation`
11. `daoWriteFailureNeverReportsFencedOrCleared`

The DAO failure cases use `PlannerDao by delegate` wrappers that fail loudly on exactly one
method, so no silent no-op implementation is involved.

## Known limitation introduced by design

A corrupt row has no readable chain identity, so any chain could be its sibling. The
repository therefore suspends automatic stage-chain recovery for **all** chains until the
row is inspected. That is the mandated "block rather than guess" trade-off, and the row is
preserved, not erased. There is **no remediation path** yet for an owner to inspect or
retire a corrupt checkpoint — that is the first follow-up, and it needs its own
authorization because it touches durable evidence handling.

## Next actions (each needs separate authorization)

1. Corrupt-checkpoint inspection/remediation path (owner-visible, evidence-preserving).
2. CP-08A profile isolation — `FactEntity` has no owning-profile column; needs Room
   `14 → 15` and a rebuild that keeps the `memory_facts` triggers active.
3. CP-08E Room migration tests (`11→14`, then `14→15`) against real SQLite.
4. CP-09 production proposal→dispatch bridge; CP-10 dashboard controls and global
   Emergency Stop (both still blocked pending authorization).
5. CP-11 / CP-12 reconciliation; physical-device matrix is a separate stage.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance. Release remains HOLD.
