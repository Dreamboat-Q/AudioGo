# Latest Audio-Go handoff

Updated: 2026-12-08  
Repository: `Dreamboat-Q/AudioGo`  
Active branch: `work/v1.0.0-release-remediation` · PR [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7)  
Protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde`  
PR #7 head: `90c11ad9eb32c6b3a1364f5da6b02c356141bdff`

## Current verified state

- PR #7 is open, based on `main`, not merged. No direct push to protected main.
- Exact-head CI Validation run `47884484237`: SUCCESS.
- Exact-head Test Builds run `47884484375`: SUCCESS.
- CI: Windows Rustfmt/Clippy/Cargo tests and Windows volume-reader tests passed; Android Rustfmt/Clippy/JVM tests passed; frontend Prettier/ESLint/TypeScript and 344 Bun tests passed; website 4 tests passed; dependency audit and release rollback safety passed.
- Windows: x64 executable built; MSI built, installed, launched, and uninstalled in the runner. The test verified the installer-owned TCP/UDP firewall rules and port exclusions are removed while a separate user-owned rule is preserved.
- Android: Universal and ARM64 debug APKs built. Universal APK installed/launched/uninstalled on API 31 x86_64 emulator. The test checked Activity multicast lock, playback foreground service, service multicast lock while playing/paused/screen-off, and clean release after stop.
- Artifact IDs: Windows portable x64 `16089561011`; Windows MSI install-test `16089286454`; Android Universal debug `16090351285`; Android ARM64 debug `16090550322`; Opus benchmark `16088947140`.
- Frontend auto-discovery tests cover startup reconnect without a cached last-PC pointer, offline startup then Wi-Fi recovery, DHCP address change, choosing the paired server with lowest measured probe RTT, fallback when it disappears, and rejecting unpaired PCs. Network tests cover same-IP AP changes. Rust tests cover dynamic mDNS addresses and rejecting USB/RNDIS as Wi-Fi.
- Production Opus frame duration remains 10 ms.
- No public GitHub Release or v1.0.0 tag exists. The current artifacts are debug/test artifacts, not signed production assets.
- No physical Windows + Android acceptance has been recorded: 0/15 task groups physically verified.
- Release workflow requires Android keystore secrets and GPG private key/passphrase pinned to fingerprint `39CC5E917268B9C8BCDF8808CD07F0895F742E6F`; their availability has not been verified by a formal release run.

## Important functional gap found in audit

Android `GemaCastService.kt` handles `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` with a no-op ("Do nothing, just mix over it"). There is no actual Audio-Go volume attenuation for a ducking interruption and no dedicated AudioFocus/ducking test. This behavior is not included in the fixed 15 first-release tasks. Do not claim ducking is implemented or tested. If it is to become a release requirement, first define whether the phone stream should duck for notifications/other apps, the attenuation amount, attack/release timing, and how it interacts with Exclusive mode; then add implementation and tests.

## Release decision

Do not publish a stable release yet. CI and cloud install checks are green, but they do not replace physical audio/network acceptance. The release workflow is deliberately fail-closed and publishes only after signed APKs, Windows MSI, installer tests, GPG signatures, updater metadata and final announcement all pass. No unsigned debug APK should be presented as a production APK.

## Required next steps

1. Perform one coordinated physical Windows + Android acceptance pass using `docs/FIRST_RELEASE_ACCEPTANCE.md`, recording PASS/FAIL/NOT TESTED for all 15 task groups.
2. Include DHCP/IP change, two paired PCs with different measured probe RTT, fallback, Wi-Fi/hotspot transition, screen-off playback, route switching, real volume/mute, keepalive audibility, packet loss/jitter, capture format and physical latency calibration.
3. Confirm release keystore and GPG secret access through the formal workflow only after the physical gate is accepted.
4. Decide whether AudioFocus ducking is a first-release requirement; it is not in the current scope and is not implemented.
5. Merge PR #7 through protected review only after its checks and acceptance gates; then create the v1.0.0 tag on the merged `main` commit and run the formal Release workflow.
