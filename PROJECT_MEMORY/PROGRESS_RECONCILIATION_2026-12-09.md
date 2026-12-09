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
