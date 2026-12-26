# CP-09 — F × D × E1 specialist runtime matrix — CONTINUATION-006
Date: 2026-12-25 | Source HEAD: b5e42a2 (prod source cdc98be) | Status: PARTIAL
## Production wiring (confirmed by call-site inspection)
TwoBrainRouter -> SpecialistCommandPort -> LocalTextReview -> /cek-teks is wired as local, read-only
consultation. LocalTextReview builds a DBackedSpecialistRuntime and calls consultBatch() only. It registers
two on-device counters ("kata", "baris") and never submits a Proposal.
The delegation machinery exists and is well-formed:
- ProposalGate.propose() is fail-closed: it requires a primary OperationScope and D OperationClaimAuthority,
  rejects foreign requests, calls claims.claim(), maps DUPLICATE/DENIED/UNAVAILABLE, submits only after
  CLAIMED, then claims.complete(); a broker exception maps to UNKNOWN and forbids replay.
- DTaskScopedOpenAppBroker validates an exact OPEN_APP + exact TaskGrantStore grant before calling
  ActionExecutor.executeOpenApp.
- DBackedSpecialistRuntime constructs AndroidSpecialistEntryPoint with broker + claims; entry.proposalGate()
  is exposed but has NO production caller.
## Confirmed gap
No production primary-owned call-site drives a specialist Proposal through ProposalGate ->
DOperationClaimAuthority -> exact task scope/grant -> approval -> official ActionExecutor -> authoritative
postcondition. Consultation is not delegation, and this mandate did not convert it into delegation.
## Why no adapter was added this session
The only wired capability is OPEN_APP. No registered specialist emits an OPEN_APP proposal, and there is no
real external specialist provider (AppFunctions host, framework service, vendor SDK, MCP transport) to
delegate to. Building a synthetic specialist that dispatches real actions would (a) invent a provider, (b)
create a new dispatch path, and (c) promote test-shaped authority into production — all explicitly forbidden.
The honest disposition is a precise blocker plus a design constraint, not a fabricated route.
| Scenario | Evidence | Status |
|---|---|---|
| /cek-teks local consultation | Production read-only route; consultBatch only | LOCAL PASS |
| Proposal to primary policy | Gate/broker correct; production caller absent | NOT_VERIFIED |
| OPEN_APP without grant | Negative isolated tests reject before executor | PASS_LOCAL only |
| Durable duplicate/restart | D owns journal; complete F dispatch path absent | NOT_VERIFIED |
| Disabled/re-registration | Registry controls exist | PARTIAL |
| Provider version/install drift | Contract fixtures; no live provider | NOT_VERIFIED |
| Cancellation/revoke/late proposal | Local engine tests; dispatch bridge absent | NOT_VERIFIED |
| Budget/refund/cost | Components and tests exist | PARTIAL |
| Consultation vs delegation | Separate paths; no proposal dispatch caller | PARTIAL |
| Batch/workflow scope | Contracts exist; production integration absent | NOT_VERIFIED |
## Next action / dependency
Owner must name a real delegation use-case and an authorised provider, then a primary-owned adapter can be
added that (1) requires an exact task grant, (2) never bypasses primary policy, (3) keeps ActionExecutor the
sole dispatch authority, (4) treats dispatcher ack as not VERIFIED, (5) blocks duplicate/replay/restart, and
(6) is proven with positive+negative+restart+cancel+budget+privacy tests. External: AppFunctions host/OS
permission, concrete framework service, vendor SDK/credentials/version/billing, MCP transport/auth.
