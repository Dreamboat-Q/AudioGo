# Audio-Go — Start Here

Updated: 2026-12-17
Repository: `Dreamboat-Q/AudioGo`
Formal branch: `main`

## Mandatory takeover procedure
1. Read the complete contents of all eight project-memory files before changing code:
   - `START_HERE.md`, `LATEST_HANDOFF.md`, `WORKING_SET.md`, `BLOCKERS.md`
   - `TASK_TRACKER.md`, `TEST_RESULTS.md`, `DECISIONS.md`, `SESSION_LOG.md`
2. Verify live GitHub main SHA, open/closed PRs and heads, latest CI/Test Builds/Release runs, artifacts, tags and public Release state. GitHub is authoritative for live refs.
3. Inspect the actual latest failure logs and determine whether they are source, workflow, infrastructure or physical-device issues. Never transfer green results across SHAs.
4. Continue the highest-priority unfinished engineering task unless the user explicitly asks for a report or to stop. If asked for a report, stop investigation/development and report the evidence already gathered.
5. Do not claim a local checkout or clean working tree unless a local repository was actually mounted and inspected.

## Current handoff
- Read `LATEST_HANDOFF.md` for current release/PR/test state and next action.
- Read `WORKING_SET.md` for product constraints and capability map.
- Read `BLOCKERS.md` before trying a known issue; maximum three materially different attempts per blocker.
- Read exact-SHA evidence in `TEST_RESULTS.md`; chronology and prior failed approaches are in `SESSION_LOG.md`.

## Fixed product constraints
- Windows PC + Android only.
- Phone-to-PC audio transport is wireless Wi-Fi/LAN or phone hotspot only. No USB, ADB, RNDIS, Ethernet tether or other wired phone transport.
- Auto-connect only to already paired device identities; unknown devices require explicit approval.
- No app-authored Toast, mute flash, status lamp or extra prompts. Keep only the mandatory Android foreground-service notification.
- Microphone and reverse-microphone work remains deferred.
- Production Opus frame duration is exactly 10 ms.
- Control/discovery RTT is not ear-to-ear audio latency.
- CI, installers and emulators are not physical-device acceptance.

## Ongoing memory maintenance
After each meaningful change, failure, test, PR merge or release milestone:
1. Update the relevant memory file with exact SHA, run ID, result and evidence.
2. Close resolved blockers and preserve the root cause/fix in `TEST_RESULTS.md` or `DECISIONS.md`.
3. Refresh `LATEST_HANDOFF.md` whenever live state or next action changes.
4. Keep chronology concise in `SESSION_LOG.md`; do not duplicate long reports across files.
5. Before handoff, audit diffs, exact-SHA checks, scope, permissions, release assets and all unverified physical acceptance items.

## Working rules
- Three materially different attempts maximum per blocker, then record and switch routes.
- Do not poll CI indefinitely; check once, then return to other useful work.
- Batch coherent changes to avoid invalidating in-flight CI.
- Do not ask the user for information already present in project records.
- Do not merge PR #4 wholesale; it contains deferred microphone and prohibited USB/ADB paths.
