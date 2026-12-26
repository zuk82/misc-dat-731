# Test status and evidence — CONTINUATION-006
Date: 2026-12-25 | Source HEAD: b5e42a230add8d5a90580a56eac2c3c9a333259f (prod source = cdc98be)
| Gate | Evidence | Current source status |
|---|---|---|
| Kotlin/Android compile | LOCAL: :app:compileDebugKotlin BUILD SUCCESSFUL at 87115ad | LOCAL PASS |
| Unit/Robolectric | LOCAL: 2,249 tests / 205 classes / 0 failed / 0 errors / 0 skipped at b5e42a2 | LOCAL PASS |
| Architecture checks | included in the local suite | LOCAL PASS |
| Shared Probe | Probe agent verified sha256 3f0163e4...; loaded exactly once; R2A 65/65 | LOCAL PASS |
| E-003 | not run this session (no runner; harness needs kotlinc download) | NOT_RUN |
| Lint | not run this session | NOT_RUN |
| APK/SHA | LOCAL: assembleDebug OK; APK sha256 6ce8e29034493c3b3fbfb7e401907980e29cfb30b6b36392d8c961445824f3c1 (31,315,140 B) | LOCAL PASS |
| Production Probe isolation | LOCAL: no Probe.class entry, no LProbe; descriptor in any dex | LOCAL PASS |
| API29 instrumentation | no runner / no local emulator (no nested virtualisation) | NOT_RUN |
| Physical device/TalkBack | no connected physical target | NOT_RUN |
| D-E1-F-G acceptance | no complete integrated runtime proof | NOT_VERIFIED |
| Independent acceptance | no independent audit | NOT_RUN |

## What "LOCAL" means here
LOCAL = executed on this executor's machine with JDK 17, Android SDK 34, Gradle 8.7 and the repository's own
Probe init script. It is reproducible and it is real JVM/Robolectric execution, but it is NOT the official
GitHub Actions workflow, NOT an emulator, and NOT a physical device. It must not be reported as CI success.

## CI runs (unchanged kind: runner allocation)
#534 / 51640281411 / f8203c2: compiler failure at TAG and dAttestationOperationIds (historical).
#536 / 51722972395 / 6537215f: SUCCESS, 2,239 tests, Probe 54/54, R2A 65/65, E-003, lint, APK, API29 1/1.
  Predecessor only.
#537 / 51734481525 / c0d190c: runner_id=0, zero steps, no log. No runner allocated.
#538 / 51734798504 / cdc98be attempt 4: runner_id=0, zero steps. No runner allocated.
#539 / 51735760475 / 87115ad: runner_id=0, zero steps. No runner allocated.
#dispatch / 51742431616 / 87115ad: runner_id=0, zero steps, failed ~7 s. No runner allocated.
#push / 51746139053 / bcc051e (docs-only tip): build job runner_id=0, runner_name="", 0 steps,
  failed in 16 s; API29 job skipped. Same runner-allocation signature at the current tip.

## CP08 test evidence at current source (LOCAL)
StageChainCheckpointRepositoryTest: 14 tests / 0 failures
  encodeRedactsSensitiveGoalAndDecodePreservesCheckpointFields
  latestMergesRoomAndPreferenceSnapshotsAndSelectsNewestStage
  roomReadFailureFallsBackToPreferenceCheckpoint
  clearRemovesAllRoomAndPreferenceSnapshotsForLogicalChain
  pendingRevocationIsRoomDurableAndFencesEverySnapshotOfTheLogicalChain
  blankChainIdDoesNotTouchRoomOrPreferences
  failedRoomWriteLeavesTheChainUnfencedAndRecoverable            (new in b5e42a2)
  lostCompareAndSetRaceIsRetriedAndStillFencesTheChain          (new)
  roomReadFailureCannotFenceAndKeepsRecoveryBlocked             (new)
  corruptSoleSnapshotOwnerFailsClosed                           (new)
  failedCheckpointClearRetainsThePendingMarker                  (new)
  clearRetiresSchedulingMetadataWithoutDestroyingProvenEvidence (new)
  refencingAnAlreadyFencedChainUnionsNewOperationIds            (new)
  pendingRevocationSurvivesAFreshRepositoryInstanceAfterProcessDeath (new)
PlannerDAttestationCancellationTest: 2 tests / 0 failures
  uiStopRevokesEveryDOperationIdPersistedByStageChain
  uiStopRevokesDClaimEvenWhenDispatchedActionMustRemainPending

Artifacts #536 only (APK 17824486318 etc.) are predecessor evidence. Never treat them as current-source.
