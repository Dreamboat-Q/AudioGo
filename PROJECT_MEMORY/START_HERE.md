# Audio-Go — recovery entry

Updated: 2026-12-07  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Active branch: `work/v1.0.0-release-remediation`  
Active PR: [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7) → `main`  
Latest code checkpoint: `415a54430f288ae9bf5b9c839adb122fa92db61d`  
Latest project-memory checkpoint follows the code checkpoint and is documentation-only; it is marked `[skip ci]`.  
`main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde` (unchanged).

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
