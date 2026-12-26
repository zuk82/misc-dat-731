# aSu INT005A — Executor & Auditor Entry Point

**Document role:** mandatory orientation for every future executor, reviewer and auditor working from this public snapshot.  
**Last context refresh:** 25 December 2026.  
**Workspace:** `zuk82/misc-dat-731`  
**Active branch:** `development/executor2-stage-e`  
**Protected branch:** `main` — do not modify under this mandate.

## 1. Read order and authority

Read these documents in order before changing source or making an audit decision:

1. [Master Blueprint Handoff Roadmap v4.0](MASTER_BLUEPRINT_HANDOFF_ROADMAP_v4.0.md) — governing project roadmap, architecture, checkpoints, security invariants, acceptance gates and status vocabulary.
2. [Master Selective Integration Strategy R4 v3.0](MASTER_SELECTIVE_INTEGRATION_STRATEGY_R4_v3.0.md) — detailed integration decisions, conflict register, blueprint reconciliation and test/verification guidance.
3. The currently active continuation/work order and the latest `NEXT_ACTION.md` or checkpoint handoff, when present.
4. Actual source at the verified HEAD, current CI raw logs/XML and artifacts.

Authority order: explicit current Project Owner direction and authorization → Master Blueprint v4.0 → R4 v3.0 and original work-order requirements → active continuation/work order → checkpoint reports. Source and test evidence determine actual implementation status; a report never overrides contradictory source or fresh evidence. When two requirements conflict, do not silently invent a new rule: preserve safety, document the conflict and request a Project Owner decision when the conflict changes scope or acceptance.

## 2. Project identity and repository boundaries

This repository is a **standalone public development snapshot**, not a replacement for the private project repositories and not an accepted production release.

- Snapshot repository: `zuk82/misc-dat-731`.
- Source lineage: snapshot from the private working source `asu572/aSuu-v2` at source commit `cdc98be44bf0fa38da0e5ada07ae0c81b8d3fd0c`; the snapshot has a separate Git history.
- Active isolated work branch: `development/executor2-stage-e`.
- Protected public `main`: preserve unchanged. Its HEAD was verified as `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` when this documentation commit was published; re-check live SHA before and after any later work.
- The private backup and private source/fork are out of scope for this public-snapshot mandate. Do not write to, merge into, force-push, delete branches from, or trigger workflows in those repositories.
- Commit coherent work only to `development/executor2-stage-e`; verify the resulting remote HEAD. No force-push, reset, unauthorized PR/merge, production release or deletion.
- Keep GitHub Free usage economical. The current Android workflow is manually dispatched; do not create duplicate runs or push-triggered workflows merely for convenience. Run it only when a coherent code checkpoint is ready and record the exact tested SHA.

The public repository's `main` is a preserved snapshot baseline. A branch name or file path in an older private-source document is historical context, not authorization to work in that private repository.

## 3. Mission and intended character

The authoritative Master Vision is the source of truth:

> aSu is an Android AI Agent that understands the user's goal, plans the work, chooses an action route, executes the task, verifies the outcome, recovers from failure and learns from experience safely.

The working character requested by the Project Owner is: **flexible in thinking, disciplined in acting**.

- Flexibility means understanding intent beyond rigid wording, considering viable strategies, adapting to observed conditions, and continuing with safe, authorized alternatives when a route is unavailable.
- Discipline means respecting the canonical policy and authorization, using truthful evidence, preventing duplicate/uncertain actions, respecting cancellation and revocation, and reporting only what actually happened.
- Do not become so rigid that safe and useful execution is abandoned unnecessarily.
- Do not become so permissive that assumptions are presented as facts, unauthorized fallbacks occur, or success is claimed without proof.

This is a behavioral interpretation of the existing Master Vision, not a replacement philosophy, new pillar set or alternate roadmap.

## 4. Architecture and ownership boundaries

Preserve the architecture in the Master Blueprint. Key ownership boundaries:

- **D — Universal App Control:** owns authoritative action/goal outcome decisions and evidence. Dispatch, callback, screen change or app opening is not automatically goal completion.
- **E / E1 — Situation Awareness & Dual Memory:** owns situational context, history, privacy and eligible persistence/consumption of verified experience. E must not mint, loosen or independently re-validate D's action evidence.
- **Room:** canonical Android production memory store for the integrated path. Keep the existing Room-backed `ActiveMemoryManager` / `DVerifiedMemoryWriteDao` route. Do not wire the separate file/Properties-based `AdaptiveMemory` store into Android as a second production memory engine.
- **D attestation ledger:** the durable D authorization/evidence ledger is a separate authority mechanism, not a second memory database. Preserve its one-time consumption, revocation and pending-projection gate.
- **Canonical policy/authorization:** all routes and specialists remain subject to the same policy, approval, grant and permission authorities. No parallel authorization ledger, validator, resolver, dispatcher, scheduler or memory engine.
- **F — Multi-Agent:** consultation and delegation may extend capability but cannot bypass D's authority or E's privacy/scope boundaries.
- **G — Dashboard & Autonomy:** UI reflects real engine state; it must not invent liveness, verification or execution state.
- Preserve all existing supported action routes and Shell/Termux compatibility. A route fallback must be allowed by policy and the target; never silently replace a required route.

For D→E verified experience, preserve operation/task/step/attempt identity and all applicable action, target, capability, grant, authorization-generation, profile/session, provider identity/version and time bindings. Consume authoritative evidence at most once. Enforce consent generation, scope, expiry, cancellation and revocation at the final write boundary. Only D-verified experience may become proven task memory. Do not synthesize unavailable evidence fields such as a provider route/strategy or actual duration.

## 5. Current authorized development slice

The immediate authorized continuation in this branch is to finish and verify the existing **D → E → Room contract and Android host wiring**, then continue the remaining Master roadmap work. This is continuation of existing work, not a restart of historical E-001 through E-003.

Preserve existing implementation and tests. Diagnose each failure from the actual log and source, fix the root cause, and add only the minimum regression coverage needed. Do not weaken assertions, delete tests, or replace production behavior with test-only authority.

Known production route to preserve:
`MultiStepPlanner / AsuChatOrchestrator → AttestationAuthority (D) → ActiveMemoryManager → DVerifiedMemoryWriteDao → Room`.
Use the real production call sites and the canonical D authority. Keep Room as the only canonical Android memory store; file-backed adaptive-memory code is not a second production path.

## 6. Current checkpoint snapshot

As of the last executor checkpoint (CP-08D-OR1):

| Item | Verified state |
|---|---|
| Branch HEAD (docs) | `8b2f53673b78be60675c819a76597bb8f7e12efe` |
| Latest source-code change | `8b2f536` (CP-08D-OR1 owner remediation for corrupt checkpoints), `ca40754` (CP-08A-R1A settings profile-safe actions), `b22cfff` (CP-08A-R1 isolation hardening + v15→v16), `785b1c2` (profile-owned memory + v14→v15), `3ad5975` (lossless long + monotonic sequence), `7d3623d` (absent-vs-null + binding structure), `4370cbc` (strict persisted checkpoint + unified inspection), `f0fc116` (fail-closed corrupt checkpoint), `9d09de5` (startup outbox recovery), `47a4c3a` (D→E projection gate), `bef9781` (`FakeFactDao` contract) |
| Last completed Android workflow | [Run #14](https://github.com/zuk82/misc-dat-731/actions/runs/51906682448), tested commit `8b2f53673b78be60675c819a76597bb8f7e12efe` |
| Workflow result | **SUCCESS** — tests, debug signing, APK build and upload all passed |
| Unit/Robolectric tests | **PASS_LOCAL + CI** on `8b2f536`: 177 tests, 17 classes, 0 failures/errors/skips |
| Debug APK | artifact `17895677154` (`misc-dat-731-debug-apk`), ZIP 16,108,710 bytes (digest `sha256:94a570701c044512a3d1a403d3c21b1fcf18ad0e4f9945e54418417f2bd38b8a`); `app-debug.apk` 31,552,008 bytes, SHA-256 `e3ea41d6bb7164a7bb83ed564a2256149aa5c072a52db755ed5cf59cd1d33e0c` |
| Protected `main` | `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` — unchanged |
| Physical Android device | NOT_RUN |

### Run history (each result is bound to its own SHA)

- [Run #3](https://github.com/zuk82/misc-dat-731/actions/runs/51810951207), `afff1ef0` — **FAIL**: `FakeFactDao` lacked `clearAllDVerifiedMemoryPermits()`.
- [Run #4](https://github.com/zuk82/misc-dat-731/actions/runs/51811989246), `1571e069` — **FAIL**: `FakeFactDao` still lacked `clearAllFactRows(): Int`; APK skipped. A genuine test-compilation failure, not a runner issue.
- [Run #5](https://github.com/zuk82/misc-dat-731/actions/runs/51820732272), `47a4c3a` — **SUCCESS**.
- [Run #6](https://github.com/zuk82/misc-dat-731/actions/runs/51821521358), `9d09de5` — **SUCCESS** (adds CP-08C startup recovery).
- [Run #7](https://github.com/zuk82/misc-dat-731/actions/runs/51823666732), `f0fc116` — **SUCCESS** (adds CP-08D fail-closed corrupt checkpoint).
- [Run #8](https://github.com/zuk82/misc-dat-731/actions/runs/51825980013), `4370cbc` — **SUCCESS** (adds CP-08D-R1 strict checkpoint integrity).
- [Run #9](https://github.com/zuk82/misc-dat-731/actions/runs/51827431008), `7d3623d` — **SUCCESS** (adds CP-08D-R2 null semantics + binding structure).
- [Run #10](https://github.com/zuk82/misc-dat-731/actions/runs/51829583859), `3ad5975` — **SUCCESS** (adds CP-08D-R2A lossless long + monotonic sequence).
- [Run #11](https://github.com/zuk82/misc-dat-731/actions/runs/51846982113), `785b1c2` — **SUCCESS** (adds CP-08A profile ownership + CP-08E v14→v15 migration).
- [Run #12](https://github.com/zuk82/misc-dat-731/actions/runs/51868024479), `b22cfff` — **SUCCESS** (adds CP-08A-R1 isolation hardening + v15→v16).
- [Run #13](https://github.com/zuk82/misc-dat-731/actions/runs/51884436358), `ca40754` — **SUCCESS** (adds CP-08A-R1A settings profile-safe actions).
- [Run #14](https://github.com/zuk82/misc-dat-731/actions/runs/51906682448), `8b2f536` — **SUCCESS** (adds CP-08D-OR1 owner remediation for corrupt checkpoints, schema 17).

### CP-07 root cause and correction

`FakeFactDao` implemented only 9 of the 14 `FactDao` abstract members, and it also
re-implemented the DAO's default bodies locally. Kotlin reports one missing member per
build, which is why run #3 and run #4 each surfaced a different method. `bef9781`
implements the primitives (`insertFactRow`, `deleteFactRow`, `clearAllFactRows`,
`deleteDVerifiedExperienceForFact`, `clearAllMemoryConsentSnapshots`,
`rotateConsentGenerationForClear`) and removes the local copies of `insertFact`,
`deleteFact`, `deleteFactAndCount`, `clearAllFacts`, so the production default bodies
now execute against the fake. Production DAO logic was not modified.

`47a4c3a` fixes the first runtime failure the suite exposed once it could compile:
`saveDVerifiedExperienceCore` discarded the pending D projection on *every* validation
failure, including a mismatch between the authoritative claim and the caller-supplied
binding. A wrong caller binding (stale provider version) therefore destroyed a valid,
consented D claim, so outbox recovery could never publish it. Claim-level failures
(consumer, outcome, authorization generation, evidence digest, expiry) still discard;
a caller binding mismatch now rejects the write and leaves the claim `PENDING`.

### CP-08C — startup outbox recovery

`recoverDVerifiedExperienceOutbox` was called only from `handleMessageInHistoryScope`, so a
D-verified experience consumed just before process death stayed unprojected until the
user sent another chat message. `9d09de5` calls it from the existing startup coordinator
(`PendingWorkResumer`) after `recoverInterruptedTasks`, reusing the same
`ActiveMemoryManager`, Room store and D ledger. No new scheduler or recovery manager.
A `PERSISTED` claim is no longer pending, so a repeated startup projects nothing; a
failure leaves the claim `PENDING` and is logged as `DEFERRED`, never as success.

### CP-08D — corrupt stage-chain checkpoints fail closed

One integrity classifier (`Absent` / `Valid` / `Corrupt`) now governs all four methods.
Blank state stays absent; a non-empty row that cannot be decoded, or whose decoded
identity disagrees with its owning Room row (`taskId`, `goal`), is `Corrupt`. Because a
corrupt row carries no readable chain identity, any chain could be its sibling, so
ownership cannot be proven and the repository blocks instead of guessing.

| Method | Corrupt row | Durable read/write failure |
|---|---|---|
| `latest()` | empty result; pref pruning skipped | empty result |
| `pendingRevocations()` | `PendingRevocationScan(blocked = true)` | `blocked = true` |
| `markRevocationPending()` | `FAILED` | `FAILED` |
| `clear()` | `false`, rows preserved | `false` |

`resumePendingWork()` retries the revocations it can still read, then refuses automatic
recovery while durable revocation state is uncertain. `retireStoppedStageChain()` still
attempts the D revocation but can no longer report confirmation. The old
`undecodableOwner` heuristic that tested planner `taskId` membership in the D
operation-id set is gone.

Operational consequence to record honestly: because ownership is unknowable, one corrupt
row suspends automatic stage-chain recovery for every chain until an owner inspects and
clears it. That is the mandated trade-off (block rather than guess), and the corrupt row
is deliberately preserved rather than erased. No remediation path for a corrupt row is
implemented yet.

### CP-08D-R1 — a parseable checkpoint is not automatically a valid one

`StageChainStore.fromJson` used permissive `opt*` defaults, so `{taskId, goal}` alone
decoded as `VALID`, a missing `savedAt` became "now", and a malformed
`dAttestationOperationIds` degraded to `setOf(taskId)` — understating the D revocation set.

Required fields now throw unless present, correctly typed and plausible: `taskId`, `goal`,
`wantsContinue`, `stage` (>=1), `repairsLeft`/`checksLeft` (>=0), `notes`, `savedAt` (>0).
Present-but-malformed values are corruption: non-string text fields, non-integral numbers,
non-boolean `closed`/`revocationPending`, operation-id collections that are not non-empty
arrays of non-blank strings, and structurally incomplete `evidenceBinding`.

Defaults remain only where the code documents an older format: `chainId`->`taskId`,
`requestSequence`->0, `dAttestationOperationIds`->task identity, and the additive outcome
fields (`provenOutcomes`, `draftProven`, `recipientSelected`, `application`,
`attachmentHash`, `evidenceBinding`). A regression test builds a checkpoint with required
fields only and proves it still validates with those exact fallbacks.

`repository.inspect(row)` returns `RowState {ABSENT, VALID, CORRUPT}` plus `RowCheck`, and
`classify()` delegates to the same `parseRow`, so recovery, revocation and UI share one
validator. `TaskUiActions.cancelPlannerTask()` now inspects the observed row instead of
calling `decode()`, so an incomplete checkpoint cannot supply the authoritative D
operation-id set. The expired-inspection path no longer silently drops an unreadable
checkpoint: it revokes the observed identity and keeps the row.

### CP-08D-R2 — absent is not the same as null

`rawPresent()` was `has(name) && !isNull(name)`, so an explicit JSON null took the legacy
fallback: a null `dAttestationOperationIds` degraded to `setOf(taskId)` and a null
`closed`/`revocationPending` became `false` through `optBoolean()`.

`fieldAbsent()` is now `!has(name)` — only a genuinely absent key uses a documented default.
A present property must carry the canonical type, including when it is JSON null:
- `chainId` present-null or blank is corruption (no taskId fallback).
- `requestSequence` present-null is corruption (no 0 default).
- `provenOutcomes`/`draftProven`/`recipientSelected`/`application`/`attachmentHash`
  present-null is corruption (no empty collection / false / empty string).
- `dAttestationOperationIds` present-null is corruption (never the task identity).

The single documented nullable representation is `evidenceBinding`: the canonical writer
emits JSON null for "no binding", so that stays absence.

`EvidenceBinding` gains a structural validator beside its wire format. All seven fields the
writer emits must be present with the canonical type; `mandateHash`, `recipientHash` and
`payloadHash` must be lowercase 64-character SHA-256 hex; `attachmentHash` must be empty or
such a hash; `sourceStage` must be >= 1 (the writer never emits below 1). Empty
`appIdentity`/`attachmentHash` remain legitimate. The existing semantic
identity-mismatch filter is untouched by scope.

`flagsAreWellFormed()` no longer accepts null for `closed`/`revocationPending`.

### CP-08D-R2A — numeric integrity of persisted longs

`strictLong()` funnelled Int, Long and Double through Double, and doubles quantise above
2^53. A production `requestSequence` of `1798240000123000000` was therefore rewritten on
read to `1798240000123000064` (+64) — a silent mutation of persisted scheduling order.

Int and Long now convert directly. A JSON double is accepted only when finite, integral and
within +/-2^53; outside that range the digits are already ambiguous, so it is corruption.
Values outside Long range remain rejected, and `savedAt` (> 0) validation is unchanged.

`requestSequence` is a monotonic order, so a present negative value is corruption, not a
default. An absent key still keeps the documented legacy 0 and an explicit 0 stays valid;
production sequence generation is untouched.

Reverting only this parser makes two of the four new tests fail
(`largeRequestSequenceRoundTripsWithoutPrecisionLoss`, `negativeRequestSequenceIsCorrupt`),
which is the evidence that the guard actually covers the defect.

### CP-08A + CP-08E — profile-owned memory and real-SQLite migration

Before this checkpoint active memory had no owner: `fact_key` was globally unique and every
FACT/PREFERENCE query read the whole table. Two profiles could not hold the same key, and one
profile's facts reached another profile's model context.

Ownership uses the identity that already existed — `ChatHistoryScope.profileId`, the durable
UUID from the canonical chat-history store. No second identifier was invented and no session
id was promoted to durable ownership.

| Concern | Before | After |
|---|---|---|
| `memory_facts` owner | none | `profile_id TEXT` (NULL = legacy quarantine) |
| Uniqueness | `(fact_key)` global | `(profile_id, fact_key)` |
| Reads | whole table | exact active profile, else nothing |
| Writes without a profile | ownerless row | refused (`require`), nothing persisted |
| `deleteMemory` / `clearMemories` | global | active profile only, consent epoch rotated |
| Settings memory list/delete/count | global | active profile only |
| TASK_MEMORY | profile+session+generation key prefix | unchanged (stricter than profile) |

`clearMemories` no longer reaches the old global wipe; the settings "delete all" action now
routes through the manager. D→E1 verification is unchanged: `profile_digest`, consent epoch and
authorization generation still gate every experience read and write.

Schema 14→15 is `ALTER TABLE ADD COLUMN` plus an index swap, so the table is not rebuilt and
every trigger, index and constraint survives. Trigger creators were made `internal` so the
migration tests build historical fixtures with the production trigger SQL instead of a copy.

Verification (both bound to `785b1c2`):

- `ProfileIsolatedMemoryTest` — 11 cases on real Room: own-profile read, cross-profile denial,
  same key in two profiles, in-profile dedup, fail-closed write/read without a profile,
  scoped delete, scoped clear, legacy quarantine, profile-switch context isolation, consent off.
- `RoomMigration15Test` — 7 cases on real SQLite: 14→15 data survival + quarantine, index swap,
  all 7 `memory_facts` triggers present and still enforcing, profile-scoped uniqueness,
  11→12→13→14→15 chain, and usable profile-scoped memory after the chain.
- Negative proof: removing the profile predicate from the retrieval queries makes four
  isolation cases fail; the file was restored and verified bit-identical.

### CP-08A-R1 — closing the isolation gaps found in review

Profile ownership was correct, but five paths could still cross a profile boundary.

| Finding | Defect | Correction |
|---|---|---|
| A | Retrieval read the scope twice; the last guard only rechecked consent, so a switch mid-read returned the old profile's FACT/PREFERENCE | one immutable `ChatHistoryScope` snapshot drives the task-memory prefix and every query; empty if the scope is no longer current, checked before building and before returning |
| A' | The router consumed the text even if the profile switched between read and prompt | the router captures the scope itself and drops the memory block when it changed |
| B | Eviction selected experience keys by `profile_digest` but deleted facts by `fact_key` alone | the delete is also constrained by `profile_id` and `category = 'TASK_MEMORY'`; an owner/digest mismatch is rejected |
| C | `purge_d_verified_experience_after_fact_delete` ignored category and owner; the DAO delete only proved *some* row with the key existed | the trigger fires only for a deleted `TASK_MEMORY` row; the DAO requires the caller to own a `TASK_MEMORY` for the key |
| D | `insertFactRow` was an exposed primitive with no owner check | SQLite `deny_unowned_memory_fact_insert/update` abort a NULL or blank `profile_id`; legacy NULL rows are untouched by design |
| E | Settings UI captured a profile before an async read and never rechecked it | a stale snapshot is discarded and ownership is re-verified before a delete |

Schema 16 (`MIGRATION_15_16`) swaps the guarded purge trigger in place and adds the two
ownership triggers, so an already-shipped v15 database is upgraded rather than recreated.

Verification, all bound to `b22cfff`:

- `ProfileIsolationHardeningTest` — 9 cases: mid-retrieval profile switch, mid-retrieval
  history-generation change, unchanged-scope control, eviction collision, DAO delete and raw
  trigger delete of a foreign colliding FACT, profile-scoped clear, own-row purge,
  owner/digest mismatch, unowned insert and owner downgrade.
- `ProfileIsolatedMemoryTest` — 12 cases, including the SQLite-boundary ownership rule.
- `RoomMigration16Test` — 8 cases: 14→16, 15→16 direct, 11→16 chain, index/trigger/constraint
  survival, quarantine preserved, ownership enforced after each upgrade.
- Defect-restoration proof: re-introducing each finding individually fails its own test —
  A: `profileSwitchDuringRetrievalDiscardsPriorProfileContext`,
  `historyResetDuringRetrievalDiscardsContext`; B: `evictionNeverDeletesAnotherProfilesCollidingFact`;
  C: `deletingForeignOrdinaryFactDoesNotPurgeExperience`,
  `rawDeleteOfForeignCollidingFactDoesNotPurgeExperience`;
  D: `unownedRowCannotBeCreatedAtTheSqliteBoundary`, `ownedRowCannotBeDowngradedToUnowned`.
  Every file was restored and verified bit-identical by SHA-256.

### CP-08A-R1A — the settings page acts on the profile it rendered

The storage layer was already profile-scoped; the settings surfaces were not.

| Finding | Defect | Correction |
|---|---|---|
| A | Bulk clear called `clearMemories()`, which re-resolves the active profile, so a page rendered for A could clear B once the profile switched | `clearMemoriesForScope(renderedScope)` validates the scope and returns null when it is stale; the delete uses that exact `profileId` and digest through the existing transactional DAO path |
| B | Both single-fact deletions skipped a stale write and still toasted "Memori dihapus" | `deleteMemoryForScope` returns null for a stale scope and the affected count otherwise; the UI maps deleted / not-found / cancelled / failed and only claims success for removed rows |
| C | With no owner, `renderMemory()` called `renderPage()`, which dispatched back to `renderMemory()` — an unbounded loop | one stable placeholder with a manual refresh, no rows and no destructive action, and no re-entry into `renderPage()` |

`MemorySettingsActions` is the single coordinator both activities now use for loading,
deleting and clearing, so the message shown is the outcome Room produced. `clearMemories()`
keeps its contract for ordinary callers and shares one private deletion body — no second
deletion implementation, no second identity authority, no schema change (still v16).

Verification, all bound to `ca40754`:

- `MemorySettingsActionsTest` — 10 cases on real Room: stale bulk clear cancelled with both
  profiles intact and consent unrotated, fresh clear bounded to the rendered profile plus
  consent rotation, empty clear = not-found, delete result = affected rows, stale delete
  cancelled, absent row = not-found, colliding key in another profile untouched, no-owner
  load stable and empty, snapshot stale after the read, only-owner facts listed.
- `SettingsPageMemoryNoProfileTest` — 2 Robolectric page cases: the placeholder appears,
  exactly one instance survives repeated renders, no `Hapus...` action exists, a manual
  `Muat ulang` keeps the page navigable.
- `ProfileIsolationHardeningTest` +1: another session's D task memory stays out of the
  settings snapshot while the row itself still exists.
- Defect-restoration proof: stale bulk clear, stale single delete, stale snapshot render and
  the render recursion each fail their own tests when re-introduced; every file was restored
  and verified bit-identical by SHA-256.

### CP-08D-OR1 — the owner can now resolve a corrupt checkpoint, provably

A corrupt checkpoint blocks every automatic stage-chain recovery and hides whether a D
operation is still live. Remediation is now an explicit, authorized, durable workflow.

Operation identity comes from D, never from the checkpoint:

- `AttestationAuthority.operationIdsForTask(context, taskId)` reads `attempts`,
  `attestations` and `operation_claims` for the trusted Room `taskId` column.
- The checkpoint JSON may only *confirm* identity (a readable `taskId` must equal the row's),
  never supply it. Unreadable JSON = unproven; a foreign `taskId` = ambiguous; an unreadable
  ledger = unavailable. All three stay BLOCKED with the global barrier intact.

Actor authority reuses what the app already trusts: foreground Activity + unlocked device
(`ModeGate.isScreenInteractive`) + the exact task ID typed by the owner. Every rejection
happens before any write.

State machine in `stage_chain_remediations` (schema 17, additive migration 16 -> 17):

| State | Meaning |
|---|---|
| `INTENT` | raw evidence + SHA-256 archived verbatim, actor/reason/timestamps/operation ids recorded |
| `REVOKING` | revocation started; per-operation results accumulate |
| `REVOKED` | ledger confirmed every operation is closed |
| `RESOLVED` | the planner row was CAS'd out of the recovery path into a closed `remediated:` marker |
| `BLOCKED` | identity not provable; nothing revoked, barrier intact |

Only after archival, durable intent and ledger-confirmed revocation of every operation is the
row retired, by compare-and-set against the exact `PlannerEntity` snapshot. Partial, failed or
unknown outcomes keep the pending state and the barrier. Retries are idempotent; a retry of a
resolved row is a no-op. Archival, intent-write, revocation and finalization failures are
contained and reported as failures, never as success.

Verification on `8b2f536` (local and CI):

- `StageChainRemediationTest` (16): barrier before remediation; ledger-derived identity;
  unreadable and foreign identity BLOCKED; unauthorized owner rejected with zero writes;
  complete revocation + archival + barrier cleared; revoked operation can never be attested;
  no-operation task resolves with evidence kept; partial revocation keeps REVOKING + barrier;
  process-death retry idempotent (one audit row); stale evidence digest rejected; concurrent
  change during finalization keeps the barrier; racing remediation converges to one record;
  intent/archive failure and durable-write failure stop before revocation; finalization failure
  keeps the row fenced.
- `OwnerRemediationAuthorityTest` (7): authorized only when foreground, unlocked, interactive
  and exactly confirmed.
- `SettingsPageRecoveryTest` (2): the page reports the barrier and lists candidates with their
  digest, and rendering alone changes nothing.
- `RoomMigration16Test` (9, +1): `16 -> 17` adds the audit table, keeps checkpoint evidence.

Defect-restoration proof (each re-introduced defect failed only its own tests, files restored
bit-identically): authority check removed -> `unauthorizedOwnerCannotRemediate`; identity taken
from the checkpoint -> the two BLOCKED cases; partial revocation accepted -> partial + retry
cases; snapshot binding removed -> stale-digest case.

Not done, on purpose: no automatic remediation, no bypass around the barrier, no external
dispatch, and a corrupt chain is never auto-resumed after remediation (its marker is closed).

CI success is not independent acceptance. Physical device work and independent audit
remain open.


The workflow is manual. After a coherent documentation/source checkpoint is committed, run the configured Android debug workflow once on the latest branch HEAD. Read raw logs and test XML; correct newly exposed root causes in sequence. Do not repeatedly start full Actions runs just to poll or to test unrelated documentation changes.

## 7. Master roadmap coverage — do not narrow the mission

The Master roadmap remains A–I:

- A — Baseline & Provenance
- B — Authorization & Safety
- C — Dynamic Resolution
- D — Universal App Control
- E — Situation Awareness & Dual Memory
- F — Multi-Agent Extensibility
- G — Dashboard & Autonomy
- H — Integrated System & Physical Testing
- I — Independent Acceptance & Release

Maintain complete traceability to:
- 102 blueprint criteria (69 Integration + 33 Focus);
- 20 integration conflicts K01–K20, retaining the agreed KEEP/ALIGN decisions;
- 12 verification groups V01–V12;
- eight action routes (AppFunctions, Framework API, Vendor API, Intent, URI/Deep Link, MCP, Accessibility, Web), plus preservation and verification of the existing Shell/Termux route;
- all original work orders and requirements not fully represented by the summary tracker;

- all security invariants and physical-device scenarios in the Master Blueprint.

Do not reinterpret a roadmap phase as a feature list and do not silently drop requirements that are inconvenient or not represented in a current tracker row.

### Reconciliation cautions from the Dropbox Master Blueprint cross-check (25 Dec 2026)

The Dropbox copy of Master Blueprint Handoff Roadmap v4.0 was compared with this repository's public copy. All substantive sections and headings are present. The only content adaptation is the Master Project Control table: private-source repository/branch/main coordinates are replaced with this public snapshot, its isolated working branch and the protected public `main`. The public-context preamble is additive. Do not restore private-source coordinates into this repository's working instructions.

Two historical 102-criterion status summaries use different classification snapshots and must not be mixed:

- Master Blueprint v4.0 §6.2 records **74 PARTIAL + 28 NOT_VERIFIED, with 0 full PASS**.
- R4 v3.0 records **81 PARTIAL + 4 proven-limited + 4 gaps + 13 NOT_VERIFIED**.

Both totals cover 102 rows, but their category breakdowns differ. Treat them as source-reported historical snapshots, not current status and not interchangeable arithmetic. Reconcile the same 102 criterion IDs row by row against current source, tests and acceptance evidence; record the source document/version and evidence date for every change. Do not overwrite one snapshot with the other or silently normalize categories.

Preserve R4's historical verification detail as written in R4 §1/§6 and its appendices: the 512 impact-test record, 54-row authorization grid, late-boundary zero-dispatch remediation and the original partial/informational classifications; also retain C-001 (130 tests), C-002 (76 tests), P03–P05 checkpoints and shared Probe corrections. These are provenance/checkpoint records, **not proof that the current public branch passed them**. Re-run only when the current change impacts the relevant contract or the evidence is invalidated.

Master Blueprint §9 and R4 §1/§6 also preserve distinct authorization-grid categories (including zero-dispatch remediation, partial contracts, post-dispatch and informational cases). Keep each original category and its acceptance rule; do not merge counts or infer that an informational/post-dispatch case is equivalent to a passing authorization case.

## 8. Evidence and status rules

Distinguish these maturity levels:

- L0 Absent
- L1 Contract / Interface
- L2 Implemented Adapter
- L3 Production Wired
- L4 Integrated Test Verified
- L5 Real Runtime Verified

Use only evidence appropriate to the claim. Source existence is not production wiring. Unit/Robolectric or emulator success is not physical-device proof. A passing standalone candidate is not proof that the integrated source passes.

Allowed status values: `PASS`, `PASS_LOCAL`, `PARTIAL`, `FAIL`, `BLOCKED`, `NOT_RUN`, `NOT_VERIFIED`, `HOLD`.

- `PASS` requires the relevant acceptance contract to be demonstrated.
- `PASS_LOCAL` is limited to the executed local scope.
- `PARTIAL` means only part of the requirement/evidence is present.
- `NOT_RUN` means the test has not run.
- `NOT_VERIFIED` means evidence is insufficient.
- `HOLD` blocks promotion/acceptance.
- Never auto-promote PARTIAL, PASS_LOCAL or NOT_VERIFIED to PASS.
- CI SUCCESS is not independent acceptance.
- No executor may independently accept its own work.

Security invariants include no unauthorized dispatch, privilege escalation, double dispatch, false success, automatic replay of uncertain outcomes, unproven experience, cross-profile/session leakage, post-revocation writes, unauthorized fallback, duplicate authorities, production test probes, weakened assertions, unauthorized costs/credentials, or release without Project Owner approval.

## 9. Required working method and handoff

Follow the established sequence:

**PRESERVE → AUDIT → REMEDIATE → VERIFY → HANDOFF**

For every defect:
1. reproduce/read the actual failing log and assertion;
2. locate the source and verify the root cause;
3. make the narrowest correct fix without changing unrelated contracts;
4. run targeted regression, then integrated verification according to impact;
5. commit a coherent checkpoint to the authorized branch;
6. verify branch HEAD, test SHA, result and artifacts;
7. update the bug register, evidence register and `NEXT_ACTION.md` where those files exist.

Every handoff must state: repo/branch/HEAD, source ancestry and changed files, completed work, root cause and correction, tests run/not run, exact CI run and tested SHA, artifact/APK/hash if present, remaining gaps/blockers, security/regression effects, and a concrete next action.

Do not rebuild a working subsystem because another executor lacks context. Search the existing source and historical evidence first. Do not repeat E-001 to E-003 or other completed historical work unless a new change impacts that contract or the previous evidence is invalidated. Keep existing checkpoints and audit artifacts; never erase history to make a report look clean.

## 10. Acceptance and release boundary

H and I remain mandatory. Physical Android scenarios cannot be replaced by Robolectric or emulator claims. Independent audit must be read-only and separate from the executor's own remediation. Final acceptance and controlled release require the Master gates and explicit Project Owner approval.

Until those gates are completed:
- integrated source is a development candidate;
- production readiness is not established;
- release remains **HOLD**;
- no merge to protected `main` is authorized.

**Project direction:** flexible reasoning and route selection; disciplined authorization, execution, verification and truthful reporting.  
**Never lose the mission. Never invent a pass. Never rebuild valid work.**
