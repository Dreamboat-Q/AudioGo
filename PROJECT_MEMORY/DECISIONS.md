# Technical and product decisions

Last reconciled: 2026-12-05

| Decision | Rationale / constraint |
|---|---|
| Windows + Android are the only delivery platforms | User explicitly excluded other platforms |
| Microphone is last | Playback path and all non-microphone reliability work take priority |
| Unobtrusive/no custom status UI | User does not want mute flashes, badges, tray/status prompts, or state indicators |
| Dedicated render-session keepalive, not samples injected into captured PCM | Keep Audio-Go's render session alive without contaminating phone audio; verify actual output path |
| Digital silence for current integration keepalive | Integration implementation uses F32/I16 zeros and U16 midpoint; do not confuse with older main-branch 20 Hz pilot tone |
| Windows endpoint gain and Audio-Go session gain are distinct | Application Loopback is treated as pre-endpoint-volume; endpoint dB is converted to linear gain and combined with process session gain |
| Android Match Volume With PC gates synchronized PC gain | Preserve independent phone playback control when matching is disabled |
| Latency must be labelled as an estimate | RTT/2 is an assumption; PC capture/encode and final DAC/Bluetooth latency are not measured |
| Adaptive quality degrades quickly and recovers with hysteresis | Reduce encoding pressure under sustained CPU/queue/drop stress without oscillation |
| Do not merge adaptive PR wholesale into integration | Branch ancestry and integration changes differ; selectively port reviewed commits/files |
| Preserve third-party license notices | LAN Audio MIT; Audio Share Apache-2.0; AudioRelay proprietary (behavior reference only) |
| Physical-device acceptance is a separate gate | CI and APK/EXE build success do not prove real playback behavior |
| Android OS foreground notification differs from app-added status UI | OS service requirements may constrain notification removal; verify rather than promise |

## Known technical details
- Integration `session_keepalive.rs`: CPAL render stream writes digital silence (F32/I16 zeros, U16 midpoint), retries/rebuilds on relevant failures/device changes.
- Older `main` implementation used a low-level 20 Hz pilot tone. Do not assume the branches are identical.
- Windows watcher reads default endpoint master level in dB and Audio-Go session scalar; endpoint dB is converted to linear amplitude gain before combination.
- Adaptive code on `work/audio-go-adaptive` includes CPU EWMA/trend prediction, three pressure tiers, queue/drop signals, and slower recovery hysteresis. Inspect exact source before porting; branch snapshot includes Windows process CPU sampling.
- Android playback service is intended to own playback independently of Activity; recents swipe should not disconnect. System foreground-service notification behavior is distinct from optional app status UI.

## 2026-12-04 — Connection transport policy

- Product transport is Wi-Fi/LAN wireless only. Wi-Fi hotspot is acceptable because the audio connection remains wireless.
- Remove USB cable, ADB-over-USB, USB tether/RNDIS, Ethernet tether, and all other wired phone-to-PC transport paths end-to-end; no fallback or debug mode.
- Additional wireless transports are not approved unless one-time setup and unattended persistence/reconnect are demonstrated, and the user explicitly approves them.
- Manual IP entry may remain as a Wi-Fi/LAN discovery alternative only; it does not justify a wired transport.


## 2026-12-05 — Fixed Wi-Fi-only mobile connection API

- Removed the mobile settings/store/persistence/Tauri connection-mode selector and discovery mode parameter. Network state exposes `wifiAvailable`, not a list of selectable modes.
- The shared `ConnectReq.mode` serialization field remains fixed to `ConnectionMode::Wifi` so updated phones continue to interoperate with existing Windows desktop builds. It is protocol compatibility only, not a user setting or alternate path.
- `NetworkLinkDetector` now detects from the client IP; it no longer accepts an unused connection-mode parameter.
- Android Wi-Fi hotspot detection accepts P2P tether interface patterns only when the local interface owns gateway IPv4 `.1`; an ordinary P2P client is not enough.


## 2026-12-05 — Opus frame benchmark and latency candidate policy

- Added a reproducible Windows CI benchmark for 2.5, 5, 10 and 20 ms Opus frame durations. It measures encoder call wall-time distribution, packet rate, payload size and estimated IPv4/UDP overhead; it is not an acoustic/end-to-end latency test or an OS CPU counter.
- Keep the production transport at 10 ms. Do not make a production frame-size change based on encoder-only measurements because capture aggregation, pacer deadlines, loss/PLC sequence accounting, PCM reassembly and decoder buffering share the 10 ms contract.
- Preserve 2.5/5 ms as future experimental lower-packetization candidates until a full-path compatibility design and unified physical-device tests show whether the latency benefit is real and stable.

## 2026-12-05 — Android output-route detection scope

- Added AudioManager.registerAudioDeviceCallback in the Android service to observe output-device inventory additions/removals, debounce them, and silently request a playback-session rebuild. The service defers the rebuild while playback is paused. No app-authored status UI or extra notification was added.
- This is a compatibility fallback, not complete active-route observability. An available-device set can remain unchanged while Android changes the stream's routed device.
- Android NDK documents AAudioStreamBuilder_setRoutingChangedCallback as available since API level 37. Oboe's guide states that before API 37 route changes disconnect AAudio streams; API 37 can issue a routing callback when the stream configuration remains compatible. The current project uses Android compile SDK 36 and Rust oboe crate 0.6.1, so a complete API-37 path would require an SDK/NDK and native Oboe/Rust bridge upgrade. Do not claim the Kotlin fallback catches every route change.
- References: https://developer.android.com/ndk/reference/group/audio#AAudioStreamBuilder_setRoutingChangedCallback ; https://github.com/google/oboe/blob/main/docs/FullGuide.md#handle-routing-changed-event ; https://github.com/google/oboe/releases/tag/1.11.0 ; https://docs.rs/crate/oboe/0.6.1

## 2026-12-05 — Long-running work and CI execution boundary

- GitHub Actions in this repository validate commits and produce builds; they do not create subsequent code changes or keep a coding agent alive after a conversation turn ends.
- ci.yml has same-ref concurrency with cancel-in-progress enabled. A newer push may cancel an older PR validation. Batch coherent code changes and avoid mid-run pushes unless required to fix a real issue.
- Use atomic code + memory checkpoints and record the next concrete action, exact SHA, CI/build run IDs and artifact IDs. Never describe workflow completion as automatic development continuation.


## 2026-12-05 — Android route rebuild control-channel preservation

- The route-rebuild path calls `AudioService::restart_session()`, which delegates to `TokioSessionManager::start_session()`. That manager tears down the previous session and aborts its tracked WebSocket task before creating the new audio stream.
- The previous route handler did not call `establish_websocket()` again. This could restore audio while silently leaving PC volume/mute updates and the control channel disconnected.
- Commit `80eb76020e33f9a947eaeb5bf0b43506ddd2f053` now preserves the prior session's target IP/device ID and starts a new WebSocket control task after the local playback session rebuild succeeds. Added a Rust service test asserting the control task is restarted.
- CI Validation `47492456531` and Test Builds `47492452352` were pending/in progress on the exact commit at checkpoint.
- Remaining #24 risks: Android service route events are still relayed through a Tauri `service-command` event and JS listener; behaviour with the Activity/WebView removed has not been accepted. The API-37 AAudio routing callback is not exposed by the current Rust `oboe` 0.6.1 binding.


## 2026-12-05 — Adaptive PR scope filter

- The approved Audio-Go transport scope is wireless Wi-Fi/LAN only. PR #4 (`work/audio-go-adaptive`) currently contains Opus adaptation across Wi-Fi UDP and USB/ADB TCP senders; it is not eligible for wholesale merge.
- If adaptive bitrate/complexity logic is reused, port only the Wi-Fi/LAN UDP implementation, inspect all callers for residual USB/ADB paths, and retain the MIT-derived attribution and license notice. Do not introduce USB/ADB as a transport or recurring setup dependency.

## 2026-12-06 — Android Wi-Fi lock policy

- On API 29–33, acquire both `WIFI_MODE_FULL_LOW_LATENCY` and `WIFI_MODE_FULL_HIGH_PERF`: Android documents LOW_LATENCY while foreground/screen-on and HIGH_PERF otherwise.
- On API 34+, do not acquire HIGH_PERF because Android aliases it to LOW_LATENCY, which retains screen-on/foreground restrictions. This avoids a redundant lock without falsely promising screen-off low latency.
- Both locks are released with playback locks on pause/stop/destroy. HIGH_PERF is limited to active playback and older API levels.
- This is an evidence-based platform policy, not Xiaomi-specific proof. Xiaomi 13 Ultra / HyperOS 3 screen-off network stability must be physically measured.


## 2026-12-06 — Failed-release rollback policy

- Preserve the committed version bump on release failure. A failed release does not invalidate the target version; it should remain retryable after the failed gate is fixed.
- Rollback may delete only an unverified Draft Release and its corresponding tag. It must independently verify the Release is still a Draft; if the Release is public or API state cannot be determined, fail closed and preserve it.
- Do not create a rollback branch or PR with `GITHUB_TOKEN` when repository policy disallows Actions-created PRs. Do not mutate main or version files from the rollback job.
- Treat `git ls-remote` exit 2 as “tag absent”; any other non-zero status is a lookup error and must not be reported as successful cleanup.


## 2026-12-06 — MSI registry component scope

- Do not mix HKCU per-user resources and HKLM per-machine resources in one WiX component (ICE57).
- For the Audio-Go per-machine MSI, keep the HKCU `Installed` marker and its cleanup in `CleanupRegistryUser`; keep the HKLM remembered `InstallDir` value and cleanup in `CleanupRegistryMachine`.
- Preserve the HKLM `InstallDir` keypath because the remembered install-folder search reads it. Validate custom-path install, normal install, remembered path cleanup and full uninstall after splitting.


## 2026-12-06 — Android background-service and deferred microphone policy

- A media-playback foreground service may own a separate Wi-Fi MulticastLock for the active session, including PAUSED, so background mDNS discovery/link recovery remains possible after MainActivity releases its visible-screen lock. Release it on STOPPED and service destruction; do not confuse it with the high-performance Wi-Fi lock or promise Doze immunity.
- Test this lifecycle with a DEBUG-only intent hook, never a user-visible status UI. Signed Release APK smoke tests must use a separate script that does not invoke the debug hook.
- Keep microphone capture out of v1.0.0: remove dormant prototype files and do not add RECORD_AUDIO or microphone foreground-service permissions.
- Keep transport documentation aligned with Wi-Fi/LAN-only scope; do not describe USB/ADB as a supported adaptive-codec sender.


## 2026-12-06 — Android emulator acceleration policy

- On GitHub-hosted Linux runners without KVM, use the emulator action's `ANDROID_I_WANT_MY_TCG=yes` opt-in for QEMU TCG.
- Do not also set `disable-linux-hw-accel: true`: that forces `-accel off` and prevents the emulator from starting. Verify actual launch logs show a TCG path and ADB device registration before treating emulator tests as running.

## 2026-12-07 — DHCP-safe discovery and stable reconnect

- Auto-connect on app open targets the last paired PC by stable deviceId, not by a saved IPv4 address. This is safer than selecting the lowest-RTT unknown server and avoids silently pairing to an unintended PC.
- Local discovery combines mDNS, UDP Presence broadcasts and Android subnet probing. PC and phone network changes should refresh discovery; no static IPv4 address is required.
- Manual-IP entry is a fallback only. A successful probe must persist the actual PC identity returned by the server, so later DHCP changes can be resolved to the same PC.
- Link-loss recovery must discard stale IP cache and reconnect only from a fresh discovery event. It must not override user-requested pause/suspension.
- mDNS service registration must use ServiceInfo::enable_addr_auto() with no hard-coded/unspecified address, allowing mdns-sd to update host addresses automatically. The listener selects a usable IPv4 because the downstream connect path is IPv4-based.
- The app's mDNS discovery is local-link only; VLAN/router boundaries and AP client isolation are outside the automatic discovery guarantee.