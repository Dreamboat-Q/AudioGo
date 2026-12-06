# Latest Audio-Go handoff

Updated: 2026-12-06  
Repository: `Dreamboat-Q/AudioGo`  
Current main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`  
Memory branch: `work/audio-go-integration`

## Live PR and workflow state

| Item | Current state |
|---|---|
| PR #2 | Merged; merge commit `af4bc60ba5b61268535b22d4f58df3b22ff1e2bf` |
| PR #5 | Merged; merge commit / main `a587fc2d4a31eeb7cca1f22783350061785d1bde` |
| PR #4 | Open Draft; do not merge wholesale (contains USB/ADB adaptation outside product scope) |
| PR #6 | Open; alternate remediation branch `fix/cloud-audit-release`, head `a09f3be4786017aedadf356938563e0871f19dd0` |
| PR #7 | Open; current remediation candidate `work/v1.0.0-release-remediation`, head `480d02cd2b398f19d3accb49905eda08c39d6295` |
| Main CI | `47600305096`: SUCCESS on exact main SHA |
| Failed first Release | `47600323899`: FAILURE; details below |
| PR #7 latest CI | `47656718234`: running |
| PR #7 latest Test Builds | `47656718186`: running |

PR #7's current head includes two focused follow-up commits:
- `4d934db3329c84044a7ee86132e42f71d1a2bcf0`: emulator APK lookup uses absolute workspace path.
- `6c64440a36ff232a85fafe35eb443b458f487bb8`: makes the Test Builds emulator script POSIX-shell-safe and keeps path lookup, export and test invocation in one shell command.
- `8244933231a887f4e6c3b3623c6c4a49cb5d7504`: changes the formal Release emulator action to invoke the same test script by absolute `$GITHUB_WORKSPACE` path.
- `e10219e78484cc7635295502e906f4af97776f44`: replaces the rollback flow with Draft Release/tag cleanup only; preserves version files and creates no branch/PR.
- `efae21ab41761ad1ea69e19635cef53656d8ea4c`: makes remote-tag lookup fail closed on network/API errors rather than falsely reporting a missing tag.
- `c285d6e6a491b20b27118f1580f690346bc1219d`: splits HKCU and HKLM registry resources into separate WiX components to eliminate ICE57.

The prior PR #7 head `b18e23f05a9b6db505f0969b2787d7e982910bc0` had CI `47631105583` SUCCESS. Test Builds `47631105588` passed Windows MSI install/launch/uninstall and built Android Universal + ARM64 APKs, but emulator job failed because `find android-apk` used a relative path from the emulator action's execution context. The emulator itself booted and artifact download succeeded. That failure is not an APK build or emulator boot failure.

The successful tag workflow run `47600305078` created annotated `v1.0.0` from the main push SHA `a587fc2d4a31eeb7cca1f22783350061785d1bde` and explicitly dispatched Release. The later rollback deleted that tag.

## Release run 47600323899 — exact job outcomes

| Job | Result | Evidence |
|---|---|---|
| plan | SUCCESS | cargo-dist release plan created |
| build-local-artifacts (Windows x64) | SUCCESS | artifact `15966608941` |
| build-global-artifacts | SUCCESS | artifact `15967172911` |
| host | SUCCESS | temporary GitHub Release/assets staged |
| Build Android APK | FAILURE | AAPT2 rejected damaged xxxhdpi PNG icon inputs |
| Build Windows MSI Installer | SUCCESS | MSI artifact `15966803591` |
| Test MSI Installer | FAILURE | firewall-rule check did not match installed TCP/UDP rules |
| Windows and Android Installer Tests Passed | FAILURE | MSI failed; Android test skipped |
| Test Android APK | SKIPPED | gated on Android build |
| Sign Release Assets (GPG) | SKIPPED | installer gate failed; GPG secret/fingerprint was not tested |
| Generate updater.json | SKIPPED | signing prerequisite not met |
| announce | FAILURE | final publish gate not met |
| Rollback Failed Release | FAILURE | cleanup succeeded, but old script tried to revert first-release baseline to 0.0.0, pushed `rollback-1.0.0`, then PR creation was denied |

Rollback log confirms: GitHub Release deleted; remote `v1.0.0` tag deleted; attempted rollback commit `04c0afc9200c86153ac1f3010463f7da1e89da53` exists only on branch `rollback-1.0.0`; PR creation failed because GitHub Actions is not permitted to create/approve PRs. Main was not changed.

Current public state was independently rechecked: GitHub tag list is empty; `/releases/tags/v1.0.0` returns 404. Main `Cargo.toml`, `version.txt`, mobile package version, Tauri config, release-please manifest and Cargo.lock workspace packages all remain 1.0.0.

## PR #7 remediation review

PR #7 is preferred over merging PR #6 wholesale. Its 12 changed files cover:
- Draft-only Release staging, installer gates, GPG fingerprint enforcement, required signatures, strict updater manifest and rollback safeguards.
- Canonical SVG icon generation via `bun run icons:generate`; Android build logs confirmed `tauri icon ../assets/logo.svg` ran before both APK builds, and both APK variants built.
- WiX TCP/UDP rules scoped to LocalSubnet and tied to the installed executable; uninstall deletes only Audio-Go-owned rules.
- Windows MSI test verifies custom install path, normal install, firewall rules, app launch, uninstall cleanup and preservation of a separately user-created firewall rule.
- SessionKeepalive silence coverage for CPAL signed/unsigned integer and float formats.
- WASAPI decoding support for float64, unsigned PCM8 and signed PCM64 with regression tests.

PR #6 is a divergent alternative and also removes dormant microphone prototype files / adds a broader Android service test. Do not merge it in addition to #7 without a specific missing requirement; microphone implementation remains out of scope.

The rollback script passed `bash -n` plus five local mocked cases: no Release/no tag, Draft+tag cleanup, public Release refusal, API-error refusal and remote-tag lookup network-error refusal. These are local mocked tests, not a live GitHub rollback run.

On prior head `efae21a`, Test Builds `47653581039` completed the Windows desktop job successfully: MSI install/launch/uninstall passed and artifact `15989048694` was uploaded. Its WiX log showed a non-blocking ICE57 warning because HKCU and HKLM resources shared one component. Android build was still running when the branch advanced. The current `c285d6e` commit splits those registry resources; latest CI is green; Test Builds Windows and Android APK build jobs are green; emulator job is running.

Latest exact-head evidence on `c285d6e`: CI `47654210068` SUCCESS. Test Builds `47654210058`: Windows MSI build/install/launch/uninstall PASS with 0 WiX warnings; Android Universal and ARM64 debug APK builds PASS; Android x86_64 emulator job `146100180581` has downloaded the Universal APK and is executing the combined emulator test step. Artifacts: MSI `15990081492`, Windows app `15989268749`, Opus benchmark `15989114229`, Universal APK `15989333740`, ARM64 APK `15989982175`.

PR #6 was reviewed selectively, not merged wholesale. Commits `828ee5b` and `ce106ac` port service-owned multicast-lock lifecycle, a debug-only foreground-service test hook, a stronger emulator test for PLAYING/PAUSED/screen-off/STOPPED lock release, a separate signed-release install smoke script, Gradle dependency caching, and removal of dormant microphone prototype files. The adaptive codec comment no longer suggests USB/ADB transport.

Previous head `c285d6e` had green CI, Windows MSI install PASS with 0 WiX warnings, and Universal/ARM64 APK builds PASS; its simple emulator step was superseded/cancelled when the stronger service lifecycle test was ported. Do not count that old emulator run as PASS.

PR #6 Test Builds run `47608748756` failed in emulator boot, not APK compilation or service code: the action invoked `emulator ... -accel off` because `disable-linux-hw-accel: true` conflicted with `ANDROID_I_WANT_MY_TCG=yes`; ADB repeatedly reported `emulator-5554` not found, ending in `Timeout waiting for emulator to boot`. Commit `480d02c` removes the conflicting `disable-linux-hw-accel: true` input from both Test Builds and Release workflows while retaining the TCG opt-in. New exact-head CI `47656718234` and Test Builds `47656718186` are running.

## First-release scope and acceptance

**15 tasks only:** #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are future iteration and excluded.

Cloud evidence currently available:
- Windows MSI install/launch/uninstall: PASS on PR #7 prior head `b18e23f`; exact latest head `6c64440` rerun is pending.
- Android Universal/ARM64 debug APK build: PASS on prior head `b18e23f`; latest head rerun pending.
- Android x86_64 emulator install/launch/uninstall: NOT YET PASSED; prior failure was only path lookup. Latest rerun pending.
- Production signed Release APK, GPG signatures, updater and public Release: NOT TESTED because release installer gate failed before signing.
- Physical Windows + Android Wi-Fi audio: NOT TESTED.
- Xiaomi 13 Ultra / HyperOS 3: NOT TESTED.

## Immediate next actions

1. Wait for exact PR #7 CI `47654210068` and Test Builds `47654210058`; inspect every job, especially the emulator job and the new APK lookup.
2. If a real failure occurs, inspect its log and fix once in the PR branch; do not repeat old PNG/firewall investigations that already have passing regression evidence.
3. Merge PR #7 only after exact-head CI and all Test Builds jobs pass. Keep PR #6 separate/obsolete unless review proves a required missing change.
4. Recreate annotated tag `v1.0.0` against the merged main commit through `.github/workflows/publish-release-tag.yml` (manual workflow_dispatch is required because the prior rollback deleted the tag and no version file changed).
5. Dispatch `release.yml`; inspect every job. Do not publish unsigned assets or bypass Windows/Android install gates.
6. After successful public Release, run the single coordinated physical acceptance in `docs/FIRST_RELEASE_ACCEPTANCE.md`.

## Hard constraints

Windows + Android only; wireless Wi-Fi/LAN only; no USB/ADB/wired path; no custom status/mute flash/toast/tray indicator; production Opus frame remains 10 ms; latency is an estimate, not acoustic ear-to-ear calibration; API 37+ same-config AAudio route callback remains a known parked limit; `START_NOT_STICKY` does not promise process-death restart.
