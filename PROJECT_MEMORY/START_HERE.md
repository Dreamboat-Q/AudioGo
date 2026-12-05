# Audio-Go — recovery entry

Updated: 2026-12-05  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Development branch: `work/audio-go-integration` · Integration PR: [#2](https://github.com/Dreamboat-Q/AudioGo/pull/2)

## Fast recovery (read in this order)

1. Read `LATEST_HANDOFF.md`: one-page current SHA, CI state, new fixes, resolved issues and next steps.
2. Read `CURRENT_STATUS.md` for full current state, then active rows in `TASK_TRACKER.md` and matching sections in `BLOCKERS.md`.
3. Read only the newest dated entry in `SESSION_LOG.md`; older entries are history, not active work.
4. Query GitHub again before coding: live branch/PR SHA, CI jobs and artifacts. Inspect the actual source and tests at that SHA. After each commit, verify its tree and every changed file before starting more work.
5. For anything marked resolved, check its named source/test once. Do not repeat the old investigation unless new evidence contradicts the fix.

## Hard product constraints

- Windows desktop + Android only.
- Phone-to-PC audio over Wi-Fi/LAN wireless only, including Wi-Fi hotspot. No USB/ADB, wired transport or other platforms.
- No recurring setup, daily cable insertion or repeated pairing/authorization. Any extra wireless method requires one-time setup, unattended reconnect and explicit approval.
- No app-authored mute flash, badges, status indicators, tray prompts, toasts or other state notifications. Operation stays unobtrusive.
- **First-release scope is exactly 15 numbered tasks:** #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded from this release, completion percentage and today's workload; they belong to a separate future iteration.
- Reuse mature open-source code when useful; verify license, notices, security and compatibility.
- At most three genuinely different approaches per blocker. Record outcomes, park it if unresolved, and move on.
- Commit coherent code promptly and update handoff memory in the same checkpoint.

## Handoff rules

- Track each issue as **symptom → cause → fix → regression test → remaining limit**. Mark resolved issues explicitly so a later session does not re-open them.
- GitHub source/commit is implementation evidence. CI and artifacts apply only to their exact SHA. Physical acceptance needs an explicit device test record.
- **Commit-tree guard:** build each new tree from the exact `tree.sha` of its current parent commit, never from an older checkpoint. After every commit, inspect its changed-file list and fetch every changed file at the new SHA; compare the resulting blob IDs/content with the intended versions before continuing.
- A conversation turn does not run a persistent coding agent. CI validates/builds; it does not implement the next task.
- GitHub connector access cannot establish local working-tree cleanliness. Mark local state unknown unless a local checkout was inspected.
- Progress reports include task number, current stage, completion/remaining estimates and whole-project estimate. Estimates must be labelled as such.

## Memory map

- `LATEST_HANDOFF.md`: concise first-read snapshot; start every recovery here.
- `CURRENT_STATUS.md`: detailed current handoff and task-by-task status.
- `TASK_TRACKER.md`: 15 first-release tasks; microphone items are future backlog and excluded.
- `BLOCKERS.md`: unresolved gaps plus an explicit ledger of resolved issues.
- `TEST_RESULTS.md`: exact-SHA CI/build evidence and physical-device status.
- `SESSION_LOG.md`: append-only history; newest entry wins.
- `DECISIONS.md`: durable technical/product rationale.
- `CHANGELOG.md` / `docs/PROJECT_ROADMAP.md`: historical/product context as needed.
- `docs/FIRST_RELEASE_ACCEPTANCE.md`: one coordinated Windows + Android physical acceptance pass for the 15 in-scope tasks.

Do not copy old progress percentages forward. Recompute from current GitHub state and remaining acceptance.
