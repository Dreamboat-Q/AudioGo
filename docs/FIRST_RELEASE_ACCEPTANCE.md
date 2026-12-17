> **v1.1.0 release provenance — passed:** Public release [v1.1.0](https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.1.0) was built from exact main SHA `1961c241503e107f8e0ded42d412deac2d3fbca7`. CI `49718914454` and formal Release `49718938846` passed on that exact SHA. Windows NSIS install, v1.0.0 MSI migration, startup, firewall and uninstall checks passed; Android signed APK metadata/signature/no-microphone checks and emulator install/launch/uninstall passed; pinned GPG signatures and updater generation passed before publication. **This is not physical playback acceptance: the real Windows + Android matrix remains 0/15.** Use the signed public v1.1.0 installers for the physical pass, not temporary debug artifacts.

> **v1.0.0 release provenance — passed:** The published `v1.0.0` annotated tag peels to source commit `4b6531fde33e76338eb3de66212a35e9bcf21728`, which is the protected-main merge commit used by Release workflow run `48987366888` (`head_sha` matches exactly). The Production signing preflight, Windows MSI checks, Android APK signing/metadata/permission checks, API 31 emulator install/launch/uninstall, GPG asset signing, updater generation and final announce all succeeded before publication. The one-time recovery path is closed for this published tag. Never retag or mutate a published release. For future versions, require the same exact-source provenance and fail-closed gates before publication.

# Audio-Go first-release physical acceptance

Scope: **15 tasks** — #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded.

Run as one coordinated Windows + Android acceptance pass using the signed public v1.1.0 installers built from the same application SHA (`1961c241503e107f8e0ded42d412deac2d3fbca7`). CI and package generation alone are not physical acceptance. Before testing Windows endpoint behavior, run `.github/scripts/test-windows-volume-hardware.ps1` from a local project checkout on the physical PC; this opt-in probe is intentionally excluded from hosted CI.

## Xiaomi 13 Ultra / HyperOS 3 notes

- Record the exact HyperOS build and Android API level; regional firmware can differ. Xiaomi documents a 64-bit Snapdragon 8 Gen 2, so the ARM64 test APK ABI is suitable, but no Xiaomi 13 Ultra physical test is implied.
- Compare playback with screen on and screen off. Android LOW_LATENCY Wi-Fi lock is restricted to a connected AP, screen-on, foreground app; API 29–33 additionally use HIGH_PERF for background/screen-off, while API 34+ aliases HIGH_PERF to LOW_LATENCY and cannot obtain that old behaviour through this API.
- If field testing shows screen-off network pauses, check Xiaomi's battery policy for Audio-Go and consider the app-specific **No restrictions** setting. HyperOS menu labels may vary by version/region; do not change the setting pre-emptively unless needed.
- The normal Android mediaPlayback foreground-service notification is expected as a platform control while playback runs. No separate app-authored status or mute indicator is expected.

## Setup record

| Field | Value |
|---|---|
| Application source SHA / artifact IDs | |
| Windows version / PC output device / driver | |
| Android model / Android version | |
| Wi-Fi access point / band (2.4 or 5 GHz) / hotspot | |
| Android output route (speaker / wired / Bluetooth) | |
| Test date | |

## Combined procedure

| Stage | Tasks | Procedure | Expected result |
|---|---:|---|---|
| 1. Silent startup and keepalive | #5 | Start the PC app once, then launch it a second time. Open Windows Volume Mixer. Leave it idle with no phone connected. | No first-run welcome or duplicate-instance popup. One Audio-Go process/session. Render session is present but produces no audible tone/click/noise. Closing the app releases the session. |
| 2. Volume and mute matrix | #1–#5 | Connect Android. Adjust Windows master volume and Audio-Go app-session volume separately. Toggle Match PC Volume on/off. Change Android system media volume and Audio Gain separately. Test PC mute and zero-volume independently, then unmute. | With matching enabled, PC master + Audio-Go app gain affect phone playback. With matching disabled, Android user gain is preserved. Android system volume and Audio Gain remain independent. PC mute silences; zero slider is not reported as mute; unmute restores gain. No app-authored state notification. |
| 3. Reconnect state restoration | #1, #4 | Disconnect. Change persisted Gain and Match PC preference while disconnected. Reconnect. Repeat with matching off. If possible, connect to a second PC that reports no volume-sync capability after the first PC was muted. | Saved settings apply before new stream starts. Initial stream volume uses new settings. Previous PC state does not leak to the next host. Restore failure must not start playback with stale values. |
| 4. Output-route changes | #24, #5 | While playing, change Windows default output endpoint. On Android, switch speaker/wired/Bluetooth where available. Repeat while paused, then resume. | One local route recovery; no duplicate restarts, network-loss misclassification or stale event reviving stopped playback. PC control WebSocket remains after local rebuild. Record Android API level; API 37+ same-config callback is a known parked limitation. |


**Automation boundary:** the GitHub-hosted API 31 emulator checks Home/background lifecycle only. It does not automate or prove the Recents swipe. The Recents-dismissal requirement above must be completed manually on the physical Android handset; record the result in the table below.

| 5. Background and screen-off | #26 | Start playback, lock Android screen, leave app and remove it from Recents without force-stopping. Test screen-off/Doze and battery policy. | Playback continues while the started foreground service is alive; wake/Wi-Fi locks sustain active stream and release on pause/stop. Process force-stop/death is not guaranteed to restart (START_NOT_STICKY). Record OEM restrictions. |
| 6. Wireless discovery and reconnect | #20, #22 | Test normal Wi-Fi, then one controlled Wi-Fi/AP/hotspot change. Briefly interrupt and restore connectivity. With two already-paired PCs online, verify selection by measured control-probe RTT rather than discovery order or IP; make the faster PC unavailable and verify fallback to the other. Change the selected PC's DHCP IPv4 address while retaining its device identity. Reopen Android and verify unattended rediscovery without entering an IP. **Restart the PC after pairing; verify the phone reconnects although the PC's volatile active-session list was reset.** Also test expired-session recovery, unpaired-PC rejection, and that USB/RNDIS-only interfaces are not discovered or accepted. | Discovery matches stable PC ID, uses fresh DHCP address, ranks by lowest measured control-probe RTT and falls back when a server disappears. A restarted PC with a still-paired phone remains eligible even if volatile `device_registered` is false; the authenticated handshake still checks durable trust. Workers restart together without mDNS leakage. Only Wi-Fi station/phone-hotspot interfaces are accepted. Recovery uses 2 s probe / 2 s timeout / 60 s budget without duplicate workers. Record old/new IP, server/session restart, selected PC, probe RTTs and recovery time. Manual IP remains Wi-Fi/LAN only; static IP is not required. |
| 7. Jitter, loss and continuity | #18, #19, #23 | Listen on a clean link, then ordinary congested Wi-Fi / bursty delivery. Keep production frame contract at 10 ms. Observe jitter/receive diagnostics where available. | No runaway buffer growth or unbounded memory. Reorder/late/duplicate packets handled; PLC/rebuffer and re-anchor bounded. Record audible clicks/gaps/distortion. Do not change packetization from encoder-only benchmark data. |
| 8. Capture format and conversion | #25 | Where hardware supports it, test 48 kHz stereo plus non-48 kHz and non-stereo layouts. Exercise a capture discontinuity (e.g. change output device/format). | Supported PCM/IEEE-float formats map channels correctly; unsupported/truncated formats fail safely. DATA_DISCONTINUITY resets resampler; SILENT alone does not. No sustained drift, channel swap or click. |
| 9. Latency readout and calibration | #6–#7 | Verify main readout and expandable breakdown before/after valid UDP RTT arrives. Compare with physical loopback/recording if available. | Buffer-only known minimum is clearly a lower bound. History contains only full path estimates with valid RTT. Record comparison equipment; do not call it ear-to-ear calibrated latency without a measurement. |

## Result record

| Task group | Result (PASS / FAIL / NOT TESTED) | Observation / evidence | Follow-up |
|---|---|---|---|
| #1–#5 Volume, mute, keepalive | | | |
| #6–#7 Latency | | | |
| #18–#20 Frame, jitter, reconnect | | | |
| #22–#23 Discovery, loss/reorder | | | |
| #24 Route changes | | | |
| #25 WASAPI conversion | | | |
| #26 Background playback | | | |

Only explicit device results count as physical acceptance. Use NOT TESTED rather than inferring success from CI, artifacts, source review or absence of a reported defect.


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


## Additional audit finding — Android audio-focus ducking (not in the 15-task scope)

The current Android service requests audio focus only in Exclusive mode. Its `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` callback currently does nothing and lets notification audio mix over the stream. No dedicated unit/integration test covers this callback. This is not proof of audio ducking. If ducking is required, define the desired behavior and add a separate acceptance item; do not silently mark it complete or change the fixed 15-task denominator.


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


## 2026-12-08 — latest CI/build evidence (not physical acceptance)

- Application source SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`; exact PR/documentation head: `4849b137660e9e330a27cdba5bbc40b107ef6e9d`.
- CI Validation `48025615054`: SUCCESS. Test Builds `48025615062` attempt 2: SUCCESS after attempt 1's Maven Central HTTP 429 dependency-resolution failure.
- Windows x64 test package artifact `16151984162`; MSI install-test artifact `16151448843`; Android Universal debug APK `16155346607`; Android ARM64 debug APK `16153693916`; Opus benchmark `16151879865`.
- API 31 x86_64 emulator lifecycle passed: install, Activity launch, playback foreground service, multicast lock while playing/paused/screen-off-paused, stop/release and uninstall.
- **Do not fill the setup/result tables from CI evidence.** The combined physical result record remains NOT TESTED (0/15) until Windows and a real Android handset run the actual audio/network procedure.


## 2026-12-08 — latest emulator lifecycle evidence (not physical acceptance)

- Last completed validation before the workflow retry-policy change: PR head `e1131f4727a5060942e63b23cf728f0b968ff568`, Test Builds `48033540789` SUCCESS.
- Artifact IDs: Windows x64 `16155976624`; MSI install-test `16155571600`; Android Universal Debug `16156053089`; Android ARM64 Debug `16156013544`.
- Android API 31 x86_64 emulator successfully installed/launched the Universal APK, verified foreground playback service and multicast lock while playing/paused/screen-off-paused, then verified stop/release and uninstall.
- This is emulator lifecycle verification only. It does not fill the physical device setup or PASS/FAIL table; all real-device acceptance items remain NOT TESTED (0/15).


## 2026-12-09 — latest test-build evidence (not physical acceptance)

- Exact PR/workflow head: `deac92e0b050b7766f34ad76ba11d1a28f790559`; application-source SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- CI run `48035914541`: SUCCESS (7/7 jobs). Test Builds run `48035914523`: SUCCESS (3/3 jobs).
- Test artifacts: Windows x64 `16155433749`; MSI `16155184976`; Android Universal Debug APK `16155244290`; Android ARM64 Debug APK `16157865148`.
- API 31 x86_64 emulator passed Universal APK install/launch, foreground playback service, multicast lock during playing/paused/screen-off-paused, stop/release and uninstall.
- **Do not mark physical test rows PASS using this evidence.** It remains emulator/cloud validation only. Real Windows + Android handset test results remain NOT TESTED (0/15).


## 2026-12-09 — exact-head emulator evidence (not physical acceptance)

- PR head `d81265469a0456b1db50756f2bbb8bbf3033a0ec`; CI `48116772158` SUCCESS (7/7); Test Builds `48116772197` SUCCESS (3/3).
- Android API31 x86_64 emulator passed install, Activity launch, foreground playback service, multicast lock while playing/paused/screen-off-paused, stop/release and uninstall.
- This is emulator lifecycle verification only. All physical result rows remain NOT TESTED (0/15).


## 2026-12-09 — current-source evidence and remaining physical acceptance

- Application source candidate: `ffa9604615092f4d48fbafecd42a29db518b115f`; CI `48279859027`; Test Builds `48279859504`.
- Frontend checks pass (Prettier, ESLint, TypeScript, Bun; 0 failures / 652 assertions); website checks, dependency audit and release rollback safety pass. Windows PC and Android backend checks and Windows/Android package builds were still running at this checkpoint.
- Previous exact source `304ed96f69c2b1e76a586dc3fdffd7993ada5688` has CI 7/7 and Test Builds 3/3, including Windows MSI install/launch/uninstall and Android API31 x86_64 emulator lifecycle. These are automation/emulator results only.
- Auto-discovery regression coverage: DHCP address changes, stale-IP refusal, paired-server lowest measured control RTT, fallback after fastest server disappears, same-IP network identity change, Wi-Fi return and unpaired host rejection. The latest source also waits for native event listener registration before discovery starts.
- Opus production frame remains 10 ms. Android manifest contains no microphone recording permission. The mediaPlayback foreground service uses the Android platform notification. OS process death is not guaranteed to restart the service.
- **Physical acceptance remains NOT TESTED (0/15).** Do not copy emulator/MSI/CI evidence into any physical PASS row. Real PC + Android handset audio, Wi-Fi/hotspot/DHCP transitions, volume, routes, latency, jitter/loss, screen-off/Doze and Recents swipe remain for the physical acceptance pass.
- No public Release/tag or confirmed signing credentials; no production signing run was performed.


## 2026-12-09 — exact-source cloud evidence; physical status unchanged

- Source b2cea6544a7e95ff72e3c78e342d9754751a724f; CI 48282632161 SUCCESS 7/7; Test Builds 48282632544 SUCCESS 3/3.
- Frontend tests 347/347; Windows backend tests and Windows Volume Reader tests passed; Android Rustfmt/Clippy/JVM passed; website 2 files / 4 tests; dependency audit no critical vulnerabilities; rollback safety passed.
- Windows MSI: custom install, TCP/UDP LocalSubnet firewall rules, port exclusions, shortcut and process start passed; uninstall terminated app, removed its files/rules/port exclusions and preserved user-owned firewall rule.
- Android Universal/ARM64 debug APKs built; API31 x86_64 emulator verified install, launch, mediaPlayback FGS during Home backgrounding, UI reopen, multicast-lock held/released correctly, stop and uninstall.
- Artifacts: MSI 16273281182, Windows x64 16272557483, Opus benchmark 16271888396, Android Universal 16271908810, Android ARM64 16272664853.
- Discovery uses independent UDP Presence 224.0.0.124 and standard mDNS 224.0.0.251:5353. Auto-connect uses paired identities, fresh DHCP IP discovery, concurrent HTTPS control RTT ranking and fallback. HTTPS RTT is not acoustic latency.
- Startup awaits event listeners; failure of streamer-discovered event registration cleans up partial listeners and blocks discovery.
- Opus production remains 10 ms. Android manifest excludes microphone recording permission; standard mediaPlayback foreground notification is required.
- PHYSICAL ACCEPTANCE NOT TESTED: 0/15. No real Windows PC + Android handset acceptance has been performed. Wireless audio, DHCP/AP/hotspot, physical multi-host failover, device volume/routes, screen-off/Doze/OEM behavior, jitter/loss and calibrated ear-to-ear latency remain physical tests.
- No signed public Release; Android keystore/GPG signing credentials not verified.


## 2026-12-09 — latest cloud/emulator evidence (not physical acceptance)

- Exact tested PR head: `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`.
- CI `48289618118`: SUCCESS 7/7. Test Builds `48289618272`: SUCCESS 4/4.
- Windows MSI install/launch/uninstall passed, including custom install directory, EXE-scoped LocalSubnet TCP/UDP rules, port exclusions, Start Menu shortcut, complete installer-owned cleanup and preservation of a user-owned firewall rule.
- Android Universal and ARM64 debug APKs built. API 31 and API 36 x86_64 emulators both passed install, Activity launch, mediaPlayback foreground-service and multicast-lock lifecycle through Home/background, UI reopen, paused/screen-off paused state, stop/release and uninstall.
- Artifact IDs: Windows x64 `16278130109`; MSI `16275514630`; Opus `16277725418`; Android Universal `16277630842`; Android ARM64 `16277635891`.
- The previous Android build failure was Maven Central HTTP 429 during buildSrc plugin dependency resolution; adding buildSrc-level plugin/dependency repositories with the Google-hosted Maven Central mirror resolved it. Both APKs built without 429 on the new head.
- **This is cloud CI/emulator evidence only. Physical result rows remain NOT TESTED (0/15).** The physical Windows + Android handset pass is the user's final acceptance responsibility; it does not block continued engineering.
- The Opus benchmark is encoder-only. The production frame remains 10 ms; this evidence is not a calibrated ear-to-ear latency measurement.


## 2026-12-10 — exact-head cloud and release-preflight evidence (not physical acceptance)

- Exact PR head: `dd358219947686c424746ead66b050e2dff14bdc`.
- CI `48365591455`: SUCCESS (seven validation jobs and aggregate CI gate). Test Builds `48365591437`: SUCCESS 4/4.
- Windows MSI install/launch/uninstall passed custom path, EXE-scoped LocalSubnet TCP/UDP rules, port exclusions, shortcut, cleanup and user-owned firewall-rule preservation.
- Android Universal/ARM64 Debug APKs built. API31 and API36 x86_64 emulator lifecycle checks both passed install, Activity launch, foreground playback service, multicast lock while playing/paused/screen-off-paused, Home/background, UI reopen, stop/release and uninstall.
- Added signing preflight before Draft Release staging and before v1.0.0 tag creation. Generated disposable CI keystore/GPG tests passed; they validate the preflight script only and do not reveal or verify production secret availability.
- Artifacts: Windows x64 `16314243613`; MSI `16315595470`; Opus `16315980001`; Android Universal `16313099147`; Android ARM64 `16312924497`.
- 10 ms Opus benchmark is encoder-only (p50 163.20 µs, p95 180.80 µs); not end-to-end acoustic latency.
- **Physical acceptance remains NOT TESTED (0/15).** Emulator success does not fill any physical PASS row. The coordinated Windows + Android handset pass remains the user's final acceptance responsibility and does not block further engineering.
- No v1.0.0 tag/public Release was created.

## 2026-12-10 post-merge status — source verification and signing blocker
- Protected main commit `5814b66f307ec61728071ce0be42ed5ea2af42b4`; tree is identical to tested PR-head tree `d30c7ab02071945d0c1eb9198698458c1fc07d36`.
- Exact-tree CI `48368219469` passed 8/8. Exact-tree Test Builds `48368219479` passed 4/4 (Windows MSI install/uninstall; Android Universal/ARM64; API31/API36 emulator lifecycle).
- Main push CI `48468802041` was still in progress on Windows and Android backend jobs at latest poll.
- Production tag workflow `48468802135` / job `148887492679` stopped before tag creation because `ANDROID_KEYSTORE_BASE64` was missing from Production. No tag or public Release exists. Configure the six signing secrets, then rerun this job.
- Physical Windows + Android handset acceptance remains 0/15; emulator results do not substitute for audible playback, OEM background, AP/hotspot/DHCP or calibrated latency checks.

## 2026-12-10 — release-signing identity checkpoint

- A project-owned Android JKS and Ed25519 GPG signing identity have been generated and passed local preflight-equivalent validation. Current GPG fingerprint: `2F524D87BE62002ECC64F3B191328E45634037AA`.
- The workflow fingerprint replacement is proposed in PR #9. GitHub Production environment secrets are not yet configured, and no official signed release/tag has been produced. These items remain acceptance blockers.
