# Audio-Go — Latest Handoff

Updated: 2026-12-17
Repository: `Dreamboat-Q/AudioGo`
Formal branch: `main`
Live GitHub refs, PRs, checks, artifacts, tags and Releases are authoritative and must be re-queried on the next takeover.

## Current verified GitHub checkpoint
- Latest main commit: `1961c241503e107f8e0ded42d412deac2d3fbca7`.
- CI Validation run `49718914454`: SUCCESS on exact SHA `1961c241503e107f8e0ded42d412deac2d3fbca7`.
- Guarded tag-recovery workflow run `49718914449`: SUCCESS. It safely moved the annotated `v1.1.0` tag from the previously authorized failed tag/commit pair to the exact main SHA above, using the exact tag-object lease and no-public-Release guard.
- Formal Release run `49718938846`: SUCCESS on exact `head_sha=1961c241503e107f8e0ded42d412deac2d3fbca7`. All jobs passed; rollback was skipped after successful publication.
- Public release: [Audio-Go v1.1.0](https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.1.0). The announce job verified it was public only after Windows/Android installer tests, pinned GPG signing and updater generation.
- v1.0.0 remains published history; do not mutate or retag it.

## v1.1.0 release evidence
- Windows EXE installer: build/upload passed; release installer test passed install, v1.0.0 MSI migration, startup migration, app-data preservation, launch, LocalSubnet TCP/UDP firewall setup and complete uninstall.
- The previous Release run `49711846421` failed closed at the Windows startup smoke test after detecting an `Audio-Go 错误` dialog. PR #27 captured dialog details and corrected the runner guard so icon generation runs on `windows-2022`; exact PR test-build run `49715698424` passed NSIS install/migration/startup/firewall/uninstall. The new exact-main Release run `49718938846` then passed the same gate.
- Android Universal and ARM64 release APKs built and were signed. APK metadata, package/version, Android signing v2/v3 and absence of microphone permissions passed; API emulator install, launch, process/Activity check and uninstall passed. This is emulator evidence, not a physical handset playback test.
- GPG job used the pinned project key `2F524D87BE62002ECC64F3B191328E45634037AA`; the script logged successful pinned-key verification for `Audio-Go-Setup.exe` and `Audio-Go-Android.apk`. `pubkey.asc` exported and uploaded.
- `updater.json` generated and uploaded. SHA-256: Windows installer `fb27af8bff7999dbf09e5b2eba60b6b482a4fb8ca0eb9a941ae057aab75f93b7`; Android APK `119d4db77fd828860bc203c599a20fa950f13010454f5bc297f316ae19709b25`.
- Announce step removed non-primary cargo-dist/source artifacts and confirmed exactly six primary release assets: Windows installer + signature, Android APK + signature, public key and updater metadata.
- Release workflow artifacts (temporary build evidence, not the public downloads): Windows installer `16963497380`; Android `16963494353`; Windows local build `16963876237`. Artifact archive digests and run details are in `TEST_RESULTS.md`.

## PR state confirmed in this handoff
- PR #28 is the documentation-only refresh of these eight memory files; it is open and awaiting exact-head CI before merge.
- PRs #21, #23, #24, #25, #26 and #27 are merged.
- PR #22 is closed/superseded.
- PR #4 remains open Draft and must not be merged wholesale: it contains microphone and USB/ADB paths and restores a pilot-tone keepalive.
- Re-query all PRs and branches on next takeover; do not assume this list remains current.

## Product / acceptance state
- Windows + Android only; phone transport is Wi-Fi/LAN or phone hotspot only.
- Pairing is explicit; automatic reconnect is only for known paired identities.
- App-authored Toast components/calls were removed in PR #25. The mandatory Android media-playback foreground-service notification remains an OS mechanism, not an app-authored Toast.
- No mute flash, status lamp, extra prompts or microphone features.
- Production Opus frames remain exactly 10 ms.
- HTTPS control RTT must never be described as actual audio or ear-to-ear latency.
- Source capability checklist remains 15/15 groups, but physical Windows + Android acceptance remains **0/15**. CI, installer tests and emulators do not count as physical acceptance.

## Active work / next action
1. v1.1.0 publication is complete; do not repeat release recovery or signing work unless new evidence shows a regression.
2. Continue with physical acceptance preparation and code-independent evidence review. The physical matrix must remain NOT TESTED until exercised on real devices.
3. Run `.github/scripts/test-windows-volume-hardware.ps1` on a physical Windows PC during the acceptance pass; hosted CI deliberately excludes real WASAPI endpoint probes.
4. Perform one coordinated real Windows PC + Android handset pass covering volume/mute, PC restart/session expiry, Wi-Fi/AP/hotspot/DHCP/fallback, output routes, Home/Recents/screen-off/Doze/OEM behavior, jitter/loss/PLC, sample-rate/channel conversion and calibrated latency.
5. API 37+ same-configuration AAudio route callback remains parked pending reproduced gap or stable low-risk Rust Oboe support.
6. Microphone remains deferred. Do not reopen resolved issues without new source, CI or physical evidence.

## Environment limitation
- No local repository/worktree was mounted in this session. Local uncommitted state is unknown; no local build or test is claimed.
