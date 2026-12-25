# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08D-R1 — COMPLETE (source + tests + CI)

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD | `4370cbc898c3df80bd84a57e48bd44fd1a7ef947` |
| CI run | [#8](https://github.com/zuk82/misc-dat-731/actions/runs/51825980013) — **SUCCESS** on `4370cbc` |
| Tests (CI + local) | 93 tests / 9 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17863692866`, 31,426,204 bytes, SHA-256 `34f1ff655825035c8a0551f9b8f40c23d6f2a7ec3698e456082060a53b2c9cfd` |
| Physical device | NOT_RUN |

## CP-08D-R1 status: PASS_LOCAL + PASS_CI (not independently accepted)

Gap: `StageChainStore.fromJson` used permissive `opt*` defaults, so a syntactically valid
but incomplete object was `VALID`, a missing `savedAt` became "now", and a malformed
`dAttestationOperationIds` degraded to `setOf(taskId)`.

Note on compatibility evidence: the whole project landed in one squashed base commit
(`6e002ff7`), so per-field git archaeology is impossible in this repository. The supported
legacy baseline was therefore taken from the only writer (`StageChainStore.toJson`) plus the
fallbacks the code itself documents (`chainId`, `requestSequence`, `dAttestationOperationIds`,
and the additive outcome/evidence fields).

| Category | Fields |
|---|---|
| Required (wrong type/value = corrupt) | `taskId` non-blank, `goal`, `wantsContinue`, `stage` >= 1, `repairsLeft` >= 0, `checksLeft` >= 0, `notes`, `savedAt` > 0 |
| Legacy default kept (absent allowed) | `chainId` -> taskId, `requestSequence` -> 0, `dAttestationOperationIds` -> task identity, `provenOutcomes`/`draftProven`/`recipientSelected`/`application`/`attachmentHash`/`evidenceBinding` |
| Present-but-malformed = corrupt | any required field, non-integral numbers, non-boolean `closed`/`revocationPending`, operation-id collection not a non-empty array of non-blank strings, structurally incomplete `evidenceBinding` |

Unified path: `repository.inspect(row)` -> `RowState {ABSENT, VALID, CORRUPT}` + `RowCheck`;
`classify()` delegates to the same `parseRow`. `TaskUiActions.cancelPlannerTask()` inspects
the observed row instead of calling `decode()`, so an incomplete checkpoint can no longer
supply the authoritative D operation-id set or claim a full revocation. The
expired-inspection path revokes the observed identity and preserves an unreadable row
instead of silently dropping it.

Regression tests added to `StageChainCheckpointRepositoryTest` (19 cases in the class):

1. `onlyTaskIdAndGoalIsCorrupt`
2. `missingSavedAtIsCorrupt`
3. `missingStageMetadataIsCorrupt`
4. `wrongTypedOperationIdsDoesNotDegradeToTaskIdentity`
5. `invalidOperationIdEntriesAreCorrupt`
6. `wrongTypedRevocationFlagsAreCorrupt`
7. `legacyCheckpointWithoutChainIdAndOptionalFieldsStaysValid`
8. `cancellationWithIncompleteCheckpointNeverClaimsFullRevocation`

## Remaining limitations (honest)

- One corrupt row still suspends automatic stage-chain recovery for **all** chains, because
  a corrupt row carries no readable chain identity and ownership cannot be proven. The row is
  preserved; there is still **no owner remediation path** to inspect or retire it.
- `evidenceBinding` whose identity does not match the checkpoint is still dropped by the
  pre-existing semantic filter rather than reported as corruption. Treating it as corruption
  would change evidence-gate behaviour and belongs to a separate authorization.
- `decode()` (raw string, no owning row) remains unable to verify row identity; consumers
  that hold a `PlannerEntity` must use `inspect()`.
- Strictness will reject checkpoints written by any future downgrade that omits required
  fields. That is intended, but it must be re-checked if the app ever supports downgrade.
- Physical device, independent acceptance and release remain out of scope and NOT_RUN/HOLD.

## Next actions (each needs separate authorization)

1. Corrupt-checkpoint inspection/remediation path (owner-visible, evidence-preserving).
2. CP-08A profile isolation (`FactEntity` ownership + Room `14 → 15`, triggers preserved).
3. CP-08E Room migration tests (`11→14`, `14→15`) against real SQLite.
4. CP-09 / CP-10 remain blocked pending authorization.
5. CP-11 / CP-12 reconciliation; physical-device matrix is a separate stage.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance. Release remains HOLD.
