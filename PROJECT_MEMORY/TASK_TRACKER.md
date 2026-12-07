## 2026-12-07 — exact-head reconciliation

- First-release denominator remains 15 (#1–#7, #18–#20, #22–#26). Microphone #8–#17 and #21 remain deferred.
- Main remains a587fc2d4a31eeb7cca1f22783350061785d1bde. PR #4 Draft; PR #6 open; PR #7 open/mergeable at b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4.
- CI 47745741131: 6/6 SUCCESS. Test Builds 47745741134: Windows MSI build/install PASS; Android Universal/ARM64 build still in progress; emulator gate pending.
- Auto discovery: default autoReconnect true, last paired PC selected by stable deviceId; UDP Presence + mDNS + Android subnet probe; DHCP IP refresh; manual-IP fallback persists real PC identity; stale-IP recovery fixed.
- mDNS auto-address and IPv4 selection tests are included in Windows Cargo test (476 passed); physical DHCP/AP/hotspot tests remain NOT TESTED.
- Physical acceptance remains 0/15. Source/CI/package/emulator and physical audio acceptance must be tracked separately.

# Audio-Go task tracker

Last reconciled: 2026-12-07 · **First-release denominator: 15 tasks** (#1–#7, #18–#20, #22–#26). Microphone #8–#17 and #21 are future backlog only and excluded from progress/workload.

Status means source state only unless physical acceptance is explicitly recorded.

## Group A — Windows volume and mute

| # | Work item | Current status | Remaining acceptance |
|---|---|---|---|
| 1 | Windows system + Audio-Go app volume control phone stream | Source hardened; earlier CI/build passed on `b66ba18`; latest release-scope changes pending exact-SHA validation | PC endpoint + Audio-Go app-session gain combined; persisted Gain/Match PC restored before stream creation; failed restore aborts; missing handshake state clears previous host data. Windows Volume Mixer and actual device behavior remain for physical acceptance |
| 2 | Independent Android playback volume | Implemented | Verify independence from PC gain/mute on Android |
| 3 | Independent Audio Gain | Implemented | Verify independence from PC master and Android system volume |
| 4 | PC mute synchronization | Source hardened; automated tests + CI passed | Endpoint/app-session mute read errors fail closed; missing PC volume data clears previous host mute; mute and zero volume remain distinct. Verify real mute/unmute propagation on device |
| 5 | Silent render-session keepalive | Source hardened; CI/build passed on `b66ba18` | Exact U16 digital silence midpoint 32768; stable CPAL DeviceId endpoint switching; startup welcome/duplicate popups removed. Verify Volume Mixer persistence, inaudibility and output changes |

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

These 11 microphone tasks are deliberately excluded from first release and do not count toward its progress or acceptance. PR #7 removes the dormant reverse-microphone prototype files and related Android DSP tests from the first-release branch. Do not resume microphone implementation until a separate future microphone iteration is authorized.

## Group C — Transport and playback reliability (first-release tasks #18–#20, #22–#26)

| # | Work item | Current status | Remaining acceptance |
|---|---|---|---|
| 18 | Low-latency transport/frame tuning | Reproducible 2.5/5/10/20 ms Opus benchmark exists; production remains 10 ms | Full-path capture/pacer/jitter/decode proof before any frame-contract change |
| 19 | Jitter monitoring/adaptive degradation | Source + automated coverage; first static review found no source defect | Bounded IAT history/histogram/gap windows, burst detection, hysteresis/ramp/downward probing, starvation-floor decay, 500 ms concealment/recovery windows and bounded WSOLA staging were reviewed; corresponding regression tests exist. No code edit justified in this pass. Congested-LAN and physical jitter/quality validation remain |
| 20 | Disconnect recovery/reconnect | Source + automated tests; stable-device-ID DHCP recovery and manual-IP identity persistence added on PR #7 | Link-loss recovery drops stale address and waits for fresh discovery; reconnect uses same PC deviceId with its current IP. Existing 2 s probe / 2 s timeout / 60 s budget remains. Frontend tests cover DHCP address change, manual pairing identity and intentional suspension. Physical DHCP lease change and transient Wi-Fi loss remain |
| 21 | Reverse microphone transport | Deferred with microphone phase | Authentication/reconnect/device validation |
| 22 | Wi-Fi/network-interface switching | mDNS dynamic address auto-update + UDP Presence + subnet probe implemented; multicast/interface refresh covered by tests | PR #7 enables mdns-sd 0.19.2 enable_addr_auto() with empty initial address set, selects usable private IPv4, keeps UDP broadcast/subnet probe fallback, and holds Android multicast lock while foreground. PC broadcast addresses refresh with interface changes. Physical AP/hotspot/DHCP transitions and rebind timing remain |
| 23 | Packet-loss detection/recovery | Source + automated coverage; first static review found no source defect | Fixed-capacity 512-slot jitter buffer, reorder/stale handling, PLC/rebuffer/stream reanchor, bounded PCM assembly expiry, UDP sequence diagnostics and distinct local queue-drop accounting have regression coverage. No edit made absent a demonstrated flaw. Physical loss/reordering/PLC and bounded-latency checks remain |
| 24 | Audio output/Bluetooth route changes | Backend-owned recovery implemented; AAudio pre-API-37 disconnect path covered; API-37 same-config callback parked | Resolved: WebView dependency, duplicate restart, pause, stale-after-stop and lost-WebSocket cases. Before API 37, AAudio route changes disconnect the stream and local Oboe disconnect recovery handles them. API 37+ can keep compatible streams open and requires a routing-changed callback; Rust oboe 0.6.1 has no builder setter. Three options assessed; wrapper/native fork parked. Physical Windows endpoint + Android speaker/wired/BT checks remain. See CURRENT_STATUS/BLOCKERS |
| 25 | Sample-rate/channel conversion | Downmix/resample path and packed signed 24-bit WASAPI decode fix committed; exact-head CI passed | 24-bit samples are sign-extended and normalized by 2^23; tests cover negative full scale, zero, positive full scale and -1 LSB. Windows Cargo workspace 476 tests passed on b9c. Physical driver layout, clock drift and audible quality remain |
| 26 | Android locked-screen/background playback | Foreground-service and app-owned multicast-lock lifecycle tests pass on prior emulator SHA; latest exact-head rerun pending | Emulator run 47734124051 on de4ec confirmed PLAYING/PAUSED/screen-off MulticastLock.isHeld=true and STOPPED false. Current b9c Test Builds still compiling APK; emulator rerun pending. Physical screen-off/Doze/vendor battery validation remains; START_NOT_STICKY does not guarantee process-death auto-restart |

## First-release progress accounting

- Denominator: **15 tasks** only (#1–#7, #18–#20, #22–#26).
- Microphone #8–#17 and #21 are future backlog and excluded.
- A task is not fully accepted solely because source exists or CI passes; record implementation, automated validation, package build and physical-device verification separately.

## Cross-cutting gates

1. Competitor audit: LAN Audio (MIT), Audio Share (Apache-2.0), AudioRelay proprietary (behaviour reference only), Audio Plus/AS2P license/source not verified. PR #4 includes USB/ADB TCP adaptation outside the wireless-only scope; never merge it wholesale. Reuse only the relevant Wi-Fi/LAN UDP pieces after scope filtering and MIT notice preservation.
2. Product scope: Windows + Android only; Wi-Fi/LAN wireless only. Legacy `ConnectReq.mode` is fixed to `Wifi` for wire compatibility, not a selectable mode.
3. Current exact-SHA validation: CI `47532080793` and Test Builds `47532076638` both succeeded on application SHA `b66ba1873ecfcb77caf65f92445a4b7776e24977`; Windows x64 `15937753166`, Android arm64 `15938147137`, Opus benchmark `15937907856`.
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
