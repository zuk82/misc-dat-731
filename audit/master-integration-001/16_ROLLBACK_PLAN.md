# Rollback / recovery plan — CONTINUATION-006
Date: 2026-12-25
Branch: integration/asu-r4-selective-001
Source HEAD: b5e42a230add8d5a90580a56eac2c3c9a333259f (production source cdc98be)
Last fully validated predecessor: 6537215f27198fbf866bc1cc059085dea59a1885 (CI #536)
Main: 51c77dfc799e7737e51a3f4d45940121aae4bee2 unchanged.
Use only forward commits. Never reset, rebase, force-push or rewrite. Preserve failing commits and logs; if
unsafe, create a normal forward fix/revert after confirming no Actions run is active. #536 APK/hash applies
only to 6537215f. Do not remove operation IDs or weaken revoke fences to obtain green CI.
The only commit added this continuation (b5e42a2) is test-only; reverting it cannot affect production
behaviour, only the extra fence regression coverage.
No main/candidate-branch mutation, merge, PR or release.
