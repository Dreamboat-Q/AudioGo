# Latest Audio-Go handoff

Updated: 2026-12-06  
Repo: `Dreamboat-Q/AudioGo`  
Branch: `work/audio-go-integration` · PR #2 (open Draft, base `main`)  
PR head: `1c8c0c0892d14bff2794907661365d14d379d157`  
Latest application-code SHA: `cd8da28debc7aacc36d8d2a61bd81fdcd435e205` (PR head contains docs-only changes after this source SHA)

## Recovery

- `PROJECT_MEMORY/START_HERE.md` is on `work/audio-go-integration`, not `main`.
- On next recovery, read START_HERE first, then this file, CURRENT_STATUS, REQUIREMENTS, TASK_TRACKER, DECISIONS, CHANGELOG, TEST_RESULTS, BLOCKERS and recent SESSION_LOG.
- Always re-query PR head / workflow runs; docs-only commits can advance head.
- Local workstation uncommitted state is not visible through GitHub tools; do not claim clean.

## First-release scope

**15 tasks:** #1–#7, #18–#20, #22–#26. Mic #8–#17 and #21 deferred and excluded from progress and acceptance. No USB/ADB/wired fallback. Windows + Android only.

## What was actually fixed in this session

- `99e38adc`: removed PhoneMicrophone from AppShell; stubbed mic Tauri commands as deferred; disabled Windows reverse-mic listener startup/module; removed Android recording and microphone FGS permissions/type.
- `62296432`: fixed Rustfmt differences identified by the initial CI attempt.
- `ad5b2e6`: corrected Windows test package README (PC→Android playback only; mic deferred).
- `cd8da28`: Android Wi-Fi lock strategy: API 29–33 acquires LOW_LATENCY + HIGH_PERF; API 34+ LOW_LATENCY only because HIGH_PERF aliases to it.
- UI remains latency estimate, recent-history sparkline and expandable breakdown. No custom mute/playback state light, flashing indicator or status notification added.

The mic prototype source is dormant, not exposed or activated in this first-release build.

## Exact-SHA validation and artifacts

- CI Validation run `47545465366`: **SUCCESS**, exact PR head `1c8c0c0`.
- Test Builds run `47545459429`: **SUCCESS**, exact same PR head.
- Windows x64 artifact `15943247497` — ZIP 5,405,260 bytes; contains EXE + README.
- Android arm64 artifact `15943815112` — ZIP 72,134,452 bytes; APK inside 305,745,443 bytes (~292 MiB).
- Opus benchmark artifact `15943477033` — 910 bytes.
- APK package ID `com.apir.gemacast`, version 0.6.0 / code 6000, ABI arm64-v8a, minSdk 26, targetSdk/compileSdk 36. Compiled manifest inspected: no RECORD_AUDIO / FOREGROUND_SERVICE_MICROPHONE; playback FGS mediaPlayback only.
- APK's Rust native .so is ~278 MiB due debug symbols intentionally retained; do not treat as production package size or final latency benchmark.
- No public Release. Windows package is portable x64 EXE, not MSI. APK is debug/test, not a signed release. Release APK signing requires a project keystore; none was provided.
- No physical Windows/Android/Xiaomi 13 Ultra acceptance has been performed.

## Xiaomi 13 Ultra / HyperOS 3

- Snapdragon 8 Gen 2 64-bit CPU matches arm64-v8a. This confirms ABI fit only, not handset acceptance.
- Test screen-on and screen-off separately, record exact HyperOS build/API level, AP band, reconnect delay and audible gap.
- LOW_LATENCY Wi-Fi lock is not a screen-off guarantee. API 29–33 additionally request HIGH_PERF; Android 14+ maps HIGH_PERF to LOW_LATENCY.
- If screen-off playback/network interruptions occur, inspect Audio-Go battery policy and consider "No restrictions" only when test behaviour requires it; HyperOS menu labels can vary.
- Standard Android mediaPlayback foreground notification is an OS media control while playing, not a custom app status prompt.

## Open specification gap

The persisted first-release scope only identifies latency visualization (main estimate, sparkline/history, expandable component breakdown). No audio-reactive spectrum/equalizer/"sound-flashing" behaviour is specified or present in this validated build. Do not add a mute/playback status flash as a substitute: that is expressly prohibited. If audio-reactive visualization is intended, define it as a separate product requirement after this playback validation.

## Next actions

1. Coordinate one physical Windows + Android acceptance pass using `docs/FIRST_RELEASE_ACCEPTANCE.md`; include Xiaomi 13 Ultra / HyperOS 3.
2. Record PASS / FAIL / NOT TESTED per task group, source SHA, app/OS build and test observations.
3. To create a production APK, configure signing keystore, run optimized release build, inspect APK size/permissions/manifest and test on device.
4. Keep PR #2 Draft until all 15 groups pass physical acceptance. Do not publish stable release before that.

Never infer device acceptance from source review, CI success or artifact existence.
