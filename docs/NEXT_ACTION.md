# NEXT_ACTION — aSu INT005A public snapshot

**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08D-R2A — COMPLETE (source + tests + CI)

## State at this checkpoint

| Item | Value |
|---|---|
| Branch HEAD | `3ad59754801fd9a445f2d0e7cd45eb327c891b99` |
| CI run | [#10](https://github.com/zuk82/misc-dat-731/actions/runs/51829583859) — **SUCCESS** on `3ad5975` |
| Tests (CI + local) | 107 tests / 9 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17865691946`, 31,428,508 bytes, SHA-256 `8580691a4d0fff4b02f6709ef3f00fe67970df9a760584abd7a8884d3459b200` |
| Physical device | NOT_RUN |

## CP-08D-R2A status: PASS_LOCAL + PASS_CI (not independently accepted)

Defect: `strictLong()` routed Int, Long and Double through Double. Doubles quantise above
2^53, so a persisted `requestSequence` of `1798240000123000000` was read back as
`1798240000123000064` (**+64**) — a silent mutation of scheduling order.

| Input type | Old behaviour | New behaviour |
|---|---|---|
| `Int` | via Double (exact, but indirect) | converted directly |
| `Long` | **via Double (lossy > 2^53)** | returned directly |
| `Double` | accepted if finite/integral/in Long range | accepted only if finite, integral and within +/-2^53 |
| other | rejected | rejected |

`requestSequence`: absent -> legacy `0`; explicit `0` -> valid; any negative -> CORRUPT;
non-integral / ambiguous / out-of-range -> CORRUPT. Production sequence generation is
untouched. `savedAt` (> 0) validation is unchanged and still uses the fixed parser.

### Round-trip evidence

- Before encode: `1798240000123000000`
- After encode -> Room -> `inspect()` / `decode()`: `1798240000123000000` (identical)
- Pre-fix behaviour for the same input: `1798240000123000064` (delta +64)

### Regression tests added (4 new; class 33 cases, suite 107)

1. `largeRequestSequenceRoundTripsWithoutPrecisionLoss` (fixture asserted > 2^53)
2. `negativeRequestSequenceIsCorrupt` (full fail-closed invariant set)
3. `legacyZeroRequestSequenceStaysValid` (explicit 0 and absent key both 0)
4. `ambiguousFloatingRequestSequenceIsCorrupt` (`1e19` and `1.5` rejected)

Negative-case guard verification: reverting only the parser makes tests 1 and 2 fail, so the
guard is demonstrated rather than assumed. All CP-08D-R1/R2 tests are retained.

## Remaining limitations (honest)

- One corrupt row still suspends automatic stage-chain recovery for **all** chains; there is
  still **no owner remediation path** (out of scope by mandate).
- `evidenceBinding` whose identity does not match the checkpoint is still dropped by the
  pre-existing semantic filter rather than reported as corruption — separate authorization.
- `MandateEvidence.ledger` still uses the permissive `EvidenceBinding.fromJson`; the strict
  validator covers the persisted-row integrity path only.
- `decode()` (raw string, no owning row) cannot verify row identity; consumers holding a
  `PlannerEntity` must use `inspect()`.
- `strictInt()` still bounds through Double, which is exact for the whole Int range, so it is
  safe; it was deliberately left untouched per scope.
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
