# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08D-R2 — COMPLETE (source + tests + CI)

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD | `7d3623d4521aed501d11354583a859702ec3013b` |
| CI run | [#9](https://github.com/zuk82/misc-dat-731/actions/runs/51827431008) — **SUCCESS** on `7d3623d` |
| Tests (CI + local) | 103 tests / 9 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17863754310`, 31,428,264 bytes, SHA-256 `015bb47e1ca4ae109a625450bb79eea972bb23d8fa1ce8ec6c6bbe9a9e04af90` |
| Physical device | NOT_RUN |

## CP-08D-R2 status: PASS_LOCAL + PASS_CI (not independently accepted)

Gap closed: `rawPresent()` was `has(name) && !isNull(name)`, so an explicit JSON null was
treated as absent and silently took a legacy default — a null `dAttestationOperationIds`
became `setOf(taskId)` and a null `closed`/`revocationPending` became `false`.

### Null-versus-absent rules (now enforced)

| Property state | Required behaviour |
|---|---|
| Key genuinely absent | documented legacy default only (`chainId`->taskId, `requestSequence`->0, `dAttestationOperationIds`->task identity, additive outcome fields) |
| Key present as JSON null | CORRUPT |
| Key present with wrong type | CORRUPT |
| Key present blank where non-blank is required (`chainId`) | CORRUPT |
| `evidenceBinding` present as JSON null | absence (the canonical writer's documented representation) |

`flagsAreWellFormed()` no longer accepts null for `closed`/`revocationPending`, so an invalid
revocation flag can no longer be read as `false` by `optBoolean()`.

### EvidenceBinding structural rules

Canonical writer format: `chainId`, `mandateHash`, `recipientHash`, `payloadHash`,
`appIdentity`, `sourceStage`, `attachmentHash`.

- Every field must be present with the canonical type; `optString`/`optInt` defaults can no
  longer manufacture a valid-looking object.
- `chainId` non-blank.
- `mandateHash`, `recipientHash`, `payloadHash` must be lowercase 64-character SHA-256 hex
  (the form `MandateEvidence.sha256` produces).
- `attachmentHash` must be empty or a canonical hash.
- `sourceStage` must be integral and >= 1 (the writer rejects stage < 1 and never emits 0).
- Empty `appIdentity` remains legitimate (no application applies); empty `attachmentHash`
  remains legitimate (no attachment applies).
- The existing semantic identity-mismatch filter (`chainId`/`sourceStage` vs checkpoint) is
  **unchanged** by scope and remains a documented limitation.

Regression tests added (10 new, class now 29 cases, suite 103): `nullOperationIdsIsCorrupt
NotTaskFallback`, `nullClosedFlagIsCorrupt`, `nullRevocationPendingFlagIsCorrupt`,
`nullChainIdIsCorrupt`, `nullRequestSequenceIsCorrupt`, `explicitNullOptionalFieldsAreCorrupt`,
`incompleteEvidenceBindingIsCorrupt`, `wrongTypedEvidenceBindingFieldIsCorrupt`,
`canonicalNullEvidenceBindingIsValid`, `canonicalEvidenceBindingRoundTripsAsValid`.

Every malformed case asserts CORRUPT, `latest()` empty, `pendingRevocations().blocked`,
`markRevocationPending()` FAILED, `clear()` false and preserved evidence.

## Remaining limitations (honest)

- One corrupt row still suspends automatic stage-chain recovery for **all** chains; there is
  still **no owner remediation path** (out of scope by mandate).
- `evidenceBinding` whose identity does not match the checkpoint is still dropped by the
  pre-existing semantic filter rather than reported as corruption — separate authorization.
- `MandateEvidence.ledger` still uses the permissive `EvidenceBinding.fromJson`; the strict
  validator applies to the persisted-row integrity path only (semantic path unchanged).
- `decode()` (raw string, no owning row) cannot verify row identity; consumers holding a
  `PlannerEntity` must use `inspect()`.
- Strictness will reject checkpoints written by a hypothetical downgrade that omits required
  fields; intended, but re-check if downgrade support is ever added.
- Physical device, independent acceptance and release remain NOT_RUN / HOLD.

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
