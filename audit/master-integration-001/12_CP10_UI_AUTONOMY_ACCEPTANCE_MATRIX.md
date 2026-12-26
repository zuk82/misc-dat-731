# CP-10 — UI, dashboard and autonomy matrix — CONTINUATION-006
Date: 2026-12-25 | Source HEAD: b5e42a2 (prod source cdc98be) | Status: PARTIAL
Preserved: READY-only queue priority with persisted snapshot-CAS; EV-04 canonical read-only evidence
presenter; ResumePolicy guards against active, approval, uncertain, async-pending, invalid-index and
stopAfterResult auto-resume. Task cancellation uses the CP-08 chain-wide D revocation fence, now locally
tested (see 10).
| Area | Status | Gap |
|---|---|---|
| Reprioritize (UI-TD-06) | PARTIAL | UI callback and concurrent scheduler/reload/restart/duplicate dispatch |
| EV-04 evidence viewer | PARTIAL | UI->engine->persistence lifecycle and privacy test; UNKNOWN must remain UNKNOWN |
| Pause | PARTIAL | Pause is not defined as distinct from Cancel in source; no dispatch-race proof |
| Resume | PARTIAL | Integrated UI/engine/Room and uncertain-action no-redispatch |
| Cancel | LOCAL PASS (fence) | Chain-wide revoke fence proven locally; revoke-failure/retry/process death at runtime still open |
| Emergency Stop | NOT_IMPLEMENTED | No global dispatch barrier exists anywhere in source |
| Multi-task/dependency | PARTIAL | Full scheduler/restart reconciliation |
| Approval/permission | PARTIAL | Revoke race, callback and profile-switch matrix |
| Mandiri/Monitor/Off (ACC-03) | PARTIAL | Identical goal over all three modes |
| Lifecycle | PARTIAL | Rotation, recreation, process death, late callback, listener cleanup |
| TalkBack | NOT_RUN | Physical manual accessibility walkthrough |
## Emergency Stop — precise finding
`grep -rn "EmergencyStop|emergencyStop|dispatchBarrier"` over app/src/main returns no match. There is no
global dispatch barrier, so CP-10 cannot claim Emergency Stop semantics. Implementing one touches the
ActionExecutor admission boundary and is a product-level decision; it was NOT invented this session.
Next action: define the barrier at the ActionExecutor admission point (deny new dispatch while set, stop
queued tasks, reject late callbacks), prove it with a dedicated test, and keep the rule that an external
effect already sent to another app is never reported as undone.
Cancel/Emergency Stop must prevent new dispatch at the defined boundary. Neither may claim an external
action already sent to another app was undone.
