# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08A-R1A — COMPLETE (source + tests + CI)

## Identities (do not conflate)

| Identity | Value |
|---|---|
| Source/test SHA (CI-tested) | `ca4075489a8b72fcd4ec2a27d21e30e82e36100f` |
| Branch HEAD (docs commit) | the docs commit that follows `ca40754` on this branch |
| Previous accepted source SHA | `b22cfffa7e9b5751286639b1d04792cc9770b5ea` (run #12) |
| CI run for this checkpoint | [#13](https://github.com/zuk82/misc-dat-731/actions/runs/51884436358) — **SUCCESS**, checkout `ca40754` |
| Tests (CI + local) | 149 tests / 14 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17886588119`, ZIP 16,078,690 bytes, digest `sha256:ed78cd297f203954b17a056a47dbec58e0521d1497b32b5b3b782a6636ee31e7`; `app-debug.apk` 31,474,132 bytes, SHA-256 `0e32e8dd4aa381e3d2a3362d5f7e7747af5b402bace1cade456bcdbe759ceb1c` |
| Schema version | 16 (unchanged by R1A) |
| Physical device | NOT_RUN |

## CP-08A-R1A — what changed

| Finding | Defect | Correction |
|---|---|---|
| A | Bulk clear used `clearMemories()`, which re-resolves the active profile; a page rendered for A could clear B after a switch | `clearMemoriesForScope(renderedScope)` validates and returns null when stale; deletion uses that exact `profileId` + digest through the existing transactional DAO path |
| B | Single-fact deletion skipped stale writes but always toasted success | `deleteMemoryForScope` returns null (stale) or the affected count; the UI maps deleted / not-found / cancelled / failed and only claims success for removed rows |
| C | No owner → `renderMemory()` → `renderPage()` → `renderMemory()` unbounded | one stable placeholder with manual refresh, no rows, no destructive action, and no re-entry into `renderPage()` |

`MemorySettingsActions` is now the single coordinator both activities use for load, delete and
clear. `clearMemories()` keeps its contract and shares one private deletion body, so there is no
duplicate deletion logic, no second identity store and no schema change.

## Regression tests added (13; 149 total)

`MemorySettingsActionsTest` (10, real Room): `bulkClearUnderStaleScopeIsCancelledAndDeletesNothing`,
`freshClearRemovesOnlyTheRenderedProfileAndRotatesConsent`, `bulkClearWithNothingStoredReportsNotFound`,
`deleteReportsAffectedRowsOnlyWhenTheRowWasRemoved`,
`deleteAfterScopeChangeIsCancelledAndReportsNoSuccess`, `deleteOfAbsentRowIsNotFoundNotSuccess`,
`deleteDoesNotTouchCollidingKeyOwnedByAnotherProfile`, `loadWithoutOwnerShowsNothingAndIsStable`,
`loadBecomesStaleWhenTheOwnerChangesDuringTheRead`, `loadReturnsOnlyTheRenderedOwnerFacts`.

`SettingsPageMemoryNoProfileTest` (2, Robolectric page):
`memoryPageWithoutOwnerShowsStablePlaceholderAndOffersNoDestructiveAction`,
`placeholderOffersARefreshButStillNoDestructiveAction`.

`ProfileIsolationHardeningTest` (+1): `settingsSnapshotHidesTaskMemoryFromAnotherSessionOfTheSameProfile`.

Defect-restoration evidence (each re-introduced defect failed only its own tests, then the file was
restored and verified bit-identical by SHA-256): stale bulk clear → stale-clear case; stale single
delete → stale-delete case; removed stale-snapshot check → stale-render case; re-added
`renderPage()` in the unavailable branch → both page cases fail.

## Deliberately unchanged

- Global consent generation: `clearMemories`/`clearMemoriesForScope` still rotate the single global
  epoch, so a profile-scoped clear invalidates other profiles' pending D projections. Conservative
  by design; proved it cannot delete another profile's facts or experiences.
- Legacy NULL-owned rows stay quarantined; the ownership triggers only judge the new values of an
  INSERT/UPDATE, so historical rows are never rewritten or auto-assigned.
- Schema v16 and its migrations are untouched by R1A.

## Remaining limitations (honest)

1. No owner remediation UI for quarantined legacy rows (out of scope by mandate).
2. Consent generation is global, not per profile — documented trade-off, not a defect fix.
3. `d_verified_memory_write_permits` and `memory_consent_snapshots` remain global; D keys embed the
   scope digest and permits are consumed in the same transaction.
4. `clearAllFacts()` still exists in `FactDao` with no production caller (test fixtures only).
5. Corrupt stage-chain rows still suspend automatic chain recovery without an owner path.
6. Settings dialogs are covered through the shared coordinator plus the page-level Robolectric
   cases; the `SettingsActivity` list dialog itself has no direct Activity test (its delete path is
   the same coordinator call, exercised at coordinator level).
7. Physical device, independent acceptance and release remain NOT_RUN / HOLD.

## Next actions (each needs separate authorization)

1. Owner remediation path for quarantined legacy facts.
2. Decide whether consent generation should become per-profile.
3. CP-09 / CP-10 remain blocked pending authorization.
4. CP-11 / CP-12 reconciliation; physical-device matrix is a separate stage.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance. Release remains HOLD.
