# Audio-Go — Compact Working Set

Updated: 2026-12-13
Repo: `Dreamboat-Q/AudioGo`

This is the durable capability and constraint map. Live SHA, PR state, run IDs and release state belong in `LATEST_HANDOFF.md` / GitHub, not duplicated here.

## Product contract
- First release supports Windows PC + Android only.
- Phone-to-PC transport is wireless Wi-Fi/LAN or phone hotspot. No USB cable, ADB, USB tether/RNDIS, direct Ethernet tether or other wired phone-to-PC path. A PC's ordinary Ethernet uplink to the router is not prohibited.
- First-time pairing requires explicit identity approval. Automatic reconnect is only for previously paired PC IDs; never silently trust an unknown host.
- No app-authored mute flash, flashing status light, Toast, tray popup or other extra state prompt. Android's mandatory platform foreground-service notification is separate.
- Microphone #8–#17 and reverse microphone #21 are deferred; do not re-enable mic UI, commands, listeners or permissions in v1.0.
- Production Opus frame duration remains 10 ms. Encoder-only benchmarks do not justify changing the capture/packet/pacer/decode contract.
- HTTPS discovery/control RTT is not ear-to-ear audio latency. Any displayed estimate must be labelled as such.
- CI, source review, packages, emulator runs and benchmarks do not establish physical-device acceptance.
- Maximum three materially different attempts per blocker, then document and switch route/workstream.

## First-release capability map
The source implementation groups are present (15/15 by the agreed checklist). This is not a claim of device acceptance.

| Task | Existing capability | Remaining qualification |
|---|---|---|
| #1 PC volume → phone | Windows default render endpoint gain/mute + Audio-Go process-session gain/mute are combined and sent to Android. New installs/missing settings match PC volume by default; an explicit saved OFF choice remains OFF. | Test master/app-session volume, mute/unmute and independent phone volume on physical devices. |
| #2 Android volume | Independent Android playback volume control. | Handset behavior and interaction with PC matching OFF. |
| #3 Audio gain | Separate software gain control. | Combined gain staging on actual devices. |
| #4 PC mute | Endpoint/app-session mute propagation and fail-closed handling. | Physical mute/zero-volume distinction and recovery. |
| #5 Keepalive | Dedicated render-session keepalive writes digital silence; does not inject pilot tone into captured audio. | Verify inaudible behavior, Volume Mixer persistence and output-device recovery. |
| #6 Latency graph | Main latency estimate and graph/history UI. | Calibrate against physical loopback/recording; no absolute ear-to-ear claim. |
| #7 Latency breakdown | Expandable estimate details; complete-path history only when required inputs exist. | PC capture/encode and final DAC/Bluetooth delay remain unmeasured. |
| #18 Frame tuning | Reproducible 2.5/5/10/20 ms Opus encoder benchmark. | Production remains 10 ms pending full-path evidence. |
| #19 Jitter/adaptation | Bounded IAT history/histogram/gap windows, burst detection, hysteresis, starvation-floor decay and bounded WSOLA staging are implemented with regression coverage. | Validate audible quality, bounded latency and recovery on congested physical Wi-Fi. |
| #20 Reconnect | Stable PC IDs, fresh discovery, paired-only candidate selection, measured control RTT ranking and next-candidate fallback. PR #13 removes the false gate on volatile `deviceRegistered=false`; authenticated certificate/trust verification remains. | Physical PC reboot, session expiry, DHCP change, AP/hotspot and Wi-Fi recovery. |
| #22 Network changes | UDP Presence + mDNS discovery, interface/multicast refresh and supervised discovery workers. | Real AP/hotspot/interface changes and DHCP recovery. |
| #23 Packet loss | Fixed 512-slot jitter buffer, reorder/stale handling, PLC/rebuffer/re-anchor and bounded PCM assembly. | Physical loss/reorder/click/gap quality and latency bounds. |
| #24 Output routes | Output-device inventory callback, route rebuild and WebSocket control-channel restoration; pre-API37 AAudio disconnect recovery. | API37+ same-config callback is parked pending evidence; physical speaker/wired/BT route tests remain. |
| #25 Format conversion | PCM format/channel mapping and resampling; invalid/truncated WASAPI format rejection; DATA_DISCONTINUITY resets filter state. | Driver-format, clock-drift and audible quality validation. |
| #26 Android background | Media-playback foreground service, playback wake/Wi-Fi locks, Activity exit protection while playback is active. | Physical Recents/Home/screen-off/Doze/OEM tests. Service is `START_NOT_STICKY`; OS process-death restart is not guaranteed. |

First-release scope is #1–#7, #18–#20 and #22–#26 (15 groups). The microphone backlog is excluded. No weighted overall percentage is defined.

## Durable technical cautions
- Pairing trust is the stored PC identity/certificate, not volatile Presence active-session membership.
- Automatic candidates must be in the locally paired-ID allowlist; connection handshake verifies the pinned PC certificate and durable trust. DHCP address changes must not replace identity.
- PC endpoint master gain and Audio-Go process-session gain are separate; combine their linear gain contribution and propagate mute state. Android applies synchronized PC gain only when `matchPcVolume` is enabled.
- Keepalive is a separate render session with digital silence; never add synthetic samples to captured PCM.
- Route inventory changes are a compatibility signal, not proof of active stream routing; do not claim API37 callback coverage with the current binding.
- Android foreground service and app-authored status UI are different. Do not add visible status behavior without approval.
- Android service uses `START_NOT_STICKY`; do not promise restart after OS process death.
- Production signing identity is project-owned GPG fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`; never use the inherited upstream key or expose secrets.

## Memory layout and operating rules
- `START_HERE.md`: smallest startup instructions.
- `LATEST_HANDOFF.md`: volatile current GitHub/release status and the next concrete action.
- `WORKING_SET.md`: this durable product/capability map; avoid live run IDs.
- `BLOCKERS.md`: active issues, root causes, attempts, failed routes, next proof and stop conditions.
- `TASK_TRACKER.md`: per-task source state and physical acceptance.
- `TEST_RESULTS.md`: exact-SHA CI/build evidence, job conclusions, artifact IDs/digests/expiry and failures.
- `SESSION_LOG.md`: short chronology for substantial sessions only.
- `DECISIONS.md`: lasting decisions and rationale.

After every meaningful code change, experiment, decision, test milestone or merge, update the relevant record immediately. Before handoff, inspect actual diffs/commits and audit: omitted work/failures, duplicate or superseded routes, branch dependencies, exact-SHA test evidence, weakened/skipped tests, scope drift, permissions/signing/licensing, user constraints, stale/contradictory memory and unproven physical acceptance. Compact wording incrementally; preserve unique root-cause/security/acceptance evidence. Never let a resolved issue remain in the active blocker queue.


## Release signing hardening — merged in PR #18
- Production v1.0.0 release was published after successful Android APK signing/verification, Windows MSI install/launch/uninstall, API31 emulator install/launch/uninstall, GPG signature generation, public-key export and updater generation.
- The merged asset-signing script explicitly selects the pinned `SIGNING_KEY_FINGERPRINT` with `--local-user`, verifies each detached signature, and requires GPG `VALIDSIG` to identify that pinned primary/signing key before upload. A CI regression forces an unrelated default key and checks tamper/wrong-fingerprint failure cases.
- v1.0.0 is immutable published history; do not retag, overwrite or re-sign its assets as part of future workflow hardening.


## 2026-12-16 — UI notification regression guard
- Android Back handling must remain silent: the first Back press re-arms the root route; a second press within the existing 2-second window closes the app. Never restore the app-authored “Press back again to exit” Toast.
- Routine connection/disconnection, source changes, pairing/settings outcomes and WebSocket state changes must not create app-authored Toasts or status prompts. Keep error state internally and preserve the existing updater UI where appropriate.
- The Android OS mediaPlayback foreground-service notification remains the required platform notification; it is not an app-authored Toast, mute indicator or status lamp.
