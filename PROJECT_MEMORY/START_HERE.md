# Audio-Go — Start Here

**Updated:** 2026-12-16  
**Repository:** `Dreamboat-Q/AudioGo`  
**Production branch:** `main`

## Mandatory full project-memory recovery

At the beginning of every new Audio-Go work session, read the **complete contents** of all eight files below. Do not replace full reading with excerpts, search snippets, summaries, or only the latest handoff. Read them in parallel where practical, then reconcile contradictions against the newest dated entries and live GitHub state.

1. `PROJECT_MEMORY/START_HERE.md`
2. `PROJECT_MEMORY/LATEST_HANDOFF.md`
3. `PROJECT_MEMORY/WORKING_SET.md`
4. `PROJECT_MEMORY/BLOCKERS.md`
5. `PROJECT_MEMORY/TASK_TRACKER.md`
6. `PROJECT_MEMORY/TEST_RESULTS.md`
7. `PROJECT_MEMORY/DECISIONS.md`
8. `PROJECT_MEMORY/SESSION_LOG.md`

After reading, understand what is already implemented, what is intentionally deferred, which failures have already been tried and resolved, and the actual next blocker. Do not reopen solved investigations without new evidence.

## Live repository verification

Use GitHub as the source of truth. Check current `main` SHA, open PRs and branch heads, exact-head CI and Test Builds, release/tag state, and downloadable artifacts. Every test result must be tied to the exact tested SHA. Never treat an older green run as validation for a newer commit. Emulator results are not physical-device acceptance.

Do not claim to have inspected a local worktree unless one is actually available and inspected.

## Work and blocker policy

- Continue real implementation and verification; do not stop after reading documentation and reporting.
- For a blocker, make at most three materially different attempts, record evidence, then switch to another useful workstream rather than looping.
- Do not poll indefinitely while waiting for CI. Use independent work where possible.
- When the user asks for a report, stop development and investigation immediately and report only the evidence already collected.
- Do not ask the user to repeat constraints or decisions already present in these files or prior context.

## Product invariants

- Windows PC and Android only.
- Phone-to-PC transport is wireless Wi-Fi/LAN or phone hotspot only. No USB, ADB, RNDIS, or wired phone transport in the product.
- Previously paired devices may auto-discover and reconnect; unknown devices must never be silently trusted.
- No app-authored Toasts, mute flashes, status lamps, tray popups, or unnecessary state prompts. Preserve only required platform UI and explicit security approval.
- Microphone work remains deferred.
- Production Opus frame duration remains exactly 10 ms.
- Control RTT is not audio-path RTT or calibrated ear-to-ear latency.

## Memory upkeep

After each meaningful fix, failure, exact-SHA test, PR merge, or release-state change, update the relevant files in this directory. Keep resolved issues out of the active blocker list, preserve failed-attempt evidence, and append a concise session entry so the next handoff does not repeat work.
