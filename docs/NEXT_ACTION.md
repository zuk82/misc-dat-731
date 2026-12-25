# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-07 public CI recovery — **COMPLETE**

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD | `47a4c3a88529f6768e06ae4d958330bec1c4d887` |
| CI run | [#5](https://github.com/zuk82/misc-dat-731/actions/runs/51820732272) — **SUCCESS** on `47a4c3a` |
| Tests (CI + local) | 74 tests / 8 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17862301795`, 31,414,396 bytes, SHA-256 `53ab0d654463ba145dd324cbe0e6ddfb28ea4261894c3b8e822379b3ba3cfa0e` |
| Physical device | NOT_RUN |

## Closed in this checkpoint

- **CP-07a — test-source compilation.** `FakeFactDao` did not implement all 14 `FactDao`
  abstract members; Kotlin fails one member per build, which is why run #3 and run #4
  reported different methods. Fixed in `bef9781` by implementing the primitives and
  deleting the fake's local copies of the DAO defaults, so the production `insertFact`,
  `deleteFact`, `deleteFactAndCount` and `clearAllFacts` bodies now run in tests.
- **CP-07b — D→E outbox destroyed by caller error.** `saveDVerifiedExperienceCore`
  discarded the pending D projection on any validation failure, so a caller passing a
  wrong binding (stale provider version) permanently destroyed a valid consumed claim.
  Fixed in `47a4c3a`: claim-level failures still discard; a caller binding mismatch
  rejects the write and leaves the claim `PENDING` for authoritative recovery.

## Next actions, in order

1. **CP-08A — User Memory profile isolation (P0 privacy).**
   `FactEntity` has no owning-profile identity, so generic `FACT`/`PREFERENCE`
   retrieval can cross profiles. Requires a profile-scoped column, scoped retrieval,
   fail-closed on missing/invalid profile, and a Room migration (`v14 → v15`). Legacy
   rows without a verifiable owner must stay out of model context, not be assigned to
   whichever profile is active.
2. **CP-08C — startup outbox recovery.** Confirm `PendingWorkResumer` runs
   `recoverDVerifiedExperienceOutbox` in the existing startup sequence; keep idempotent.
3. **CP-08D — corrupt stage-chain checkpoint.** Make undecodable non-empty checkpoints
   fail closed instead of becoming a silent recovery miss.
4. **CP-08E — Room migration tests** for `11→12`, `12→13`, `13→14`, and full `11→14`
   (plus `14→15` once CP-08A lands) against real SQLite.
5. **CP-09** — production proposal→dispatch bridge through canonical D authority.
6. **CP-10** — dashboard controls, true global Emergency Stop.
7. **CP-11 / CP-12** — reconcile registers; physical-device matrix is separate.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance.
