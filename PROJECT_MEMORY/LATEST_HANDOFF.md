# Latest Audio-Go handoff

Updated: 2026-12-07  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Branch: `work/v1.0.0-release-remediation` · PR [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7) open, not merged  
Current PR head: `20646548dcd5c1d5efff332e1eb4aa489967ff15`  
Main: `a587fc2d4a31eeb7cca1f22783350061785d1bde` (unchanged)

## Exact-SHA validation

- CI Validation `47748041504`: SUCCESS on `20646548dcd5c1d5efff332e1eb4aa489967ff15`.
- Test Builds `47748041421`: SUCCESS on the same SHA.
- Windows backend tests include the packed signed PCM24 regression: `should_decode_packed_signed_pcm24_with_sign_extension` passed in CI run `47737795347` on ancestor `a763370073d1527d6ab84fb7e74fa4eafb5f1208`; Windows test log: 473 passed in the main test group, with additional groups also green.
- Latest build artifacts: Windows x64 test package `16029106222`; Windows MSI install-test package `16028274704`; Android Universal debug APK `16029187538`; Android ARM64 debug APK `16029607310`; Opus benchmark `16029425356`.
- Latest build jobs: Windows MSI build/install/launch/uninstall PASS; Android Universal + ARM64 debug APK builds PASS; Android x86_64 emulator install/launch/uninstall PASS.
- Earlier build run `47737795343` failed at Android emulator startup/debug action. That failure was addressed by subsequent commits; do not report the old run as current state.

## Work completed since morning checkpoint

Morning PR head: `480d02cd2b398f19d3accb49905eda08c39d6295`. GitHub compare reports 13 commits ahead and 14 files changed.

- Windows packed 24-bit PCM decoding now sign-extends the 24-bit signed sample before normalization; regression test added.
- Android reconnect after link loss no longer trusts the persisted old PC IP. It removes the stale discovered entry and waits for fresh discovery using the stable PC device ID.
- Manual IP pairing now probes and persists the real PC device ID, enabling later rediscovery after DHCP changes.
- Windows mDNS advertises automatically refreshed live interface addresses and prefers usable private IPv4 addresses.
- Added tests for DHCP address changes and dynamic mDNS addresses.
- Android emulator test now waits for app startup before its debug foreground-service action; current emulator gate passes.
- Added KVM detection / fallback support for hosted emulator runs.

## Automatic discovery status

- App startup automatically starts discovery.
- Discovery uses mDNS plus UDP presence/subnet probing; Android subnet probes run every 5 seconds while not streaming.
- When auto-reconnect is enabled, the app reconnects to its previously saved/paired PC when a fresh presence event for that stable device ID arrives.
- DHCP address refresh is implemented on the PC mDNS publisher; reconnect uses the newly discovered address, not the stale saved address.
- Network identity changes, Wi-Fi loss/recovery and rediscovery have automated coverage.
- **Not implemented:** selecting the lowest-latency usable PC among multiple discovered/paired servers. Current automatic reconnect targets the last saved PC only.
- First-time pairing with an unknown PC still requires explicit six-digit confirmation; do not bypass authentication.

## First-release scope and remaining gates

- First release is exactly 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are deferred.
- Source and automated CI are substantially complete, but #18 remains on the 10 ms production contract pending full-path evidence; #24 API 37+ same-configuration AAudio routing callback remains parked.
- No physical Windows/Android acceptance is recorded (0/15). Xiaomi 13 Ultra / HyperOS 3 is not tested.
- No public Release or `v1.0.0` tag exists. GitHub Releases and tag lookups returned empty.
- Production Android signing keystore availability is unconfirmed; pinned GPG signing and updater generation have not been run for a successful formal Release.
- Local checkout / uncommitted state is unknown through GitHub tools.

## Next actions

1. Implement and test latency-based choice among eligible already-paired servers; preserve six-digit confirmation for new PCs.
2. Add regression tests for multiple servers, stale/unavailable preferred PC, and fallback to the next usable paired server.
3. Continue formal release preparation only after exact-head checks; verify Android keystore and GPG signing prerequisites.
4. Run one coordinated physical Windows + Android acceptance for all 15 tasks, including Wi-Fi/hotspot transitions, DHCP, speaker/Bluetooth routing, screen-off/Doze and audible latency.
