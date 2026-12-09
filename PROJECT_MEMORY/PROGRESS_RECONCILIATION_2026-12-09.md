# Audio-Go — progress reconciliation (2026-12-09)

## Baseline recovered from the previous progress checkpoint

- Previous PR #7 head: `9c92b62b2732dbc7a760e04d557da40f3cf81033`.
- Protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- Exact-head CI run `48221708520`: **SUCCESS, 7/7 jobs**.
- Exact-head Test Builds run `48221708438`: **FAILURE, 2/3 jobs**. Windows desktop build and Android APK build passed; Android x86_64 emulator acceptance failed because the Audio-Go task remained in Android Recents after the scripted swipe.
- PR #7 was open; PR #4 was an unrelated open draft. No merge, release tag or public Release.
- The previous report did not record an overall percentage, task totals by status, agreed task weights or ETA. The task tracker explicitly says not to invent a weighted overall percentage. The defensible denominator is 15 first-release tasks: source implementation was already recorded for all 15, while physical acceptance was 0/15.

## Actual changes after the baseline

There are **19 commits across 11 files** from the previous head to current PR head. The commits are iterations of a small number of engineering/QA changes, not 19 completed product features.

- Android Recents automation and diagnostics: revised gestures; added service lifecycle logging; made `stopWithTask=false` explicit; added process/memory/exit diagnostics; increased emulator RAM to 4 GB and heap to 1 GB.
- Android lifecycle code: added a native playback-service state query and Tauri `ExitRequested` handling intended to keep the process alive while playback service is active. The exact ExitRequested path is not proven by the emulator test.
- Android build resilience: added Google's Maven Central mirror as a fallback in Gradle plugin/build repositories.
- Test harness: a Back-key approach did not close the Activity; a Home/background test passed; a later display-aware Recents swipe still failed to remove the task. After three different automated gesture approaches, the Recents gesture test was removed from CI rather than repeatedly guessing coordinates. The CI test now deterministically validates Home/background lifecycle; physical Recents dismissal remains an explicit handset acceptance step.
- Acceptance documentation now explicitly states that the emulator Home test does **not** satisfy the Recents-swipe requirement.

No new first-release product task was completed end-to-end today. The real increment is a successful, repeatable emulator Home/background lifecycle gate and more precise separation between automated evidence and physical acceptance.

## Exact-head verification

Current PR head: `f571ad471a201e186b383f6bb813f96282b86766`.

- CI Validation `48262226217`: **SUCCESS, 7/7 jobs**.
- Test Builds `48262226101`: **SUCCESS, 3/3 jobs**.
- Windows MSI: install, launch, uninstall, custom install path cleanup, TCP/UDP LocalSubnet firewall rules, port exclusions, and preservation of a user-owned firewall rule passed.
- Windows x64 test package and MSI install-test package built successfully.
- Android Universal and ARM64 debug APKs built successfully.
- API 31 x86_64 emulator: Universal APK installed and launched; foreground playback service and multicast lock were active; Home moved Activity to background; app process and service survived; UI reopened; paused and screen-off-paused service remained alive; stop released the service and lock; APK uninstalled.
- This emulator test does **not** swipe the app from Recents and does not establish real audio streaming or real-device acceptance.

Artifacts on this exact SHA:
- Windows x64 test: `16264725305`
- Windows MSI install-test: `16264427170`
- Android Universal debug APK: `16264560471`
- Android ARM64 debug APK: `16262924051`
- Opus frame benchmark: `16263917423`

The preceding experimental head `7c7745de1739eac4c8c7f6a983aeb87728b62a42` had CI 7/7 pass, Windows and Android APK builds pass, but the dynamic Recents swipe still failed because the task remained in Recents. That is a test-gesture failure, not proof that playback service died. Current `f571ad4` returns CI to the passing Home/background check and leaves Recents dismissal to physical acceptance.

## Current GitHub and release state

- PR #7: open, not merged, mergeable; 121 commits, 68 changed files; base remains protected main SHA above.
- PR #4: open draft, not merged, not mergeable.
- Current main SHA remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- GitHub tag list is empty; releases list is empty. No `v1.0.0` tag or public Release exists.
- Previous Release workflow `47600323899` failed before signing/publishing; its Android package build and MSI test failed. Current CI has rollback-safety tests, and current Test Builds prove the corrected unsigned packages/MSI install test, but a signed Release has not been run. Android keystore/GPG secret availability remains unverified.

## Workstream status (do not combine into a fabricated overall percentage)

- Source implementation: task tracker records 15/15 first-release tasks implemented.
- Automated CI: 7/7 pass on current head.
- Test Builds: 3/3 pass on current head.
- Physical acceptance: 0/15 groups accepted. All result rows remain NOT TESTED.
- Windows and Android physical volume, route, latency, network and real-audio checks remain outstanding.
- Automatic discovery/reconnect source and automated regression coverage already existed before this delta; no new discovery feature was added today.
- Microphone scope remains deferred from 1.0; it is not part of the 15-task denominator.

## Automatic discovery finding

The upstream `apirJS/gemacast` README describes LAN discovery but asks the user to select the PC on the phone; discovery is not the same as automatic connection. Audio-Go's current source has automatic reconnect enabled by default for already-paired PCs, starts discovery on app initialization, reacts to newly discovered paired PCs, probes candidates and selects the lowest control-probe RTT, and uses stable PC identity plus fresh discovery to tolerate DHCP address changes. Network/interface changes restart discovery and Wi-Fi recovery restores the saved paired target. The RTT is a control-plane HTTPS probe, not calibrated end-to-end audio latency. Unknown PCs are not silently paired. Real Wi-Fi/AP/hotspot changes remain physically unverified.

## Remaining work and estimate

1. Complete final review of the Android FGS/ExitRequested code path and keep the Recents-swipe check manual rather than retrying emulator gestures.
2. Run the 15-task coordinated physical Windows + Android acceptance procedure, recording exact artifacts/device/network/observations. This is currently 0/15.
3. Verify Android keystore and GPG signing inputs, then run the formal signed Release after acceptance and PR approval/merge.
4. Reconcile the exact final SHA and artifacts in the project memory after any code changes.

Rough planning estimate, conditional on signing secrets being available and no device regressions: 4–8 active engineering/QA hours plus 1–2 hours of CI/Release waiting. Physical acceptance itself is likely 2–4 hours. If signing secrets are absent or real-device Wi-Fi/Doze behavior fails, the calendar estimate moves; no unconditional delivery date is defensible yet.


## 2026-12-09 — current candidate evidence (application source ffa9604615092f4d48fbafecd42a29db518b115f)

- CI Validation `48279859027`: Frontend PASS (format, ESLint, TS typecheck and Bun test; 0 failed, 652 expect calls); Website PASS; Rust dependency audit PASS; Release rollback safety PASS. Windows PC and Android backend checks were still running at checkpoint.
- Test Builds `48279859504`: Windows x64 test build and Android APK build were still running. Emulator job had not yet reported for this source SHA.
- Previous exact source `304ed96f69c2b1e76a586dc3fdffd7993ada5688`: CI `48276978394` SUCCESS (7/7) and Test Builds `48276978408` SUCCESS (3/3). MSI install/launch/uninstall and Android API31 x86_64 emulator lifecycle passed. Debug artifacts: Universal `16270897271`; MSI `16270398849`; ARM64 `16270083087`; Windows x64 `16269722534`; Opus benchmark `16269198503`.
- Startup ordering change: all 15 native event subscriptions are awaited before the discovery controller starts. First network read establishes network ID/local IP baseline and does not stop/restart discovery. Regression tests added; frontend gate passed on current source.
- Auto-discovery audit: UDP broadcast/multicast + mDNS; Android refreshes Wi-Fi multicast memberships and probes Wi-Fi/SoftAP /24 every 5 seconds. Reconnect keyed by stable paired device ID; fresh presence updates DHCP address. Already-paired hosts only; concurrent HTTPS RTT probes choose lowest measured control latency; fallback to next available paired host.
- These automated/cloud results are not physical handset+PC acceptance and do not prove acoustic latency. Physical status remains 0/15.
- No public Release/tag or production signing run. GPG and Android keystore credentials remain unverified.


## Final exact-source checkpoint — 2026-12-09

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

Progress accounting: source implementation status 15/15 per tracker; exact-head CI 7/7; Test Builds 3/3; cloud Windows MSI and Android emulator pass; physical acceptance 0/15. No agreed task weights exist, so a weighted overall percentage cannot be calculated.


## Latest delta — previous head 74410805 → verified head b05ba8a

### Baseline
- Previous tested PR head: `74410805eb0db4a76fbe2521429e7fe9804029c7`.
- CI Validation `48287136957`: SUCCESS 7/7.
- Test Builds `48287137050`: FAILURE in Android Universal APK build after Maven Central HTTP 429 for Kotlin 2.0.21; Windows desktop/MSI job passed; emulator jobs skipped because APK dependency failed.

### Actual work completed after that baseline
- One code/infrastructure commit: `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`, adding Gradle `buildSrc/settings.gradle.kts` so buildSrc plugin/dependency resolution uses the Google-hosted Maven Central mirror as well as the standard repositories.
- The fix addressed the observed dependency-resolution path rather than changing product code, weakening tests, or removing Android acceptance.
- Corrected a misleading test-harness banner that said API 31 in every matrix job; it now prints the emulator's actual Android SDK API level.

### Result on the new head
- CI `48289618118`: SUCCESS 7/7.
- Test Builds `48289618272`: SUCCESS 4/4.
- Both Universal and ARM64 debug APKs built; no HTTP 429 occurred in the Gradle build log.
- Windows MSI install/launch/uninstall and portable package passed. MSI preserved a user-owned firewall rule while removing installer-owned rules and port exclusions.
- API 31 and API 36 x86_64 emulator lifecycle checks both passed, including foreground mediaPlayback service and multicast-lock continuity through Home/background, UI reopen, paused/screen-off paused state, clean stop and uninstall.
- Artifacts: Windows x64 `16278130109`; MSI `16275514630`; Opus `16277725418`; Android Universal `16277630842`; Android ARM64 `16277635891`.
- 10 ms Opus encoder-only result: p50 204.40 µs, p95 233.30 µs, mean payload 161.02 B, estimated IPv4/UDP 158.41 kbps. Does not represent acoustic or end-to-end latency.

### Project completion accounting
- Fixed first-release denominator remains 15 tasks (#1–#7, #18–#20, #22–#26); microphone remains deferred.
- Source implementation is recorded across the 15; automated CI 7/7 and Test Builds 4/4 pass on `b05ba8a`; cloud emulator lifecycle passes API 31 + API 36; physical acceptance remains 0/15.
- Real-device acceptance is the user's final acceptance pass, not a blocker to independent engineering. No agreed task weights exist, so a single overall percentage/ETA would be fabricated.
- No `v1.0.0` tag/public Release; Android keystore and GPG signing secret availability unverified; PR #7 remains open/unmerged.


## 2026-12-10 — latest delta after b05ba8a / 5ca9d3a

### Actual changes on 2026-12-10
- Commit `dd358219947686c424746ead66b050e2dff14bdc` adds release signing preflight and its generated-credential test suite; wires preflight into CI, formal Release before Draft staging/build, and the v1.0.0 tag workflow before tag creation.
- This is release-process reliability and test automation, not a new end-user streaming feature.
- PR #7 updated with exact-head verification; main remains protected and unchanged.
- Project memory and first-release acceptance docs synchronized with this evidence.

### Exact-head evidence
- CI run `48365591455`: SUCCESS; seven validation gates and aggregate CI gate passed.
- Test Builds run `48365591437`: SUCCESS 4/4. Windows/MSI install test, Android Universal/ARM64 build, and API31/API36 emulator lifecycle passed.
- Frontend 347/347 tests across 37 files; Windows groups 480 + 91 + 77, Volume Reader 20 + 8; Android JVM Gradle BUILD SUCCESSFUL; website 4 passed.
- Signing preflight tests passed with disposable generated keys, including four invalid credential cases. Production secret state remains unknown.
- Artifacts: Windows x64 `16314243613`; MSI `16315595470`; Opus `16315980001`; Android Universal `16313099147`; Android ARM64 `16312924497`.
- 10 ms Opus encoder-only benchmark: p50 163.20 µs, p95 180.80 µs, mean payload 161.02 B, estimated IPv4/UDP 158.41 kbps. No acoustic latency claim.

### Progress accounting and responsibility
- Fixed first-release scope remains 15 tasks. Source implementation status remains 15/15 per tracker, with no new end-user task completed by this preflight work. Physical acceptance remains 0/15.
- Automated CI and Test Builds are green on dd358; cloud emulator lifecycle passes API31 + API36. These do not establish actual sound output or physical network quality.
- Real Windows + Android handset acceptance is user-owned final acceptance and does not block independent engineering.
- No agreed task weights exist; do not publish a weighted overall project completion percentage. There is no v1.0.0 tag/public Release. Actual Production secrets and protected review/merge remain release gates.
