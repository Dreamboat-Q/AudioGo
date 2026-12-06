# Audio-Go — recovery entry

Updated: 2026-12-06  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Memory branch: `work/audio-go-integration`  
Live main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`

## Live GitHub snapshot (re-verified 2026-12-06)

- PR #2 merged; merge commit `af4bc60ba5b61268535b22d4f58df3b22ff1e2bf`.
- PR #5 merged; merge commit / current main `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- PR #4 remains Draft and is not approved for wholesale merge.
- PR #6 and PR #7 are open. PR #7 is the current release-remediation candidate; head `c285d6e6a491b20b27118f1580f690346bc1219d`.
- Main CI `47600305096`: SUCCESS on exact main SHA.
- Release run `47600323899`: FAILURE. Rollback deleted both the v1.0.0 tag and GitHub Release. GitHub tag list is empty and Release API returns 404.
- Main version files and Cargo.lock workspace packages still consistently say 1.0.0. The failed rollback's 0.0.0 commit exists only on abandoned branch `rollback-1.0.0`; it was not merged to main.
- PR #7 head `ce106acbf132dabbf2bb30cad32663340789a03f`: CI `47656274296` and Test Builds `47656274323` are running after porting the Android foreground-service lifecycle test and removing dormant microphone prototypes. Do not inherit results from earlier SHAs.

## Fast recovery (read in this order)

1. Read `LATEST_HANDOFF.md` for current SHA, exact workflow state, blockers and next actions.
2. Read `CURRENT_STATUS.md`, then active rows in `TASK_TRACKER.md` and `BLOCKERS.md`.
3. Read only the newest dated entry in `SESSION_LOG.md`; older entries are history, not active work.
4. Query GitHub again before coding: live main/PR heads, every workflow job, artifacts and tags/releases. Inspect actual source and tests at the exact SHA.
5. After each commit, verify parent, tree SHA, changed files, blob SHA and fetched content before continuing.

## Hard product constraints

- Windows desktop + Android only.
- Phone-to-PC audio over Wi-Fi/LAN wireless only, including Wi-Fi hotspot. No USB/ADB, USB tethering, RNDIS, wired transport or other platforms.
- No recurring setup, daily cable insertion or repeated pairing/authorization. Any extra wireless method requires one-time setup, unattended reconnect and explicit approval.
- No app-authored mute flash, badges, status indicators, tray prompts, toasts or other state notifications. Operation stays unobtrusive. Android OS-required foreground-service notification is distinct.
- **First-release scope is exactly 15 numbered tasks:** #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded from this release, completion percentage and workload; they belong to a separate future iteration.
- Reuse mature open-source code when useful; verify license, notices, security and compatibility.
- At most three genuinely different approaches per blocker. Record outcomes, park it if unresolved, and move on.
- Commit coherent code promptly and update handoff memory at each reliable checkpoint.

## Handoff rules

- Track each issue as **symptom → cause → fix → regression test → remaining limit**. Mark resolved issues explicitly.
- GitHub source/commit is implementation evidence. CI and artifacts apply only to their exact SHA. Cloud install/launch is not physical-device audio acceptance.
- **Commit-tree guard:** build each new tree from the exact `tree.sha` of its current parent commit, never an older checkpoint. After every commit, inspect changed files and fetch every changed file at the new SHA; compare blob IDs/content with intended versions.
- A conversation turn does not run a persistent coding agent. CI validates/builds; it does not implement the next task.
- GitHub connector access cannot establish local working-tree cleanliness. Mark local state unknown unless a local checkout was inspected.
- Progress reports include task number, stage, remaining acceptance, exact SHA/run IDs and evidence-backed estimates.

## Memory map

- `LATEST_HANDOFF.md`: concise first-read snapshot.
- `CURRENT_STATUS.md`: detailed live project and release state.
- `TASK_TRACKER.md`: 15 first-release tasks; microphone items are future backlog and excluded.
- `BLOCKERS.md`: unresolved gaps and resolved-issue ledger.
- `TEST_RESULTS.md`: exact-SHA CI/build/install evidence and physical-device status.
- `SESSION_LOG.md`: append-only history; newest entry wins.
- `DECISIONS.md`: durable technical/product rationale.
- `docs/FIRST_RELEASE_ACCEPTANCE.md`: one coordinated Windows + Android physical acceptance pass for the 15 in-scope tasks.

Do not copy old progress percentages forward. Recompute from current GitHub state and remaining acceptance.
