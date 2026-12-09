# Audio-Go — Latest Handoff

Date: 2026-12-09 (Asia/Singapore)
Repository: Dreamboat-Q/AudioGo
Protected main: a587fc2d4a31eeb7cca1f22783350061785d1bde
Working branch: work/v1.0.0-release-remediation
Application source SHA: b2cea6544a7e95ff72e3c78e342d9754751a724f
PR #7: open, non-draft, mergeable, not merged
CI Validation 48282632161: SUCCESS 7/7
Test Builds 48282632544: SUCCESS 3/3

## Verified source and tests
Frontend: Prettier, ESLint and TypeScript passed; Bun 347 tests across 37 files, 0 failures. Windows: Rustfmt, Clippy PC, Cargo tests and Volume Reader tests passed. Android: Rustfmt, Clippy Android, JVM/Gradle unit tests passed. Website: 2 files / 4 tests passed. Dependency audit: no critical vulnerabilities. Rollback safety tests passed.

## Test/build results
Windows x64 build completed, including MSI installation/uninstallation and portable package. Android Universal and ARM64 debug APKs built. API31 x86_64 emulator installed/launched Universal APK, verified mediaPlayback foreground service and multicast-lock lifecycle through Home/background/reopen/stop, then uninstalled. These are cloud runner/emulator checks only.

Artifact IDs (debug/test only): MSI 16273281182; Windows x64 portable 16272557483; Opus benchmark 16271888396; Android Universal 16271908810; Android ARM64 16272664853.

## Source changes this session
- Fixed native.rs Rustfmt failure (commit 304ed96f69c2b1e76a586dc3fdffd7993ada5688).
- Await all 15 Tauri event listener registrations before network monitoring and discovery.
- First network-state read establishes a baseline and does not spuriously restart discovery.
- Required streamer-discovered event registration fails closed: clean up partial successful registrations, raise error and do not start discovery.
- Added tests for listener readiness/cleanup, initial network snapshot and fail-closed behavior.
- Protocol memory corrected: custom UDP Presence group 224.0.0.124; standard mDNS group 224.0.0.251:5353; service _gemacast._tcp.local.

## Automatic discovery
PC uses custom UDP broadcast/multicast and mDNS; Android listens on Wi-Fi interfaces, refreshes multicast membership and probes Wi-Fi/SoftAP /24 every 5 seconds. Reconnect key is stable identity of already-paired PC, not cached IP. Fresh discovery updates changed DHCP address. Concurrent HTTPS control RTT probes rank paired candidates; client silently falls back if selected PC disappears. Unknown PCs still require explicit pairing. RTT is not acoustic latency.

## Remaining acceptance and release blockers
Physical acceptance is 0/15. Real PC + Android handset wireless audio, DHCP/router/hotspot, multiple-host selection, volume/routes, screen-off/Doze/OEM policy, packet loss/jitter and calibrated ear-to-ear latency remain untested on actual hardware. Android keystore/GPG signing credentials remain unverified. No signed public Release. Keep PR #7 unmerged until protected review and physical acceptance. PR #4 is Draft and includes microphone and USB/ADB work; do not merge wholesale.
