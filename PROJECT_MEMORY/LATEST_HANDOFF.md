# Latest Audio-Go handoff

Updated: 2026-12-08  
Repository: `Dreamboat-Q/AudioGo`  
Active branch: `work/v1.0.0-release-remediation` · PR [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7)  
Protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde`  
PR #7 head: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`

## Current verified state

- PR #7 is open, based on `main`, not merged. No direct push to protected main.
- Exact-head CI Validation run `47993812554`: SUCCESS.
- Exact-head Test Builds run `47993812533`: SUCCESS.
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
