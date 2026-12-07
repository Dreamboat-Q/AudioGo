## 2026-12-07 — current blockers and resolved issues

### Active blockers / gates

1. Android packaging and emulator gate: Test Builds 47745741134 Windows job passed; Android Universal/ARM64 APK job is still running. Emulator install/launch/foreground-service multicast-lock/uninstall gate has not yet run on exact head b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4.
2. Physical network acceptance: DHCP IP changes, AP/hotspot transitions, phone network changes, packet loss and screen-off/Doze must be tested on real Windows + Android hardware. Xiaomi 13 Ultra / HyperOS 3 remains NOT TESTED.
3. Formal Release: no public tag/Release exists. GPG signing has not been executed on a successful Release run; Android keystore secret availability is not yet confirmed. Do not publish unsigned artifacts.
4. mDNS/UDP field behaviour: source and unit tests pass; mDNS is link-local and cannot cross VLAN/router boundaries. AP client isolation can block local discovery. Physical DHCP transition test remains open.

### Resolved / evidence-backed

- Android emulator APK path and TCG/KVM setup: absolute workspace path, KVM permission preflight and TCG fallback committed; current emulator gate pending.
- Android multicast-lock assertion: replaced dumpsys name grep with app-owned MulticastLock.isHeld; prior emulator run 47734124051 on SHA de4ec4721b925902a67bb326e539caf3e78ffef5 passed lifecycle checks.
- WASAPI packed signed 24-bit decode: sign extension and 2^23 normalization committed; Windows workspace tests pass.
- DHCP stale-IP reconnect: drops stale cached address and waits for fresh stable-device-ID discovery; frontend regression tests pass.
- Manual IP pairing: stores real PC identity from probe response, not manual-IP pseudo-ID; frontend regression passes.
- mDNS DHCP advertisement: mdns-sd 0.19.2 dynamic address mode and IPv4 selection committed; Rust tests pass.
- Windows MSI: 0 WiX warnings; custom install, launch, firewall, uninstall and user-rule preservation pass on current head.
- Previous release blockers: damaged Android icon source, old MSI firewall assertion and unauthorized rollback PR creation have been remediated in PR #7. Do not repeat old investigations without new evidence.

### Policy

- Do not bypass main protection or merge PR #7 until exact-head CI and all required Test Builds/emulator gates pass.
- Do not merge PR #6 wholesale; microphone scope remains deferred.
- After three genuinely different approaches to a blocker, record and move to another independent task.

## 2026-12-06 — v1.0.0 release blockers (live)

### Release run 47600323899 — failed; cleanup completed but rollback job failed
- Android release APK build failed because damaged xxxhdpi PNG icon inputs reached AAPT2.
- Windows MSI build passed; MSI installation test failed because the old firewall-rule assertion did not recognize the installed rules.
- Installer gate failed; Android APK install test, GPG signing and updater generation were skipped. Do not infer Android/GPG secrets are missing; those steps were not reached.
- Old rollback deleted the draft/public Release and v1.0.0 tag, then incorrectly reverted the first-release baseline to 0.0.0 on isolated branch `rollback-1.0.0`. PR creation was denied. Main remains 1.0.0 and the rollback branch is not merged.
- Current GitHub tag list is empty; Release lookup for v1.0.0 returns 404.

### Current remediation path: PR #7
- Android icons regenerate from canonical `assets/logo.svg`; prior PR #7 Test Builds log confirmed icon generation and both Universal/ARM64 APK builds succeeded.
- Windows MSI install/launch/uninstall passed on prior PR #7 head, including LocalSubnet TCP/UDP firewall rules and preserving a user-created rule.
- Prior emulator test failed only because it searched a relative path after emulator action context changed. Follow-up commits use absolute workspace path and a POSIX-safe single-shell command; formal Release action now uses an absolute script path too.
- Exact latest PR #7 CI `47656718234` and Test Builds `47656718186` are running after the Android FGS/multicast test port and deferred-microphone cleanup; wait for every job before merge.
- PR #6 is a divergent alternative and should not be merged together with PR #7 without reviewing its extra changes.

### Remaining hard gates
1. Exact PR #7 CI and all Test Builds jobs green, including Android emulator install/launch/uninstall.
2. Merge PR #7 via protected PR flow.
3. Recreate annotated v1.0.0 tag against merged main through `publish-release-tag.yml` workflow_dispatch; then dispatch `release.yml`.
4. Verify signed Windows MSI, signed Android Universal + ARM64 APKs, package/version/permissions, Windows and emulator installs, GPG fingerprint/signatures, updater.json, release notes and public Release.
5. Physical Windows + Android Wi-Fi audio acceptance; Xiaomi 13 Ultra / HyperOS 3 remains NOT TESTED.

# Active blockers and next actions

Last reconciled: 2026-12-06 · Main SHA: `a587fc2d4a31eeb7cca1f22783350061785d1bde` · Current remediation PR #7 head: `480d02cd2b398f19d3accb49905eda08c39d6295`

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
