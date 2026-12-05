# Latest Audio-Go handoff

Updated: 2026-12-06  
Repo: `Dreamboat-Q/AudioGo`  
Branch: `work/audio-go-integration` · PR #2 (open Draft; base `main`)  
Current application-code SHA: `cd8da28debc7aacc36d8d2a61bd81fdcd435e205`  
PR head must be queried live; docs-only commits advance it.

## Recovery map

- `PROJECT_MEMORY/START_HERE.md` is on this work branch, not `main`.
- Read this file after START_HERE, then CURRENT_STATUS, REQUIREMENTS, TASK_TRACKER, DECISIONS, CHANGELOG, TEST_RESULTS, BLOCKERS and the end of SESSION_LOG.
- Local working-tree dirty state cannot be determined through the GitHub connector.

## First-release scope

**15 tasks:** #1–#7, #18–#20, #22–#26.  
Microphone #8–#17 and #21 are future backlog only; never count them in first-release progress.

## Most recent true source work

- `99e38adc`: removed the live PhoneMicrophone UI, stubbed Tauri mic commands, disabled Windows reverse-mic listener startup/module export, removed Android recording and microphone FGS permissions/type.
- `62296432`: corrected Rustfmt differences found by the first CI attempt.
- `ad5b2e6`: corrected Windows package README so it no longer describes the deferred microphone/VB-Audio workflow.
- `cd8da28`: improved Android Wi-Fi lock policy. API 29–33 acquire LOW_LATENCY + HIGH_PERF (foreground/screen-on vs background/screen-off); API 34+ uses LOW_LATENCY only because HIGH_PERF is aliased to LOW_LATENCY.

The underlying microphone prototype remains dormant for a later iteration. First-release UI/commands/manifest permissions/Windows TCP server path are disabled.

## Exact-SHA validation

- Latest CI Validation: `47545107928` — pending at this handoff.
- Latest Test Builds: `47545102147` — in progress at this handoff.
- No Windows / Android artifact IDs have been issued for `cd8da28` yet.
- Last fully green baseline is older application SHA `b66ba1873ecfcb77caf65f92445a4b7776e24977`: CI `47532080793`, Test Builds `47532076638`, artifacts Windows `15937753166`, Android `15938147137`, Opus benchmark `15937907856`. Do not distribute those as latest-source builds.
- Rustfmt-only failure on `99e38adc` is closed by `62296432`; wait for current exact-SHA result before asserting CI pass.
- No physical acceptance has been performed. CI/build does not prove installation, audible playback or screen-off reliability.

## Device target: Xiaomi 13 Ultra / HyperOS 3

- Xiaomi documents Snapdragon 8 Gen 2 / 64-bit CPU; ARM64 APK architecture is suitable.
- Project Android Gradle target: minSdk 26, targetSdk 36; test APK is ARM64 debug. This is architecture/API compatibility evidence, not actual device acceptance.
- LOW_LATENCY Wi-Fi lock is not an Android screen-off guarantee. On Android 14+ legacy HIGH_PERF is mapped to LOW_LATENCY; OEM power/battery policy remains to be tested.
- If screen-off playback or reconnects are interrupted, inspect the Xiaomi app battery policy and consider `Settings > Battery > Audio-Go > No restrictions` (labels may differ by HyperOS version/region). Do not require this adjustment in advance unless field behaviour shows it is needed.
- Android's standard mediaPlayback foreground-service notification is a platform playback control; no additional app-authored status/mute indicator has been added.
- Test screen-on and screen-off separately, record HyperOS build/Android API, AP band, RTT/jitter and any audible gap.

## UI / product constraints

- Existing UI: latency path estimate, recent latency sparkline/history, expandable breakdown. It is a partial path estimate, not calibrated ear-to-ear latency.
- Do not add mute blinking, playback-state lights, badges, tray status markers or custom state notifications.
- Microphone level meters stay out of first release.
- Windows + Android only; Wi-Fi/LAN wireless only; no USB/ADB/wired fallback.
- PR #4 contains out-of-scope USB/ADB adaptation; do not merge wholesale.
- No public stable release is published from this repo. Test Builds artifacts are development packages (Windows portable EXE folder + Android arm64 debug APK), not a signed stable installer/release.

## Next actions

1. Poll run `47545107928` and `47545102147` for exact SHA `cd8da28`.
2. If CI/build fails, inspect job logs and make no more than three distinct attempts per problem.
3. Download only final successful artifacts for this exact SHA; inspect hashes/package contents before sharing.
4. Reconcile TEST_RESULTS, CURRENT_STATUS, BLOCKERS and this handoff with exact CI/build IDs and artifacts.
5. Keep PR #2 Draft; after all non-microphone code/automation passes, run the single combined Windows + Android physical acceptance, including Xiaomi 13 Ultra / HyperOS 3. Record PASS / FAIL / NOT TESTED per task group.

Never infer device acceptance from source review, CI success or artifact availability.
