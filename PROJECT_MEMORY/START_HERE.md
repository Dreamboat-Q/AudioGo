# Audio-Go — recovery entry

Updated: 2026-12-06  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Memory branch: `work/audio-go-integration`  
Live main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`

## Live GitHub snapshot (re-verified 2026-12-06)

- PR #2 merged; merge commit `af4bc60ba5b61268535b22d4f58df3b22ff1e2bf`.
- PR #5 merged; merge commit / current main `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- PR #4 remains Draft and is not approved for wholesale merge.
- PR #6 remains open; do not merge wholesale because it includes microphone-related work outside first-release scope.
- PR #7 remains open and mergeable; current head `b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4` is the active release-remediation candidate. Its diff removes the dormant microphone prototypes from first-release scope.
- Main CI previously passed on exact main SHA `a587fc2d4a31eeb7cca1f22783350061785d1bde`; main has not been advanced by this work.
- Release tags API is still empty; `v1.0.0` Release API returns 404. No public tag or Release exists.
- Current PR #7 CI Validation `47745741131`: SUCCESS on exact head `b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4` (all 6 jobs passed).
- Current PR #7 Test Builds `47745741134`: Windows desktop test build and Android ARM64/Universal APK build are still in progress; no final artifacts or emulator result yet. Previous run `47744260829` was cancelled when the mDNS DHCP fix superseded its SHA; cancellation is not a build failure.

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

## User execution preferences (added 2026-12-07)

- Connected plugins/tools already enabled: Context7, Superpowers, Firecrawl, Airtable, Adobe and Data. Use whichever is relevant to the task; do not ask the user to re-enable these. If a genuinely new required plugin is missing, ask the user to enable it.
- Default to multiple parallel workstreams for independent investigation, implementation, testing and release checks. Do not let one blocked task stall unrelated work.
- For research-heavy work, search broadly across the web and compare multiple independent sources: official documentation, upstream source code, release notes and credible independent implementations. Cite evidence and distinguish confirmed facts from assumptions.
- For code work, use relevant Superpowers workflows (systematic debugging, test-first changes, review and verification). Do not claim a test passed unless the exact tested SHA and result are verified.
- Continue end-to-end without repeatedly asking for already-provided information. After three genuinely different attempts at a blocker, record it and move to another workstream.

## DHCP-safe local discovery and auto-connect (audited 2026-12-07)

- `autoReconnect` defaults to `true`. On app open, Audio-Go restores the last connected PC by its stable `deviceId`; the first connection still requires selecting/pairing the intended PC once.
- Local discovery uses PC UDP Presence broadcasts, mDNS `_gemacast._tcp.local.`, Android mDNS listening and a 5-second subnet probe. The PC refreshes its broadcast addresses as interfaces change; Android monitors network changes and restarts discovery.
- Android acquires the Wi-Fi multicast lock while the Activity is resumed; the playback foreground service maintains its own lock while streaming.
- No static Windows IPv4 address is required. DHCP address changes should update the discovered address while retaining the same PC identity.
- Manual-IP fallback now persists the real PC `deviceId` and name returned by `probe_streamer`, rather than an IP-derived `manual-<ip>` pseudo-ID.
- Link-loss recovery removes the cached address and waits for a fresh discovery; `linkRecovered` must use the fresh address and must not reconnect using a stale saved IP.
- `mdns-sd` is pinned to 0.19.2. The current PR #7 head enables `ServiceInfo::enable_addr_auto()` with an empty address set and selects a usable private IPv4 address; UDP broadcast/subnet probing remain fallbacks.
- Auto-connect deliberately targets the last paired PC, not an arbitrary unknown PC or a lowest-RTT guess. If several PCs are available, do not silently connect to an untrusted one.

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
