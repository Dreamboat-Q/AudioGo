## 2026-12-11 — authoritative current checkpoint

- Protected main: `4eefe5470b04114edc57901c15dd157f420b1a56`; PR #11 merged. Main CI `48711840564` PASS on this exact SHA.
- PR #12 (`fix/resume-draft-release-contents-write`), initial code head `16f02bf1cd50f56f86fefd12a5102185ec47ab66`: CI `48744669096` PASS; Test Builds `48744669253` in progress at checkpoint. It fixes the resume token's `contents: read` permission, which caused HTTP 403 when reading Draft Release `476258595`; fail-closed checks are retained.
- PR #13 (`fix/autoreconnect-after-pc-restart`), head `035b48413a11f64885aaee1fe1f7393cace1627c`: CI `48745681899` and Test Builds `48745681874` in progress at checkpoint. It corrects use of transient `device_registered` as a paired-device trust signal; adds a regression for an already-paired PC after session reset.
- Resume run `48711840616`, job `149736794476`, failed with HTTP 403 `Resource not accessible by integration`; dispatch did not run. PR #12 adds `contents: write` only to this one-shot workflow and keeps `actions: write`, tag, exact Release ID, matching tag name and `draft=true` checks.
- Tag `v1.0.0` points to `c410f27ffa49d7456b6f5d3c68e0513e398b35b2`; Draft `476258595` remains private, `tag_name=v1.0.0`, `draft=true`. No public Release confirmed. Prior production signing preflight passed, but a fresh full formal Release remains required.
- Discovery: PC advertises custom UDP broadcast/multicast `224.0.0.124` and mDNS `_gemacast._tcp.local.`; Android refreshes Wi-Fi/SoftAP memberships every 3s, scans Wi-Fi /24 every 5s while not streaming. Audio-Go ranks locally paired PCs by concurrent measured HTTPS control RTT and tries fallbacks; DHCP uses stable PC ID and fresh address.
- Upstream comparison: `apirJS/gemacast` main `830a0a7547a5d7319505d9636875cd2ba44b31ca` has UDP/mDNS and simpler last-device reconnect. Audio-Go adds DHCP stable-ID rediscovery and paired-only measured RTT/fallback.
- No explicit Android native `registerDefaultNetworkCallback` found in inspected MainActivity source; network events, 3s foreground polling and native interface/multicast refresh are used. Physical AP/hotspot/DHCP behaviour remains untested.
- Conservative source accounting: **14/15**, with #20 reopened pending PR #13. Physical acceptance **0/15**. No task weights; no weighted overall percentage.
- First-release scope: #1–#7, #18–#20, #22–#26. Mic #8–#17 and #21 deferred. Windows + Android; Wi-Fi/LAN/hotspot; no USB/ADB/RNDIS. Opus production frame fixed at 10ms.


## 2026-12-10 — current PR #10 release repair checkpoint

- Protected main: c410f27ffa49d7456b6f5d3c68e0513e398b35b2. PR #9 merged project-owned signing identity; main CI 48485771134 SUCCESS 8/8.
- Production signing preflight passed twice: tag run 48485771103 and formal Release run 48485796156.
- v1.0.0 annotated tag points to c410f27; private Draft Release 476258595 remains unpublished.
- Formal Release 48485796156 failed at Android metadata guard: actual versionCode 1000000 for Tauri 1.0.0, old hard-coded assertion expected 10000. It failed before apksigner and emulator. Windows MSI build/install/launch/uninstall passed.
- PR #10 fixes versionCode by explicit config override or Tauri SemVer formula. Code head 99dc1df passed CI 8/8 and Test Builds 4/4, including Android Universal/ARM64 debug APKs and API31/API36 emulator checks.
- PR #10 includes one-shot resume workflow. Latest PR head a586ec3e608463f37b86b2145f7550eb25145fd5: CI 48592258352 SUCCESS 8/8; Test Builds 48592258420 still running. The workflow/docs commit must be validated on this exact SHA.
- Source implementation 15/15; physical acceptance 0/15; task weights undefined.
- Remaining Release gates: formal APK metadata + apksigner + no-microphone permission + API31 emulator; GPG asset signatures, pubkey.asc, updater.json and public announce. Keep Draft private until all pass.

## Current release checkpoint — 2026-12-10 (post v1.0.0 release-gate failure)

- PR #9 merged into protected main as c410f27ffa49d7456b6f5d3c68e0513e398b35b2; pre-merge exact head d7e10f54b2c77062a818fd270b184a39f8c63529 passed CI 8/8 (48484328352) and Test Builds 4/4 (48484328334).
- The six GitHub Production signing secrets were validated on real hosted runners: tag preflight 48485771103 SUCCESS and Release preflight 48485796156 SUCCESS. Android JKS credentials and project-owned GPG identity both unlocked and passed sign/verify.
- v1.0.0 annotated tag currently points to c410f27ffa49d7456b6f5d3c68e0513e398b35b2.
- Formal Release run 48485796156 built Windows x64 release artifacts, private Draft, Windows MSI and Android Universal/ARM64 signed APKs. Windows MSI install/launch/uninstall passed.
- Android final verification failed because the workflow hardcoded versionCode=10000. The actual APK metadata was package com.apir.gemacast, versionName=1.0.0, versionCode=1000000. Tauri v2 default SemVer formula makes 1000000 correct for 1.0.0; this is an erroneous test expectation, not an app build/signing failure. The step stopped before apksigner verification/emulator installation.
- Draft Release 476258595 remains private. GPG asset signatures, pubkey.asc, updater.json and public announce were skipped. No public release.
- Repair branch fix/android-release-version-code-check updates the Android check to derive expected versionCode from explicit bundle.android.versionCode or Tauri SemVer formula, and validates app version against release tag. Re-run full release only after exact-head CI/build pass and the repair is merged.
- Physical PC + handset acceptance remains 0/15. Do not treat emulator lifecycle/encoder benchmarks as acoustic latency evidence.
- GPG fingerprint remains 2F524D87BE62002ECC64F3B191328E45634037AA; never use inherited upstream fingerprint.

## 2026-12-10 — Audio-Go-owned release signing identity checkpoint

- PR #8 is merged; current protected main at checkpoint: `14e1dd3b761a01c081e2a9e1366837e12a5fe02a`.
- PR #9 (`fix/project-owned-release-signing`) carries the release-identity correction: it replaces the inherited upstream GPG fingerprint, pins the new project key in both release workflows, and changes verifier instructions to import the included `pubkey.asc`. The PR also adds `docs/RELEASE_SIGNING.md`.
- The former fingerprint `39CC5E917268B9C8BCDF8808CD07F0895F742E6F` resolves to an upstream public key whose UID names a different individual. Do not use that private-key identity for Audio-Go.
- New project-owned OpenPGP identity: fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`, UID `Audio-Go Release Signing <release@audiogo.invalid>`, Ed25519 signing key. The `.invalid` email is deliberately non-routable and is not a contact address. Release notes now instruct verifiers to import the shipped `pubkey.asc`, not fetch the inherited key from keys.openpgp.org.
- A new Android JKS keystore was generated for alias `audiogo-release` (RSA 4096, SHA-256, 10,000-day validity). Separate random passwords were generated for the keystore and key.
- The actual generated Android keystore passed keytool store/alias/password checks and temporary PKCS#12 private-key import. The generated GPG private key passed import, fingerprint pin, passphrase unlock, detached signing and verification in an isolated GPG home. The repository preflight-equivalent check passed with these real generated materials.
- These six values exist only in the current secure working environment; they have **not** been uploaded to GitHub. No secret values belong in Git, docs, logs or chat. After PR #9 merges, add the following GitHub Environment secrets under `Production`: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`.
- Do not rerun the failed v1.0.0 tag job until PR #9 has merged and all six Production secrets are saved. Otherwise the old main-branch GPG fingerprint would reject the new project key.
- Signing-key generation and local validation are complete; GitHub Environment secret storage, production preflight, official tag, signed Windows MSI / Android APKs, and public Release remain incomplete. Physical acceptance is still a separate gate.

## 2026-12-10 — authoritative post-merge checkpoint

- Repository: `Dreamboat-Q/AudioGo`; protected `main` is now `5814b66f307ec61728071ce0be42ed5ea2af42b4`. The squash merge parent is the previous main `a587fc2d4a31eeb7cca1f22783350061785d1bde`; merged tree `efde3962bb57cff59a1919fa046cc1654bc4cac4`.
- PR #7 (`work/v1.0.0-release-remediation`) was merged through the protected PR path with Squash. Main ruleset #28804009 remains active: PR required, CI + Website Checks required, squash-only, no bypass. PR #4 remains Draft and is not eligible for wholesale merge because it contains out-of-scope microphone and USB/ADB paths.
- The merged tree is identical to the latest tested PR-head tree at `d30c7ab02071945d0c1eb9198698458c1fc07d36`. The source validated on the PR head is byte-for-byte the same source tree now on main.
- Exact PR-head CI Validation run `48368219469`: SUCCESS; all eight jobs passed. Exact PR-head Test Builds run `48368219479`: SUCCESS 4/4. It built Windows x64 + MSI install-test, Android Universal + ARM64 debug APKs, and passed Android API 31 + API 36 x86_64 emulator lifecycle tests.
- Latest test-only artifacts: Windows x64 `16316171708`; MSI install-test `16315923060`; Opus benchmark `16316771303`; Android Universal debug `16317750478`; Android ARM64 debug `16316082289`. These are not signed production downloads.
- Main push CI run `48468802041` is the post-merge check on `5814b66f307ec61728071ce0be42ed5ea2af42b4`. Frontend, website, dependency audit, rollback-safety and generated-key signing-preflight tests passed; Windows and Android backend jobs were still running at latest poll. Record final result only after polling the exact run.
- Release-tag workflow `48468802135`, job `148887492679`, failed before pushing any tag. Its exact log says `ANDROID_KEYSTORE_BASE64 is not configured in the Production environment`. The job stops at the first missing value, so other Production secrets have not yet been checked.
- Required Production Environment secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`. `SIGNING_KEY_FINGERPRINT` is pinned in workflow code as `2F524D87BE62002ECC64F3B191328E45634037AA`; it is not a missing Environment secret.
- No remote `v1.0.0` tag exists and Releases API is empty. After all six Production secrets are populated, rerun job `148887492679`; successful preflight will create the annotated tag and dispatch the formal Release workflow.
- Automatic discovery audit: Android discovery starts at app initialization after native event listeners are registered. Windows advertises custom UDP Presence over per-interface broadcast and multicast `224.0.0.124`, plus mDNS `_gemacast._tcp.local.`. Android listens for Presence/mDNS and probes current Wi-Fi/SoftAP /24 networks every 5 seconds while not streaming. Stable device ID links discoveries; fresh Presence updates the address after DHCP changes.
- Only already-paired PCs are eligible for unattended connection. The client concurrently probes eligible paired candidates over HTTPS, ranks by measured control-plane RTT, and silently tries the next candidate if the fastest disappears. Network/interface changes restart discovery; app resume and Wi-Fi restoration trigger recovery. Unknown PCs are not automatically paired.
- Automated discovery regressions cover lowest measured RTT among multiple paired PCs, no cached last-PC, fastest-host disappearance/fallback, unknown-PC pairing guard, DHCP `.31` → `.86`, app reopen, launch while offline then Wi-Fi restoration, network changes, and disabled/suspended auto-reconnect. Probe RTT is control-plane latency, not ear-to-ear audio latency. Physical Wi-Fi/AP/hotspot/DHCP behaviour remains untested.
- Android manifest has no `RECORD_AUDIO` or `RECORD` permission. First-release scope remains 15 tasks (#1–#7, #18–#20, #22–#26); microphone #8–#17 and #21 remain deferred. Production Opus frame remains 10 ms.
- Existing tracker records source implementation at 15/15. Physical acceptance remains 0/15. Emulator checks do not prove real-device playback, OEM background survival, actual route changes, congested-Wi-Fi performance or calibrated acoustic latency. No task weights exist; do not invent a weighted overall completion percentage.
- Immediate external blocker: user configures Production signing secrets. Real PC + handset acceptance remains separate from cloud CI.
## 2026-12-09 — latest verified engineering checkpoint (PR #7 head b05ba8a)

- Repository: `Dreamboat-Q/AudioGo`; protected `main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`; branch `work/v1.0.0-release-remediation`; PR #7 is open, non-draft, mergeable and unmerged. PR #6 is closed; PR #4 remains Draft and must not be merged wholesale.
- Exact PR head: `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`.
- CI Validation `48289618118`: SUCCESS, 7/7 jobs.
- Test Builds `48289618272`: SUCCESS, 4/4 jobs (Windows desktop/MSI; Android Universal + ARM64 APK; API 31 + API 36 x86_64 emulator lifecycle).
- Fixed the previous Android build failure: Maven Central returned HTTP 429 for Kotlin 2.0.21 artifacts because Gradle `buildSrc` plugin resolution did not inherit the root project's mirror. Added `buildSrc/settings.gradle.kts` with plugin and dependency repositories including the Google-hosted Maven Central mirror. Both APK builds then completed without HTTP 429.
- Windows MSI install/launch/uninstall passed: custom install path, LocalSubnet TCP/UDP firewall rules bound to installed EXE, port exclusions 23555–23559, Start Menu shortcut, process termination and cleanup; user-owned firewall rule survived uninstall.
- Android API 31 and API 36 emulator jobs both passed: install, Activity launch, mediaPlayback foreground service, multicast lock during playing/paused/screen-off paused, Home/background continuity, UI reopen, clean stop/lock release and uninstall. This is emulator lifecycle evidence only, not physical audio acceptance.
- Artifacts (debug/test only): Windows x64 `16278130109`; MSI `16275514630`; Opus benchmark `16277725418`; Android Universal `16277630842`; Android ARM64 `16277635891`.
- Opus encoder-only benchmark, 48 kHz stereo / 128 kbps: 10 ms production frame = 100 packets/s, p50 encode 204.40 µs, p95 233.30 µs, mean payload 161.02 B, estimated IPv4+UDP 158.41 kbps. It does not measure capture, network, jitter, decode, DAC/Bluetooth or ear-to-ear latency. Production frame remains fixed at 10 ms.
- First-release scope remains 15 tasks (#1–#7, #18–#20, #22–#26); source work exists across the 15 according to the tracker. Physical acceptance remains 0/15. No agreed task weights exist; do not invent a single overall percentage.
- Responsibility split: engineering continues independently. Real Windows PC + Android handset acceptance is the user's final acceptance pass, not an engineering blocker. Cloud emulator work remains assistant-owned and has passed API 31 + API 36.
- No `v1.0.0` Git tag or public Release exists (both API lookups returned 404). Android keystore and GPG signing secret availability remain unverified; do not dispatch production release until signing preflight is established. No unsigned/partial public release.
- API 36 was actually provisioned (`system-images;android-36;default;x86_64`) and the job passed. The test script's success banner was hard-coded to say API 31; this commit changes it to print the emulator's actual SDK level.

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

## 2026-12-09 — live engineering checkpoint; application/source SHA ffa9604615092f4d48fbafecd42a29db518b115f

- Repo `Dreamboat-Q/AudioGo`; protected `main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. Working branch `work/v1.0.0-release-remediation`, PR #7 open/unmerged. No main update.
- Exact-source CI `48279859027`: Frontend PASS (Prettier, ESLint, TypeScript, Bun; 0 failures, 652 expect calls), Website PASS, dependency audit PASS, rollback safety PASS. Windows and Android backend checks were still running at checkpoint.
- Exact-source Test Builds `48279859504`: Windows x64 package and Android APK jobs were still running; emulator is downstream of Android APK and had not yet reported for this SHA. Do not call this SHA fully green.
- Previous exact source SHA `304ed96f69c2b1e76a586dc3fdffd7993ada5688`: CI `48276978394` SUCCESS (7/7), Test Builds `48276978408` SUCCESS (3/3). Windows/MSI and Android Universal/ARM64 debug packages plus API31 x86_64 emulator lifecycle passed. Artifacts: Universal `16270897271`, MSI `16270398849`, ARM64 `16270083087`, Windows x64 `16269722534`, Opus benchmark `16269198503`. Debug/test only.
- Fixed Android startup race: all 15 Tauri event listeners register before LAN discovery starts; first network state is treated as baseline rather than a network transition. Added listener/cleanup and initial-network-snapshot tests; front-end gate passed on current source.
- Auto-discovery: Custom UDP Presence uses per-interface/global broadcast plus multicast `224.0.0.124`; separately, mDNS advertises/browses `_gemacast._tcp.local.` on standard mDNS `224.0.0.251:5353` (RFC 6762). Android Wi-Fi/SoftAP interface listener, dynamic multicast memberships, UDP/mDNS and 5-second /24 probe. Stable PC device ID—not cached IP—is reconnect key; fresh presence supplies changed DHCP IP.
- Auto-connect probes already-paired PCs only, concurrently measures HTTPS control-endpoint RTT, ranks measured candidates and silently falls back if one disappears. Unknown PCs still require explicit pairing approval. This is control-plane RTT, not audio/ear-to-ear latency.
- Regression cases include DHCP IP change, stale-address refusal, same-IP network switch, offline launch then Wi-Fi return, lowest RTT with/without saved PC, fallback if fastest host disappears, and unpaired-host rejection.
- Production Opus: 48 kHz stereo, 480 samples per channel / 960 interleaved samples per frame = 10 ms. Encoder validates exact frame length.
- Android manifest has no `RECORD_AUDIO` or microphone FGS permission. MediaPlayback service uses the platform foreground-service notification; this is not an app-authored toast/status lamp. `START_NOT_STICKY` does not guarantee process-kill restart.
- PR #4 is Draft and includes microphone/reverse-mic and USB/ADB paths; do not merge wholesale.
- First-release scope remains #1–#7, #18–#20, #22–#26 (15 groups). Tracker source implementation is 15/15; physical acceptance 0/15. No agreed task weights exist, so no defensible weighted overall percentage can be computed.
- No `v1.0.0` tag/public Release or successful signing run. Keystore and GPG credentials remain unverified. Physical PC+handset acceptance not recorded.
- Physical checks remain Windows mixer/device/mute/keepalive; Android volume/gain; real audio and calibrated latency; Wi-Fi/router/hotspot/DHCP change; multi-PC selection; jitter/loss; screen-off/Doze/OEM policy; Bluetooth/output routes; capture formats and Recents swipe. API37+ same-config AAudio callback remains parked.
## 2026-12-09 exact-head status

PR head `f571ad471a201e186b383f6bb813f96282b86766`; main remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.

- CI Validation `48262226217`: SUCCESS (7/7).
- Test Builds `48262226101`: SUCCESS (3/3).
- Windows MSI install/launch/uninstall, firewall cleanup/preservation, Windows x64 package, Android Universal/ARM64 debug APKs and API31 x86_64 emulator Home/background FGS lifecycle all passed.
- Emulator proves Home/background survival only. It does not prove Recents swipe, actual PC-to-phone audio, physical Wi-Fi recovery or physical latency.
- PR #7 open; PR #4 open draft. No merge. No tag or public Release.
- Physical acceptance remains 0/15. No weighted overall percentage is defined.



---

# Current project status

Last reconciled: 2026-12-09 (Asia/Singapore)  
Branch: `work/v1.0.0-release-remediation` · PR #7 open, not merged  
Latest application-source SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`  
Latest PR/workflow head: `deac92e0b050b7766f34ad76ba11d1a28f790559`  
Protected main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`

## Historical validation on prior code SHA 415a544

| Gate | Run | Status |
|---|---:|---|
| CI Validation | `47776013103` | FAILURE: frontend format check; Windows/Android backend and dependency audit pass; website pass |
| Test Builds | `47776013086` | Windows MSI install/launch/uninstall PASS; Android APK build still running at last check |
| TypeScript build | included in Android build | Passed far enough to enter Gradle Universal APK build |
| Frontend unit tests | CI frontend job | NOT RUN; format check stops the job first |
| Android emulator install/launch/uninstall | Test Builds | Not yet run for this SHA |

Previous fully green code checkpoint: `20646548dcd5c1d5efff332e1eb4aa489967ff15`; CI `47748041504` and Test Builds `47748041421` both SUCCESS.

## First-release scope

Exactly 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded.

- #1–#7: source and automated regression coverage; physical volume/mute/keepalive and calibration remain.
- #18: production Opus frame duration remains 10 ms; codec-only benchmark is not end-to-end evidence.
- #19/#23: adaptive jitter, packet loss, reorder and PLC have automated coverage; congested-LAN audible quality remains.
- #20: 2 s recovery probe / 2 s request timeout / 60 s budget; separate 5 s HTTPS fallback for missing WebSocket heartbeat.
- #22: app-open discovery, mDNS/UDP presence, DHCP address refresh and reconnect using fresh IP are implemented. New code also probes already-paired candidates, selects lowest HTTPS control-probe RTT and falls back to the next candidate. The latest application-source SHA passed the 344-test / 36-file frontend suite in exact-head CI; the documentation-only PR head also passed CI run `48025615054`.
- #24: backend-owned route recovery; API 37+ same-configuration AAudio routing callback remains parked.
- #25: WASAPI format validation, bounded staging, discontinuity reset and packed signed PCM24 sign extension. PCM24 regression passed in earlier Windows CI.
- #26: foreground media playback service and wake/Wi-Fi locks; screen-off, Doze and OEM behaviour remain physical checks. START_NOT_STICKY does not guarantee process-death restart.

## Microphone scope

Dormant microphone implementation files have been removed in PR #7. Android manifest contains no `RECORD_AUDIO` or `FOREGROUND_SERVICE_MICROPHONE` permission string. Release workflow also verifies no microphone permissions in the signed APK.

## Automatic connection

Discovery starts automatically on app open. With auto-reconnect enabled, the app reconnects to previously paired PCs when fresh presence arrives. DHCP changes discard stale IP and use the newly discovered address. Multi-server selection is implemented in source using HTTPS control-probe RTT among already-paired candidates, with fallback; frontend regression tests passed in the 344-test suite. This is control-plane RTT, not audio-path RTT. Unknown PCs still require explicit six-digit identity confirmation.

## Release and device acceptance

- No public GitHub Release and no `v1.0.0` tag.
- Android release keystore and GPG secret availability unconfirmed.
- Physical acceptance: 0/15 task groups recorded. No Xiaomi 13 Ultra / HyperOS 3 test.
- PR #6 remains open and diverged from PR #7; PR #4 remains Draft.
- Local workstation state is unknown through GitHub connector.

## Immediate priorities

1. Complete one physical Windows + Android acceptance pass for all 15 first-release task groups.
2. Verify Android keystore and GPG signing secrets through the formal release workflow only after physical acceptance.
3. Keep API 37+ same-configuration AAudio route callback explicitly parked unless device evidence makes it a required blocker.
4. Do not publish debug artifacts as production packages; no Release/tag exists.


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


## 2026-12-08 live reconciliation — PR #7 head `90c11ad9eb32c6b3a1364f5da6b02c356141bdff`

- Protected `main` is `a587fc2d4a31eeb7cca1f22783350061785d1bde`; PR #7 is open against main and not merged.
- Exact-head CI `47884484237` and Test Builds `47884484375` both SUCCESS.
- Windows test: EXE build and MSI install/launch/uninstall passed. Firewall test verified only installer-owned rules were removed and a user-owned rule was preserved.
- Android test: Universal and ARM64 debug APKs built. Universal APK passed API 31 x86_64 emulator install/launch/process/Activity-lock/service-lock/screen-off-paused/stop/uninstall checks. This is emulator lifecycle validation, not a physical phone playback test.
- Frontend: 344 tests across 36 files passed. Windows Rust test binaries reported 480 + 91 + 77 passing; Windows Volume Reader tests 20 + 8 passed. Android JVM test task and Clippy passed. Website tests: 4 passed. Release rollback safety: all 5 scenarios passed.
- Artifacts: portable Windows x64 `16089561011`; MSI install-test `16089286454`; Android Universal debug `16090351285`; Android ARM64 debug `16090550322`; Opus benchmark `16088947140`.
- Physical acceptance remains 0/15 groups. No stable release/tag exists. Keystore/GPG secrets remain unconfirmed.
- Audit gap: Android AudioFocus `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` branch is a no-op; actual ducking and its dedicated tests are absent. It is not one of the 15 currently defined release tasks.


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


## 2026-12-08 — exact PR-head validation and source review

- PR/documentation head `4849b137660e9e330a27cdba5bbc40b107ef6e9d`; application code `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; protected `main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- CI Validation `48025615054`: SUCCESS, all seven jobs passed.
- Test Builds `48025615062`, attempt 2: SUCCESS. Windows desktop build, Windows MSI install-test artifact, Android Universal and ARM64 debug APK builds, and API 31 x86_64 emulator install/launch/uninstall passed. Attempt 1 failed only because Maven Central returned HTTP 429 while resolving Kotlin 2.0.21; rerun passed without source or test changes.
- New artifacts: Windows x64 `16151984162`; MSI `16151448843`; Android Universal `16155346607`; Android ARM64 `16153693916`; Opus benchmark `16151879865`.
- The Android emulator test checked Activity launch, foreground playback service, multicast-lock ownership while playing/paused/screen-off paused, release after stop and uninstall. This is not a real handset or audio-playback acceptance.
- Physical acceptance remains 0/15. Release signing remains unverified. No tag or public Release.


## 2026-12-08 — Android build retry hardening

- Last completed validation before this workflow change: CI `48033540914` SUCCESS and Test Builds `48033540789` SUCCESS on PR head `e1131f4727a5060942e63b23cf728f0b968ff568`.
- Both Android APKs built and API 31 x86_64 emulator lifecycle passed. Artifact IDs: Windows x64 `16155976624`; MSI `16155571600`; Android Universal `16156053089`; Android ARM64 `16156013544`; Opus benchmark `16155788266`.
- Test Builds Android retries now wait 60s then 120s (maximum three attempts); the formal Release Universal and ARM64 APK steps now use the same bounded backoff. Third failure remains fatal. The workflow change is undergoing exact-head CI/build validation.


## 2026-12-09 — current state and remaining distance

- Exact PR-head CI `48035914541` and Test Builds `48035914523` both SUCCESS on `deac92e0b050b7766f34ad76ba11d1a28f790559`.
- Test Builds created Windows x64, MSI, Android Universal, Android ARM64 and Opus benchmark artifacts (IDs in TEST_RESULTS.md); API 31 x86_64 emulator lifecycle gate passed.
- The only application-source change after baseline `7c7ec3f` is a test reliability fix in `0cb9ef2`; the later commits `4849b13`, `e1131f4`, and `deac92e` are documentation/build-workflow only. No new user-facing feature task was completed today.
- Fixed first-release scope remains 15 tasks. Source/test coverage exists across the 15 items, but physical acceptance is still **0/15**. Do not count CI, cloud builds or emulator lifecycle as physical audio acceptance.
- No weighted overall progress figure can be computed because the project has not defined task weights. Current status must be expressed by gate: source work exists across the scope; CI 7/7 green; Test Builds 3/3 green; physical acceptance 0/15; formal release/signing not run.
- PRs: #7 open and clean; #6 open, 8 commits and diverged from #7; #4 draft and dirty/outdated base. No tags or releases. main protected and unchanged.


## 2026-12-09 — final exact-head result

- PR #7 head `d81265469a0456b1db50756f2bbb8bbf3033a0ec`: CI `48116772158` SUCCESS 7/7; Test Builds `48116772197` SUCCESS 3/3.
- Both Android APKs, Windows x64/MSI and API31 x86_64 emulator lifecycle passed. Artifacts are recorded in TEST_RESULTS.md.
- PR #6 closed as superseded without merge. PR #7 remains open, clean/mergeable, but has no formal review submissions. PR #4 remains Draft/dirty on stale base.
- Physical acceptance remains 0/15. No signed production Release, tag or public Release.
