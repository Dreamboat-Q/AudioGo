# Latest Audio-Go handoff

Updated: 2026-12-08  
Repository: `Dreamboat-Q/AudioGo`  
Active branch: `work/v1.0.0-release-remediation` · PR [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7)  
Protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde`  
Last fully validated PR head before retry-hardening change: `e1131f4727a5060942e63b23cf728f0b968ff568`

## Current verified state

- PR #7 is open against protected `main`; branch head `4849b137660e9e330a27cdba5bbc40b107ef6e9d`; application source SHA `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; not merged.
- CI Validation run `48033540914`: **SUCCESS**, all seven jobs passed.
- Test Builds run `48033540789`: **SUCCESS on attempt 1**. Windows desktop x64 and MSI install-test build passed; Android Universal and ARM64 debug APKs both built; API 31 x86_64 emulator install/launch/uninstall passed.
- Emulator checks verified the app-owned foreground playback service, multicast lock while playing/paused/screen-off-paused, clean stop/release and uninstall. This is emulator lifecycle evidence only.
- Artifacts: Windows x64 `16155976624` (5,410,644 bytes); MSI install-test `16155571600` (4,701,851 bytes); Android Universal debug `16156053089` (269,576,097 bytes); Android ARM64 debug `16156013544` (72,234,671 bytes); Opus benchmark `16155788266` (911 bytes). All are test/debug outputs, not signed production assets.
- Frontend checks passed including 344 tests / 36 files; Windows Rust backend and volume-reader tests passed; Android Rustfmt, Clippy and JVM tests passed; website checks, dependency audit and rollback safety passed.
- Auto-discovery tests cover startup/offline recovery, fresh DHCP address, stable paired identity, lowest measured HTTPS control-probe RTT among paired PCs, fallback, unknown-PC rejection and same-IP active-network changes. This RTT is a control-plane selection metric, **not** actual UDP audio RTT or guaranteed lowest end-to-end audio latency.
- Production Opus frame duration remains 10 ms.
- Physical acceptance remains **0/15**. Emulator checks do not prove real-phone audio, Wi-Fi handover, OEM Doze or acoustic latency.
- No public GitHub Release or `v1.0.0` tag exists. Android keystore and GPG private key/passphrase remain unverified by a formal release run.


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


## 2026-12-08 — latest exact-head result

- Test Builds `48025615062` attempt 2 finished SUCCESS after the first attempt's transient Maven Central 429. Both Android APKs were built and the Android x86_64 emulator job passed.
- Source review covered mDNS/UDP discovery lifecycle, Wi-Fi-only interface filtering, network/AP identity change, paired-PC selection, Windows endpoint + process-session volume combination, volume propagation, output-route restart coalescing and Android service locks. No additional source edit was justified by the evidence.
- The known AudioFocus CAN_DUCK no-op remains outside the 15-task first-release scope. API 37+ AAudio same-configuration route callback remains parked; pre-37 stream disconnect recovery is covered by the existing Oboe disconnect path.


## Build reliability improvement in current candidate

- Test Builds now use three bounded Android APK attempts with 60-second then 120-second backoff (replacing the previous 25-second pauses).
- Formal Release now applies the same bounded backoff to Universal and ARM64 APK generation before signing. Three failed attempts still fail the job and keep the release fail-closed.
- These changes address transient Maven/Gradle dependency throttling only; they do not change app audio behavior, acceptance criteria or signing requirements. Exact-head workflows are pending for this candidate commit.
