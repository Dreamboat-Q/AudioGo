# Audio-Go — Latest Handoff

Date: 2026-12-09 (Asia/Singapore)
Repository: Dreamboat-Q/AudioGo
Protected main: a587fc2d4a31eeb7cca1f22783350061785d1bde
Working branch: work/v1.0.0-release-remediation
Latest tested PR head: b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb
PR #7: open, non-draft, mergeable, not merged
CI Validation 48289618118: SUCCESS 7/7
Test Builds 48289618272: SUCCESS 4/4

## Latest verified work
- Fixed Android Gradle buildSrc plugin dependency resolution by adding its own settings file with plugin/dependency repositories and the Google-hosted Maven Central mirror. This addresses the observed HTTP 429 failure for Kotlin 2.0.21 dependencies; both APK builds now pass without 429.
- Windows desktop x64 and MSI built. MSI custom install path, firewall rules, port exclusions, shortcut, launch, uninstall cleanup and user-owned firewall-rule preservation all passed.
- Android Universal and ARM64 debug APKs built and uploaded.
- Android API 31 and API 36 x86_64 emulators both passed install, Activity launch, foreground playback service, multicast-lock lifecycle, Home/background, UI reopen, screen-off paused state, stop/release and uninstall.
- Corrected the emulator script's API banner to report the actual SDK level rather than hard-coding API 31.

## Artifacts (debug/test only)
- Windows x64 portable: 16278130109
- Windows MSI install-test: 16275514630
- Opus benchmark: 16277725418
- Android Universal debug APK: 16277630842
- Android ARM64 debug APK: 16277635891

Opus benchmark at the fixed 10 ms production frame: 48 kHz stereo / 128 kbps, 100 packets/s, p50 encode 204.40 µs, p95 233.30 µs, mean payload 161.02 B, estimated IPv4+UDP 158.41 kbps. Encoder-only; not end-to-end latency.

## Product implementation context
- First-release denominator remains 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are deferred.
- Automatic discovery uses stable paired-PC identity, fresh discovery for DHCP address changes, concurrent HTTPS control-plane RTT ranking among paired PCs and fallback. Unknown PCs still require explicit pairing. Control-plane RTT is not audio-path or acoustic latency.
- Production Opus remains exactly 10 ms.
- Android manifest excludes microphone recording permission. MediaPlayback uses the required Android platform foreground-service notification; no additional app-authored status/mute light or toast is intended.
- API 37+ same-configuration AAudio routing callback remains parked; do not silently claim it is implemented.

## Remaining gates
1. Formal signing preflight: Android keystore and GPG key/passphrase availability are not verified. No production tag or public Release exists.
2. Protected PR review/merge. Do not push directly to main.
3. User-owned physical acceptance: Windows + Android handset real audio, volume/mute, Wi-Fi/AP/hotspot/DHCP changes, multiple-PC failover, output routes, screen-off/Doze/OEM behavior, jitter/loss/PLC and calibrated acoustic latency. Physical acceptance remains 0/15; emulator success does not substitute.
4. Engineering continues without waiting for the user's physical acceptance. Do not treat that final user-owned pass as a developer blocker.

PR #4 remains Draft and includes microphone/reverse-microphone and USB/ADB code; never merge it wholesale.
