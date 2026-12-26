# CONTINUATION-006 — executive report (Executor 2)
Date: 2026-12-25 (Asia/Jakarta)
Repo: [private-source] | Branch: integration/asu-r4-selective-001
Mandate: WO-ASU-MASTER-REMEDIATION-001
Start HEAD: 87115ad77e32cf9a88de4a06b74f5347cef662eb
Source SHA at start: cdc98be44bf0fa38da0e5ada07ae0c81b8d3fd0c (87115ad is its documentation-only child)
End source HEAD: b5e42a230add8d5a90580a56eac2c3c9a333259f (test-only addition; production source unchanged from cdc98be)
Protected main: 51c77dfc799e7737e51a3f4d45940121aae4bee2 (verified unchanged before and after)
Disposition: INTEGRATION HOLD.

## Correction to the previous handoff
CONTINUATION-005 still named cdc98be as HEAD and reported #538 attempts 1–3. The remote branch had already
advanced to 87115ad (docs only). GitHub now reports #538 attempt 4 and a further #539 on 87115ad. Both are
reconciled below. Source SHA and audit-document SHA are kept distinct throughout; the documentation-only
commit 87115ad does not validate source.

## Headline result
The Actions runner-allocation blocker is confirmed to persist at the account/infrastructure level and is
outside this executor's permissions. To avoid a false NOT_RUN verdict on current source, the source was
verified locally with the repository's own Gradle build, the original Shared Probe agent, and the full
JUnit/Robolectric suite. Current source compiles and the whole suite is green locally. This is LOCAL
evidence, not the official workflow, and is labelled as such everywhere.

## CI status (unchanged in kind — runner allocation)
- #536 / 51722972395 / 6537215f: SUCCESS with real runners (build runner 1000000491, 25 steps;
  instrumentation runner 1000000493, 9 steps). Predecessor-only evidence.
- #537 / 51734481525 / c0d190c: build job runner_id=0, zero steps, no log blob (404). No runner allocated.
- #538 / 51734798504 / cdc98be attempt 4: build job runner_id=0, zero steps. No runner allocated.
- #539 / 51735760475 / 87115ad: build job runner_id=0, zero steps. No runner allocated.
- Controlled retry this session: workflow_dispatch 51742431616 on 87115ad -> build job runner_id=0,
  zero steps, failed in ~7 s. Instrumentation job skipped (needs build).
These are NOT source compile failures and NOT source passes. No current-SHA CI artifact exists.
The token available to this executor returns HTTP 403 for repo Actions permissions, self-hosted runners and
billing, so the root cause (quota / spending limit / hosted-runner outage) cannot be read here.

## Local evidence at current source (LOCAL, not CI)
Environment: Temurin JDK 17.0.13, Android SDK platform 34 / build-tools 34.0.0, Gradle 8.7 wrapper.
- :app:compileDebugKotlin -> BUILD SUCCESSFUL at 87115ad.
- :app:testDebugUnitTest with original Probe agent (-I audit/shared-probe-001/probe-init.gradle):
  2,249 tests / 205 classes / 0 failures / 0 errors / 0 skipped at b5e42a2 (2,241 at 87115ad before the
  test-only commit).
- Shared Probe agent integrity PASS sha256 3f0163e448d6c0d8f4c35f0a843805fd7a8a187a4c7116918c5f0981581b471c,
  loaded exactly once (ASU_PROBE_AGENT_ACTIVE).
- AuditIndependentTestR2A: 65/65.
- :app:assembleDebug -> BUILD SUCCESSFUL. APK SHA-256
  6ce8e29034493c3b3fbfb7e401907980e29cfb30b6b36392d8c961445824f3c1, 31,315,140 bytes (reproducible across
  two builds at 87115ad and b5e42a2, which differ only in a test file).
- Production Probe isolation PASS (no Probe.class entry; no LProbe; descriptor in any dex).

## What changed in this continuation
One commit, test-only: b5e42a2 adds eight regression cases to StageChainCheckpointRepositoryTest proving the
CP08 durable revocation fence across failure/race modes that were previously untested (Room write failure,
lost CAS race, Room read failure, corrupt snapshot, failed clear, evidence-preserving clear, re-fence union,
restart durability). No production source was modified. No assertion was weakened.

## Assessment of the four CONTINUATION-005 source commits
Reviewed c0d190c and cdc98be. The fence design is sound: closed+revocationPending is persisted before any D
revoke; operation IDs are unioned across every persisted snapshot; latest() blocks all snapshots of a chain
when any marker exists; clear() orders the pending marker last; startup retry precedes recovery. Eager D
revocation on a FAILED fence is safe because revocation is terminal — beginAttempt refuses CANCELLED/REVOKED
operations, so a later resume can never mint a false PROVEN. This is recorded as verified, not changed.

## Registers (unchanged counts; evidence strengthened)
102 criteria: 74 PARTIAL / 28 NOT_VERIFIED.
K01–K20: 20 PARTIAL.
V01–V12: 12 NOT_VERIFIED.
Eight routes: 3 PARTIAL / 3 BLOCKED / 2 NOT_VERIFIED. None Level 4 or 5.
CP08 PARTIAL (fence now locally tested; positive/idempotent E1 runtime matrix still open).
CP09 PARTIAL (no production proposal->dispatch caller — confirmed by call-site inspection).
CP10 PARTIAL (Emergency Stop not implemented anywhere in source).
CP11 PARTIAL. CP12 NOT_RUN (no runner).

## Not claimed
Not production-ready. No CI proof at current SHA. No emulator or physical-device run this session. No
independent acceptance. Main unchanged; no merge, PR or release; no force-push; history preserved.
