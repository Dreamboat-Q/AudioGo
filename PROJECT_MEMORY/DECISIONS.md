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

## 2026-12-10 — post-merge release and discovery status
- PR #7 was merged via protected Squash path into main at `5814b66f307ec61728071ce0be42ed5ea2af42b4`; main ruleset and required status checks were preserved.
- Exact merged tree `efde3962bb57cff59a1919fa046cc1654bc4cac4` equals the tested PR-head tree. PR-head CI and Test Builds therefore cover the same source content now on main.
- Production release remains gated on signing: tag workflow preflight identified missing `ANDROID_KEYSTORE_BASE64` in the Production environment before a tag was created. Never publish unsigned debug artifacts or bypass preflight.
- Production Opus frame remains 10 ms. Automatic connection uses current discovery, stable device IDs and measured control-plane RTT; never describe that measurement as ear-to-ear latency.
- First-release physical acceptance remains 0/15 and must be recorded separately from CI/emulator verification.
## 2026-12-10 — First-party release signing identity

- Audio-Go must not sign its fork's releases using the inherited upstream GPG public-key identity (the corresponding public UID names another individual). Use the newly generated project-owned Ed25519 key, fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`, and ship `pubkey.asc` with every signed release.
- Verification instructions must import the public key bundled with the release; do not rely on retrieving the inherited upstream identity from keys.openpgp.org.
- The Android JKS keystore is a long-lived app identity. Back it up securely and do not replace it after distribution without a deliberately designed Android signing-key upgrade path.


## 2026-12-11 — default PC-to-phone volume synchronization

- New installs default `matchPcVolume` to enabled so changes to Windows system/Audio-Go session volume and mute are reflected in the phone's Audio-Go playback gain, as required for the core PC-volume-control experience.
- Users can turn Match Volume With PC off at any time to restore independent phone playback volume. Existing saved boolean preferences are preserved; this changes only first-run / missing-setting default behavior.
- The PC watcher continues to report endpoint + Audio-Go process-session gain; no new UI notification or status indicator is added.

## 2026-12-20 — superseded: phone playback volume is independent from PC volume

- With PC-side `AutoMakeupGain` always on (1.3.0), the loopback capture is already normalized toward −15 dBFS RMS regardless of the Windows slider. Multiplying the phone output by the PC level again (`matchPcVolume=true`) double-applied PC volume and caused ~9 dB sudden drops when PC volume was lowered to the typical 30–35%.
- `matchPcVolume` is now hard-forced **off**: Windows volume adjusts PC speakers only; phone media volume (user's 3 steps) + the app gain slider adjust the phone/glasses; both sides are independently adjustable without disturbing each other.
- Calibration target: at PC 30–35% with AutoMakeupGain (~+22 dB) and phone gain 0 dB, phone/glasses loudness matches audio-share's reference (phone 3 steps + 22 dB gain + PC 30–35%). Old installs' stored manual `gainDb` is reset to 0 dB once via `gemacast_volume_calibration` v2; the slider remains usable afterwards.

## 2026-12-20 — restored mutual PC/phone volume with a 31.3% reference anchor

- Supersedes the independent-volume decision above. The user explicitly rejected decoupling: the Windows volume slider and the phone/glasses volume must affect each other (stacking, like audio-share). Reference values: phone 3 steps + gain 22 dB + PC 30–35% produce roughly equal PC speaker / phone / glasses loudness.
- `VolumeMix::effective` with `match_pc=true`: `user_gain * min(pc_level / 0.13215, 3.0)`. `0.13215` is the Windows endpoint linear gain at ~31.3% slider (-17.58 dB), the center of the user's 30–35% range. At the anchor the multiplier is 1.0, so phone gain 0 dB + PC-side AutoMakeupGain lands on the audio-share reference loudness; lowering/raising the PC slider scales phone/glasses linearly around it (like audio-share), capped at 3× (~60% slider) to avoid runaway gain. Phone media keys and the gain slider stack on top.
- `matchPcVolume` is hard-forced **on** again. `pc_muted` remains ignored (mute is a PC-side choice; phone may keep playing), while `pc_level=0` still yields silence. `gemacast_volume_calibration` v3 resets legacy stored `gainDb` to 0 dB once; the slider remains freely adjustable afterwards.


## 2026-12-12 — Explicitly pin and verify release asset signatures
- Every future GPG release asset signature must select `SIGNING_KEY_FINGERPRINT` explicitly as `gpg --local-user`; relying on GPG's default secret key is not sufficient when more than one key may be imported.
- Immediately verify each detached signature and require the GPG `VALIDSIG` signer or primary-key fingerprint to equal the pinned Audio-Go fingerprint before uploading signatures.
- Rationale: a successful signing command alone does not prove which imported key signed the file or that the resulting signature verifies against the intended asset. The v1.0.0 signatures were created and published successfully; this is hardening for future releases, not a claim of invalid historical signatures.


## 2026-12-20 — Auto precision: Rust 1-frame target, TS only picks the band floor

- Field logs showed two independent layers blocking the user's "lowest latency that never swallows or overlaps a syllable" goal: Rust Auto had quantum=2 frames + hysteresis=3 frames, so aw_target=3 (30 ms needed) against a 20 ms target was permanently swallowed (1,500/1,612 depth lines); and the TS AutoPresetSelector escalated a single 81 ms stall into a 70 ms floor for ~50 s, resetting the Rust evidence window.
- JitterConfig.precise_target (default false; Auto sets true): Rust uses a 1-frame (10 ms) quantum, zero dead-zone, and never probes below the current quantized evidence target. Upward dwell stays 200 ms, downward dwell 2 s, max-gap window decays over 8 s, so Auto settles on 30 ms for 15–20 ms delivery gaps and shifts to 40 ms when gaps approach 20+ ms, then gives the frame back after evidence decays.
- TS Auto no longer escalates jitter/loss into config changes. It only selects the persistent radio-band floor (20 ms on 5 GHz/ethernet, 30 ms on 2.4 GHz/unknown), always ships one adaptive 400 ms-cap config with preciseTarget: true, and surfaces the Rust controller's actual ffective_target via PlaybackTelemetry.target_ms → udio-telemetry.targetMs → home badge. Manual fixed presets keep their original tuning (precise_target=false).
