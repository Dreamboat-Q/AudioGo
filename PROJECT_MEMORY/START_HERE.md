# Audio-Go — recovery entry

Updated: 2026-12-08  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Active branch: `work/v1.0.0-release-remediation`  
Active PR: [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7) → `main`  
Latest code checkpoint: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`  
Latest project-memory checkpoint: pending this reconciliation commit (documentation-only; exact application code remains `90c11ad9eb32c6b3a1364f5da6b02c356141bdff`).  
`main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde` (unchanged).

## Current exact-head gates

- CI Validation `47993812554`: SUCCESS on `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- Test Builds `47993812533`: SUCCESS on the same SHA; Windows MSI and Android emulator checks passed.
- Artifacts: Windows portable `16089561011`, MSI test `16089286454`, Android Universal `16090351285`, Android ARM64 `16090550322`, Opus benchmark `16088947140`.
- Physical acceptance remains 0/15; no public Release; signing secrets unverified.

## Recovery order

1. Read `LATEST_HANDOFF.md`.
2. Read `CURRENT_STATUS.md`, `TASK_TRACKER.md`, `BLOCKERS.md`, `TEST_RESULTS.md`.
3. Read the newest dated entry in `SESSION_LOG.md`.
4. Query GitHub live before coding. CI/build results apply only to the exact code SHA they tested.
5. After every code or memory commit, verify branch head, tree, changed files and blob contents.

## Product constraints

- Windows + Android only.
- Wi-Fi/LAN and phone hotspot only. No USB, ADB, USB tether/RNDIS, wired fallback or other platforms.
- No daily cable insertion, repeated manual IP entry, repeated pairing or manual helper startup.
- No custom mute flash, status light, toast or tray status prompt.
- First-release scope is 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded and their dormant implementation files are removed from PR #7.
- Keep production Opus frame duration at 10 ms until end-to-end evidence justifies a change.
- CI, emulator and cloud install are not physical-device acceptance.
- Check open-source license, notices, security and compatibility before reusing code.
- At most three genuinely different attempts per blocker; then park it and move to another workstream.
- Commit coherent work promptly and update this memory.

## Automatic discovery acceptance

- Start discovery when the Android app opens.
- Automatically reconnect to previously paired/saved PCs without entering an IP.
- On DHCP changes, discard stale IP and reconnect using a fresh discovery result for the stable PC device ID.
- Recover after Wi-Fi/network changes and rescan after a server disappears.
- Among multiple eligible paired PCs, measure control-probe RTT, choose the fastest usable candidate and fall back to the next if it disappears.
- Never silently pair an unknown PC; first-time identity confirmation remains explicit.
- Test DHCP changes, stale server, multiple servers, network loss/recovery, app reopen and fallback.

## Memory map

- `LATEST_HANDOFF.md`: current SHA, CI/build and next actions.
- `CURRENT_STATUS.md`: release and validation status.
- `TASK_TRACKER.md`: 15 first-release tasks.
- `BLOCKERS.md`: unresolved gaps.
- `TEST_RESULTS.md`: exact-SHA evidence.
- `SESSION_LOG.md`: append-only history.
- `DECISIONS.md`: durable technical rationale.
- `docs/FIRST_RELEASE_ACCEPTANCE.md`: Windows + Android physical acceptance.

Never infer local working-tree cleanliness from GitHub. Never reuse an old percentage without recalculating it.


## 2026-12-08 live checkpoint — cbabafa25ecd663d2a2cf6b82e00ef874dedd597

- PR #7 remains open against main; protected main SHA remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. No direct push or merge performed.
- Automatic connection correction: already-paired PC discovery no longer requires a cached last-PC record; the paired-device identity list remains the allowlist, so unknown PCs are never silently paired. App-open discovery events can select among paired PCs by measured control-probe RTT and fall back to the next reachable candidate.
- Wi-Fi recovery correction: when the app was opened offline and the saved target was therefore not loaded into memory, the network controller now restores that saved PC identity from local persistence when Wi-Fi returns.
- Retry correction: a scan that has not discovered any eligible paired PC no longer starts the 3-second failure cooldown; this avoids suppressing the first presence event after app startup.
- The preceding head exposed three failing frontend tests (offline-start recovery, reconnect without cached last-PC state, and fastest paired-PC selection). They were repaired by the current source changes, not deleted or skipped.
- Exact-head CI Validation run `47876500644`: Frontend Checks PASS (Prettier, ESLint, TypeScript and Bun tests; **344 passed, 0 failed**); Website Checks PASS; Rust Dependency Audit PASS. Windows and Android backend checks were still running at this checkpoint.
- Exact-head Test Builds run `47876500680`: Windows desktop test build and Android arm64 test APK were still running; no artifact or emulator acceptance is claimed yet.
- Physical Windows/Android acceptance remains NOT TESTED (0/15 groups). No public v1.0.0 release or tag is claimed. Android keystore/GPG secret availability remains unconfirmed.
- Next: wait for Windows/Android backend checks and both package builds; inspect failures on this exact SHA; verify Android emulator lifecycle gate if included in the build workflow; then update exact-SHA evidence. Continue release-signing and physical-device gates separately.


## 2026-12-08 — exact-head progress reconciliation — `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`

- Live GitHub confirms PR #7 remains open against protected `main` `a587fc2d4a31eeb7cca1f22783350061785d1bde`; no merge, tag or public Release. Current branch head is `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- Since the immediately preceding code head `7c7ec3fd77aba93c277d83440357dc1bf57edebd`, one code commit was added: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb` — bounded UDP capture test retry (5-second overall deadline, 250 ms receive slices, continues to require a real packet with payload length >9 bytes). It does not change product behavior or complete a new first-release feature.
- Previous exact-head CI run `47992762002` failed because `capture_instance_should_encode_and_send_udp_packets` timed out after 500 ms (479 passed, 1 failed). Exact-head CI run `47993812554` on `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb` now passes all seven jobs. Exact-head Test Builds run `47993812533` passes Windows desktop build, Android arm64 APK build and Android x86_64 emulator install/launch/uninstall.
- Windows backend groups: 480 + 91 + 77 passed; Windows Volume Reader groups: 20 + 8 passed. Frontend: 344 tests across 36 files passed. Android JVM/Clippy and website checks passed; release rollback safety passed. Android emulator verified install, Activity launch, multicast lock, foreground playback service lock through playing/paused/Activity pause, clean stop and uninstall.
- Artifacts on this SHA: Windows x64 test `16138306461`; Windows MSI install-test `16137939994`; Android Universal debug `16138576433`; Android ARM64 debug `16137633808`; Opus benchmark `16137887602`. These are test/debug artifacts, not signed production assets.
- Automatic discovery implementation and regression coverage remain in source: app-open discovery, offline-start recovery, DHCP fresh-IP refresh for stable paired PC identity, lowest measured HTTPS control-probe RTT among already-paired servers, fallback to next available server, unknown-PC pairing rejection, network/AP changes and Wi-Fi-only interface filtering. The 344-test frontend suite passed on this exact SHA. Physical network transitions and real-device reconnect remain unverified.
- First-release denominator remains 15. The task tracker reports source implementation for all 15, but that must not be reported as 15/15 physically accepted: physical acceptance remains 0/15. No percentage baseline with agreed task weights exists in the tracker; do not invent a weighted overall percentage. Report implementation, automated verification, cloud/emulator and physical acceptance separately.
- No formal Release or `v1.0.0` tag exists. Android release keystore and GPG signing secret availability remain unverified. No physical Windows + Android acceptance has been recorded.
- Previous numeric progress report baseline could not be recovered from chat history. The closest evidence-backed code baseline for the immediate delta is `7c7ec3f`; the previous fully green packaged/emulator checkpoint was `90c11ad`.
