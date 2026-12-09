# Latest handoff — 2026-12-09

## Current exact state
- Repository: `Dreamboat-Q/AudioGo`
- Work branch: `work/v1.0.0-release-remediation`
- PR #7 head: `f571ad471a201e186b383f6bb813f96282b86766`
- Protected main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`
- PR #7 remains open, not merged, mergeable. PR #4 remains an open draft.
- CI Validation `48262226217`: SUCCESS (7/7).
- Test Builds `48262226101`: SUCCESS (3/3).

## Verified on this exact SHA
- Windows x64 test package and MSI install-test package built.
- MSI install, launch and uninstall passed, including custom install path cleanup, TCP/UDP LocalSubnet firewall rules, port exclusions, and preservation of a user-owned firewall rule.
- Android Universal and ARM64 debug APKs built.
- API31 x86_64 emulator installed/launched the Universal APK, verified active foreground playback service + multicast lock, moved UI to Home, verified Activity backgrounded while process/service/lock survived, reopened UI, paused, screen-off-paused, stopped/released lock and uninstalled.
- The emulator test does NOT perform a Recents swipe and is not physical-device acceptance.

## Android Recents issue — stop automated retries
Three distinct automated gesture approaches were tried (static vertical gestures, Back/ExitRequested, and display-aware swipe). The Recents task remained in the list; the failure is in launcher/gesture automation and does not prove service termination. Do not make further coordinate/gesture guesses in CI. Current test harness uses deterministic Home/background validation. The physical acceptance procedure still requires a real user swipe from Recents and checking playback/service continuity. `docs/FIRST_RELEASE_ACCEPTANCE.md` now explicitly marks this boundary.

## Current source / release state
- Android service manifest explicitly sets `stopWithTask=false`; native playback-state query and Tauri ExitRequested guard were added, but the exact ExitRequested path has not been directly verified by the emulator test.
- Auto-discovery and reconnect implementation was already present before this checkpoint; see TASK_TRACKER and the reconciliation report.
- First-release scope: 15 tasks (#1–#7, #18–#20, #22–#26). Source implementation 15/15; physical acceptance 0/15.
- Microphone tasks #8–#17 and #21 remain deferred.
- No tag, signed v1.0.0 artifact or public Release. Android keystore/GPG signing inputs remain unverified.
- Do not merge PR #7 or publish until physical acceptance, final code review and signing/release checks are complete.

## Next actions
1. Perform the coordinated 15-task physical Windows + Android acceptance, especially Recents swipe, screen-off/Doze, Wi-Fi/AP change, DHCP address change, paired-PC fallback and latency calibration.
2. Verify signing secrets without exposing their values; run signed Release only after acceptance and explicit merge approval.
3. Update this handoff and exact-SHA test evidence after any code changes.
