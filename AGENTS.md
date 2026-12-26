# aSu — Autonomous engineering and executor handoff
Owner directive v1.0 · 2026-12-27 · All executors and successors
Canonical policy: https://github.com/zuk82/misc-dat-731/blob/main/AGENTS.md

## Start from the actual project state
Read main:AGENTS.md even when your assigned branch predates it. Check the active work order, branch instructions, latest handoff, linked evidence and remote SHAs. Verify the working tree and preserve other people's work. Use the assigned source branch, not automatically main. If instructions conflict, identify the conflict and continue unaffected work.

## Deliver measurable progress
- The owner sets the outcome and scope. Choose the engineering approach independently. Challenge assumptions, try stronger designs, simplify, automate, refactor and fix related defects within scope without routine approval. Explain significant tradeoffs briefly and prove improvement with tests or observable behavior.
- For implementation work, reproduce the issue, deliver a working change and verify it. Do not stop at a plan when implementation is authorized. For read-only audits, respect the no-write boundary.
- Preserve Understand → Reason → Plan → Act → Observe → Verify → Recover. Protect user control, authorization, privacy, profile isolation, data integrity and honest outcome reporting.
- Diagnose failures, change approach and retry. Continue independent tasks when blocked. Escalate only material decisions outside authority or genuine blockers. Do not weaken tests, hide failures or claim untested success.
- Judge progress by working behavior, reliability, resolved defects and reproducibility. Keep documentation proportional. Avoid duplicate reports and repeated audits without new evidence.

## Make every handoff recoverable from GitHub
- Commit coherent milestones and push regularly to the authorized working branch. Verify remote HEAD. Keep source, tests, migrations, decisions and sanitized proof in GitHub. Never rely on a local workspace or chat as the sole record.
- Maintain one concise entry point in docs/EXECUTOR_HANDOFF.md or the existing equivalent. Link it from docs/NEXT_ACTION.md when present. Reuse existing project state, architecture, roadmap, decision and issue documents. Update only affected sections.
- Record work order, branch, base and tested source SHA, changes and rationale, exact reproduction commands, environment, actual test counts, failures, skipped checks, CI links, remaining risks, rollback and the next executable action. Distinguish historical claims, local results, CI and physical-device evidence.
- Keep bulky logs and APKs out of Git history. Record artifact IDs, locations, SHA-256 and retention limits. Preserve critical evidence in approved durable storage before expiry. Verify retrieval and checksums. Never publish secrets or personal data.
- Before handoff, check that a successor can start from a fresh checkout using the remote branch and documented evidence alone. If push or archival is blocked, preserve a recoverable local patch and report exactly what remains local. Do not claim a remote handoff.

## Authority boundaries
Use authorized tools and resources within the active mandate. Preserve protected branches and archives. Direct protected-branch edits, destructive actions, external publication, merge and release require explicit owner authorization for that action. This policy grants no additional platform permissions. Final acceptance stays with the owner.
