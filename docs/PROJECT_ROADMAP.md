# Audio-Go Feature Roadmap

This roadmap retains the historical 26-item index. **The first release contains exactly 15 tasks:** #1–#7, #18–#20 and #22–#26. Microphone #8–#17 and #21 are excluded and reserved for a future iteration; they do not count toward first-release progress or acceptance.

Status meanings:
- **Baseline**: capability already exists in the inherited project; verify it against the user's required behavior.
- **Partial**: some code exists, but behavior or acceptance testing is incomplete.
- **Not started**: no implementation found in the current repository snapshot.
- **Blocked**: implementation depends on a prerequisite or design decision.

## Delivery priority

1. Finish Windows volume/mute integration and validate the silent-stream keepalive; keep operation silent and unobtrusive with no status indicator.
2. Finish latency diagnostics and all non-microphone transport/playback reliability work: jitter adaptation, reconnect, network-interface changes, packet-loss recovery, route changes, and background playback.
3. Complete the Audio Share / LAN Audio / Audio Relay feature-gap audit and implement relevant non-microphone gaps.
4. Complete physical-device acceptance for the PC-to-Android playback path only after all other non-microphone code and automated checks are complete.
5. Microphone #8–#17 and reverse microphone transport #21 are outside the first release; they are not part of its task count, progress or acceptance.

## 1. Windows volume and mute integration

| # | Work item | Current assessment | Acceptance criteria |
|---|---|---|---|
| 1 | Windows system and Audio-Go app volume control the phone stream | Implemented in source; field acceptance pending | The PC reads default render-endpoint master dB and the Audio-Go process-session level, converts both to linear gain, combines them with mute state, and sends them to Android. Android applies PC state only when Match Volume With PC is enabled, preserving user gain. WASAPI loopback is pre-volume by default, so applying endpoint gain once is correct; verify target-driver behavior, startup/ongoing scaling, and reconnect resync on Windows hardware. |
| 2 | Android playback volume remains independently adjustable | Implemented in source; field acceptance pending | User gain remains independent and its ratio is preserved when PC volume changes or mute toggles; verify on Android hardware. |
| 3 | Separate Audio Gain control | Implemented in source; field acceptance pending | Gain is independent from PC master volume and Android system volume; no state overwrites another. Verify on hardware. |
| 4 | PC mute state synchronization | Implemented in source; automated tests passed | PC mute/unmute reaches connected phones; zero volume and mute remain distinct. System mute is synchronized as playback behavior only; no tray badge, flashing indicator, tooltip, or user-facing mute-status display is added. Verify real Windows transitions on hardware. |
| 5 | Digital-silence render-session keepalive | Implemented in source; automated sample-format tests passed | A dedicated CPAL output stream keeps the Audio-Go render session active using digital silence: F32/I16 zero samples and U16 midpoint samples. It does not play a pilot tone and is not mixed into phone PCM. Verify Volume Mixer session persistence, inaudibility, output-device changes, and background playback on Windows hardware. |

## 2. End-to-end latency

| # | Work item | Current assessment | Acceptance criteria |
|---|---|---|---|
| 6 | Main end-to-end latency number and graph | Implemented in source; field calibration pending | Main UI shows one path estimate from measured phone-buffer residence, RTT/2, and the granted Android output queue, with a rolling 60-reading sparkline. It is explicitly not labelled true ear-to-ear latency: PC capture/encoding and final DAC/Bluetooth delay are not yet measured. UI tests cover the estimate and history; validate against physical loopback/recording. |
| 7 | Expandable latency diagnostics | Implemented in source; field acceptance pending | The expandable breakdown separates phone buffer, estimated one-way network delay, RTT, jitter, and granted Android output queue. PC capture/encode, decode-stage, final DAC, and Bluetooth delay remain unavailable; measured values and RTT-derived estimates are labelled separately. UI tests cover expansion and the estimate disclaimer. |

## 3. Transport and playback reliability

| # | Work item | Current assessment | Acceptance criteria |
|---|---|---|---|
| 18 | Low-latency transport and frame tuning | Benchmark implemented; production stays at 10 ms pending end-to-end proof | Windows CI compares 2.5/5/10/20 ms Opus frame durations for encoder call wall time, packet rate, payload size and estimated IPv4/UDP overhead. This benchmark excludes capture, pacer, jitter buffer, decode and acoustic latency. Keep 2.5/5 ms as unadopted lower-packetization candidates; do not change the production 10 ms contract until the sender/receiver path and physical devices are validated. |
| 19 | Jitter monitoring and adaptive degradation | Implemented in source; first static review clean; field acceptance pending | Bounded IAT/history/gap windows, burst detection, target hysteresis/ramping and downward probing, starvation-floor decay, bounded WSOLA staging and concealment logic are covered by regression tests. No source edit justified in first static pass. Windows/Android CI/builds pass; congested-LAN and physical-device jitter/quality acceptance remain. |
| 20 | Disconnect recovery and automatic reconnect | Source + automated coverage; field acceptance pending | Link-loss recovery uses 2 s interval, 2 s per-request timeout and 60 s overall budget; tests cover recovery/device identity/budget/cancellation/no duplicate loop. The separate 5 s HTTPS fallback is only for missing WebSocket control heartbeats. Validate transient Wi-Fi/LAN loss and wireless auto-reconnect on physical devices. |
| 21 | Reverse microphone transport | Deferred — final microphone phase | A separate TCP listener on port 17878 carries fixed 20 ms 48 kHz mono PCM16 frames into a bounded 60 ms Windows output queue; authentication and real-network validation remain. Android retries transient TCP disconnects with a bounded reconnect delay, discards stale buffered frames, and reports reconnecting state; Windows accepts a replacement socket and cancels the previous client's blocked read so a half-open old connection cannot prevent recovery. |
| 22 | Wi-Fi/network-interface switching recovery | Multicast/interface refresh + mDNS lifecycle fix; CI validated | mDNS is owned by discovery JoinSet and starts only after UDP bind; stop/restart cancels it with UDP, heartbeat and subnet workers. CI/build on 26c8323 passed. Physical Wi-Fi/AP/hotspot/cellular transitions and discovery rebind remain. |
| 23 | Packet-loss detection and recovery | Source + automated coverage; first static review clean | Fixed 512-slot sequence jitter buffer, bounded 513-slot diagnostics history, reordering/late/duplicate handling, PLC/rebuffer, stream reanchor, bounded PCM assembly and separate local queue-drop counts are covered. No source fix justified in first static review. Physical loss/reorder/congestion and audible PLC quality remain. |
| 24 | Audio-device and Bluetooth route changes | Backend-owned recovery implemented; pre-API-37 AAudio disconnect recovery in place; API-37 same-config routing callback parked | Pre-API-37 AAudio route changes disconnect the stream and current local DeviceNotAvailable recovery handles that path. API 37+ can keep a compatible stream open and requires the routing-changed callback, not integrated because Rust oboe 0.6.1 has no setter and a native/wrapper fork is high risk. Physical Windows endpoint and Android speaker/wired/BT tests remain. |
| 25 | Sample-rate/channel conversion | Channel-mask-aware downmix + resampler hardened; CI/build green on 26c8323 | Preallocate max input + partial block; reject unsupported/truncated WASAPI formats; reset resampler on DATA_DISCONTINUITY while SILENT alone does not reset. Windows + Android backend CI and package builds passed. Physical driver layout, clock drift and quality remain. |
| 26 | Android locked-screen/background playback | Foreground-service/lock lifecycle source reviewed; field acceptance pending | Activity unbind and recents swipe do not stop the started foreground service; wake/Wi-Fi locks release on pause/stop. START_NOT_STICKY does not guarantee process-death auto-restart. Verify screen-off, Doze and OEM battery behaviour on physical Android devices. |

## 4. Future microphone iteration — excluded from first release

| # | Work item | Current assessment | Acceptance criteria |
|---|---|---|---|
| 8 | Phone microphone enable/disable | Partial | Android runtime permission, foreground-service capture, and a connection-screen start/stop control are implemented. Stop/restart races are guarded by closing in-flight sockets and stopping blocking AudioRecord reads; verify on a real device. |
| 9 | Microphone audio routing and focus arbitration | Partial | Microphone foreground-service lifecycle coexists with PC playback and releases on stop/task removal; explicit focus arbitration and input-route-change recovery remain. |
| 10 | Microphone gain | Partial | Android input gain is adjustable from -24 to +12 dB and is applied before transport; validate gain calibration and headroom on devices. |
| 11 | Limiter | Partial | A frame-peak limiter with a smoothed release bounds PCM16 output; tune attack/release and verify distortion/pumping on real speech. |
| 12 | Noise reduction | Partial | Selectable Android NoiseSuppressor effect with bypass and runtime active-state reporting; device coverage and CPU/latency cost remain to be measured. |
| 13 | Automatic gain control (AGC) | Partial | Selectable Android AutomaticGainControl effect with bypass and runtime active-state reporting; interaction with manual gain/limiter needs device testing. |
| 14 | Acoustic echo cancellation (AEC) | Partial | Selectable Android AcousticEchoCanceler effect with runtime active-state reporting; effectiveness depends on the Android audio route and available reference signal. |
| 15 | Microphone input mode selection | Partial | Exposes MIC, VOICE_COMMUNICATION, VOICE_RECOGNITION, CAMCORDER, and UNPROCESSED sources; verify actual routing/support on each Android device. |
| 16 | Input meters and clipping diagnostics | Partial | Android reports post-manual-gain/pre-limiter peak and post-limiter RMS, displays live meters, and warns when the signal approaches full scale; a peak-hold timer and device validation remain. |
| 17 | Windows virtual microphone output | Partial | Reverse PCM is rendered to VB-Audio Virtual Cable CABLE Input so Windows apps can select CABLE Output; the third-party driver is not bundled and real-device validation remains. |

## 5. Competitor audit and acceptance

Compare LAN Audio, Audio Share, Audio Relay, and Gemacast feature-by-feature. Record only capabilities that are relevant to Audio-Go's PC-to-Android use case, identify licensing constraints before copying code, and add any genuinely missing high-value capability as a separately numbered work item. Do not treat a competitor feature as implemented merely because it appears in a README.

## Current snapshot

- Baseline branch: `main`
- Snapshot before this roadmap: `e256d661b60d1b5d84ae2b213f365969172d0c35`
- A failing mute/unmute test fixture was corrected in commit `125e754a49992e9c3847594543151425a469041a`.
- Windows desktop capture uses the Application Loopback API (exclude Gemacast's own process tree) with CPAL fallback. The loopback tap is treated as pre-endpoint-volume by default; the endpoint master gain is therefore synchronized separately to Android.
- The PC app creates a persistent low-level render session with CPAL. The Windows reader obtains the Audio-Go process's Volume Mixer scalar and the default endpoint's master dB/mute state separately. It converts endpoint dB to linear gain, multiplies by the Audio-Go session gain, and sends the combined gain plus mute state to Android. The Android Match Volume With PC option controls whether this combined state is applied. This is based on the default pre-volume loopback tap; CPAL fallback paths still require a real-device double-application check.
- The keepalive uses a dedicated CPAL render session and emits digital silence only (F32/I16 zero samples; U16 midpoint samples), not a pilot tone and not samples injected into phone PCM. The Windows Application Loopback path excludes Gemacast's own process tree. Sample-format tests pass; Volume Mixer persistence, inaudibility, output-device changes, and physical background behavior remain to be verified.
- The volume watcher polls endpoint/session state every 250 ms while running and broadcasts only meaningful changes. Endpoint dB conversion and zero-volume handling have automated tests; no tray mute indicator or user-facing mute status is required.
- Windows and Android physical-device tests are separate acceptance gates; CI success alone does not satisfy them.


## Microphone implementation snapshot

- Adaptive-quality Draft PR #4 (`work/audio-go-adaptive`) is separate and includes USB/ADB TCP paths outside the approved wireless-only scope; do not merge wholesale. PR #2 is the active Windows + Android integration PR.
- Android capture: 48 kHz mono PCM16, 20 ms frames, runtime RECORD_AUDIO permission, microphone foreground-service type, peak/RMS readout, -24 to +12 dB input gain, frame limiter, selectable Android NS/AGC/AEC effects, and input-source selection.
- Windows receive: TCP 17878, TCP_NODELAY, fixed-size frames, bounded 60 ms ring buffer, CPAL output to VB-Audio Virtual Cable CABLE Input.
- Setup requirement: install VB-Audio Virtual Cable separately and set CABLE Input to 48 kHz stereo. Audio-Go does not bundle or install the driver.
- Still pending: calibration and real-device validation for gain/limiter/effects, audio-focus arbitration, effect latency/CPU measurements, and reverse-stream authentication. Android retries transient TCP disconnects, and Windows explicitly replaces the previous client socket; reconnect behavior still needs field validation.
- A `Test Builds` workflow packages a Windows x64 desktop executable and an Android arm64 debug APK on integration-branch updates or manual dispatch; physical installation/audio checks remain separate acceptance gates.

- Competitor review is recorded in `docs/COMPETITOR_AUDIT.md`; it distinguishes reusable MIT/Apache-2.0 sources from proprietary or unverified products and tracks feature gaps without copying code blindly.
