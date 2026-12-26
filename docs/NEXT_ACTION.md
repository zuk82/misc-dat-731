# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08A-R1 — COMPLETE (source + tests + CI)

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD / source-test SHA (CI-tested) | `b22cfffa7e9b5751286639b1d04792cc9770b5ea` |
| CI run | [#12](https://github.com/zuk82/misc-dat-731/actions/runs/51868024479) — **SUCCESS** on `b22cfff` |
| Tests (CI + local) | 136 tests / 12 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17880014125`, ZIP 16,066,360 bytes, digest `sha256:55c1b744ac0231bbc80e14020ea91bd0af85806125c56137dbff340fac606a90`; `app-debug.apk` 31,453,496 bytes, SHA-256 `d0587d680b30314d13290cd02c7be03c5e82935df372ef037c3401123094a317` |
| Schema version | 16 (paths 15→16 direct, 14→16 and 11→16 verified on real SQLite) |
| Physical device | NOT_RUN |

## CP-08A-R1 — what changed

| Finding | Defect | Correction |
|---|---|---|
| A | `retrieveRelevantContext` read the scope twice: queries used the first read, the task-memory prefix the second, and the final guard only rechecked consent | one immutable `ChatHistoryScope` snapshot drives prefix and queries; empty if the scope changed, checked before building and before returning |
| A' | Router consumed the text even if the profile switched between read and prompt | router captures the scope and drops the memory block when it changed |
| B | Eviction picked keys by `profile_digest` but deleted `memory_facts` by `fact_key` alone | delete constrained by `profile_id` and `category = 'TASK_MEMORY'`; owner/digest mismatch rejected |
| C | `purge_d_verified_experience_after_fact_delete` ignored category and owner; the DAO delete only proved *some* row with the key existed | trigger fires only for a deleted `TASK_MEMORY` row; DAO requires the caller to own a `TASK_MEMORY` for the key |
| D | `insertFactRow` was an exposed primitive without an owner check | SQLite `deny_unowned_memory_fact_insert` / `deny_unowned_memory_fact_update` abort NULL or blank `profile_id` |
| E | Settings memory surfaces captured a profile before an async read and never rechecked | stale snapshot discarded; ownership re-verified before a delete |

`MIGRATION_15_16` upgrades an already-shipped v15 database in place (drops and recreates the
guarded purge trigger, adds the two ownership triggers). No table rebuild, no data rewrite,
quarantine preserved.

## Regression tests (11 new; 136 total)

`ProfileIsolationHardeningTest` (9): `profileSwitchDuringRetrievalDiscardsPriorProfileContext`,
`historyResetDuringRetrievalDiscardsContext`, `unchangedScopeStillReturnsContext`,
`evictionNeverDeletesAnotherProfilesCollidingFact`,
`deletingForeignOrdinaryFactDoesNotPurgeExperience`,
`rawDeleteOfForeignCollidingFactDoesNotPurgeExperience`,
`clearingOneProfileDoesNotDeleteAnotherProfilesExperience`,
`deletingOwnTaskMemoryStillPurgesItsExperience`, `ownerDigestMismatchIsRejectedAtTheBoundary`.

`ProfileIsolatedMemoryTest` (12, +2): `unownedRowCannotBeCreatedAtTheSqliteBoundary`,
`ownedRowCannotBeDowngradedToUnowned`.

`RoomMigration16Test` (8, +1): `path15To16PreservesOwnedAndQuarantinedRowsAndTightensRules`
plus 14→16, 11→16 chain, index swap, full trigger set, trigger enforcement, uniqueness.

Defect-restoration evidence (each re-introduced defect failed only its own tests, then the
file was restored and verified bit-identical by SHA-256): A → the two retrieval-race cases;
B → `evictionNeverDeletesAnotherProfilesCollidingFact`; C → both cross-profile deletion cases;
D → `unownedRowCannotBeCreatedAtTheSqliteBoundary` and `ownedRowCannotBeDowngradedToUnowned`.

## Deliberately unchanged

- Global consent generation: `clearMemories` still rotates the single global epoch, so a
  profile-scoped clear also invalidates **other profiles' pending D projections**. This is a
  conservative side effect, documented and kept: it cannot delete another profile's facts or
  experiences (proved by `clearingOneProfileDoesNotDeleteAnotherProfilesExperience`).
- Legacy NULL-owned rows: preserved and quarantined. Because the new ownership triggers key off
  the *new* values in an INSERT/UPDATE, historical rows are untouched; any future remediation
  must be an explicit owner decision, not automatic assignment.

## Remaining limitations (honest)

1. No owner remediation UI for quarantined legacy rows (out of scope by mandate).
2. Settings UI scope guards (Finding E) are implemented and compile-verified but have **no
   automated test** — they live inside Activities; treated as
   IMPLEMENTED / NOT_TEST_COVERED rather than PASS.
3. `d_verified_memory_write_permits` and `memory_consent_snapshots` remain global (no profile
   column); D keys embed the scope digest and permits are consumed in the same transaction.
4. `clearAllFacts()` still exists in `FactDao` with no production caller (test fixtures only).
5. Corrupt stage-chain rows still suspend automatic chain recovery without an owner path.
6. Physical device, independent acceptance and release remain NOT_RUN / HOLD.

## Next actions (each needs separate authorization)

1. Owner remediation path for quarantined legacy facts.
2. Decide whether consent generation should become per-profile (would remove the documented
   cross-profile projection invalidation).
3. CP-09 / CP-10 remain blocked pending authorization.
4. CP-11 / CP-12 reconciliation; physical-device matrix is a separate stage.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance. Release remains HOLD.
