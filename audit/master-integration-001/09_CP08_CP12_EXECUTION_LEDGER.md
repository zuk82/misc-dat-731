# CP-00–CP-12 execution ledger — CONTINUATION-006
Date: 2026-12-25 | Source HEAD: b5e42a2 (prod source cdc98be) | main: 51c77df unchanged
| CP | Status | Evidence boundary |
|---|---|---|
| CP-00 | NOT_VERIFIED | Prior baseline retained, not re-audited here |
| CP-01 | NOT_VERIFIED | R4 auth source retained; combined proof absent |
| CP-02 | NOT_VERIFIED | Result/evidence criteria not revalidated |
| CP-03 | NOT_VERIFIED | No complete eight-route runtime matrix |
| CP-04 | NOT_VERIFIED | Planner/recovery partial prior evidence |
| CP-05 | NOT_VERIFIED | E1 event/process/device matrix not rerun |
| CP-06 | NOT_VERIFIED | Room/E1 evidence retained, not current combined acceptance |
| CP-07 | PASS at prior checkpoint only | 3e7f432d / CI #530 |
| CP-08 | PARTIAL | D->E1 route exists; durable fence locally compiled + locally tested (2,249 suite, 16 CP08 tests); positive/idempotent E1 runtime matrix and E-003 still open |
| CP-09 | PARTIAL | Read-only /cek-teks wired; ProposalGate + narrow OPEN_APP broker exist; no production proposal->dispatch caller (call-site inspection) |
| CP-10 | PARTIAL | Priority CAS, EV-04, ResumePolicy retained; Emergency Stop absent from source; Pause/lifecycle/TalkBack open |
| CP-11 | PARTIAL | 102/20/12/8 preserved; five-WO outside-102 mapping still open |
| CP-12 | NOT_RUN | No runner; local APK + suite exist but are NOT the official workflow |
No status is promoted from local evidence. Local evidence is separated from CI everywhere.
