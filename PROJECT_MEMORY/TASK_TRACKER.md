## 2026-12-16 — PR #26 merged; v1.1.0 tag safely recovered; Release building

- Current main: `fee41771550e9f547ab2a4788a21e58c4d48fc4b`; tree `3e51ad53e3a1ed1bb2ed176c97810f2f672149b8`.
- PR #26 merged by protected squash merge. Its one-shot marker contains the exact old annotated tag-object SHA and can activate recovery only when that marker changes on protected main and version is exactly 1.1.0. Original `workflow_dispatch` remains intact.
- Tag recovery run `49711818966` SUCCESS; new annotated tag object `9bf540530ace1c6a63e724ac3468220574487ab6` points exactly to main SHA above. v1.0.0 unchanged.
- Main CI `49711824088` SUCCESS 9/9. PR #26 CI `49710978351` SUCCESS 9/9. PR #26 Windows Test Builds passed EXE install, legacy v1.0.0 MSI migration, launch, firewall setup and uninstall. Android build still in progress at this checkpoint. Previous PR #25 Test Builds passed 4/4 including API31/API36 emulator lifecycle.
- Release run `49711846421`: cargo-dist plan and Production signing-material preflight passed; Windows cargo-dist local artifact build in progress. Release 404/no Draft at checkpoint.
- Next: finish run `49711846421`; verify Windows ZIP, NSIS EXE, Android universal APK, GPG detached signatures, checksums, updater metadata and public Release. Then update README and this tracker with final assets/run IDs.
- Physical Windows + Android acceptance is still 0/15 and remains a user-owned real-device gate. No CI/emulator result counts as physical acceptance.

## 2026-12-13 — PR #18 merged; release-signing hardening complete

- Protected main now points to `d843feed6837fac6fc758d3f33bf5460c60b11d6`; tree `7b94b5e36589c1e5f844fe0c1f91caa8910866ce`.
- PR #18 exact HEAD `2b1273fabf4cf5ec5652c056dcb3f52201157570` passed CI Validation 9/9 and Test Builds 4/4; post-merge main CI `49062660770` passed 9 jobs.
- GPG signing now explicitly pins the project fingerprint and verifies every detached signature before upload. Disposable-key tests force an unrelated default key, verify signatures, reject tampering and reject an unavailable fingerprint.
- No user-facing feature was added. Source capability checklist remains 15/15; physical acceptance remains 0/15.
- v1.0.0 remains public and unchanged. PR #4 remains Draft and unsafe to merge wholesale due to mic/USB/ADB/pilot-tone changes; CPU sampler and UDP sender already match main.

## 2026-12-12 — v1.0.0 published; source and physical acceptance separated

- Current protected main: `4b6531fde33e76338eb3de66212a35e9bcf21728`; tree `fcaecf06a5886b48c94ca70a2ee5594434250439`.
- Delta from the prior formal progress report (which already had PR #17 merged and the final Release run started): **no additional main-source commits and no new user-facing product feature**. The release run completed successfully and converted the private Draft into public v1.0.0. This is a release/verification milestone, not new feature implementation.
- PR #17 exact source head `206d651cb6ef538520df947671dbf24950124b8b`: CI Validation `48985223750` PASS 9/9; Test Builds `48985223754` PASS 4/4. Windows MSI test and Android API31/API36 emulator lifecycle checks passed.
- Post-merge main CI `48987345531`: PASS 10 jobs. Release resume `48987345534`: PASS. Formal Release `48987366888`: PASS; all release jobs succeeded except rollback, intentionally skipped after success.
- Published release ID `476258595`, tag `v1.0.0`, exact source `4b6531fde33e76338eb3de66212a35e9bcf21728`. Windows MSI/ZIP, Android Universal/ARM64 APKs, APK/asset signatures, pubkey, checksums, source archive, dist manifest and updater metadata are uploaded.
- Source capability checklist remains 15/15; physical Windows + Android acceptance remains 0/15. Do not calculate a weighted overall percentage.
- PR #4 remains Draft and must not merge wholesale: 220 ahead / 12 behind current main, 57 files changed, contains microphone and USB/ADB paths and restores a pilot tone; CPU sampler and UDP sender are already identical to main.
- Independent release-script review found the GPG signer was not explicitly pinned and generated signatures were not immediately verified. PR #18 implements pinned signer selection, immediate VALIDSIG verification and disposable-key/tamper/wrong-fingerprint regression tests. Code SHA `f5d8365acc507c98c6f9d932629700bd528ffc71` passed CI 9/9 and Test Builds 4/4; query final live PR HEAD before merge. Do not re-sign or mutate already published v1.0.0 assets.

## 2026-12-11 — current merged-source checkpoint

- Protected main: `9143cf26a727b3eb529a869827371f5a1e8b14e3`. PR #13 reconnect fix and PR #14 default PC-volume matching are merged by Squash.
- PR #13 exact head `ae8092a2e474f003f1fe17b9656a9ea9fb101149`: CI `48748845629` PASS 8/8; Test Builds `48748845779` PASS 4/4; merge `ab7f85122d82b6f6ad8c2ae884435d7e0a235500`; post-merge main CI `48800375440` PASS.
- PR #14 exact rebased head `238fb45f17d7c4b52c3160bc7a37992a8bbd1f8c`: CI `48800834999` PASS 8/8; Test Builds `48800835027` PASS 4/4 (Windows MSI, Opus benchmark, Android Universal/ARM64, API31/API36 emulators); merge `9143cf26a727b3eb529a869827371f5a1e8b14e3`.
- Post-merge main CI `48802588146` was in progress at last check; refresh before claiming it passed.
- Product source groups remain 15/15; physical Windows + Android acceptance remains 0/15.
- PR #15 compacts project memory and adds recurring upkeep/audit rules; its old branch must be rebased onto current main and revalidated.
- PR #12 repairs private-Draft access and tag/source provenance. Rebase it after PR #15 and merge it last; no public Release exists.
- Microphone #8–#17 and #21 remain deferred. No task weights are defined; do not invent an overall percentage.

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

# Audio-Go task tracker

Last reconciled: 2026-12-10 post-merge main `5814b66` (source tree identical to tested PR head `d30c7ab`; PR-head CI 8/8 and Test Builds 4/4; main push CI `48468802041` had Windows/Android backends in progress at latest poll; tag workflow blocked by missing Production Android keystore) · First-release denominator: 15 tasks (#1–#7, #18–#20, #22–#26). Microphone #8–#17 and #21 remain deferred.

Status means source state only unless physical acceptance is explicitly recorded.

## Post-merge checkpoint — 2026-12-10

- Protected main merge: `5814b66f307ec61728071ce0be42ed5ea2af42b4`; merged tree `efde3962bb57cff59a1919fa046cc1654bc4cac4` is identical to tested PR-head tree `d30c7ab02071945d0c1eb9198698458c1fc07d36`.
- Exact-tree CI `48368219469` passed 8/8. Exact-tree Test Builds `48368219479` passed 4/4, including Windows MSI installation/cleanup, both Android debug ABIs and API31/API36 emulator lifecycle.
- Main push CI `48468802041`: frontend, website, dependency audit, rollback-safety and signing-preflight tests passed; Windows/Android backend jobs were in progress at latest poll.
- Release tag workflow `48468802135`, job `148887492679`, failed before tag push because Production secret `ANDROID_KEYSTORE_BASE64` is absent. No v1.0.0 tag or public Release exists. Six Production secrets are required; GPG fingerprint is pinned in workflow code.
- Source implementation status remains 15/15 per this tracker; physical acceptance remains 0/15. Do not calculate a weighted overall percentage because no task weights are defined.

## Group A — Windows volume and mute

| # | Work item | Current status | Remaining acceptance |
|---|---|---|---|
| 1 | Windows system + Audio-Go app volume control phone stream | Source fix merged via PR #14 as `9143cf26a727b3eb529a869827371f5a1e8b14e3`; `matchPcVolume=true` for new installs/missing settings; exact PR-head CI `48800834999` PASS and Test Builds `48800835027` PASS 4/4 | Windows endpoint master gain/mute and Audio-Go process-session gain/mute are combined and sent to Android. Existing saved true/false choice is preserved; user can turn matching OFF for independent phone volume. Physical Windows master/app-session volume, mute/unmute and Android playback remain unaccepted |
| 2 | Independent Android playback volume | Implemented | Verify independence from PC gain/mute on Android |
| 3 | Independent Audio Gain | Implemented | Verify independence from PC master and Android system volume |
| 4 | PC mute synchronization | Source hardened; automated tests + CI passed | Endpoint/app-session mute read errors fail closed; missing PC volume data clears previous host mute; mute and zero volume remain distinct. Verify real mute/unmute propagation on device |
| 5 | Silent render-session keepalive | Source hardened; latest Windows test build and exact-head CI passed on PR head `4849b13` | Exact U16 digital silence midpoint 32768; stable CPAL DeviceId endpoint switching; startup welcome/duplicate popups removed. Verify Volume Mixer persistence, inaudibility and output changes |

## Group B — Latency diagnostics

| # | Work item | Current status | Remaining acceptance |
|---|---|---|---|
| 6 | Main latency number and graph | Implemented; UI tests passed | Calibrate against physical loopback/recording |
| 7 | Expandable latency breakdown | Source hardened; frontend CI passed | History records only complete path estimates with valid UDP RTT; lower-bound readout remains separate. Physical loopback/acoustic calibration remains |

Latency shown is a partial estimate (phone buffer residence + RTT/2 + granted Android output queue), not calibrated acoustic ear-to-ear latency. PC capture/encode and final DAC/Bluetooth delay are not measured.

## Future backlog — microphone (excluded from first release; 11 items)

| # | Work item | Status | Remaining work |
|---|---|---|---|
| 8 | Phone microphone start/stop | Deferred | Lifecycle and race tests |
| 9 | Input route/focus | Deferred | Focus arbitration and route recovery |
| 10 | Microphone gain | Deferred | Calibration/headroom |
| 11 | Limiter | Deferred | Attack/release and speech distortion tests |
| 12 | Noise suppression | Deferred | Device/CPU/latency coverage |
| 13 | AGC | Deferred | Interaction with gain/limiter |
| 14 | AEC | Deferred | Reference and route effectiveness |
| 15 | Input source selection | Deferred | Device support/routing |
| 16 | Input meters/clipping | Deferred | Peak hold and device validation |
| 17 | Windows virtual microphone | Deferred | VB-Audio compatibility/device validation |

These 11 microphone tasks are deliberately excluded from first release and do not count toward its progress or acceptance. The existing prototype is retained dormant, but first-release UI/commands/Android permissions/Windows listener are disabled by commits `99e38adc` and `62296432`. Do not resume microphone implementation until a separate future microphone iteration is authorized.

## Group C — Transport and playback reliability (first-release tasks #18–#20, #22–#26)

| # | Work item | Current status | Remaining acceptance |
|---|---|---|---|
| 18 | Low-latency transport/frame tuning | Reproducible 2.5/5/10/20 ms Opus benchmark exists; production remains 10 ms | Full-path capture/pacer/jitter/decode proof before any frame-contract change |
| 19 | Jitter monitoring/adaptive degradation | Source + automated coverage; first static review found no source defect | Bounded IAT history/histogram/gap windows, burst detection, hysteresis/ramp/downward probing, starvation-floor decay, 500 ms concealment/recovery windows and bounded WSOLA staging were reviewed; corresponding regression tests exist. No code edit justified in this pass. Congested-LAN and physical jitter/quality validation remain |
| 20 | Disconnect recovery/reconnect | PC-restart/session-reset source fix merged via PR #13 as `ab7f85122d82b6f6ad8c2ae884435d7e0a235500`; exact PR-head CI `48748845629` PASS and Test Builds `48748845779` PASS 4/4 | Automatic reconnect candidates remain limited to locally paired PC IDs; volatile `deviceRegistered=false` no longer incorrectly excludes a still-paired PC after reboot/session expiry. Actual connection still validates device identity/certificate and durable trust. Physical PC reboot, expired session, Wi-Fi interruption/recovery, DHCP change and multi-PC fallback remain unaccepted |
| 21 | Reverse microphone transport | Deferred with microphone phase | Authentication/reconnect/device validation |
| 22 | Wi-Fi/network-interface switching | Multicast/interface refresh implemented; mDNS task lifecycle leak fixed; latest frontend/backend CI passed on `4849b13` | mDNS is owned by the discovery JoinSet and starts only after UDP bind succeeds; stop/restart cancels it with UDP/heartbeat/subnet workers. CI on `26c8323` passed Windows + Android backends, frontend, website and dependency audit. Physical AP/hotspot/cellular transitions and discovery rebind timing remain |
| 23 | Packet-loss detection/recovery | Source + automated coverage; first static review found no source defect | Fixed-capacity 512-slot jitter buffer, reorder/stale handling, PLC/rebuffer/stream reanchor, bounded PCM assembly expiry, UDP sequence diagnostics and distinct local queue-drop accounting have regression coverage. No edit made absent a demonstrated flaw. Physical loss/reordering/PLC and bounded-latency checks remain |
| 24 | Audio output/Bluetooth route changes | Backend-owned recovery implemented; AAudio pre-API-37 disconnect path covered; API-37 same-config callback parked | Resolved: WebView dependency, duplicate restart, pause, stale-after-stop and lost-WebSocket cases. Before API 37, AAudio route changes disconnect the stream and local Oboe disconnect recovery handles them. API 37+ can keep compatible streams open and requires a routing-changed callback; Rust oboe 0.6.1 has no builder setter. Three options assessed; wrapper/native fork parked. Physical Windows endpoint + Android speaker/wired/BT checks remain. See CURRENT_STATUS/BLOCKERS |
| 25 | Sample-rate/channel conversion | Downmix/resample path plus three evidence-backed hardening fixes committed; latest Windows/Android CI and package builds passed on `4849b13` | Input staging capacity covers one maximum packet + partial FFT block; WASAPI parser rejects unknown/truncated formats; DATA_DISCONTINUITY now resets filter history before the next packet. Tests cover capacity, format acceptance/rejection, and reset-vs-SILENT. CI/build on `26c8323` passed on Windows + Android; physical driver layout, clock drift and audible quality remain |
| 26 | Android locked-screen/background playback | Foreground-service/lock implementation reviewed; no new source defect found | Source review confirms Activity unbind/recents swipe do not stop the started foreground service; wake/Wi-Fi locks are acquired for playback and released on pause/stop. Physical screen-off/Doze/vendor battery validation remains; `START_NOT_STICKY` does not guarantee process-death auto-restart |

## First-release progress accounting

- Denominator: **15 tasks** only (#1–#7, #18–#20, #22–#26).
- Microphone #8–#17 and #21 are future backlog and excluded.
- A task is not fully accepted solely because source exists or CI passes; record implementation, automated validation, package build and physical-device verification separately.

## Cross-cutting gates

1. Competitor audit: LAN Audio (MIT), Audio Share (Apache-2.0), AudioRelay proprietary (behaviour reference only), Audio Plus/AS2P license/source not verified. PR #4 includes USB/ADB TCP adaptation outside the wireless-only scope; never merge it wholesale. Reuse only the relevant Wi-Fi/LAN UDP pieces after scope filtering and MIT notice preservation.
2. Product scope: Windows + Android only; Wi-Fi/LAN wireless only. Legacy `ConnectReq.mode` is fixed to `Wifi` for wire compatibility, not a selectable mode.
3. Latest exact PR-head validation: CI `48035914541` and Test Builds `48035914523` both SUCCESS on `deac92e0b050b7766f34ad76ba11d1a28f790559` (application source remains `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`). Frontend 344/0 across 36 files; Windows backend 480+91+77; Volume Reader 20+8; website 4; rollback safety 5 scenarios. Windows x64 `16155433749`, MSI `16155184976`, Android Universal `16155244290`, Android ARM64 `16157865148`, Opus benchmark `16156389775`. Test Builds and Release Android APK steps now use 3 attempts with 60s/120s backoff; third failure is fatal.
4. One coordinated physical Windows + Android playback acceptance after all non-microphone implementation and automated checks.
5. Microphone is a separate future iteration, not a first-release task or acceptance condition.

When a reported defect is fixed, record the fix and matching regression test and explicitly close it. Do not let old session notes keep a resolved bug in the active queue.


## 2026-12-06 release-audit note

- The first-release task denominator remains **15**; no microphone items were added to scope.
- #26 Wi-Fi lock policy was refined in `cd8da28`: API 29–33 acquire both LOW_LATENCY and HIGH_PERF; API 34+ use LOW_LATENCY only because HIGH_PERF is aliased to LOW_LATENCY. Android official docs limit LOW_LATENCY to screen-on and foreground; OEM screen-off behaviour remains physical acceptance.
- Exact SHA `cd8da28` has CI run `47545107928` pending and Test Builds run `47545102147` in progress at this note. Do not inherit older `b66ba18` green status as validation of this SHA.


## 2026-12-06 — current source, test and device gate

- First-release denominator remains 15. Latest application source SHA `cd8da28`; PR head `1c8c0c0` contains documentation-only changes after source.
- Exact PR-head CI `47545465366` and Test Builds `47545459429` both SUCCESS. Windows + Android builds are available as artifact IDs `15943247497` and `15943815112`; Opus benchmark `15943477033`.
- Automated checks are green, but physical acceptance has not occurred. All 15 first-release tasks require coordinated device pass; current source completion must not be equated to physical acceptance.
- Debug APK retains symbols and is ~292 MiB; for production use, configure signing keystore and build optimized release variant.
- Existing latency visualization is not an audio-reactive spectrum or sound-flashing meter; that requirement is not defined by current saved project requirements. Do not add prohibited status/mute flashing.

## 2026-12-07 — live discovery and PCM24 update (PR #7 head `20646548`)

- #22: app-open discovery is automatic. PC mDNS now uses `enable_addr_auto()` so DHCP/interface address changes are advertised; the Android client reconnect path drops the stale IP and waits for fresh Presence/mDNS data for the stable PC device ID. Manual IP pairing probes and persists the actual PC identity. Tests added for DHCP reconnect and dynamic mDNS addresses; CI passed on exact PR head `20646548`.
- #22 remaining: no lowest-latency selection among multiple discovered/paired servers. Current auto-reconnect is to the last saved PC only. First-time unknown-PC pairing remains explicit.
- #25: packed signed PCM24 decoding now sign-extends bit 23 before normalization. Regression `should_decode_packed_signed_pcm24_with_sign_extension` passed in Windows Cargo tests.
- Exact current head CI `47748041504` and Test Builds `47748041421` both SUCCESS. Physical acceptance remains NOT TESTED.

## 2026-12-07 — multi-server auto-selection implementation

- #22 source update: app-open discovery and DHCP rediscovery are present. New code in `415a544` batches initial presence, filters candidates using the phone's already-paired PC ID list, measures HTTPS control-probe RTT, selects the fastest usable candidate, and tries the next candidate if the first disappears. First-time unknown-PC pairing remains explicit.
- #22 tests added: lowest-RTT paired candidate, fallback after probe/connect race, and rejection of unpaired discovered PCs. These tests compile under the Tauri build but have not yet executed because frontend CI stops at formatting.
- Probe timeout is bounded at 2 seconds.
- #25 packed signed PCM24 regression passed on earlier code SHA `a763370`; do not treat it as a new test on `415a544`.
- Current code SHA `415a544`: Windows backend checks PASS; Android backend checks PASS; dependency audit PASS; website PASS; frontend formatting check FAIL; Windows MSI install/launch/uninstall PASS; Android Universal APK build still in progress at last check.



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


## 2026-12-08 exact-head reconciliation — PR #7 `90c11ad9eb32c6b3a1364f5da6b02c356141bdff`

- All 15 fixed first-release tasks (#1–#7, #18–#20, #22–#26) have corresponding implementation/source work in the candidate. Automated tests/builds pass on the exact PR head as listed in TEST_RESULTS.md. This does **not** mean all 15 are physically accepted.
- Automatic discovery now has code/tests for startup and offline recovery, stable paired-device identity, DHCP address refresh, concurrent RTT probing of paired PCs, fastest available selection, fallback, and rejection of unpaired PCs. Dynamic mDNS address refresh and USB/RNDIS exclusion also have regression tests.
- Windows EXE/MSI build and MSI install/launch/uninstall/firewall cleanup passed in CI. Android Universal/ARM64 debug APKs built; Universal passed API 31 x86_64 emulator lifecycle and multicast-lock checks.
- Physical acceptance: 0/15 groups. Volume/mute/keepalive, audible continuity, screen-off on OEM hardware, Wi-Fi/AP/hotspot switching, route changes, packet-loss/jitter audio quality and calibrated latency remain unverified on real devices.
- Audio ducking is not a first-release task. Current Android AudioFocus callback explicitly does nothing on `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK`; no actual ducking or dedicated test exists. Do not mark complete or silently add to the 15-task denominator.
- No public Release/tag. Debug/test artifacts are not production release assets. Android signing keystore and GPG secret access have not been confirmed.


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


## 2026-12-08 — exact PR-head validation update — `4849b137660e9e330a27cdba5bbc40b107ef6e9d`

- CI Validation `48025615054`: SUCCESS (Windows backend, Android backend, frontend 344 tests / 36 files, website checks, dependency audit, rollback safety and aggregate CI).
- Test Builds `48025615062` attempt 2: SUCCESS. Attempt 1 failed due Maven Central HTTP 429 while resolving Kotlin 2.0.21 dependencies; failed Android job rerun passed. Both APKs built; emulator install/launch/uninstall and service-lock lifecycle passed.
- Application source SHA remains `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; no product source code was changed during this audit.
- Physical acceptance remains 0/15. No numeric weighted overall percentage is reported because no task weights have been agreed. Control-plane RTT must not be represented as audio RTT or end-to-end latency.


## 2026-12-08 — Android APK retry policy

- Test Builds and formal Release Android Universal/ARM64 APK tasks now use three bounded attempts with 60-second then 120-second backoff. The final failed attempt exits non-zero.
- This is build infrastructure resilience only; task denominator, application functionality and physical acceptance requirements are unchanged.


## 2026-12-09 — baseline delta and acceptance accounting

- Last report baseline recovered from the exact branch history: `7c7ec3fd77aba93c277d83440357dc1bf57edebd`; CI `47992762002` had 479 passed / 1 failed on `capture_instance_should_encode_and_send_udp_packets`; Test Builds `47992762126` cancelled.
- Post-baseline commits: `0cb9ef2` (test-only bounded UDP receive deadline); `4849b13` (docs); `e1131f4` (docs); `deac92e` (Test Builds + Release Android APK retry/backoff and docs).
- First-release denominator unchanged at 15. No task moved into physical acceptance; 0/15 at both checkpoints. No new user-facing feature in the delta.
- Latest pipeline: CI 7/7 passed; Test Builds 3/3 passed. These are pipeline job counts, not project completion percentages.
- A weighted overall percentage is intentionally not published because no agreed task weights exist. Keep each task's source, automated, build and physical acceptance stages separate.


## 2026-12-09 — exact-head and PR status

- Exact PR head `d81265469a0456b1db50756f2bbb8bbf3033a0ec`: CI `48116772158` SUCCESS (7/7); Test Builds `48116772197` SUCCESS (3/3).
- Artifact IDs: Windows x64 `16194510226`; MSI `16191858828`; Android Universal `16194705420`; Android ARM64 `16192164056`; Opus `16192063675`.
- PR #6 closed as superseded, not merged. PR #7 remains active; PR #4 remains Draft/dirty.


## 2026-12-09 progress reconciliation — `f571ad471a201e186b383f6bb813f96282b86766`

- No new first-release product task was completed end-to-end in this work period. The existing 15 tasks remain source-implemented; physical acceptance remains 0/15.
- Automated gates: CI 7/7 and Test Builds 3/3 passed on the exact current head.
- Android emulator validates Home/background foreground-service and multicast-lock continuity, paused/screen-off-paused state, clean stop and uninstall.
- Recents dismissal is not automated after multiple launcher-gesture attempts. The emulator's Recents task remained present; this does not establish that the FGS died. Keep Recents swipe as a manual physical acceptance step.
- The Android native playback-state query / Tauri ExitRequested guard was added but its exact exit path remains unverified.
- No agreed weights exist for a single overall progress percentage. Keep source implementation, automated CI/build, cloud emulator and physical acceptance as separate measures.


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

## 2026-12-09 — latest automated validation and responsibility split
- Exact PR head `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`: CI `48289618118` SUCCESS 7/7; Test Builds `48289618272` SUCCESS 4/4.
- Both Android Universal and ARM64 debug APKs built; Android API31 and API36 x86_64 emulator lifecycle checks passed. Windows MSI install/launch/uninstall passed. Artifact IDs are in `TEST_RESULTS.md`.
- The Maven Central 429 build failure on previous head `74410805` was fixed by configuring the separate Gradle buildSrc plugin/dependency repositories to include the Google-hosted Maven Central mirror.
- Source implementation status across the fixed 15 tasks is unchanged; no new user-facing product feature was completed in this delta. Physical acceptance remains 0/15.
- Real-device physical acceptance is user-owned final acceptance, not a developer blocker. Continue engineering, automation and release preparation without waiting for the user to run the PC/phone test.
- No weighted overall percentage is available because task weights have not been agreed. No v1.0.0 tag/public Release; signing secrets remain unverified.


## 2026-12-10 — latest exact-head verification and signing gate
- Exact PR head `dd358219947686c424746ead66b050e2dff14bdc`: CI Validation `48365591455` SUCCESS (seven component gates and aggregate gate); Test Builds `48365591437` SUCCESS 4/4.
- Added release signing preflight and generated-key positive/negative CI tests; wired it before release Draft staging and before v1.0.0 tag creation. Production secrets themselves remain unverified.
- Windows MSI and both Android Debug APKs built; MSI install/launch/uninstall passed; Android API31/API36 emulator lifecycle passed.
- User-facing first-release task completion remains unchanged at source stage 15/15; physical acceptance remains 0/15. This work does not complete a new product feature task.
- Physical acceptance is the user's responsibility and not a developer blocker. No task weights agreed; do not calculate a made-up weighted overall percentage.
- No v1.0.0 tag or public Release. PR #7 open/unmerged; PR #4 remains Draft/out of scope.


## 2026-12-15 — Follow-up: Windows WASAPI probe reliability
- Release config correction and tag-recovery PR #23 is open. Its release-plan validation passed and its Windows/Android builds plus Android API 31/36 emulator lifecycle tests passed.
- Windows CI is blocked by the real WASAPI endpoint probes in `Windows Volume Reader Tests`; those tests are being separated from hosted CI and kept as opt-in physical-PC diagnostics. Do not claim Windows hardware acceptance from CI or emulator results.
- After the test isolation fix: require exact-head CI success, merge PR #23, safely retarget the unpublished v1.1.0 annotated tag using the guarded workflow input, then resume the signed release pipeline.


## 2026-12-16 — v1.1.0 release pipeline recovery checkpoint
- PR #23 merged to main `05f78692af0c735a64fab5acbae3d9a6ac7c3e7f`; tested PR head `689672423dfdb17b33f1a509d080aa7f14a8e557` has the same tree `d2d34b4b03d99cd87f6a09442c71a19377e68018`.
- PR #23 CI `49472340702` passed 9/9 and Test Builds `49472340723` passed 4/4. Main CI `49473861560` passed 10/10 on exact main SHA. Windows EXE installer migration/install/uninstall and Android API31/API36 emulator install/launch/uninstall passed on the tested tree.
- Windows real-endpoint WASAPI probes are now opt-in diagnostics; deterministic volume logic remains in hosted CI. This is not physical audio acceptance.
- v1.1.0 tag recovery remains pending: existing annotated tag object `eaf703dbc74745afa36d0913a66c208884271836` points to failed unpublished source `785703d5104671f845b8efb08329648963973a53`; no v1.1.0 Release/Draft exists. Current version is 1.1.0 and main target is `05f7869...`. Use the guarded publish-tag workflow with the exact expected tag-object SHA.
- First-release source denominator remains 15 groups; physical Windows + Android acceptance remains 0/15. No new playback feature was completed in PR #23.
