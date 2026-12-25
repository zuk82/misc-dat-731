# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08A + CP-08E — COMPLETE (source + tests + CI)

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD (docs commit) | `785b1c2` + docs |
| Source/test SHA (CI-tested) | `785b1c27a2dcf5d9485b7811ee78e2d7f60bd0c6` |
| CI run | [#11](https://github.com/zuk82/misc-dat-731/actions/runs/51846982113) — **SUCCESS** on `785b1c2` |
| Tests (CI + local) | 125 tests / 11 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17873015058`, ZIP 16,064,533 bytes, digest `sha256:65fa1332…`; `app-debug.apk` 31,447,380 bytes, SHA-256 `f8a4e964ce3d5a6242f2c93cac3066c3b731851811555d3717f7feebf0c3e4ea` |
| Schema version | 15 (paths 11→15 and 14→15 verified on real SQLite) |
| Physical device | NOT_RUN |

## CP-08A — profile ownership: PASS_LOCAL + PASS_CI (not independently accepted)

Active memory had no owner. `fact_key` was globally unique, so two profiles could not share a
key, and every FACT/PREFERENCE query read the whole table — one profile's facts reached another
profile's model context.

Owner = `ChatHistoryScope.profileId`, the durable UUID that already existed in the canonical
chat-history store. No parallel identifier, no ephemeral session id as durable owner.

| Concern | Before | After |
|---|---|---|
| `memory_facts` owner | none | `profile_id TEXT`, NULL = legacy quarantine |
| Uniqueness | `(fact_key)` global | `(profile_id, fact_key)` |
| Reads | whole table | exact active profile, else empty |
| Write without a profile | ownerless row | refused, nothing persisted |
| `deleteMemory` / `clearMemories` | global | active profile only; consent epoch rotated |
| Settings list / delete / count | global | active profile only |
| TASK_MEMORY | profile+session+generation key prefix | unchanged (stricter) |

Fail-closed boundaries: `getFact`, `retrieveRelevantContext`, `listMemorySummaries`,
`getAllFacts`, `getFactsByCategory` return empty without an owner; `saveFact` / `insertFact` /
`upsertMergedFact` refuse with `IllegalArgumentException("Active profile identity unavailable")`,
which the existing capability adapter already converts into a user-visible "tidak disimpan".

D→E1 is unchanged: `profile_digest`, consent epoch and authorization generation still gate
every experience write and read; `persistDVerifiedTaskMemory` now also requires the fact owner
and looks the row up by `(profile_id, fact_key)`.

## CP-08E — migration: PASS_LOCAL + PASS_CI

`MIGRATION_14_15` = `ALTER TABLE memory_facts ADD COLUMN profile_id TEXT`, drop
`index_memory_facts_fact_key`, create unique `index_memory_facts_profile_id_fact_key`. No table
rebuild, so triggers/indices/constraints are preserved rather than recreated.

Legacy rows keep `profile_id` NULL: never auto-assigned, never retrieved, and SQLite treats NULL
owners as distinct so pre-existing duplicate keys survive. Quarantine is the in-place
representation — no second store, no competing ledger.

Verified on real SQLite (`RoomMigration15Test`, 7 cases):

1. 14→15 preserves legacy FACT/PREFERENCE/messages/planner rows and quarantines the facts.
2. Index swap: profile-scoped unique index present, global `fact_key` index gone.
3. All 7 `memory_facts` triggers exist after migration.
4. Triggers still enforce: unattested TASK_MEMORY and permit-less E experience both abort.
5. Profile-scoped uniqueness: same key in two profiles OK, duplicate inside one profile aborts.
6. 11→12→13→14→15 chain preserves data and yields permits/experiences/snapshots tables.
7. Memory is usable and isolated after the full chain.

Fixtures are hand-built historical SQLite schemas (real DDL, real triggers via the production
trigger creators, which were made `internal`); Room validates the migrated schema on open, so an
inaccurate fixture fails loudly instead of passing.

## Negative proof

Removing the profile predicate from `getFact` / `getFactsByCategory` / `searchFacts` makes four
isolation cases fail (`profileBCannotReadProfileAFacts`,
`bothProfilesOwnTheSameFactKeyIndependently`, `legacyRowWithoutOwnerStaysQuarantinedAndInvisible`,
`profileSwitchDoesNotRetainPreviousContext`). `FactDao.kt` was restored and verified
bit-identical (SHA-256) afterwards.

## Remaining limitations (honest)

- Legacy rows are quarantined but there is **no owner-run remediation UI** to inspect or adopt
  them; that is a separate authorization, deliberately not built here.
- `clearMemories` rotates the **global** consent epoch (consent is global, not per profile), so a
  profile-scoped clear also invalidates other profiles' pending D projections. Conservative by
  design; a per-profile consent epoch is a future decision, not a defect fix.
- `d_verified_memory_write_permits` and `memory_consent_snapshots` have no profile column. They
  remain global one-shot/attempt markers; D keys embed the scope digest, and permits are consumed
  by triggers inside the same transaction.
- `clearAllFacts()` still exists in `FactDao` as a global utility with **no production caller**
  (used by integration-test fixtures). Left in place to avoid unrelated churn; it should be
  removed once those fixtures move to profile-scoped cleanup.
- Corrupt stage-chain rows still suspend automatic chain recovery and have no owner remediation
  path (out of scope by mandate).
- Physical device, independent acceptance and release remain NOT_RUN / HOLD.

## Next actions (each needs separate authorization)

1. Owner remediation path for quarantined legacy facts (inspect/adopt/delete by explicit owner
   decision; never automatic).
2. CP-09 / CP-10 remain blocked pending authorization.
3. CP-11 / CP-12 reconciliation; physical-device matrix is a separate stage.
4. Optional cleanup: retire the now-unused global `clearAllFacts()` once fixtures migrate.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance. Release remains HOLD.
