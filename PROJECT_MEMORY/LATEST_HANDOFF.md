# Audio-Go — Latest Handoff

Date: 2026-12-10 (Asia/Singapore)
Repository: Dreamboat-Q/AudioGo
Protected main: a587fc2d4a31eeb7cca1f22783350061785d1bde
Working branch: work/v1.0.0-release-remediation
Latest exact-tested PR head: dd358219947686c424746ead66b050e2dff14bdc
PR #7: open, non-draft, mergeable, not merged
CI Validation 48365591455: SUCCESS — seven validation gates plus aggregate CI gate
Test Builds 48365591437: SUCCESS 4/4

## Latest verified work
- Added release signing preflight that checks Android keystore bytes, alias, store/key passwords, GPG private-key fingerprint and GPG passphrase using a disposable workspace. No secret values are printed or uploaded.
- Added generated test keys and positive/negative validation tests. CI signing-preflight gate passed; wrong/missing alias, key password, fingerprint and GPG passphrase are rejected.
- Formal Release workflow now requires preflight success before Draft Release staging/builds. The v1.0.0 tag workflow also preflights before creating the tag.
- CI Validation passed all component jobs: frontend, Windows backend, Android backend, website, dependency audit, release rollback safety and signing preflight; aggregate CI gate passed.
- Frontend: 347/347 tests across 37 files. Windows backend: 480 + 91 + 77; Windows Volume Reader: 20 + 8. Android JVM Gradle unit tests BUILD SUCCESSFUL. Website: 4 tests passed.
- Test Builds passed 4/4: Windows x64 + MSI install test, Android Universal + ARM64 Debug APKs, API 31 and API 36 x86_64 emulator lifecycle.
- API31 and API36 emulator checks passed install, Activity launch, foreground playback service, multicast-lock continuity through Home/background, UI reopen, paused/screen-off paused state, stop/release and uninstall.
- MSI custom path, TCP/UDP LocalSubnet firewall rules bound to installed EXE, port exclusions 23555–23559, shortcut, process launch, installer cleanup and user-owned firewall-rule preservation passed.

## Artifacts (debug/test only)
- Windows x64 portable: 16314243613
- Windows MSI install-test: 16315595470
- Opus benchmark: 16315980001
- Android Universal debug APK: 16313099147
- Android ARM64 debug APK: 16312924497

Opus 10 ms production frame: 48 kHz stereo / 128 kbps, 100 packets/s, p50 encode 163.20 µs, p95 180.80 µs, mean payload 161.02 B, estimated IPv4/UDP 158.41 kbps. Encoder-only, not end-to-end latency.

## Scope and acceptance
- First-release denominator remains 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 remain deferred.
- Source implementation is recorded across all 15 tasks; physical acceptance remains 0/15. No task weights are agreed, so no defensible weighted overall percentage exists.
- Auto-discovery automatically starts on app initialization, identifies already-paired PCs by stable device ID, uses fresh Presence/mDNS address data for DHCP changes, probes paired hosts concurrently and ranks them by control-plane HTTPS RTT, then silently falls back to the next available paired host. Unknown PCs still require explicit first-time approval. Control-plane RTT is not audio latency.
- Android API37+ same-configuration AAudio routing callback remains parked. Android OS process death is not guaranteed to restart playback.
- Real Windows + Android handset acceptance is the user's final acceptance responsibility, not a developer blocker. It still needs actual audible wireless playback, volume/mute, route, network/AP/hotspot/DHCP, jitter/loss and calibrated latency checks.

## Remaining gates
1. Verify that the user's Production environment actually contains the Android keystore and the GPG key/passphrase. Preflight code is tested, but actual Production secrets are not visible/verified.
2. Protected review/merge of PR #7.
3. After physical acceptance and protected release approval, run formal v1.0.0 signed Release, updater metadata and installer tests; no tag/public Release exists yet.

PR #4 remains Draft and contains microphone/reverse-microphone and USB/ADB paths; never merge it wholesale.
