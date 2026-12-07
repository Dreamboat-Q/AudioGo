## 2026-12-06 — live Release and PR #7 validation

### Main
- Main SHA: `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- CI Validation `47600305096`: SUCCESS on exact main SHA; all job groups passed.

### First Release attempt — run 47600323899
- plan SUCCESS; Windows x64 cargo-dist artifact SUCCESS (`15966608941`); global artifacts SUCCESS (`15967172911`); host SUCCESS; MSI build SUCCESS (artifact `15966803591`).
- Android APK build FAILURE: AAPT2 rejected damaged xxxhdpi PNG icons.
- MSI install test FAILURE: firewall rule check did not match the installed TCP/UDP rules.
- Installer gate FAILURE; Android APK test SKIPPED; GPG signing SKIPPED; updater generation SKIPPED; announce FAILURE.
- Rollback FAILURE: Release deleted, tag deleted, but old rollback script attempted 1.0.0→0.0.0 and pushed `rollback-1.0.0`; PR creation denied by GitHub Actions policy. Main remains unchanged.
- Additional artifacts: plan manifest `15967295374`; global `15967172911`; dist manifest `15966973052`; cargo-dist cache `15966756462`; Windows local archive `15966608941`; MSI `15966803591`.
- Tag workflow run `47600305078` created annotated `v1.0.0` against main SHA `a587fc2d4a31eeb7cca1f22783350061785d1bde`; rollback later deleted it. Current tag list is empty; `v1.0.0` Release lookup returns 404. Main version files and Cargo.lock workspace packages all read 1.0.0.

### PR #7 prior head — `b18e23f05a9b6db505f0969b2787d7e982910bc0`
- CI Validation `47631105583`: SUCCESS.
- Test Builds `47631105588`: Windows MSI build/install/launch/uninstall PASS; firewall TCP/UDP LocalSubnet checks PASS; user-owned firewall rule preserved; install cleanup PASS.
- Android Universal + ARM64 debug APK builds PASS; icon generation from `assets/logo.svg` was observed in logs.
- Emulator boot PASS and artifact download PASS, but APK lookup failed before install because `find android-apk` used a relative path. This is not an APK build failure or emulator boot failure.
- Artifacts: Windows MSI install test `15980066822`; Windows app `15979453417`; Android ARM64 `15980595887`; Android Universal `15980407307`; Opus benchmark `15978944946`.

### PR #7 follow-up commits and latest exact-SHA runs
- `4d934db3329c84044a7ee86132e42f71d1a2bcf0`: changed emulator APK lookup to absolute `GITHUB_WORKSPACE`.
- `6c64440a36ff232a85fafe35eb443b458f487bb8`: POSIX-safe single-shell lookup/export/test invocation; changed blob `640652b41831e0b695ae5dfb666cefd01319ecf0`.
- `8244933231a887f4e6c3b3623c6c4a49cb5d7504`: formal Release workflow now invokes emulator test script via absolute workspace path; changed blob `022f93cd290e134c4296f0d45299eedc80f3b346`.
- CI Validation `47656718234`: running.
- Test Builds `47656718186`: running.
- Earlier intermediate runs `47652311810` / `47652312046` and `47652596584` / `47652596627` were superseded by later commits and must not be treated as final evidence.

### Physical acceptance
No physical Windows/Android playback or Xiaomi 13 Ultra / HyperOS 3 test has been performed. Debug APK builds and emulator installation are not physical audio acceptance.
# Test and build evidence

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


### PR #7 rollback follow-up — local mocked validation
- Commit `e10219e78484cc7635295502e906f4af97776f44` replaces version rollback/branch/PR creation with Draft Release + tag cleanup only. Version files remain unchanged for same-version retry.
- Commit `efae21ab41761ad1ea69e19635cef53656d8ea4c` distinguishes `git ls-remote` no-match (exit 2) from network/other errors; only no-match is treated as absent tag.
- `bash -n` passed. Five mocked cases passed: (1) no Release/no tag; (2) Draft Release + tag deletes both; (3) public Release refuses cleanup; (4) Release API error refuses cleanup; (5) remote tag lookup network error refuses to claim success.
- Latest exact-head CI `47653580999` and Test Builds `47653581039` are running. Mock tests are not a substitute for a live Actions rollback.


### WiX ICE57 follow-up
- On PR #7 head `efae21a`, Windows MSI install/launch/uninstall passed in Test Builds `47653581039` and artifact `15989048694` was uploaded.
- The MSI log also contained a non-blocking WiX ICE57 warning: HKCU and HKLM resources were authored in one component.
- Commit `c285d6e6a491b20b27118f1580f690346bc1219d` splits these into `CleanupRegistryUser` (HKCU keypath/removals) and `CleanupRegistryMachine` (HKLM keypath/removals). Current CI `47654210068` and Test Builds `47654210058` are running; verify the warning is gone and MSI tests still pass.


### Latest exact-head cloud validation — PR #7 head `c285d6e`
- CI Validation `47654210068`: SUCCESS; all jobs passed.
- Test Builds `47654210058` Windows job `146096892052`: SUCCESS. WiX MSI build reported 0 warnings; install/launch/uninstall PASS; firewall LocalSubnet rules and user-owned rule preservation PASS; uninstall cleanup PASS. Artifacts: MSI test `15990081492`, Windows app `15989268749`, Opus benchmark `15989114229`.
- Android build job `146096892438`: SUCCESS; Universal debug APK `15989333740` and ARM64 debug APK `15989982175` uploaded.
- Android x86_64 emulator job `146100180581`: checkout and Universal APK download SUCCESS; combined emulator install/launch/uninstall step still IN_PROGRESS at this entry.
- The emulator step combines emulator boot and APK install/launch checks; do not claim boot or install success until the job logs conclude.


### PR #6 selective port into PR #7 — #26 and microphone deferral
- Commits `828ee5b78048a9edd04966e66104276c406bb6cc` and `ce106acbf132dabbf2bb30cad32663340789a03f` port service-owned `GemaCast::StreamingMulticastLock` held across PLAYING/PAUSED and screen-off, released on STOPPED/onDestroy.
- Debug-only `BuildConfig.DEBUG` intent hook drives service state transitions in emulator tests; signed Release APK uses separate install/launch/uninstall smoke script and does not rely on the debug hook.
- Emulator script checks foreground service and multicast lock while screen-on playing, screen-on paused, screen-off paused, then confirms FGS/lock release and uninstalls APK. It does not prove real audio streaming or Xiaomi physical-device behavior.
- Removed dormant microphone prototypes: `MicrophoneDsp.kt`, its test, `reverse_mic_output.rs`, and `reverse_mic_server.rs`; no mic permission or capture UI was added.
- Removed stale USB/ADB wording from adaptive codec policy documentation. Added `gradle/actions/setup-gradle@v4` to Test Builds and Release builds.
- Latest exact-head CI `47656274296` and Test Builds `47656274323` are running. Previous simple emulator run was superseded and cancelled; do not count it as a pass.


### Android emulator boot failure root cause and fix
- PR #6 Test Builds `47608748756` failed before APK install: the emulator runner command included `-accel off` while the environment also set `ANDROID_I_WANT_MY_TCG=yes`. Logs explicitly reported “Software CPU emulation (-accel off) is not supported”; ADB never saw `emulator-5554`, then the action timed out.
- PR #7 commit `480d02cd2b398f19d3accb49905eda08c39d6295` removes `disable-linux-hw-accel: true` from both Test Builds and Release emulator steps while keeping the TCG opt-in. New exact-head CI `47656718234` and Test Builds `47656718186` are running.
- The service lifecycle test itself remains unvalidated until the new emulator job succeeds; do not count PR #6's failed emulator run or superseded PR #7 emulator runs as PASS.

## 2026-12-07 — exact-head validation b9c19af5

- PR #7 head: b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4.
- CI Validation run 47745741131: all 6 jobs SUCCESS (Android backend, Windows backend, frontend, website, dependency audit, aggregate CI).
- Frontend: 338 tests passed, including DHCP address refresh, stale-IP recovery, manual connection identity persistence and intentional reconnect suspension.
- Windows Cargo workspace: 476 passed, 0 failed. Includes mDNS dynamic-address and IPv4 selection tests.
- Windows Volume Reader: 20 passed; volume watcher: 8 passed.
- Android Clippy and JVM unit tests: SUCCESS.
- Test Builds run 47745741134: Windows desktop test build SUCCESS. MSI compile 0 warnings; custom path install, app launch, TCP/UDP LocalSubnet firewall, port exclusions, uninstall cleanup and preservation of user-owned firewall rule all PASS.
- Artifacts: Windows MSI install test 16028381236; Windows x64 test 16028275974; Opus frame benchmark 16027373521.
- Android Universal/ARM64 APK build was still running at checkpoint; no APK artifact or emulator result yet.
- Previous Android emulator run 47734124051 passed on older SHA de4ec4721b925902a67bb326e539caf3e78ffef5; do not attribute it to b9c.
- Test Builds run 47744260829 was cancelled when a newer SHA superseded it; cancellation is not a failure.
- No public Release/tag and no physical-device acceptance.