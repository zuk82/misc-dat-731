# Stage H — physical device protocol
Prepared: 2026-12-25 | Target: Samsung Galaxy S9, Android 10/API 29 | Status: NOT_RUN

## Preconditions
Owner supplies target device and confirms test app accounts. Install only APK built from final validated SHA; record SHA, CI run, artifact ID, APK SHA-256, app version and Android build. Record baseline permission/accessibility/notification/service state. Use dedicated test accounts and non-production recipients; get explicit consent for each external effect. Redact private content and identifiers in evidence.

| ID | Test | Expected result | Evidence | Status |
|---|---|---|---|---|
| H-01 | WhatsApp actual SEND vs draft/handoff | Distinguish draft from sent; ≤1 dispatch; destination-side confirmation | redacted before/after + send confirmation | NOT_RUN |
| H-02 | Music playback | Open/queue is not playback; require playback state | media session + observed state | NOT_RUN |
| H-03 | Camera file saved | Launch is not success; require saved file | URI, size, timestamp, checksum | NOT_RUN |
| H-04 | Multi-step multi-app | Preserve task/step/attempt/operation identity and no replay | per-step postconditions + dispatch counts | NOT_RUN |
| H-05 | TalkBack | Correct labels, focus order, status and emergency controls | manual screen-reader report | NOT_RUN |
| H-06 | ACC-03 Mandiri/Monitor/Off | Same goal respects each mode's boundary | mode, state, dispatch and outcome evidence | NOT_RUN |
| H-07 | Accessibility disconnect/reconnect | No dispatch while disconnected; reconnect never reauthorizes stale work | service state, lease generation | NOT_RUN |
| H-08 | Android/process restart | Unknown action inspected; non-idempotent step not auto-redispatched | durable checkpoint + dispatch count | NOT_RUN |
| H-09 | I24/I38/T40 | Accounting/recovery/rollback satisfy owned tests | DB snapshots, test IDs, rollback hash | NOT_RUN |
| H-10 | Permission revoke | Deny new dispatch and invalidate stale approval/lease | permission state + zero dispatch | NOT_RUN |
| H-11 | AppFunctions/Framework/MCP/Vendor | Claim only real supported and authorized invocation | provider/version/permission/trace/postcondition | NOT_RUN |
| H-12 | Shell/Termux | Keep explicit route; no silent fallback/escalation | command identity, bounded output, cancel trace | NOT_RUN |

Stop on unauthorized or duplicate dispatch, privacy leak, false VERIFIED/PROVEN, permission bypass or evidence mismatch. Preserve logs and mark FAIL; do not continue external effects.

## CURRENT BLOCKER (CONTINUATION-006, 2026-12-25)
Stage H cannot start: no official-CI APK exists at the current source SHA because Actions runner allocation
is failing (#537/#538/#539 + dispatch 51742431616: runner_id=0, zero steps). A LOCAL debug APK was built
(sha256 6ce8e29034493c3b3fbfb7e401907980e29cfb30b6b36392d8c961445824f3c1) but it is NOT a validated-SHA
candidate and must not be installed for acceptance. Do not begin Stage H until an official workflow run at
the exact HEAD produces the APK, its artifact ID and its SHA-256.
