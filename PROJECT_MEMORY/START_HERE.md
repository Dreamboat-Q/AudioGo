# Audio-Go — recovery entry

Updated: 2026-12-07  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Active release-remediation branch: `work/v1.0.0-release-remediation`  
Active PR: [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7) → `main`  
Current PR head at this checkpoint: `20646548dcd5c1d5efff332e1eb4aa489967ff15`  
`main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.

## Fast recovery (read in this order)

1. Read `LATEST_HANDOFF.md` for exact current SHA, CI/build, auto-discovery state and next work.
2. Read `CURRENT_STATUS.md`, then `TASK_TRACKER.md`, `BLOCKERS.md`, `TEST_RESULTS.md`.
3. Read only the newest dated entry in `SESSION_LOG.md`; older entries are history.
4. Query GitHub live before coding. CI/build results apply only to the exact head SHA.
5. After every code or memory commit, verify branch head, tree, changed files and resulting blob contents.

## Product constraints

- Windows + Android only.
- Wi-Fi/LAN and phone hotspot only. No USB, ADB, USB tether/RNDIS, wired fallback or other platforms.
- No recurring manual IP entry, daily cable insertion, repeated pairing or manual helper startup.
- Keep operation unobtrusive: no custom mute flash, status light, toast or tray status prompt.
- First-release scope is 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are future work and excluded.
- Keep production Opus frame duration at 10 ms until end-to-end evidence justifies a change.
- Do not call CI, emulator or cloud install a physical-device acceptance.
- Use mature open-source code selectively; check license, notices, security and compatibility.
- At most three genuinely different attempts per blocker; then park it and move to another workstream.
- Commit coherent work promptly and update this memory at the same checkpoint.

## New required discovery acceptance

- Start discovery automatically when the Android app opens.
- Reconnect automatically to a previously paired/saved PC without typing its IP.
- On DHCP address changes, discard stale IP and reconnect using a fresh discovery result for the stable PC device ID.
- Recover after Wi-Fi/network changes and re-scan after the old PC becomes unavailable.
- When multiple eligible paired PCs are discovered, select the usable one with the lowest measured connection latency; this last selection policy is **not implemented yet**.
- Never silently pair with an unknown PC: first-time six-digit identity confirmation remains an explicit security step.
- Test DHCP address change, stale server, multiple servers, network loss/recovery, app reopen and latency-based selection.

## Memory map

- `LATEST_HANDOFF.md`: concise current snapshot.
- `CURRENT_STATUS.md`: detailed release and validation status.
- `TASK_TRACKER.md`: 15 first-release tasks and their acceptance.
- `BLOCKERS.md`: unresolved gaps and closed defects.
- `TEST_RESULTS.md`: exact-SHA CI/build evidence.
- `SESSION_LOG.md`: append-only work history.
- `DECISIONS.md`: durable technical/product rationale.
- `docs/FIRST_RELEASE_ACCEPTANCE.md`: coordinated Windows + Android physical acceptance.

Never infer local working-tree cleanliness from GitHub. Never carry old percentages forward without recomputing them.
