# Master integration handoff — CONTINUATION-006 (Executor 2)
Date: 2026-12-25 | Repository: [private-source]
Branch: integration/asu-r4-selective-001
Start HEAD: 87115ad77e32cf9a88de4a06b74f5347cef662eb
End HEAD (source+test): b5e42a230add8d5a90580a56eac2c3c9a333259f
Docs tip: 11aba12 (this handoff) and any further docs-only descendant; no production source in either
Production source: cdc98be44bf0fa38da0e5ada07ae0c81b8d3fd0c (unchanged by this continuation)
Main: 51c77dfc799e7737e51a3f4d45940121aae4bee2 (verified unchanged before and after)
Disposition: INTEGRATION HOLD.

## Commits created this continuation
b5e42a230add8d5a90580a56eac2c3c9a333259f — test(cp08): cover durable revocation fence failure modes.
  Test-only: StageChainCheckpointRepositoryTest gains 8 cases. No production source touched.
Forward-only; no reset, rebase, squash or force-push. Prior commits preserved.

## Inherited commit chain (not authored by Executor 2)
2dd19ad — revoke planner D claims on user stop.
6537215f — revoke D operations on every stage-chain stop path.  (CI #536 fully validated this)
c0d190c — persist pending chain revocations before cleanup.
cdc98be — fence all snapshots during pending revocation.
87115ad — refresh continuation 005 handoff docs (documentation only; does not validate source).

## What this continuation established
1. Verified branch/main/ancestry: 51c77df is the merge-base and ancestor of the branch.
2. Confirmed the CI blocker is runner allocation, not source: #537/#538(attempt 4)/#539 and a controlled
   workflow_dispatch (51742431616) all report runner_id=0, zero steps, ~7 s. #536 is the last run with real
   runners. Executor token is 403 for billing/runners, so root cause needs the owner.
3. Because CI is unavailable, verified current source LOCALLY with the repo's own Gradle build and Probe:
   compile OK; 2,249 tests / 205 classes / 0 failures / 0 errors / 0 skipped; R2A 65/65; Probe loaded once;
   APK sha256 6ce8e29034493c3b3fbfb7e401907980e29cfb30b6b36392d8c961445824f3c1 (31,315,140 B);
   production Probe isolation PASS. This is LOCAL evidence, not the official workflow.
4. Audited the CP08 fence and added 8 regression cases covering Room write failure, lost CAS race, Room read
   failure, corrupt snapshot, failed clear, evidence-preserving clear, re-fence union and restart durability.
5. Confirmed CP09 has no production proposal->dispatch caller, and CP10 has no Emergency Stop in source.
   Neither was fabricated.

## Validation boundary (do not collapse)
- Implemented in source: yes (fence, D->E1, ProposalGate, EV-04, ResumePolicy).
- Connected to production call-sites: /cek-teks consultation yes; specialist proposal->dispatch NO.
- Locally tested: compile, full suite, CP08 fence, APK, isolation — yes.
- Integrated tested (official CI): NO — runner not allocated.
- Emulator verified: NO. Real device verified: NO. Independent acceptance: NO.

## Remaining
Restore Actions runner; rerun official workflow on exact HEAD (E-003, lint, APK, API29). Complete CP08
positive/idempotent E1 runtime matrix. Close the corrupt-marker chain-association gap. Add a real CP09
delegation route only with owner authorisation + provider. Implement and prove CP10 Emergency Stop + Pause.
Map the five work orders outside the 102 register. Stage H physical protocol. Independent audit + owner
acceptance. See 15 for the per-item next action.
