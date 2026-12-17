# Test and build evidence

## Current post-merge checkpoint — main 5814b66 (2026-12-10)

- Main commit: `5814b66f307ec61728071ce0be42ed5ea2af42b4`; tree `efde3962bb57cff59a1919fa046cc1654bc4cac4`.
- Exact tree is identical to tested PR head `d30c7ab02071945d0c1eb9198698458c1fc07d36`.
- CI Validation `48368219469`: SUCCESS, all eight jobs on exact source tree. Test Builds `48368219479`: SUCCESS 4/4.
- Windows x64 test package and MSI install-test passed. MSI test covered custom install path, TCP/UDP LocalSubnet rules bound to installed EXE, install/launch/uninstall, firewall and port-rule cleanup, and preservation of user-created firewall rule.
- Android Universal and ARM64 debug APKs built. API31 and API36 x86_64 emulator jobs passed install, launch, mediaPlayback foreground-service and multicast-lock lifecycle, Home/background, UI reopen, paused/screen-off-paused, stop/release and uninstall.
- Test-only artifact IDs: Windows x64 `16316171708`; MSI `16315923060`; Opus benchmark `16316771303`; Android Universal `16317750478`; Android ARM64 `16316082289`. These are not signed production downloads.
- Main push CI run `48468802041` is the post-merge check on `5814b66`. Frontend, website, dependency audit, rollback-safety and generated-key signing-preflight tests passed; Windows and Android backend jobs were in progress at latest poll. Do not claim main CI complete until the exact run finishes.
- Tag workflow `48468802135` / job `148887492679` failed before tag creation because `ANDROID_KEYSTORE_BASE64` is not configured in GitHub Production environment. No v1.0.0 tag or public Release exists. Other signing inputs remain unverified because preflight stops at first missing value.
- Old failed Release `47600323899` root causes: Android `:app:mergeUniversalReleaseResources` AAPT2 failed compiling generated xxxhdpi launcher PNGs; Windows MSI installation did not find expected Audio-Go TCP/UDP firewall rules; rollback attempted to create a PR using GITHUB_TOKEN, which GitHub Actions was not permitted to do. PR #7 fixed generated icon pipeline, installer-owned firewall rules and safe rollback logic.
- Discovery tests cover lowest measured RTT among multiple paired PCs, next-host fallback when fastest disappears, and refusing to probe/connect to an unpaired PC. DHCP address update `.31` → `.86`, app reopen, network restore and offline-start recovery tests also exist.
- Android manifest contains no RECORD_AUDIO or RECORD permission. Production Opus frame remains 10 ms; encoder-only benchmark is not end-to-end latency.
- Physical Windows + handset acceptance remains NOT TESTED (0/15). Cloud emulator output is not real-device playback.

## Historical application checkpoint — archived entries below
## Current application checkpoint — `b66ba1873ecfcb77caf65f92445a4b7776e24977` (2026-12-05)

- **CI Validation `47532080793`: SUCCESS** on exact SHA `b66ba1873ecfcb77caf65f92445a4b7776e24977`.
  - Windows: Rustfmt, Clippy PC, Cargo tests, Windows Volume Reader tests — all passed.
  - Android: Rustfmt, Clippy Android, JVM unit tests — all passed.
  - Frontend, website and Rust dependency audit — all passed.
- **Test Builds `47532076638`: SUCCESS** on the same SHA.
  - Windows x64 artifact `15937753166`, 5,440,883 bytes.
  - Android arm64 APK `15938147137`, 72,131,634 bytes.
  - Opus benchmark `15937907856`, 912 bytes.
- This SHA includes reconnect settings before stream creation, restore-failure abort, host PC-state clearing, finite/range gain validation, exact digital silence, CPAL DeviceId endpoint switching, fail-closed mute reads, silent startup and valid-RTT-only latency history.

## Failure/fix history — closed

- Intermediate `ddf955c`: Windows Clippy rejected `let mut user_config` as `unused_mut` after welcome-dialog removal. Fixed in `b66ba18` by making the binding immutable. Current exact-SHA CI passed.
- Intermediate Rustfmt-only failures in newly added tests were corrected; later exact-SHA CI passed.
- Earlier Android JVM job hit Maven Central HTTP 429; rerun passed, and later exact-SHA CI fully green. Not a code failure.

## Physical-device acceptance

**No physical Windows/Android playback acceptance is recorded.** Use `docs/FIRST_RELEASE_ACCEPTANCE.md` for one coordinated pass across volume/mute/keepalive, reconnect, routes, screen-off/background, network switching, jitter/loss/PLC, WASAPI conversion and latency calibration.

## Evidence rule

CI validates only completed checks for the exact SHA. A build artifact is not device installation or audible playback. Physical acceptance requires device model/OS/build, steps, observations, result and source SHA.


## 2026-12-06 candidate after release-scope fixes — `cd8da28debc7aacc36d8d2a61bd81fdcd435e205`

- CI Validation run `47545107928`: pending at handoff.
- Test Builds run `47545102147`: in progress at handoff; Windows x64 and Android arm64 build jobs started, but no artifacts uploaded yet.
- Therefore current SHA has **no completed CI result and no verified package artifact yet**.
- Preceding commit `99e38adc` failed Rustfmt in both backend jobs. Logs identified formatting-only differences in `commands.rs` and `tasks.rs`; corrected by `62296432`. The corrected exact SHA must be judged by its own fresh CI/build results.
- Earlier exact SHA `b66ba187` remains the last fully verified baseline (CI `47532080793`, builds `47532076638`); its artifacts are stale relative to microphone isolation and Android Wi-Fi lock policy.
- Physical Windows/Android/Xiaomi 13 Ultra acceptance has not been performed.


## 2026-12-06 — final candidate exact-SHA verification

- **PR head:** `1c8c0c0892d14bff2794907661365d14d379d157`; application-code SHA: `cd8da28debc7aacc36d8d2a61bd81fdcd435e205`. The PR-head commit after the app SHA changes project memory / acceptance documentation only.
- **CI Validation `47545465366`: SUCCESS** on exact PR head. Passed Windows Rustfmt, Clippy PC, Cargo tests and Windows Volume Reader tests; Android Rustfmt, Clippy Android and JVM tests; frontend format/lint/typecheck/Bun tests; website tests/build; Rust dependency audit; aggregate CI.
- **Test Builds `47545459429`: SUCCESS** on the same PR head. Windows x64 package artifact `15943247497` (5,405,260 bytes); Android arm64 debug APK package artifact `15943815112` (72,134,452 bytes compressed); Opus benchmark artifact `15943477033` (910 bytes).
- Downloaded and inspected packages. Windows ZIP contains `gemacast-pc.exe` (PE32+ x86-64) and playback-only README. APK metadata: `com.apir.gemacast`, version 0.6.0, code 6000, arm64-v8a, minSdk 26, targetSdk/compileSdk 36. Compiled manifest has mediaPlayback only and no microphone permissions.
- Debug APK is 305,745,443 bytes (~292 MiB); `libgemacast_mobile_lib.so` is 291,731,320 bytes (~278 MiB), with JNI debug symbols kept by debug Gradle packaging. It is suitable for functional test, not production-size / latency benchmark.
- No physical device acceptance. No signed release APK or public GitHub Release. Release signing requires a configured keystore; none was available in this test task.
- Audio-related UI presently means latency path estimate + history sparkline + expandable breakdown. No audio-reactive spectrum/equalizer/flashing visual is defined in the persisted first-release requirement or implemented in this tested build. Do not confuse this with a mute/playback status flash, which remains explicitly prohibited; clarify/define it as a separate future requirement if intended.

## 2026-12-07 — PR #7 exact-head validation

- Current PR head: `20646548dcd5c1d5efff332e1eb4aa489967ff15`.
- CI Validation `47748041504`: SUCCESS on exact head.
- Test Builds `47748041421`: SUCCESS on exact head.
- Windows x64 test package artifact `16029106222`; Windows MSI install-test artifact `16028274704`; Android Universal debug APK artifact `16029187538`; Android ARM64 debug APK artifact `16029607310`; Opus benchmark artifact `16029425356`.
- Windows MSI build/install/launch/uninstall passed. Android Universal + ARM64 builds passed. Android x86_64 emulator install/launch/uninstall passed.
- The earlier Test Builds run `47737795343` on ancestor `a763370` failed in the Android emulator service test after the app process launched but the expected app-owned foreground service was not present. Subsequent script change waits for app startup before injecting the debug action; latest exact-head emulator job passed.
- Windows job `146361865936` on ancestor `a763370` executed `should_decode_packed_signed_pcm24_with_sign_extension`; test passed. Main Cargo test group reported 473 passed, 0 failed; additional test groups passed.
- No physical device acceptance. No signed stable Release. Build artifacts are debug/test artifacts.

## 2026-12-07 — latest auto-selection code checkpoint

- Code SHA `415a54430f288ae9bf5b9c839adb122fa92db61d`.
- CI Validation `47776013103`: aggregate FAILURE because frontend format check failed. Website, Windows backend, Android backend and Rust dependency audit passed. Frontend unit tests were not reached.
- Test Builds `47776013086`: Windows desktop/MSI build and install/launch/uninstall passed. Android Universal APK build was still in progress; ARM64 and emulator stages had not completed at last check.
- Android Tauri build reached Gradle Universal APK step, proving `bun run build` and TypeScript compilation passed on this SHA. It does not prove frontend unit tests.
- New auto-selection tests are present but not yet executed.
- Earlier exact code SHA `20646548`: CI `47748041504` and Test Builds `47748041421` both SUCCESS, including Android emulator lifecycle.



## 2026-12-08 live checkpoint — cbabafa25ecd663d2a2cf6b82e00ef874dedd597

- PR #7 remains open against main; protected main SHA remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. No direct push or merge performed.
- Automatic connection correction: already-paired PC discovery no longer requires a cached last-PC record; the paired-device identity list remains the allowlist, so unknown PCs are never silently paired. App-open discovery events can select among paired PCs by measured control-probe RTT and fall back to the next reachable candidate.
- Wi-Fi recovery correction: when the app was opened offline and the saved target was therefore not loaded into memory, the network controller now restores that saved PC identity from local persistence when Wi-Fi returns.
- Retry correction: a scan that has not discovered any eligible paired PC no longer starts the 3-second failure cooldown; this avoids suppressing the first presence event after app startup.
- The preceding head exposed three failing frontend tests (offline-start recovery, reconnect without cached last-PC state, and fastest paired-PC selection). They were repaired by the current source changes, not deleted or skipped.
- Exact-head CI Validation run `47876500644`: Frontend Checks PASS (Prettier, ESLint, TypeScript and Bun tests; **344 passed, 0 failed**); Website Checks PASS; Rust Dependency Audit PASS. Windows and Android backend checks were still running at this checkpoint.
- Exact-head Test Builds run `47876500680`: Windows desktop test build and Android arm64 test APK were still running; no artifact or emulator acceptance is claimed yet.
- Physical Windows/Android acceptance remains NOT TESTED (0/15 groups). No public v1.0.0 release or tag is claimed. Android keystore/GPG secret availability remains unconfirmed.
- Next: wait for Windows/Android backend checks and both package builds; inspect failures on this exact SHA; verify Android emulator lifecycle gate if included in the build workflow; then update exact-SHA evidence. Continue release-signing and physical-device gates separately.


## 2026-12-08 — PR #7 exact-head CI and build evidence

- Candidate SHA: `90c11ad9eb32c6b3a1364f5da6b02c356141bdff`; branch `work/v1.0.0-release-remediation`; PR #7 open against protected main `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- CI Validation run `47884484237`: SUCCESS. Jobs: Windows backend, Android backend, frontend, website, Rust dependency audit, release rollback safety and aggregate CI all passed. Frontend: 344 tests / 36 files; Windows Rust groups: 480 + 91 + 77; Windows Volume Reader groups: 20 + 8; website: 4 tests. Android Clippy and JVM unit test task passed.
- Test Builds run `47884484375`: SUCCESS. Windows executable built; MSI built and passed custom-folder install cleanup, install/launch/uninstall, TCP/UDP LocalSubnet firewall checks, firewall preservation, and port-exclusion cleanup. Android Universal and ARM64 debug APKs built.
- Android x86_64 emulator job `146864106539`: SUCCESS. Universal APK installed, app launched, Activity multicast lock acquired, process alive, playback foreground service and service multicast lock checked in playing/paused/screen-off-paused states, locks released on stop, APK uninstalled.
- Artifacts: Windows portable x64 `16089561011` (5,410,644 bytes); Windows MSI install-test `16089286454` (4,700,338 bytes); Android Universal debug APK `16090351285` (269,600,478 bytes compressed artifact); Android ARM64 debug APK `16090550322` (72,216,060 bytes compressed artifact); Opus benchmark `16088947140` (906 bytes).
- Test builds are debug/test artifacts. They are not signed production installers/APKs. No public Release or v1.0.0 tag exists. Formal Android keystore/GPG signing not run.
- Physical Windows + Android acceptance: NOT TESTED (0/15 groups).
- AudioFocus audit: `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` is a no-op/mix-through branch; no actual volume ducking and no dedicated regression test. This is outside the currently fixed 15 tasks.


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


## 2026-12-08 — latest exact PR-head validation — `4849b137660e9e330a27cdba5bbc40b107ef6e9d`

- Application source SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb` (documentation-only changes after this source SHA).
- CI Validation run `48025615054`: **SUCCESS**, all seven jobs:
  - Windows backend: Rustfmt, Clippy, Cargo tests and Windows Volume Reader tests passed.
  - Android backend: Rustfmt, Android Clippy and JVM unit tests passed.
  - Frontend: Prettier, ESLint, TypeScript and Bun tests passed (344 tests across 36 files).
  - Website unit tests/build, Rust dependency audit, release rollback safety and aggregate CI passed.
- Test Builds run `48025615062`: **SUCCESS on attempt 2**:
  - Windows desktop x64 test build passed.
  - MSI installer test artifact built; Windows install/launch/uninstall and firewall cleanup checks are part of this workflow.
  - Android Universal and ARM64 debug APKs both built.
  - Android API 31 x86_64 emulator successfully installed/launched the Universal APK, verified Activity multicast lock, foreground playback service and service multicast lock during playing, paused and screen-off-paused states, then verified clean stop/lock release and uninstall.
- Retry history: attempt 1 Android Gradle dependency resolution failed after Maven Central returned HTTP 429 for Kotlin 2.0.21 dependencies across retries. Only the failed Android job was rerun; attempt 2 succeeded. No application code or tests were changed to get the retry green.
- Artifact IDs: Windows x64 `16151984162` (5,410,642 bytes); MSI install-test `16151448843` (4,702,153 bytes); Android Universal Debug APK `16155346607` (269,576,077 bytes compressed artifact); Android ARM64 Debug APK `16153693916` (72,234,685 bytes compressed artifact); Opus benchmark `16151879865` (911 bytes). These are debug/test artifacts, not signed production assets.
- Emulator and cloud tests are not physical-device acceptance. Physical Windows + Android acceptance remains **0/15**. No formal tag, Release, Android keystore check or GPG signing run exists.


## 2026-12-08 — exact PR-head validation before retry-policy change — `e1131f4727a5060942e63b23cf728f0b968ff568`

- CI Validation run `48033540914`: **SUCCESS**, all seven jobs passed.
- Test Builds run `48033540789`: **SUCCESS on attempt 1**.
  - Windows desktop build and MSI install-test succeeded.
  - Android Universal APK built and uploaded; Android ARM64 APK built and uploaded.
  - API 31 x86_64 emulator install/launch/uninstall passed, including the foreground service and multicast lock while playing, paused, and screen-off paused, then stop/release.
- Artifact IDs: Windows x64 `16155976624` (5,410,644 bytes); MSI install-test `16155571600` (4,701,851 bytes); Android Universal Debug `16156053089` (269,576,097 bytes); Android ARM64 Debug `16156013544` (72,234,671 bytes); Opus benchmark `16155788266` (911 bytes).
- This head contains the same application source `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; differences after that are project documentation only.
- A new workflow candidate adds finite three-attempt Android APK builds with 60s/120s exponential backoff to Test Builds and Release. Its validation must be recorded separately after the new runs complete.
- All package outputs here are unsigned Debug/test artifacts. Physical acceptance remains 0/15; no release signing or public Release was performed.


## 2026-12-09 — latest exact PR-head validation — `deac92e0b050b7766f34ad76ba11d1a28f790559`

- Application-source SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; latest PR/workflow head: `deac92e0b050b7766f34ad76ba11d1a28f790559`.
- CI Validation run `48035914541`: **SUCCESS**, all 7 jobs:
  - Windows backend: 480 + 91 + 77 Cargo test groups passed; Windows Volume Reader 20 + 8 passed; Rustfmt/Clippy passed.
  - Android backend: Rustfmt, Clippy and JVM unit tests passed.
  - Frontend: Prettier, ESLint, TypeScript; **344 passed, 0 failed** across 36 files.
  - Website tests: 4 passed; Rust dependency audit passed; release rollback safety: 5 scenarios passed.
- Test Builds run `48035914523`: **SUCCESS**, all 3 jobs:
  - Windows x64 desktop test app and MSI install-test build passed. MSI installed, launched and uninstalled; firewall cleanup preserved user-owned rules.
  - Android Universal and ARM64 Debug APKs both built and uploaded.
  - API 31 x86_64 emulator installed/launched Universal APK; checked Activity startup, app-owned foreground playback service, multicast lock through playing/paused/screen-off-paused, stop and lock release, then uninstall.
- Artifact IDs (downloadable from Actions run; sizes below are GitHub artifact archive sizes, not extracted APK sizes): Windows x64 `16155433749` (5,410,642 B); MSI `16155184976` (4,701,537 B); Android Universal `16155244290` (269,576,088 B); Android ARM64 `16157865148` (72,234,673 B); Opus benchmark `16156389775` (909 B).
- CI and Test Builds ran on the same workflow/PR head `deac92e0b050b7766f34ad76ba11d1a28f790559`. The application code itself remains `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- The Test Builds retry policy (3 attempts, 60s/120s backoff) and formal Release APK retry blocks are part of this exact head. The run passed on attempt 1; the backoff branch was not exercised by this run.
- All APKs/EXE/MSI here are debug/test artifacts, not signed production release assets. Emulator/cloud tests are not physical acceptance. Physical acceptance remains **0/15**. No tag, public Release or formal signing run exists.


## 2026-12-09 — final exact PR-head validation — `d81265469a0456b1db50756f2bbb8bbf3033a0ec`

- CI `48116772158`: SUCCESS, all 7 jobs passed.
- Test Builds `48116772197`: SUCCESS, all 3 jobs passed.
- Windows x64 `16194510226` (5,410,642 B); MSI `16191858828` (4,701,727 B); Android Universal Debug `16194705420` (269,576,086 B); Android ARM64 Debug `16192164056` (72,234,673 B); Opus benchmark `16192063675` (910 B).
- API31 x86_64 emulator passed install, Activity launch, FGS, multicast-lock checks during playing/paused/screen-off-paused, stop/release and uninstall.
- These are test/debug artifacts and emulator evidence only. Physical acceptance 0/15; no signed production assets, tag, public Release or formal signing run.


## 2026-12-09 exact-head evidence — `f571ad471a201e186b383f6bb813f96282b86766`

- CI Validation `48262226217`: SUCCESS (7/7).
- Test Builds `48262226101`: SUCCESS (3/3).
- Windows MSI install-test artifact `16264427170`; Windows x64 test artifact `16264725305`; Android Universal debug APK `16264560471`; Android ARM64 debug APK `16262924051`; Opus benchmark `16263917423`.
- MSI checks passed: custom install path, EXE location, TCP/UDP LocalSubnet firewall rules, port exclusions, Start Menu shortcut, launch, uninstall, process termination, installation/firewall/port cleanup, and preservation of user-owned firewall rule.
- Android API31 x86_64 emulator passed: install, Activity launch, FGS + multicast lock while playing, Home background, Activity onPause/unbind, process/service survival, reopen, paused and screen-off-paused lock state, clean stop/release, uninstall.
- Explicit limitation: this test does not remove the task from Recents. Recents gesture attempts on earlier heads failed because the task remained in the list. The current acceptance doc reserves Recents dismissal for physical testing.
- Physical acceptance remains NOT TESTED (0/15). No Release/tag/signing claim.


## 2026-12-09 — current candidate evidence (application source ffa9604615092f4d48fbafecd42a29db518b115f)

- CI Validation `48279859027`: Frontend PASS (format, ESLint, TS typecheck and Bun test; 0 failed, 652 expect calls); Website PASS; Rust dependency audit PASS; Release rollback safety PASS. Windows PC and Android backend checks were still running at checkpoint.
- Test Builds `48279859504`: Windows x64 test build and Android APK build were still running. Emulator job had not yet reported for this source SHA.
- Previous exact source `304ed96f69c2b1e76a586dc3fdffd7993ada5688`: CI `48276978394` SUCCESS (7/7) and Test Builds `48276978408` SUCCESS (3/3). MSI install/launch/uninstall and Android API31 x86_64 emulator lifecycle passed. Debug artifacts: Universal `16270897271`; MSI `16270398849`; ARM64 `16270083087`; Windows x64 `16269722534`; Opus benchmark `16269198503`.
- Startup ordering change: all 15 native event subscriptions are awaited before the discovery controller starts. First network read establishes network ID/local IP baseline and does not stop/restart discovery. Regression tests added; frontend gate passed on current source.
- Auto-discovery audit: UDP broadcast/multicast + mDNS; Android refreshes Wi-Fi multicast memberships and probes Wi-Fi/SoftAP /24 every 5 seconds. Reconnect keyed by stable paired device ID; fresh presence updates DHCP address. Already-paired hosts only; concurrent HTTPS RTT probes choose lowest measured control latency; fallback to next available paired host.
- These automated/cloud results are not physical handset+PC acceptance and do not prove acoustic latency. Physical status remains 0/15.
- No public Release/tag or production signing run. GPG and Android keystore credentials remain unverified.


## 2026-12-09 — exact-source final run detail

## 2026-12-09 — final exact-source checkpoint
- Repo Dreamboat-Q/AudioGo; protected main remains a587fc2d4a31eeb7cca1f22783350061785d1bde. Work branch work/v1.0.0-release-remediation. PR #7 open, non-draft, mergeable and unmerged. Main was not modified.
- Application source SHA: b2cea6544a7e95ff72e3c78e342d9754751a724f.
- CI Validation 48282632161: SUCCESS 7/7. Frontend Prettier, ESLint, TypeScript and Bun; Windows backend; Android backend; website; dependency audit; release rollback safety all passed.
- Test Builds 48282632544: SUCCESS 3/3. Windows desktop/MSI, Android ARM64 and Universal debug APKs, and Android x86_64 emulator install/launch/uninstall passed.
- Frontend log: 347 tests across 37 files, 0 failures. The required streamer-discovered listener fail-closed test and partial-listener cleanup test passed.
- Windows backend: Rustfmt, PC Clippy, Cargo test groups (480, 91, 77, 20 and 8 passed respectively; each reported group had zero failures), and Windows Volume Reader tests passed.
- Android backend: Rustfmt, Android Clippy and JVM/Gradle unit-test job passed (BUILD SUCCESSFUL). Website: 2 files / 4 tests passed. Dependency audit found no critical vulnerabilities. Release rollback safety tests passed.
- Windows MSI test: custom install directory and persisted path worked; TCP/UDP firewall rules bound to installed EXE and scoped LocalSubnet; TCP/UDP port exclusions 23555–23559; Start Menu shortcut; app launch; uninstall terminated process, removed app files/rules/port exclusions, and preserved a user-owned firewall rule. All MSI checks passed.
- Android API31 x86_64 emulator: Universal debug APK installed and Activity launched; mediaPlayback foreground service survived Home backgrounding and UI reopen; multicast lock held during playback and released at STOPPED; app process survived Home; APK uninstalled. Emulator lifecycle checks passed, not physical phone acceptance.
- Debug/test artifacts: MSI ID 16273281182 (4,701,432 bytes); Windows x64 portable ID 16272557483 (5,410,642 bytes); Opus benchmark ID 16271888396 (908 bytes); Android Universal ID 16271908810 (269,723,090 bytes); Android ARM64 ID 16272664853 (72,296,822 bytes).
- Opus encoder-only benchmark at 48kHz stereo/128kbps, fixed 10ms frame: 100 packets/sec, p50 encode 204.30us, p95 243.40us, average payload 161.02B, estimated IPv4+UDP 158.41kbps. This does not measure capture/network/jitter/decode or ear-to-ear latency. Production frame remains exactly 10ms, 480 samples/channel / 960 interleaved.
- Discovery channels are distinct: custom UDP Presence broadcast plus multicast 224.0.0.124; standard mDNS is 224.0.0.251:5353, service _gemacast._tcp.local.
- Auto-connect only selects previously paired PCs by stable device identity. Fresh discovery supplies changed DHCP IP; stale cached IP is not used. Candidates are concurrently measured by HTTPS control-plane RTT; lowest valid RTT is selected, with silent fallback if host vanishes. Unknown PCs still require explicit pairing. Control RTT is not audio-path or ear-to-ear latency.
- Startup improvements: await all 15 native event listeners before LAN scan; first network read becomes a baseline rather than causing a spurious restart; if required streamer-discovered listener fails, clean up successful registrations and fail closed. Regression tests passed.
- Windows PC login autostart defaults enabled and synchronizes the Windows Run entry on launch. Android manifest has no microphone recording permission. Android mediaPlayback uses the platform foreground-service notification; this is not an additional app-authored toast/status lamp. Android OS process death is not guaranteed to restart service.
- First release fixed scope is 15 tasks: #1–#7, #18–#20, #22–#26. Tracker source implementation is 15/15; physical acceptance is 0/15. There are no agreed task weights, so do not invent one weighted overall percentage.
- Remaining blockers: physical Windows PC + Android handset acceptance, real Wi-Fi/AP/hotspot/DHCP changes, physical multiple-host failover, physical screen-off/Doze/OEM behavior, audio routes/volume, measured acoustic/ear-to-ear latency, signing-credential preflight, and protected PR review/merge.
- Android keystore and GPG key/passphrase have not been verified. No signed public Release has been produced. PR #4 remains Draft and contains microphone/reverse-microphone and USB/ADB paths; do not merge it wholesale.

Artifact links:
- Windows MSI test: https://github.com/Dreamboat-Q/AudioGo/actions/runs/48282632544/artifacts/16273281182
- Windows x64 portable test: https://github.com/Dreamboat-Q/AudioGo/actions/runs/48282632544/artifacts/16272557483
- Opus benchmark: https://github.com/Dreamboat-Q/AudioGo/actions/runs/48282632544/artifacts/16271888396
- Android Universal debug APK: https://github.com/Dreamboat-Q/AudioGo/actions/runs/48282632544/artifacts/16271908810
- Android ARM64 debug APK: https://github.com/Dreamboat-Q/AudioGo/actions/runs/48282632544/artifacts/16272664853


## 2026-12-09 — exact PR-head validation after Gradle buildSrc mirror fix

- PR head: `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`; protected main unchanged at `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- CI Validation `48289618118`: SUCCESS, 7/7 jobs.
- Test Builds `48289618272`: SUCCESS, 4/4 jobs.
- Previous head `74410805eb0db4a76fbe2521429e7fe9804029c7`: CI passed 7/7, but Android APK job failed because Maven Central returned HTTP 429 resolving Kotlin 2.0.21 dependencies; emulator jobs were skipped because the APK dependency failed.
- Fix commit `b05ba8a`: added `gemacast-mobile/src-tauri/gen/android/buildSrc/settings.gradle.kts` with `pluginManagement` and dependency repositories, including `https://maven-central.storage-download.googleapis.com/maven2/`. Universal and ARM64 debug APK builds succeeded on the next run; build logs contained no HTTP 429.
- Windows desktop/MSI job passed. MSI tests verified custom install path, LocalSubnet TCP/UDP firewall rules scoped to installed EXE, TCP/UDP port exclusions 23555–23559, Start Menu shortcut, app launch, process termination and file/rule/port cleanup; user-owned firewall rule was preserved.
- Android API 31 x86_64 emulator passed: install, Activity launch, app process alive, mediaPlayback foreground service and multicast lock while playing, Home backgrounding, service/process continuity, UI reopen, paused and screen-off paused service, stop/release and uninstall.
- Android API 36 x86_64 emulator passed the same lifecycle checks. The job log confirms `api-level: 36` and installation of `system-images;android-36;default;x86_64`; its script banner was incorrectly hard-coded to print API 31 and is corrected in the following test-harness commit.
- Artifacts: Windows x64 portable `16278130109`; Windows MSI `16275514630`; Opus benchmark `16277725418`; Android Universal `16277630842`; Android ARM64 `16277635891`.
- Opus encoder-only benchmark at 48 kHz stereo / 128 kbps: 2.5 ms = 400 packets/s, p50 81.30 µs, p95 110.60 µs; 5 ms = 200 packets/s, p50 125.70 µs, p95 157.50 µs; 10 ms = 100 packets/s, p50 204.40 µs, p95 233.30 µs, mean payload 161.02 B, estimated IPv4/UDP 158.41 kbps; 20 ms = 50 packets/s, p50 369.50 µs, p95 406.20 µs. This is encoder-only and does not measure end-to-end latency. Production remains fixed at 10 ms.
- The test build contains debug APKs, not signed production APKs. No physical-device audio acceptance is implied.
- Physical acceptance remains 0/15 and is the user's final acceptance responsibility, not a blocker to continuing engineering. No weighted overall percentage is reported because task weights are undefined.


## 2026-12-10 — exact PR-head validation with release signing preflight

- PR head `dd358219947686c424746ead66b050e2dff14bdc`; protected main remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- CI Validation `48365591455`: SUCCESS. Seven component validation gates passed (frontend, Windows backend, Android backend, website, dependency audit, rollback safety, signing preflight) and the aggregate CI gate passed.
- Test Builds `48365591437`: SUCCESS 4/4 — Windows desktop/MSI install test; Android Universal and ARM64 APK builds; Android API31 and API36 x86_64 emulator lifecycle jobs.
- Frontend Bun tests: 347 passed across 37 files. Windows test groups: 480 + 91 + 77 passed; Volume Reader groups: 20 + 8 passed. Android JVM tests: Gradle BUILD SUCCESSFUL. Website: 4 tests passed.
- Windows MSI test: custom install path, application EXE under expected subfolder, TCP and UDP firewall rules scoped to LocalSubnet and bound to installed EXE, port exclusions 23555–23559, Start Menu shortcut, launch, uninstall termination/cleanup, installer-owned firewall/port removal, and preservation of a user-created firewall rule all passed.
- Android Universal and ARM64 debug APKs built. API31 and API36 emulator jobs both passed install, Activity launch, app process alive, mediaPlayback foreground service and multicast-lock state through PLAYING, Home/background, UI reopen, PAUSED, screen-off paused, STOPPED/release and uninstall. Emulator-only lifecycle evidence; not physical playback acceptance.
- Release signing preflight tests generated temporary JKS and GPG keys and verified good credentials. Negative cases correctly rejected missing Android alias, incorrect Android key password, incorrect pinned GPG fingerprint and incorrect GPG passphrase. This is a test of preflight logic, **not verification of production secrets**.
- The formal Release workflow now gates Draft staging and build jobs on signing-preflight success. The v1.0.0 tag workflow checks production signing materials before pushing the tag. No release/tag workflow was dispatched, so no tag or public Release was created.
- Artifacts: Windows x64 `16314243613`; MSI `16315595470`; Opus benchmark `16315980001`; Android Universal `16313099147`; Android ARM64 `16312924497`.
- 10 ms Opus encoder-only benchmark at 48 kHz stereo / 128 kbps: 100 packets/s, p50 163.20 µs, p95 180.80 µs, mean payload 161.02 B, estimated IPv4/UDP 158.41 kbps. It excludes capture/network/jitter/decode/output and does not represent ear-to-ear latency. Production remains 10 ms.
- Source implementation remains 15/15 per the tracker; no new first-release end-user feature task was completed in this release-preflight delta. Physical acceptance remains 0/15. No agreed task weights exist; no overall percentage is calculated.
- Real device acceptance remains the user's final pass and is not a blocker to independent engineering. Actual Production secrets and PR approval/merge remain the gates before publishing.

## 2026-12-10 — generated production signing materials (local validation)

- Generated a project-owned Android JKS keystore (RSA 4096, alias `audiogo-release`) and an Ed25519 OpenPGP signing key (fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`). These are actual proposed production credentials, not the disposable keys used by CI test fixtures.
- Android checks passed: Base64 decode, keytool alias/store-password validation, and key-password unlock/private-key import into a temporary PKCS#12 store.
- GPG checks passed: private-key import, exact pinned-fingerprint match, passphrase unlock, detached signing and verification in an isolated GPG home.
- The repository preflight-equivalent script completed successfully with the generated materials. GitHub Production secrets have not yet been written; therefore the hosted production preflight/tag/release is not yet verified.

## 2026-12-10 — exact PR #9 candidate validation

- PR head 79b0e6b7752efc423126fc598446bf2b39cf308b.
- CI Validation run 48481039279: SUCCESS 8/8 — Windows backend, Android backend, frontend, Website, dependency audit, signing-preflight tests, rollback safety, aggregate CI.
- Test Builds run 48481039301: SUCCESS 4/4 — Windows desktop build; MSI install/launch/uninstall; Android Universal and ARM64 debug APK builds/uploads; Android API31 and API36 emulator install/launch/playback-service lifecycle/uninstall.
- Artifact IDs: Windows x64 16369862930; MSI 16369793836; Opus benchmark 16370626946; Android Universal 16370729274; Android ARM64 16371487652.
- These are debug/test artifacts, not signed production downloads. They do not prove real-device audio output or calibrated ear-to-ear latency.
- Project-owned GPG fingerprint: 2F524D87BE62002ECC64F3B191328E45634037AA. Local JKS and GPG key checks passed. User confirmed six Production secrets saved; hosted preflight remains pending.
- A one-time marker in PR #9 starts Production preflight on merge. The workflow must validate all six secrets before it pushes v1.0.0. No tag or public Release exists yet.
- Source implementation remains 15/15; physical acceptance remains 0/15.

## 2026-12-11 — PR #10 merged and resume workflow blocker

- PR #10 exact head `8717019951affb642868e43d082a41050ab5b119`: CI `48593576993` SUCCESS 8/8; Test Builds `48593576915` SUCCESS 4/4.
- Windows MSI install/launch/uninstall passed; Android Universal/ARM64 debug APKs built; API31/API36 emulator install/launch/uninstall passed.
- PR #10 Squash merge SHA: `54da0dd9aaa6b46f1fb8f9c9e150124fbfb64d96`; main CI `48702688329` SUCCESS.
- Resume workflow `48702688356` triggered, but failed at `gh release view v1.0.0` (`release not found`).
- Direct Release API GET ID `476258595` succeeds and confirms tag_name `v1.0.0` and draft `true`; HTML path uses `untagged-*`.
- PR #11 fixes the resume workflow to query Release ID, validates both tag name and draft, and edits the one-shot marker to retrigger after merge. Validate its newest SHA and its own CI/Test Builds.
- Tag v1.0.0 remains at c410f27; Draft stays private. Formal Android apksigner/emulator, GPG asset signatures, pubkey.asc, updater.json and public announce are still pending.
- Physical acceptance remains 0/15.

 
## 2026-12-11 — PR #13 PC restart reconnect fix and merge
- PR #13 exact head `ae8092a2e474f003f1fe17b9656a9ea9fb101149`: CI Validation run `48748845629` SUCCESS (8 jobs); Test Builds `48748845779` SUCCESS (4 jobs).
- Squash merge commit / main SHA: `ab7f85122d82b6f6ad8c2ae884435d7e0a235500`; post-merge main CI run `48800375440` SUCCESS on that exact SHA.
- Root cause: probe `deviceRegistered` represented volatile active-session membership, not durable pairing trust. Fix removes that incorrect filter but retains paired-ID allowlist, device-ID/offline checks and authenticated certificate/trust handshake.
- This closes source implementation work for #20; physical PC restart/session expiry and wireless recovery tests remain pending. CI/emulator are not physical acceptance.

## 2026-12-11 — PR #14 default PC volume matching, rebase, validation and merge
- Original PR head `b52c11a38a8f7795397f467ccb6ceaaa442ec258` diverged after #13 merged. Replayed the same six-file change onto current main; final PR head `238fb45f17d7c4b52c3160bc7a37992a8bbd1f8c`, one commit ahead / zero behind base `ab7f85122d82b6f6ad8c2ae884435d7e0a235500`.
- First CI attempt on the old branch exposed two tests whose preconditions assumed the former false default. Corrected by explicitly setting `matchPcVolume=false` in toggle/rejection tests; added an independent test that DEFAULT_SETTINGS and loadSettings default to true. No tests removed or weakened.
- Exact final-head CI Validation `48800834999`: SUCCESS, all 8 jobs.
- Exact final-head Test Builds `48800835027`: SUCCESS, all 4 jobs — Windows desktop/MSI build and install/launch/uninstall; Opus frame benchmark; Android Universal + ARM64 debug APK; Android API 31 and API 36 emulator install/launch/uninstall.
- Exact-head artifacts: Windows portable `16530990874` (SHA-256 `6535e195f492646d6cb17cb94b187cd9aa9f8acfbca0008dccb74eb8b8819677`); Android Universal `16530775618` (`76caf2820ccb6f85be4d282c38bc906e1c30a39281778853ec6f362cbe0a235f`); MSI install test `16529878349` (`6e03a94f84dc2c09fe6befbfd28e2b17f2ab9afd0f814fd5ca7f02cc038f1295`, expires 2026-12-14); Android ARM64 `16529393778` (`005d282b4f2f616fb0f100a8a3c1b7d0740ffaaf1c9bcd64702348c04324f669`); Opus benchmark `16529353566` (`179f94a4f319c767f80ce622353d04857a4c20205c1b9f421e963c569c61e6f2`).
- Squash merge commit / main SHA: `9143cf26a727b3eb529a869827371f5a1e8b14e3`. Post-merge main CI run `48802588146` was still in progress at the time this note was drafted; refresh before recording final outcome.
- No Windows/Android physical-device acceptance was performed. Volume/mute behavior and actual audio continuity remain unverified on the user's hardware.

## 2026-12-12 — live audit after PR #15 compaction merge

- Current main SHA `36a00ebe64522b1df2b1343bff1ede32a7472a61`, tree `c6ac864fc2d87e27fd13a1e43acffe698d5bcae2`. Main push CI run `48805655692` completed SUCCESS on this exact SHA; all 9 jobs passed, including Windows/Android backend, frontend, website, security, dependency audit, release rollback safety and aggregate CI.
- PR #15 was merged at `36a00ebe...`. Its exact head `f577c8b04a55419e4a184c703cdcfae3d7fa09f6`: CI `48803691055` SUCCESS and Test Builds `48803691048` SUCCESS. These runs belong to branch `docs/compact-project-memory`, not PR #12.
- PR #15 Test Builds artifacts: MSI install-test `16534520876` (expires 2026-12-14; SHA-256 `7cbc1812723308cd4c2fe34ab64c5c06d96a11f1efaf16306d84c1d091ef2f12`); Android Universal debug `16534416603` (expires 2027-03-11; digest `6ddae82bb36ff135d2c98363556347080b5ac9240ce618db530962cf4346813a`); Android ARM64 debug `16533811241` (expires 2027-03-11; digest `71b36ea47ef98d86a807db15207d637d82c2f7804507f1048b78bc7e47537f4a`); Windows x64 test `16532227040` (expires 2027-03-11; digest `8ee8ea16e89a9b0d6bb6ce5b7890a212c4b82815b4b056c05957144c48b1bfca`); Opus benchmark `16532247068` (expires 2027-03-11; digest `3a69fe65531b04b4bf59155aa1cb1d42c114be295139289238cf3acad3ff3765`). These are test/debug artifacts, not signed production assets or physical acceptance.
- PR #12's own old head `71fcb96e3c10bf045f8702b11c47a3af18b2ad33` had CI `48747905548` SUCCESS and Test Builds `48747905489` SUCCESS. Current main compare reports 7 commits ahead / 3 behind, diverged, merge-base `4eefe5470b04114edc57901c15dd157f420b1a56`; old checks do not validate a rebased replacement.
- Current annotated v1.0.0 tag peels to `c410f27ffa49d7456b6f5d3c68e0513e398b35b2`; Draft Release ID `476258595` remains private with nine old assets; no public Release.
- Physical Windows + Android acceptance remains NOT TESTED (0/15). No local worktree was mounted; local dirty state was not inspected.


## 2026-12-12 — PR #16 first validation head (NOT current PR HEAD)
- Source SHA: `94ca277ab2f1f3ef59a2c90d13a7fc98fdafa27d`; CI Validation run `48975222581`: SUCCESS, all 9 jobs passed (Release Resume Safety, frontend, website, Rust audit, signing preflight, Android backend, Windows backend, rollback safety, aggregate CI).
- Test Builds run `48975222520`: IN PROGRESS at last inspection; Windows desktop build and MSI install/launch/uninstall succeeded. Android Universal/ARM64 build was still in progress; no emulator matrix jobs had yet been created because the APK dependency had not completed.
- Windows artifact `16617132542` (`Audio-Go-Windows-x64-test`), digest `sha256:5c108400fa3e07eeef7076fa986cbf87218ae6f1fd5967dfaa9c3ef68f9b317d`, expires 2027-03-12.
- MSI install-test artifact `16616922819` (`Audio-Go-Windows-x64-MSI-Install-Test`), digest `sha256:a72fd81faf3f9c7f14ea3f86eed78a946a350647d484eb9b258b9347f95e3b5a`, expires 2026-12-15. Preserve promptly.
- Opus benchmark artifact `16617092571`, digest `sha256:332c43607a457c6c606010230d42a4102007c43c6c687f44e85f1e92b0b615d3`, expires 2027-03-12. Benchmark is not grounds to change production 10 ms frame size.
- These results are for `94ca277...` only. They do not validate the subsequent tag compare-and-swap hardening at `7d6bb0c...`; fresh exact-head CI/Test Builds are required.


## 2026-12-12 — final PR #16 validation HEAD queued
- Current branch/PR HEAD: `871e72ce12a85ba0949d2924ded334cb0b5cbb25`; base main `36a00ebe64522b1df2b1343bff1ede32a7472a61`.
- Exact-head CI Validation run `48976828437`: queued at record time.
- Exact-head Test Builds run `48976828373`: queued at record time; Windows job had entered progress while Android job remained queued.
- Code hardening commit `7d6bb0cf3e887db5c46f9ef67e8542beb80c108f` adds annotated-tag-ref compare-and-swap via `--force-with-lease`; subsequent commit is documentation-only. Revalidate the final SHA; no result from the prior `94ca277...` is transferable.


## 2026-12-12 — final handoff commit validation
- Current PR #16 HEAD: `c15546e7dd8813c9035906c58c0fbafef268e9e4`; base main `36a00ebe64522b1df2b1343bff1ede32a7472a61`.
- Intermediate HEAD `871e72ce12a85ba0949d2924ded334cb0b5cbb25` runs CI `48976828437` and Test Builds `48976828373` were both cancelled after the handoff/test record correction created the final commit. Their status is cancelled, not failed.
- Current exact-head CI Validation `48976900773` and Test Builds `48976900693` are running on `c15546e...`. Do not merge until both exact-head runs and all downstream emulator jobs complete successfully.


## 2026-12-12 — superseded validation runs and dynamic-state rule
- CI `48976900773` and Test Builds `48976900693` ran on `c15546e7dd8813c9035906c58c0fbafef268e9e4`; both were cancelled when the subsequent documentation commit created a newer PR head.
- Intermediate `871e72ce...` runs `48976828437` / `48976828373` were also cancelled. The current PR head must be read live from GitHub; do not promote any of these cancelled runs as evidence.
- Final validation must be performed against the live PR #16 head after this memory correction; preserve the exact run IDs, job outcomes and artifacts once they complete.


## 2026-12-12 — PR #16 exact-head CI and Test Builds success (pre-memory-cleanup source SHA)

- Tested source SHA: `39676068e3a5e4aba606b5660c6e31f9a86c9cf4`; PR #16 base main: `36a00ebe64522b1df2b1343b3ff1ede32a7472a61`.
- CI Validation run `48977180964`: SUCCESS, 9/9 jobs. Frontend (format/lint/typecheck/unit tests), Windows backend (Rustfmt/Clippy/Cargo/volume reader), Android backend (Rustfmt/Clippy/JVM tests), website, dependency audit, release signing preflight contract, release resume safety, rollback safety and aggregate CI all passed.
- Test Builds run `48977180976`: SUCCESS, 4/4 jobs. Windows desktop executable + MSI built; MSI install/launch/uninstall test passed. Android Universal and ARM64 debug APKs built. Android API 31 and API 36 x86_64 emulator install/launch/uninstall jobs both passed.
- Exact-SHA artifacts: Windows x64 test `16618415426` (5,410,643 bytes; SHA-256 `34d849b1defae16bae172b87dcc0dba0e2fec3eb3d6e834876cf3ae7777bc5f5`); MSI install-test `16617763948` (4,700,107 bytes; SHA-256 `6567430991a356e5d3b48012af87700e3837519b1a63b0eaa78b870f9ff5b824`, expires 2026-12-15); Android Universal `16618436706` (269,723,700 bytes; SHA-256 `d1713a238e4137126e2c673e0d1bcd1d677ad41927fef5aecbd5561802d0f6d4`); Android ARM64 `16618367077` (72,297,107 bytes; SHA-256 `59de5d80d32a2ab00b1ce75282bac3eda471fc392d1582bf0ee065143a560032`); Opus benchmark `16617818834` (907 bytes; SHA-256 `6abdcbadb915699ebffa69cbf69afa11699ff47bc48a8576126c072ee01a2ddf`). All five artifacts report the same source SHA; test artifacts are not signed production assets.
- Opus encoder-only benchmark at 48 kHz stereo / 128 kbps: 2.5 ms = 400 pps, p95 108.5 µs, estimated IPv4/UDP 249.60 kbps; 5 ms = 200 pps, p95 155.1 µs, 188.79 kbps; 10 ms = 100 pps, p95 275.4 µs, 158.41 kbps; 20 ms = 50 pps, p95 411.2 µs, 142.95 kbps. It excludes capture/pacing/decode/Wi-Fi overhead and end-to-end latency; retain the production 10 ms contract.
- This record describes the exact tested SHA above. A subsequent memory-only commit creates a new PR HEAD and must receive its own exact-head CI/Test Builds before merge. Physical Windows + Android acceptance remains NOT TESTED (0/15); no signed Release or public publication is claimed.


## 2026-12-12 — PR #16 validation after memory cleanup, before Production preflight guard

- Tested source SHA `a742bf7b7caacca12996a15ac1146df1cebf3efa`; CI Validation run `48979404360` SUCCESS (9/9), Test Builds run `48979404388` SUCCESS (4/4).
- Windows desktop build and MSI install/launch/uninstall passed. Android Universal and ARM64 debug APKs built. Android API 31 and API 36 x86_64 emulator install/launch/uninstall both passed.
- Artifacts, all from this exact SHA: Windows x64 `16619346888` (5,410,644 bytes; SHA-256 `e9d683fb41b2f92e33c9dbd0bf610a64f6235d4314fa9d488f2edcaa37132b63`); MSI install-test `16619022852` (4,700,647 bytes; SHA-256 `a35500b86ff82ab4bce6d3b4710824f8bb7e88e6434f68be085c51d3e5f662c1`, expires 2026-12-15); Android Universal `16618993550` (269,723,705 bytes; SHA-256 `fbb0db301670d07387e39703d6353129371d75a71be5819ac12017102121ae06`); Android ARM64 `16618378680` (72,297,126 bytes; SHA-256 `e3f00f336df0ecb23039c3157a8e9d95757463f855741c4dd9abcd6b3a3a3917`); Opus benchmark `16619048016` (909 bytes; SHA-256 `7e62bb75bb276fa06a762930cf2b3919ffa0bc63ced0c79a14df6fcfa1c5d3bb`). These are test artifacts, not signed production assets.
- Separate audit of historical Production signing job `148887492679` confirmed the required Android/GPG signing secrets were empty on 2026-12-10. A new Production preflight-before-retag guard is being added; this source SHA does not include that guard and must not be used as final release-resume validation.


## 2026-12-12 — First formal v1.0.0 Release run (failed closed at Android verifier)

- Source SHA: `77f367cf029b742cbfbdc96bf612ebb4c36dea81`; annotated tag object `13de23e0fbeaa9808eac9db2abb5a920544b9fb0` peels to this source.
- Main CI `48981696456`: SUCCESS, 9/9. Resume run `48981696333`: SUCCESS; Production signing preflight job `150656056753` verified the Android keystore/alias/passwords and pinned GPG identity/passphrase.
- Formal Release run `48981722687`: plan, signing preflight, Windows local/global artifacts, Draft hosting, Windows MSI build and MSI install/launch/uninstall passed.
- Release Android job `150660202357`: Universal and ARM64 APKs built, signed with Android keystore and uploaded. Test Android APK job `150664923353` failed at the metadata/signature verification step before emulator install/launch. The app package metadata was correct: `com.apir.gemacast`, versionName `1.0.0`, versionCode `1000000`.
- Exact failure: workflow resolved `APKSIGNER` with `find /usr "$ANDROID_HOME" -name "apksigner" -type f`; the last sorted result was `/usr/share/bash-completion/completions/apksigner`, a non-executable completion stub. Executing it failed with permission denied, exit code 126. Emulator steps were skipped.
- Installer gate `150665449760` failed; GPG signing, `pubkey.asc`, updater generation and announce were skipped. Release ID `476258595` remains private Draft (`draft=true`, unpublished). No public release.
- Fix route in PR #17: resolve with `command -v` first, then fallback only to executable files in `${ANDROID_HOME}/build-tools`; static CI regression test rejects searching all of `/usr`. The same PR re-arms a bounded, guarded resume from the known failed unpublished source SHA. Do not count this release run as Android install/launch acceptance.


## 2026-12-12 — PR #17 exact-head validation and public v1.0.0 Release

### PR #17 exact source validation
- Tested PR source SHA `206d651cb6ef538520df947671dbf24950124b8b`; PR #17 was merged by protected Squash as main commit `4b6531fde33e76338eb3de66212a35e9bcf21728`.
- CI Validation run `48985223750`: SUCCESS, 9/9. Test Builds run `48985223754`: SUCCESS, 4/4.
- Release Signing Preflight Tests executed the Android tool-resolution regression: `PASS: release APK verifier resolves executable AAPT2/apksigner from PATH or Android SDK build-tools only.`
- Windows MSI install/launch/uninstall passed. Android Universal and ARM64 debug APKs built. API 31 and API 36 x86_64 emulator install/launch/uninstall both passed.
- Exact-source test artifacts: Windows x64 `16622000731` (SHA-256 `f77713a18177f6b57dbb192f4a1985f7ccf260e4ab9848586e2c810f5ca3795a`); MSI install-test `16621412495` (SHA-256 `674ae306c1dab0886711bf46164ed9207ff98160300cfa129f98c45724325937`, expires 2026-12-15); Android Universal `16621783778` (SHA-256 `31611963bf45180cab56ee99de8c71fc0cdaed210767c483edb87ef1904295c1`); Android ARM64 `16622271412` (SHA-256 `045aa99773dba6a2108f3bf785b678eb97f589d842b147e4e2d0f32548047108`); Opus benchmark `16622050389` (SHA-256 `131bc83ac8e001061e1311dd853ca8080b306173b5447e5e525a97299b9c9c53`). These temporary test artifacts are not signed production downloads.
- Main CI run `48987345531` on merge SHA `4b6531fde33e76338eb3de66212a35e9bcf21728`: SUCCESS, 10/10 jobs. Resume run `48987345534` on the same SHA: SUCCESS. The annotated tag `v1.0.0` peels to the same commit.

### Formal Release run
- Release run `48987366888`: SUCCESS, `head_sha=4b6531fde33e76338eb3de66212a35e9bcf21728`. Plan, Production signing preflight, Windows/Android builds, Draft hosting, MSI build/test, APK build/test, installer gate, GPG signing, updater generation and announce all succeeded. Rollback was skipped after successful publication.
- Windows MSI job `150678902939`: custom install folder, executable launch, uninstall, install-directory cleanup, Audio-Go TCP/UDP firewall-rule cleanup and preservation of a user-owned firewall rule all passed.
- Android APK job `150682658243`: Universal and ARM64 APK metadata and Android keystore signatures passed; package `com.apir.gemacast`, versionName `1.0.0`, versionCode `1000000`; APK Signature Scheme v2/v3 verified; no microphone permission checks passed. API 31 x86_64 emulator install/launch/uninstall passed. This is emulator evidence, not a physical handset test.
- GPG signing job `150683381138` logged `Signed 4 file(s)`; `pubkey.asc` exported and uploaded. Updater job `150683446650` succeeded. Announce job `150683517950` verified the release was public only after installer tests, GPG signing and updater generation.
- Release ID `476258595`: `draft=false`, `prerelease=false`, published 2026-12-12 15:17:16 UTC. Annotated tag object `819ace75b8920fc30aa8a97d1a9e53daa2b855c9` peels to `4b6531fde33e76338eb3de66212a35e9bcf21728`.
- Published assets (GitHub asset API SHA-256 digests):
  - Windows MSI `870550823`, 5,353,472 bytes, `b59ea6edbc680a83ddef4ba7010da8bdda59cc07e09ad42d6ac26c8a936962de`.
  - Windows ZIP `870547400`, 5,680,103 bytes, `bda9ca8f8b7115359916914fcaadeb1b16dcc42883355025972d99150843e247`; ZIP checksum sidecar `870547398`, `9919c05bf58bf8ded05a9568d6ded55ab19a7c9e0cbed74474ab4ba540764140`.
  - Android Universal APK `870591457`, 79,493,967 bytes, `08345f304a7dd22d61a2d27224d44c354253e961d80fc67b53f0ad368fe1ef71`.
  - Android ARM64 APK `870591456`, 23,738,746 bytes, `2a84421d24a1f96b53731e705aac7a09b206d2774a3ae047b29a6f03c1873759`.
  - MSI signature `870599598`, Universal APK signature `870599603`, ARM64 APK signature `870599597`, Windows ZIP signature `870599601`.
  - Public GPG key `870599602`, checksum manifest `870547403`, source archive `870547417` + sidecar `870547461`, dist manifest `870547406`, updater metadata `870600321`.
- Project GPG fingerprint: `2F524D87BE62002ECC64F3B191328E45634037AA`. The GPG signing job created four detached signatures, but code audit found the script did not explicitly select the pinned local user or run an immediate `gpg --verify` / `VALIDSIG` check. This is a verification-process gap, not evidence that any published signature is invalid; follow-up hardening is tracked in BLOCKERS.md. Do not modify the already published v1.0.0 assets.
- Physical Windows + Android acceptance remains NOT TESTED (0/15). No emulator or release job establishes audible physical playback, network recovery or calibrated ear-to-ear latency.


## 2026-12-13 — PR #18 pinned GPG asset-signing hardening

- Tested code SHA `f5d8365acc507c98c6f9d932629700bd528ffc71` (the PR branch's subsequent memory-only commit does not change code). CI Validation run `49059735252`: SUCCESS, all 9 jobs. Test Builds run `49059735141`: SUCCESS, all 4 jobs. Both run `head_sha` values equal the tested code SHA.
- Release Signing Preflight job `150908281407` ran `.github/scripts/test-sign-release-assets.sh` and logged:
  - `Verified pinned-key signature: audio-go.msi`
  - `Verified pinned-key signature: audio-go.zip`
  - `Verified pinned-key signature: audio-go.apk`
  - `PASS: modified release asset fails detached-signature verification`
  - `PASS: signing rejects an unavailable pinned fingerprint`
  - `All pinned GPG release-asset signing tests passed.`
- The test uses two disposable Ed25519 secret keys and configures the unrelated key as GPG's default, while the production script explicitly signs with `--local-user SIGNING_KEY_FINGERPRINT`; each signature is immediately verified and checked against the pinned signer/primary fingerprint.
- Windows Test Builds job `150908216530`: SUCCESS. MSI custom-folder install, executable presence/launch, LocalSubnet TCP/UDP firewall rules, port exclusions, uninstall, cleanup and preservation of user-owned firewall rules passed.
- Android APK build job `150908216796`: SUCCESS; Universal and ARM64 debug APKs uploaded. API31 emulator job `150913279934` and API36 emulator job `150913279910`: both SUCCESS; APK install, Activity/foreground-service lifecycle, Home/background, multicast-lock release and uninstall checks passed. A non-fatal emulator graphics message (`Failed to bind to texture: invalid color buffer`) appeared in the API31 log; the job completed successfully and the lifecycle test printed PASS.
- Exact-head artifacts:
  - Android Universal debug APK artifact `16654136809`, 269,723,691 bytes, SHA-256 `360b175215831ef9d27ac7255dc3f982c876edb9ef8799a4f8cdbbe6ca593039`, expires 2027-03-13.
  - Windows x64 test package artifact `16653995452`, 5,410,642 bytes, SHA-256 `858b5a6b0a3d377a6706d74b538101fb1ed614d831f6e9a6f2b16c8998408854`, expires 2027-03-13.
  - Windows MSI install-test artifact `16653691841`, 4,699,834 bytes, SHA-256 `04e11c75b3cb1a8aa4b703ecdb87e7a684ec16d674e63de4e626e837f22434f6`, expires 2026-12-16.
  - Android ARM64 debug APK artifact `16653244625`, 72,297,113 bytes, SHA-256 `2794d0efbe5155230b17600a395f452f268dbf86d9c80252e4739b995cb4355f`, expires 2027-03-13.
  - Opus frame benchmark artifact `16653222544`, 1,381 bytes, SHA-256 `0c66f816ab49c515d11a7c83eb96f552ccf03d2de6483ba9a0ed31abe19315bc`, expires 2027-03-13.
- This validates the signing script and regression tests with disposable credentials; it does not re-sign or change the published v1.0.0 assets. Physical acceptance remains 0/15.


## 2026-12-13 — PR #18 GPG hardening, protected merge and main validation

- Final PR #18 HEAD `2b1273fabf4cf5ec5652c056dcb3f52201157570`; base main `4b6531fde33e76338eb3de66212a35e9bcf21728`; 6 commits ahead / 0 behind at merge; no review threads.
- CI Validation run `49061805560`: SUCCESS, 9 jobs. Test Builds run `49061805564`: SUCCESS, 4 jobs. Both `head_sha` values exactly equal the final PR HEAD.
- Release Signing Preflight job `150915020992` on the final exact PR head logged the full disposable-key regression pass: pinned signatures verified for MSI/ZIP/APK; tampered content rejected; unavailable fingerprint rejected. The test configures a second unrelated secret key as GPG's default, so the production `--local-user` pin is exercised.
- Windows MSI install/launch/uninstall and firewall cleanup passed. Android Universal/ARM64 APK builds passed; API31 and API36 x86_64 emulator install/launch/uninstall checks passed.
- Exact-head artifacts:
  - Windows x64 test package `16654480766`, SHA-256 `4613714d74716a1d5fa455a6faedf497aaa42eb7aaa2c8e38318102260e12124`, expires 2027-03-13.
  - Windows MSI install-test `16653773463`, SHA-256 `05c9e96abd4dc6a4b0a4f61af2732b32b27db2d03da27e6f42e4245052517888`, expires 2026-12-16.
  - Android Universal debug APK `16654084038`, SHA-256 `d8f5f659bf27684dd3c2384e173e3bf7d501e79705b1f84eec739118252ce7cc`, expires 2027-03-13.
  - Android ARM64 debug APK `16654745767`, SHA-256 `d359bc80be78faf0b9af5b100a80ec23e0807ed11e090b14a633257bd7125aff`, expires 2027-03-13.
  - Opus benchmark `16654356281`, SHA-256 `fed4bc600cbd6a802324fb0c6644f80d227979bcb711cdaa1b5467c9590398d1`, expires 2027-03-13.
- PR #18 merged through protected Squash as main commit `d843feed6837fac6fc758d3f33bf5460c60b11d6`; main tree `7b94b5e36589c1e5f844fe0c1f91caa8910866ce`.
- Post-merge main CI run `49062660770`: SUCCESS, all 9 jobs, exact `head_sha` equals the merge commit. The release workflows did not run on this ordinary main push; v1.0.0 remains public and unchanged.
- The change hardens future release signing only. It did not mutate or re-sign published v1.0.0 assets. Physical acceptance remains 0/15.


## 2026-12-15 — Windows volume CI isolation diagnosis
- PR #23 SHA `8877790a818630c9f2ebf0423874ffe472f7712e`: CI Release Resume Safety passed, including cargo-dist 0.32 `dist host --steps=create`; Windows EXE build/install/migration/uninstall passed; Android universal/arm64 APKs built; Android API 31 and API 36 emulator install/launch/background-service/multicast-lock/uninstall checks passed.
- Test Builds run `49465286973`: SUCCESS on exact SHA `8877790a818630c9f2ebf0423874ffe472f7712e`. CI Validation run `49465286978`: all non-Windows jobs passed; Windows backend remained in `Windows Volume Reader Tests` after Cargo Test. Main push CI run `49464891003` showed the same hardware-probe step in progress.
- The two tests that query a real WASAPI default endpoint are now being made opt-in with bounded execution; hosted CI should not be treated as a physical audio endpoint. Exact post-fix SHA and CI results must be recorded separately.
## 2026-12-16 — PR #23 final exact-tree validation and main merge

- Final PR #23 source HEAD: `689672423dfdb17b33f1a509d080aa7f14a8e557`; tree: `d2d34b4b03d99cd87f6a09442c71a19377e68018`. Merged main SHA: `05f78692af0c735a64fab5acbae3d9a6ac7c3e7f`; its tree is identical to the tested PR head.
- PR-head CI Validation `49472340702`: SUCCESS, 9/9 jobs (Windows backend, Android backend, frontend, website, dependency audit, signing preflight, release resume safety, rollback safety and aggregate CI).
- PR-head Test Builds `49472340723`: SUCCESS, 4/4 jobs. Windows desktop build + NSIS EXE installer migration/install/launch/uninstall passed; Android Universal and ARM64 debug APKs built; API31 and API36 x86_64 emulator install/launch/uninstall passed.
- Exact-tree artifacts: Windows x64 `16846609449`, SHA-256 `f2593a21f0f7a91ba306ec5b494dc2b9d8f60e40aa6382e50fcac191ce3b04b1`; Windows EXE install-test `16847144022`, SHA-256 `5d9e139be6784d5252642dd696bfd3e4c85702ffaa87717babf41dd549f90f46` (expires 2026-12-18); Android ARM64 `16847633646`, SHA-256 `e87be9111d5be004c990f7246b85276f6ff128e7cf43308d646ba0917a70d648`; Android Universal `16847718475`, SHA-256 `a79e1b900c09f1d3989d8b54b3a5b706e7768bf7af31904cce98ea5c53732e8a`; Opus benchmark `16848046014`, SHA-256 `c68ebb437651e1e4b80b7514344ebce7edc4b0809a7b30fb8ff966b93950ad73`. All are test artifacts, not signed production assets.
- Post-merge main CI `49473861560`: SUCCESS, 10/10 jobs, exact head SHA `05f78692af0c735a64fab5acbae3d9a6ac7c3e7f`.
- Hosted Windows CI no longer runs the two real default-endpoint WASAPI probes. They are marked ignored, bounded to 5s/15s and exposed through `.github/scripts/test-windows-volume-hardware.ps1`; ordinary deterministic gain/mute tests remain in CI. This isolates CI from hardware, not a physical test result.
- Current release state: `version.txt=1.1.0`; annotated `v1.1.0` tag object `eaf703dbc74745afa36d0913a66c208884271836` still peels to known failed unpublished SHA `785703d5104671f845b8efb08329648963973a53`; Releases lookup for v1.1.0 returns 404 and release list contains only public v1.0.0. Guarded retarget dispatch must use `retarget_unpublished=true` and `expected_tag_object_sha=eaf703dbc74745afa36d0913a66c208884271836` from main. No v1.1.0 release assets are claimed.
- Physical Windows + Android acceptance remains NOT TESTED (0/15). Emulator and installer tests do not prove real audio, network recovery, OEM background behavior or calibrated ear-to-ear latency.



## 2026-12-17 — v1.1.0 final Release on exact main SHA

- Main/source SHA: `1961c241503e107f8e0ded42d412deac2d3fbca7`.
- CI Validation run `49718914454`: SUCCESS on exact SHA. Guarded tag workflow `49718914449`: SUCCESS; log confirms the old authorized tag object/peeled commit were checked and the tag was retargeted with `git push --force-with-lease` to the exact main SHA.
- Formal Release run `49718938846`: SUCCESS, `head_sha` equals `1961c241503e107f8e0ded42d412deac2d3fbca7`. All jobs passed: cargo-dist plan, Production signing preflight, Windows local/global builds, private Draft hosting, Android signed APK build, Windows EXE build, Windows installer test, Android signature/metadata/emulator test, GPG asset signing, updater generation and announce. Rollback was skipped after success.
- Windows installer test log: `PASS: Audio-Go stayed running for the 5-second startup smoke test`; TCP/UDP firewall rules were enabled, inbound, allow-only, bound to Audio-Go.exe and scoped to LocalSubnet; NSIS install, v1.0.0 MSI migration, startup migration, app-data preservation, launch and complete uninstall all passed.
- Previous Release run `49711846421` failed at the Windows startup smoke test after detecting the `Audio-Go 错误` dialog; its log only exposed the dialog title. PR #27 added UI Automation and Win32 fallback extraction plus crash.log capture. The same PR corrected Windows icon-generation step guards from exact `windows-latest` equality to `startsWith(matrix.runner, 'windows-')`; PR Test Builds run `49715698424` passed the full NSIS migration/startup/firewall/uninstall test. The final Release run on main then passed.
- Android APK: Universal and ARM64 signed packages built. Metadata/version, Android v2/v3 signatures and no-microphone-permission checks passed; API emulator installed, launched, confirmed process/Activity and uninstalled. Emulator evidence only; no physical handset audio test.
- GPG log: pinned project fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`; pinned-key signatures verified for `Audio-Go-Setup.exe` and `Audio-Go-Android.apk`; `pubkey.asc` exported.
- Updater SHA-256: Windows EXE `fb27af8bff7999dbf09e5b2eba60b6b482a4fb8ca0eb9a941ae057aab75f93b7`; Android APK `119d4db77fd828860bc203c599a20fa950f13010454f5bc297f316ae19709b25`.
- Announce job removed non-primary cargo-dist/source assets and verified exactly six primary assets remain: Windows installer + signature, Android APK + signature, public key and updater metadata. Public URL: https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.1.0.
- Temporary Actions artifacts (not the public release downloads): Windows local build `16963876237`; Windows installer `16963497380`; Android `16963494353`. Run archive SHA-256 digests: `a1e1300b01ddf0386751d957f834c8ea7f3959a441f3d6bd6b22cb0c0877cca6`, `7aa03e5bbd1a81008ff68189e7655d54026a8916651063d1fc4a1ab60dc06dd3`, `7ed7d3eb4b4852fdd4449aa418ede216cba13d0ca89e014ff65e4cf594f4166c` respectively.
- Physical Windows + Android acceptance remains NOT TESTED (0/15). Do not transfer emulator or CI success to physical playback.
