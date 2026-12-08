# Latest Audio-Go handoff

Updated: 2026-12-09 (Asia/Singapore)  
Repository: `Dreamboat-Q/AudioGo`  
Active branch: `work/v1.0.0-release-remediation` · PR [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7)  
Protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde`  
Latest fully validated PR head: `5a3ac799f51ec48244a75855b409f1280a5fe4d9` · application-source SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`

## Current verified state

- PR #7 is open, non-draft and mergeable; its exact head is `5a3ac799f51ec48244a75855b409f1280a5fe4d9`, based on protected `main` `a587fc2d4a31eeb7cca1f22783350061785d1bde`. No merge was performed.
- Application audio/source SHA remains `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; later commits are documentation or CI workflow changes.
- CI Validation `48035914541`: **SUCCESS**, all seven jobs passed.
- Test Builds `48035914523`: **SUCCESS**, all three jobs passed on attempt 1.
- Windows: x64 portable test package and MSI install-test built; MSI install/launch/uninstall and firewall-rule cleanup checks passed.
- Android: Universal and ARM64 debug APKs built; API 31 x86_64 emulator passed install, launch, foreground playback service, multicast lock while playing/paused/screen-off-paused, stop/lock release and uninstall.
- CI detail: Frontend 344 passed / 0 failed across 36 files; Windows backend 480 + 91 + 77 passed; Windows Volume Reader 20 + 8 passed; website 4 tests passed; rollback safety 5 scenarios passed; Android backend Clippy/JVM tests passed.
- Artifacts: Windows x64 `16155433749` (5,410,642 bytes); MSI `16155184976` (4,701,537 bytes); Android Universal Debug `16155244290` (269,576,088 bytes); Android ARM64 Debug `16157865148` (72,234,673 bytes); Opus benchmark `16156389775` (909 bytes). All are unsigned debug/test outputs, not production release assets.
- Test Builds and formal Release APK steps have three bounded attempts with 60s/120s exponential backoff; third failure remains fatal.
- Physical Windows + Android acceptance remains **0/15**. No public GitHub Release or version tag exists; Android keystore/GPG secret availability has not been verified by a formal release run.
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


## Progress comparison — 2026-12-09 (Asia/Singapore)

- Last reliable report baseline: code head `7c7ec3fd`; CI failed one UDP capture test (479 passed / 1 failed) and Test Builds were cancelled. The first-release denominator was 15; physical acceptance was 0/15.
- Today’s delta: one UDP test reliability fix (`0cb9ef2`), two docs-only reconciliation commits (`4849b13`, `e1131f4`), one CI build-resiliency commit (`deac92e`). No new user-facing first-release feature; no first-release task moved into physical acceptance.
- Current exact-head CI and Test Builds now pass. This closes the prior CI/build blocker, not the physical-device/release blocker.
- Do not report an overall weighted percent: no approved task weights or baseline percentage exist. Count source coverage and physical acceptance separately.
- PR #6 remains open and diverged (8 commits on #6 vs 88 on #7, merge base `main`); PR #4 is Draft/dirty and has a stale base. PR #7 is the active clean candidate; do not merge the other branches wholesale.
- No tags/releases; formal signing not tested; physical acceptance 0/15.


## 2026-12-09 — final exact-head verification

- CI Validation `48116772158`: SUCCESS (7/7). Test Builds `48116772197`: SUCCESS (3/3).
- Windows MSI install-test, Android Universal/ARM64 Debug APKs and API31 x86_64 emulator lifecycle all passed.
- Artifacts: Windows x64 `16194510226`; MSI `16191858828`; Android Universal `16194705420`; Android ARM64 `16192164056`; Opus `16192063675`.
- PR #6 is closed as superseded by #7, not merged. PR #7 has no submitted formal review yet; protected review/merge remains. PR #4 remains Draft/dirty.
- Physical acceptance 0/15; no tag, public Release or formal signing run.


## 2026-12-09 — latest exact-head validation, audit and continuation checkpoint

- Live PR #7 head: `5a3ac799f51ec48244a75855b409f1280a5fe4d9`; base/protected main remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. PR #7 is open, non-draft, mergeable; no formal review submissions exist. No merge was performed.
- Exact-head CI Validation `48119694131`: **SUCCESS**, all 7 jobs. Windows Rustfmt/Clippy/Cargo/Volume Reader; Android Rustfmt/Clippy/JVM; frontend Prettier/ESLint/TypeScript/Bun; website; dependency audit; rollback safety; aggregate CI passed.
- Exact-head Test Builds `48119693839`: **SUCCESS**, all 3 jobs. Windows x64 + MSI built; MSI install/launch/uninstall and firewall preservation/cleanup passed. Android Universal + ARM64 debug APKs built; API 31 x86_64 emulator install/launch/uninstall passed.
- Artifacts: Windows x64 `16195151255` (5,410,643 bytes); MSI install-test `16193403667` (4,700,591 bytes); Android Universal Debug `16193819570` (269,576,085 bytes); Android ARM64 Debug `16195562246` (72,234,679 bytes); Opus benchmark `16194986390` (907 bytes). These are debug/test artifacts, not production-signed outputs.
- Exact-head review sampled the MSI firewall rule ownership/scope test, emulator debug-only playback-service test hook, keepalive digital-silence format handling, WASAPI PCM8/24/64 and float64 decoding, updater fail-closed behavior and rollback safeguards. No new defect was demonstrated in this sample. Debug service test entry is gated by `BuildConfig.DEBUG`; signed release APK path remains separately smoke-tested.
- PR #6 is closed and unmerged (superseded by #7). PR #4 remains Draft/dirty and must not be merged wholesale because it contains out-of-scope USB/ADB and microphone work.
- Application-source SHA remains `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; latest changes after it are project memory/CI workflow documentation and retry hardening, not a new user-facing audio feature.
- Physical Windows + Android acceptance remains **0/15**. No public Release/tag and no formal signing run; Android keystore and GPG secret availability remain unverified. Do not merge/publish before physical acceptance and protected review.
- No local checkout was inspected; local uncommitted working-tree state remains unknown.
