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
