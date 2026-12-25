# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-07 complete, CP-08C complete

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD | `9d09de511c56592490a2094aaf2e2f54682e9d7a` |
| CI run | [#6](https://github.com/zuk82/misc-dat-731/actions/runs/51821521358) — **SUCCESS** on `9d09de5` |
| Tests (CI + local) | 74 tests / 8 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17861783308`, 31,414,952 bytes, SHA-256 `6ecab09b2cb8dc74d0dd6ed49200f2bef7d80e5768eae496bbcb9de3f1767528` |
| Physical device | NOT_RUN |

## Closed

- **CP-07a — test-source compilation** (`bef9781`). `FakeFactDao` implemented only 9 of
  the 14 `FactDao` abstract members; Kotlin fails one per build, which is why run #3 and
  run #4 reported different methods. Primitives implemented, local copies of the DAO
  defaults removed so the production default bodies now run in tests.
- **CP-07b — D→E outbox destroyed by caller error** (`47a4c3a`).
  `saveDVerifiedExperienceCore` discarded the pending D projection on any validation
  failure, so a caller passing a wrong binding (stale provider version) permanently
  destroyed a valid consumed claim. Claim-level failures still discard; a caller binding
  mismatch now rejects the write and leaves the claim `PENDING`.
- **CP-08C — startup outbox recovery** (`9d09de5`). Outbox recovery ran only inside
  `handleMessageInHistoryScope`. It is now also called from `PendingWorkResumer` after
  `recoverInterruptedTasks`, reusing the existing manager/store/ledger. No new scheduler.

## Open CP-08 work, with exact findings

### CP-08A — User Memory profile isolation (P0 privacy) — NOT STARTED

`FactEntity` (`app/src/main/kotlin/com/example/asu/memory/FactEntity.kt`) has **no
owning-profile column**, so `FACT`/`PREFERENCE` retrieval can cross profiles.

Measured blast radius: 8 `FactEntity(` construction sites and 16 read call sites across
`ActiveMemoryManager`, `AndroidAwareness`, `ActiveMemoryContext`, `LocalCapabilityAdapter`,
`SettingsPageActivity`, `SettingsActivity`, `DVerifiedMemoryWriteDao`, plus
`ActiveMemoryTest` and `DAttestationMemoryIntegrationTest`.

Constraints that make this a distinct unit:
- Requires Room `14 → 15`, and `memory_facts` has triggers
  (`block_memory_facts_insert_when_disabled`, `block_memory_facts_update_when_disabled`,
  plus the D-permit consume triggers) that a table rebuild must recreate.
- `fact_key` is currently globally unique; per-profile facts need uniqueness on
  `(profile_id, fact_key)`.
- Legacy rows have no trustworthy owner and must stay out of model context rather than be
  assigned to whichever profile is active during migration.

### CP-08D — corrupt stage-chain checkpoint — CONFIRMED DEFECT, NOT FIXED

`app/src/main/kotlin/com/example/asu/chat/StageChainCheckpointRepository.kt`, `latest()`:
rows are mapped with `decode(row.stageChainState) ?: return@mapNotNull null`, so a
**non-empty but undecodable** checkpoint is silently dropped and becomes a recovery miss.
Its siblings can still be returned as live and become eligible for automatic recovery
while durable chain state is unknown. `clear()` has the same silent skip.

Fix direction: if any non-empty checkpoint fails to decode, fail closed — do not let that
task (and, where chain ownership cannot be proven, the whole candidate set) become a
recovery candidate. Preserve the corrupt row for inspection; block rather than guess.
Testing needs a `PlannerDao` fake (32 methods) — build it once, it also unlocks other
planner/chain tests.

### CP-08E — Room migration tests 11→14 (and 14→15) — NOT VERIFIED

`MIGRATION_11_12`, `12_13`, `13_14` exist in `AppDatabase` but no test proves old rows
survive, new columns/tables are valid, triggers stay active, Room opens the migrated
database, or that failure does not leave a partially valid database.

## Next actions, in order

1. CP-08D fail-closed corrupt checkpoint + `PlannerDao` fake + regression tests.
2. CP-08A profile isolation: `FactEntity.profileId`, scoped reads/writes, fail-closed on
   missing profile, migration `14 → 15` rebuilding the `memory_facts` triggers, legacy
   rows excluded from context.
3. CP-08E migration tests against real SQLite (`11→14`, then `14→15`).
4. CP-09 production proposal→dispatch bridge through canonical D authority.
5. CP-10 dashboard controls and true global Emergency Stop.
6. CP-11 / CP-12 reconciliation; physical-device matrix is a separate stage.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance.
