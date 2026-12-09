# Audio-Go — Latest Handoff

Date: 2026-12-09 (Asia/Singapore)
Repository: `Dreamboat-Q/AudioGo`
Protected main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`
Working branch: `work/v1.0.0-release-remediation`; PR #7 open, not merged
Application/source SHA: `ffa9604615092f4d48fbafecd42a29db518b115f`
CI Validation: `48279859027`
Test Builds: `48279859504`

## Current exact-source gates

Frontend passed Prettier, ESLint, TypeScript and Bun tests (0 failures, 652 expect calls). Website, dependency audit and Release rollback safety passed. Windows and Android backend jobs and Windows/Android package jobs were still running when this handoff was written. Android emulator is downstream of Android APK build and had not yet reported for this SHA.

Previous exact source SHA `304ed96f69c2b1e76a586dc3fdffd7993ada5688` has CI 7/7 and Test Builds 3/3, including MSI install/launch/uninstall and Android API31 x86_64 emulator lifecycle. Those are debug/test artifacts, not production packages.

## Code changes this session

- Fixed Rustfmt failure in PR #7 native discovery file: `304ed96f69c2b1e76a586dc3fdffd7993ada5688`.
- Fixed Android discovery startup ordering: register all 15 native event listeners before starting LAN discovery.
- Fixed initial network snapshot so the first read updates baseline/IP but does not restart discovery.
- Added regression tests for listener registration/cleanup and initial network baseline. Frontend gate passes on current source SHA.
- All changes are on this work branch; protected main is unchanged.

## Automatic discovery and selection

PC discovery has two distinct channels: custom UDP Presence (per-interface/global broadcast plus multicast `224.0.0.124`) and standard mDNS advertising/browsing `_gemacast._tcp.local.` on `224.0.0.251:5353`. Android listens on Wi-Fi/SoftAP interfaces, refreshes multicast membership, receives UDP/mDNS and sends 5-second /24 probes. Stable PC device ID is the reconnect key; fresh discovery provides the current DHCP IP. Cached address is not used for reconnect.

Auto-connect considers already-paired PCs only, probes HTTPS control endpoint RTT concurrently, ranks measured RTT and silently tries the next candidate if the chosen server disappears. Unknown PCs still require explicit pairing. Tests cover DHCP change, stale-IP refusal, same-IP network switch, offline-open/Wi-Fi return, multiple candidates, no saved PC, fallback and unpaired rejection. This is control-plane latency, not ear-to-ear.

## First release and truth boundary

Scope is 15 groups: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are deferred. Tracker source implementation is 15/15; physical acceptance is 0/15. No agreed task weights exist, so don't invent a weighted overall percent.

Production Opus is 48 kHz stereo / 480 per-channel samples / 960 interleaved samples = 10 ms. Android manifest lacks microphone recording permission. Playback uses the normal Android mediaPlayback foreground-service system notification; no extra app-authored toast/status lamp is intended. `START_NOT_STICKY` is not a process-death restart guarantee.

## PR / release state

- PR #7: first-release remediation, open/unmerged.
- PR #4: Draft, includes microphone and USB/ADB code/build paths; do not merge wholesale.
- Main protected and unchanged.
- No `v1.0.0` tag, public Release or successful production signing run. Keystore/GPG credentials remain unverified.

## Next steps

1. Poll CI `48279859027` and Test Builds `48279859504` on `ffa9604615092f4d48fbafecd42a29db518b115f`.
2. Inspect failures and rerun without lowering acceptance requirements.
3. Update final run/artifact evidence after completion.
4. Keep PR #7 unmerged until review; never bypass protection.
5. Complete 15-group physical acceptance on a real Windows PC + Android handset; only then run gated signing/publish.
