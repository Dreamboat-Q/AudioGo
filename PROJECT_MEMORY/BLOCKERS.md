## Current classification — 2026-12-09 (PR #7 head b05ba8a)

### Engineering / release work
- Latest CI and Test Builds are green on `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`: CI 7/7; Test Builds 4/4, including API 31 and API 36 emulator lifecycle.
- The earlier Android build failure was an external Maven Central HTTP 429. It was addressed by configuring the separate Gradle `buildSrc` plugin-management/dependency repositories to use the Google-hosted Maven Central mirror. Both Universal and ARM64 APKs now build.
- No current automated build/test blocker is open on that tested head.
- Release is not ready to publish: Android keystore and GPG signing secret availability remain unverified. This must be validated before dispatching the Production release workflow. No tag/public Release exists.
- PR #7 still needs protected review/merge. PR #6 is closed; PR #4 remains Draft and contains out-of-scope microphone/USB/ADB code.

### User-owned final acceptance — not a developer blocker
- Real Windows PC + Android handset acceptance remains NOT TESTED (0/15). This is explicitly the user's final acceptance pass; do not pause independent engineering work waiting for it.
- Required physical observations remain: real wireless audio, Windows mixer/system/app volume and mute, Android volume/gain, network/DHCP/AP/hotspot transitions, paired multi-PC failover, output routes, screen-off/Doze/OEM behaviour, packet loss/jitter/PLC and calibrated ear-to-ear latency.
- API 31 + API 36 emulator lifecycle tests passed, but they do not establish physical audio quality or vendor-specific behaviour.

### Known parked technical limitation
- API 37+ same-configuration AAudio routing callback is not integrated; the selected approach remains the existing disconnect-recovery path until a maintained binding or suitable hardware justifies the native wrapper cost.

# Active blockers and next actions

Last reconciled: 2026-12-09 (Asia/Singapore) · Application-source SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb` · Latest PR head: `deac92e0b050b7766f34ad76ba11d1a28f790559`

## #22 — Network discovery worker lifecycle

### Fixed in source; current CI validated on `26c8323`
- **Symptom:** mDNS kept running after `stop_listening_for_streamers` or a repeated `start_listening_for_streamers`; it could also start before the UDP discovery port bind completed and remain after a bind error.
- **Cause:** mDNS was a detached `tokio::spawn`, while only the main `DiscoveryListener` JoinHandle was stored in AppState.
- **Fix:** pass the mDNS channel sender into `DiscoveryListener::spawn` and spawn mDNS in the same `JoinSet` as UDP receive, heartbeat and subnet probe. Stop/restart aborts the outer task; dropping its JoinSet aborts every child. The UDP listener bind now happens before mDNS is created.
- **Files:** `services/discovery/commands.rs`, `services/discovery/listener.rs`, mDNS fix commit `f1e5acf`. Exact files were re-fetched and blob hashes verified at current branch head.
- **Remaining:** physical AP/hotspot/cellular switch, repeated start/stop and discovery rebind timing. Windows + Android backend CI and dual-platform package builds succeeded on exact source SHA `26c8323`.

## #24 — Output-route recovery

### Resolved; do not investigate again without new evidence
- Native route event no longer relies on a Tauri WebView/Activity listener: IPC forwards it to Rust backend-owned restart channel. Test: `output_route_change_is_dispatched_to_backend_not_webview`.
- Duplicate native events are debounced/coalesced and session restarts serialized. Test: `output_route_restart_loop_coalesces_duplicate_native_notifications`.
- Route changes during pause defer until resume. Test: `output_route_restart_received_while_paused_waits_for_user_resume`.
- Stale events cannot revive stopped playback. Test: `stopped_stream_ignores_a_queued_output_route_notification`.
- Session rebuild restores the PC control WebSocket using the prior target IP/device ID. Test: `restarting_session_should_restore_the_websocket_control_channel`.
- Oboe DeviceNotAvailable maps to local output-session recovery, not network link-loss.

### Remaining / parked
- Correct platform boundary: Oboe's current guide says AAudio route changes disconnect streams before Android API 37; the existing disconnect recovery path covers that implementation path. Do not keep describing API 26–36 as a known same-device-set blind spot.
- API 37+ may keep the stream alive when a route change preserves the audio configuration and signals `AAudioStream_routingChangedCallback`. Not integrated.
- Three approaches assessed: (1) wait for a current maintained Rust wrapper; current published `oboe` Rust crate is 0.6.1 and documents no route callback setter; (2) fork/update the Rust wrapper, Oboe native library and FFI bindings to Oboe 1.11.0; (3) retain current AAudio disconnect recovery and park the API-37-only same-config case. Selected #3 until there is API-37 hardware / a stable binding that makes the cost justified.
- Physical Windows output endpoint and Android speaker/wired/Bluetooth route tests remain unperformed.

## #25 — WASAPI format conversion and resampler

### Fixed in current source; CI passed on exact SHA `26c8323`
- **Capture-thread input allocation:** `remainder` had only ~two FFT blocks of capacity but the API accepts a ring-sized input packet; `extend_from_slice` could allocate during capture. Now capacity is maximum design-bound samples plus one partial FFT block (checked arithmetic). Test: `should_not_grow_staging_or_output_buffers_on_a_full_ring_packet`.
- **Unknown format misdecode:** parser treated every non-float WAVEFORMATEXTENSIBLE GUID as PCM. It now accepts only the PCM and IEEE-float subformats / legacy tags, rejecting unsupported tags and incomplete extensions. Tests cover PCM acceptance, unsupported GUID and truncated extension.
- **Capture discontinuity left stale filter state — now fixed:** WASAPI GetBuffer returned flags, but DATA_DISCONTINUITY was not handled even though CaptureResampler::reset() existed. The packet path now resets the converter before processing a discontinuous packet. `resets_resampler_only_when_wasapi_reports_data_discontinuity` proves a SILENT-only packet does not reset, and output after a discontinuity matches a newly constructed resampler.
- Existing channel-mask-aware downmix and sample-rate conversion remain intact.
- CI on `a6e2c2c` failed before backend tests at Rustfmt only; a GUID constructor's line wrapping was corrected in `0f4e032`. CI on `0f4e032` has Android backend success and was running Windows Volume Reader Tests; Windows and Android builds succeeded. Current CI Validation `47505051800` and Test Builds `47505045658` target source head `26c8323`; both were in progress at this handoff. CI attempts on `62b2b5f` and `4b99fa4` stopped at Rustfmt; the latter still had one extra blank line before the new test module. `26c8323` removed that newline at the uniquely located target marker. Do not claim green until current runs complete.
- Physical driver layouts, clock drift and audible quality still need the unified Windows acceptance pass.

## #26 and remaining non-microphone acceptance

- Android foreground-service playback and wake/Wi-Fi lock path exist. Source review found no code change justified: Activity unbind/recents swipe does not stop the started foreground service; explicit pause/stop releases locks. Screen-off, Doze and OEM battery policy still need device validation. `START_NOT_STICKY` does not guarantee process-death restart.
- Tasks #1–#7 and #19–#23 have source/automated coverage; physical gain/mute/keepalive, latency calibration, congested Wi-Fi, reconnect, loss/reordering, AP/hotspot and route tests remain. #20 link-loss recovery policy is 2 s probe interval / 2 s request timeout / 60 s budget; a separate 5 s HTTPS fallback probes when WebSocket control heartbeats stop. These mechanisms serve different failure cases.

## #18 — frame tuning held

Production Opus frame duration remains 10 ms. Encoder-only benchmark is not end-to-end evidence. Do not change the packet contract until sender/pacer/receiver/jitter/decode and device evidence all agree.

## Unified acceptance

No physical Windows/Android playback acceptance is recorded. Run one combined acceptance after non-microphone code and automation are stable; do not ask for fragmented preliminary tests. Microphone (#8–#17, #21) remains last.


## First-release source closeout — `b66ba18`

- Reconnect restores persisted Gain + Match PC before stream creation; restore failure aborts connection. Tests assert ordering and initial volume.
- New PC handshake replaces prior gain/mute; missing PC-volume capability clears previous host state.
- Gain dB and persisted preferences are finite/type/range checked; remote PC level is clamped to 0…1. Invalid levels become unknown while a true PC mute remains active.
- Keepalive U16 midpoint is 32768; endpoint uses CPAL DeviceId; mute read errors fail closed.
- First-run welcome and duplicate-instance popups removed. Keepalive emits digital silence only.
- Latency history records full path estimates only when valid UDP RTT exists.
- CI `47532080793` and Test Builds `47532076638` both succeeded on this SHA.
- Remaining release gate is one combined Windows + Android physical acceptance pass; see `docs/FIRST_RELEASE_ACCEPTANCE.md`.

## Known parked platform limit

#24 API 37+ same-configuration AAudio route changes can keep a compatible stream open and require `AAudioStream_routingChangedCallback`. Rust oboe 0.6.1 lacks a setter. Three approaches assessed; native-wrapper fork parked. Keep this limitation explicit for API 37+ devices.


## 2026-12-06 — release-scope and Android Wi-Fi lock audit

- **Microphone exclusion was not enforced in source** despite the written scope. `PhoneMicrophone` was mounted in `AppShell`; Android manifest had RECORD_AUDIO and microphone FGS; Tauri commands invoked native capture; Windows bootstrap spawned the reverse-mic listener on TCP 17878.
- **Fixes:** `99e38adc` removed the live UI mount, replaced Tauri command bodies with explicit deferred stubs, removed the Windows listener spawn/module export, and removed Android recording/microphone FGS permissions/type. `62296432` corrected the exact Rustfmt differences identified by CI. Existing prototype files remain dormant for later iteration.
- Windows artifact README was corrected in `ad5b2e6`; it now describes PC-to-Android playback only and no longer instructs users to configure VB-Audio for deferred microphone input.
- **#26 Wi-Fi lock policy:** `cd8da28` acquires both WIFI_MODE_FULL_LOW_LATENCY and WIFI_MODE_FULL_HIGH_PERF on API 29–33; API 34+ uses LOW_LATENCY only because HIGH_PERF aliases to LOW_LATENCY. Android docs state LOW_LATENCY is only active with an AP, screen on and app foreground. HyperOS screen-off scheduling still requires device measurement.
- **Validation:** CI `47545107928` was pending and Test Builds `47545102147` was in progress for exact SHA `cd8da28debc7aacc36d8d2a61bd81fdcd435e205` at this handoff. No artifact ID or success is claimed yet.
- **Remaining:** finish exact-SHA CI/build, then one coordinated physical acceptance of all 15 non-microphone tasks. Xiaomi 13 Ultra / HyperOS 3 is a target but has not been tested.


## 2026-12-06 — release candidate build and CI gate closed

- **Closed (automated):** exact PR head `1c8c0c0892d14bff2794907661365d14d379d157`, source SHA `cd8da28debc7aacc36d8d2a61bd81fdcd435e205`.
- CI `47545465366` SUCCESS; Test Builds `47545459429` SUCCESS. Windows and Android build jobs both passed. Artifact IDs: Windows `15943247497`, Android `15943815112`, Opus `15943477033`.
- **Still open:** physical Windows/Android acceptance, especially Xiaomi 13 Ultra / HyperOS 3 screen-off behaviour, network transition/reconnect, volume/mute/keepalive, route switching, packet loss/jitter audible quality and latency calibration.
- **Packaging limitation:** Android package is a 292 MiB debug APK due retained native debug symbols; no release signing keystore available. It is suitable for functional test, not optimized release/performance measurement. Windows build is a portable EXE folder, not MSI.
- **Do not claim:** signed stable release, handset compatibility proven by install test, acoustic latency measured, or physical acceptance complete.

## 2026-12-07 — active gaps after PR #7 head `20646548`

### Automatic multi-server choice — implemented (supersedes this historical 2026-12-07 checkpoint)
- Implemented in the current application source SHA `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`: candidates are restricted to previously paired PC identities, probed concurrently using the HTTPS control endpoint, ranked by measured probe RTT, and connected in order with fallback if a candidate becomes unavailable.
- Frontend regression tests passed in the 344-test / 36-file suite on the exact source lineage. Tests cover paired-only selection, fastest measured probe RTT, no saved last-PC pointer, fallback to the next candidate and rejection of unpaired PCs.
- This is **control-plane RTT**, not actual UDP audio RTT or guaranteed lowest ear-to-ear latency. Physical multi-PC, DHCP and AP-switch acceptance remains outstanding.

### Physical acceptance and formal release
- Physical Windows + Android acceptance remains 0/15; Xiaomi 13 Ultra / HyperOS 3 untested.
- No public v1.0.0 tag or Release. Android release keystore status unconfirmed; formal GPG signing/updater generation remain unrun.
- #24 API 37+ same-configuration AAudio routing callback remains parked; #18 production frame duration stays 10 ms pending full-path evidence.
- Current exact PR head CI and Test Builds are green; do not confuse this with physical acceptance.

## 2026-12-07 — current blockers

### Frontend formatting gate
- Latest code SHA `415a544`, CI run `47776013103`: Frontend Checks fail at `bun run format:check` on `src/controllers/connection-controller.ts`.
- TypeScript compile did pass as part of the Android Tauri build (the job reached Gradle), but frontend unit tests were not executed.
- Do not mark new multi-server selection tests as passed until the format gate is fixed and test suite runs.

### Android build still running
- Test Builds run `47776013086`: Windows MSI install/launch/uninstall passed; Android Universal/ARM64 job remained in progress at last check. Emulator gate has not run on this SHA.

### Other release gaps
- Multi-server selection source exists, but unit-test execution and physical network validation remain.
- No public v1.0.0 tag/Release. Android keystore and GPG secrets are unconfirmed.
- Physical Windows + Android acceptance remains 0/15. #24 API 37+ same-configuration AAudio callback remains parked.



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


## 2026-12-08 current release blockers

### Physical acceptance — blocks stable release
- **State:** 0/15 task groups recorded as physically accepted. CI and emulator tests are green, but no real Windows PC + Android handset end-to-end playback/network test is recorded.
- **User impact:** Actual audible quality, Windows gain/mute propagation, keepalive audibility, screen-off reliability under OEM battery policy, route switching, network handover and acoustic latency remain unknown.
- **Next:** One coordinated physical acceptance pass using `docs/FIRST_RELEASE_ACCEPTANCE.md`; record exact device/build/network and PASS/FAIL/NOT TESTED per group.
- **Blocks other work:** Does not block documentation or code review; blocks public stable release under the project's acceptance policy.

### Android AudioFocus ducking — scope gap, not silently complete
- **Evidence:** `GemaCastService.kt` handles `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` by doing nothing and mixing notification audio over the stream. No dedicated AudioFocus/ducking test exists.
- **User impact:** If the user expects Audio-Go playback to lower during notification/other-app interruptions, it currently will not do so through this callback.
- **Scope:** Not included in the fixed 15 tasks. Do not count as a completed feature or silently add it to the denominator. Requires explicit behavior specification before implementation.
- **Blocks:** Stable release only if the user confirms ducking is a first-release requirement; physical acceptance already blocks release regardless.

### Production signing — unverified
- **Evidence:** Formal workflow expects Android keystore secrets and GPG private key/passphrase matching fingerprint `39CC5E917268B9C8BCDF8808CD07F0895F742E6F`. No formal Release run has verified them.
- **User impact:** Current APKs are debug/test builds and cannot be represented as signed production APKs.
- **Next:** Formal release workflow after physical acceptance; it keeps the Release Draft until signed assets, Windows/Android installer gates, GPG signatures and updater metadata succeed.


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


## 2026-12-08 — exact PR-head validation

- PR head `4849b137660e9e330a27cdba5bbc40b107ef6e9d`, application source `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- CI `48025615054`: SUCCESS; all seven jobs passed.
- Test Builds `48025615062` attempt 2: SUCCESS. Attempt 1 hit Maven Central HTTP 429 for Kotlin 2.0.21; Android-job-only rerun passed, and both Universal/ARM64 APKs plus emulator lifecycle gate completed.
- Artifact IDs: Windows x64 `16151984162`; MSI `16151448843`; Android Universal `16155346607`; Android ARM64 `16153693916`; Opus benchmark `16151879865`.
- No physical acceptance (0/15), no public Release/tag. Android keystore and GPG secret availability remain unverified. API 37+ same-configuration routing callback remains parked.
- Source review of discovery, network identity, Windows volume read/propagation, route restart and Android FGS/lock lifecycle found no reproducible defect requiring a code change in this session.


## 2026-12-08 — Maven Central / Gradle throttling mitigation

- Evidence: Test Builds run `48025615062` attempt 1 failed at Gradle dependency resolution because Maven Central returned HTTP 429 for Kotlin 2.0.21 artifacts across three attempts separated by 25 seconds. Rerunning only the failed Android job later passed without source/test changes.
- Next full exact-head build `48033540789` then passed on its first attempt, including both APKs and emulator lifecycle.
- Mitigation in the current candidate: both Test Builds APK tasks and both formal Release APK tasks now retry up to three times with 60-second then 120-second backoff. No retry bypasses the final failure.
- Release signing and installer gates remain fail-closed; no formal signing run or physical acceptance is implied.


## 2026-12-09 — current release gates

### Physical acceptance — remains the principal release blocker
- **State:** 0/15 first-release task groups physically accepted. CI, Windows MSI cloud install/launch/uninstall, Android APK builds and API 31 x86_64 emulator lifecycle are green; none is a physical PC + handset audio acceptance.
- **Still required:** real Windows audio volume/session/mute/keepalive; Android independent playback/gain; actual audio continuity and calibrated latency; network/AP/hotspot transition and DHCP change; two paired PC selection/fallback; screen-off/OEM Doze; output-route changes; packet-loss/jitter audio; supported capture formats.
- **Next:** one coordinated pass using `docs/FIRST_RELEASE_ACCEPTANCE.md`, recording device/OS/build/source SHA and PASS/FAIL/NOT TESTED.

### Release signing — unverified
- No formal Release workflow run. Android keystore and GPG secret availability remain unknown; do not infer they exist from successful Debug APK generation.
- No `v1.0.0` tag and no public Release. Release workflow remains intended to fail closed until signed assets, installer tests, signatures and updater metadata pass.

### Known parked limits / out-of-scope issue
- #24 API 37+ same-configuration AAudio route callback remains parked; pre-37 stream-disconnect recovery is covered. No API 37 physical device evidence.
- AudioFocus `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` is a no-op, but ducking is outside the fixed 15-task first-release scope. Do not silently count it as an incomplete scoped task.
- Process death is not guaranteed to restart Android playback: service uses `START_NOT_STICKY`.

### PR hygiene
- PR #7: open, non-draft, mergeable and `clean`; head `deac92e0b050b7766f34ad76ba11d1a28f790559`.
- PR #6: open, 8 commits ahead of main; diverged from PR #7 (PR #7 has 88 commits ahead of the common main base and does not share PR #6's commit ancestry). It touches overlapping validation, emulator, microphone-removal and service files; do not merge it wholesale or close it before a path-by-path final diff review.
- PR #4: open Draft, `dirty`, based on a stale commit rather than current `main`; do not merge wholesale (USB/ADB paths and microphone work are not in first-release scope).


## 2026-12-09 — latest status

- CI `48116772158`: SUCCESS 7/7. Test Builds `48116772197`: SUCCESS 3/3, including Windows MSI tests, both Android APKs and API31 emulator lifecycle.
- Artifacts: Windows x64 `16194510226`; MSI `16191858828`; Android Universal `16194705420`; Android ARM64 `16192164056`; Opus `16192063675`.
- PR #6 closed as superseded by #7 without merge. PR #7 has no formal review submissions; review/merge is still outstanding.
- Physical acceptance 0/15; formal signing unverified; no tag/public Release.


## 2026-12-09 — current blockers

1. **Physical acceptance (0/15):** no real Windows + Android handset result is recorded. Volume/mute, routes, Wi-Fi/AP changes, DHCP IP change, reconnect/fallback, jitter/loss, capture conversion, latency calibration and screen-off/Doze remain NOT TESTED.
2. **Recents dismissal:** automated AVD gestures failed to remove the task after multiple distinct approaches. Stop further gesture guessing in CI. The Home/background lifecycle test passes; real Recents swipe and FGS continuity must be checked on the physical phone.
3. **Signed Release:** no tag or public Release. Previous Release workflow failed before signing/publishing. Android keystore/GPG secret availability has not been verified.
4. **ExitRequested path:** code to query native playback-service state and veto exit while playback is active exists, but the current Home-background emulator check does not directly exercise that path.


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


## 2026-12-09 — final release gate reconciliation

- Application source b2cea6544a7e95ff72e3c78e342d9754751a724f. CI 48282632161 SUCCESS 7/7; Test Builds 48282632544 SUCCESS 3/3. No active automated blocker remains on this exact source.
- Windows MSI, Windows portable, Android Universal/ARM64 debug APKs and Android emulator lifecycle all passed.
- Physical acceptance remains 0/15. Required real PC + handset audio, Wi-Fi/router/hotspot/DHCP, multi-PC physical failover, volume/routes, screen-off/Doze/OEM policy, packet loss/jitter and measured ear-to-ear latency are not established by cloud testing.
- Android keystore and GPG signing credentials have not been verified. No signed public Release exists. PR #7 still needs protected review/merge.
- PR #4 is Draft and contains microphone/reverse-microphone and USB/ADB paths; do not merge wholesale.
