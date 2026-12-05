# Audio streaming competitor audit

This is a feature and implementation audit, not a claim that every competitor feature should be copied. The goal is to reuse proven behavior where it improves Audio-Go without importing unrelated complexity or incompatible licensing.

## Sources and licensing

| Project | Source | License / reuse status | Relevant scope |
|---|---|---|---|
| LAN Audio | https://github.com/MengBad/lan-audio | MIT; source reuse is permitted subject to retaining the MIT notice | Windows-to-Android streaming, adaptive latency, reconnect, reverse microphone |
| Audio Share | https://github.com/mkckr0/audio-share | Apache-2.0; source reuse requires the license and applicable NOTICE/attribution conditions | Windows/Linux capture, PCM compatibility, independent PC and phone volume |
| AudioRelay | https://audiorelay.net/ | Commercial/proprietary product; behavior reference only, no source-code reuse | Background playback and inaudible keepalive behavior |
| Audio Plus | User's installed-app comparison; no verified public source repository or reusable license identified in this audit | No source code reused | Long-idle playback behavior and keepalive comparison |
| AS2P | User's installed-app comparison; no verified public source repository or reusable license identified in this audit | No source code reused | Buffer/transport tuning comparison |

The LAN Audio implementation was inspected directly at `apps/android_flutter/android/app/src/main/kotlin/com/example/lan_audio_android_mvp/MicCaptureService.kt`. Its foreground-service lifecycle and 48 kHz / 20 ms capture design informed the review; the transport/codec implementation was not copied because Audio-Go intentionally uses raw PCM16 to minimize microphone encode/decode latency. The current implementations are Audio-Go code, informed by source inspection, public feature descriptions, and the user's comparison results.

## Feature comparison

| Capability | LAN Audio | Audio Share | AudioRelay / Audio Plus / AS2P | Audio-Go status |
|---|---|---|---|---|
| PC system-volume control | Windows WASAPI loopback | Explicitly documents PC system and player volume as independent contributors | Depends on app/platform path | Windows endpoint master gain is read in dB, converted to linear gain, and applied on Android; endpoint mute is carried separately |
| Per-app PC mixer volume | Not a central documented feature | Player-volume control is documented separately | Product-specific | Dedicated Audio-Go render session is read from Windows session manager; its linear session gain is multiplied by endpoint master gain and synced to Android when volume matching is enabled |
| Silence keepalive | Not highlighted in current feature list | Not highlighted in current README feature list | community reports describe an AudioRelay inaudible-tone setting; Audio Plus behavior is being compared from the user's device tests | Dedicated low-level CPAL render session emits digital silence (format-correct zero/midpoint samples); physical audibility/background validation remains |
| Reverse microphone | Yes; Android Kotlin service captures 48 kHz mono in 20 ms frames and sends 64 kbps Opus with length-prefixed packets | Not highlighted in current README | Product-specific | Android captures 48 kHz mono PCM16 in 20 ms frames and sends raw PCM to the Windows VB-Audio Virtual Cable queue; gain, limiter, platform effects, meters, and reconnect are included |
| Automatic reconnect | Exponential backoff documented | Not established from the README reviewed | Product-specific | Existing playback reconnect plus reverse-mic TCP retry; mic retry is currently fixed-delay, not exponential |
| Adaptive latency / degradation | Opus/PCM modes, queue/CPU watchdog, automatic downgrade documented | PCM compatibility emphasized | Product-specific | Jitter-buffer adaptation and per-target Opus bitrate/complexity adaptation based on CPU, queue depth and send/drop pressure are implemented for Wi-Fi/LAN UDP; congested-LAN validation remains |
| Codec / format choice | Opus and PCM16; multiple latency presets | PCM transfer format follows endpoint capture format | Product-specific | Existing Opus/PCM transport; verify end-to-end format negotiation and quality presets |
| Equalizer / loudness | Native 3-band EQ and loudness normalization documented | Loudness enhancer documented | Product-specific | Not part of the current approved 26-item scope; candidate for later, only if requested |
| Multiple phones | Up to four clients documented | Server/client model | Product-specific | Not currently a target requirement |
| Latency display | Live latency chart and readout | Not a primary README feature | Product-specific | Main path estimate, expandable component breakdown, and compact rolling 60-reading sparkline; not yet a calibrated acoustic end-to-end measurement |

## Decisions and remaining gaps

1. **Volume:** Windows desktop and process capture use the Application Loopback API in exclude-process-tree and include-process-tree modes respectively, with CPAL fallback for desktop. Treat the Application Loopback tap as pre-endpoint-volume by default. Read the default endpoint's master level in dB, convert it to linear amplitude gain, multiply it by the Audio-Go render-session gain, and send the combined gain plus endpoint/session mute state to Android. Android applies it only when Match Volume With PC is enabled. Do not treat Windows' audio-tapered endpoint slider scalar as a linear PCM multiplier.
2. **Mute behavior:** phone mute state remains distinct from a zero-volume state and is synchronized as playback behavior only. No tray badge, flashing indicator, tooltip, or user-facing mute-status display is required.
3. **Keepalive:** retain a dedicated CPAL render session rather than injecting samples into captured PCM. The session emits digital silence (F32/I16 zeros; U16 midpoint), not a pilot tone. The desktop Application Loopback mode excludes Gemacast's own process tree, so the keepalive maintains the Audio-Go session without being sent to the phone. Confirm inaudibility on the user's actual output path and stability through output-device changes.
4. **Latency:** report measured phone buffer residence, measured RTT, and the granted Android output queue separately. RTT/2 is only a one-way estimate under a symmetry assumption. The primary number is explicitly a partial path estimate because PC capture/encoding and final DAC/Bluetooth delay are not yet measured.
5. **Microphone (final phase only):** LAN Audio's MIT Kotlin implementation confirms the 48 kHz mono / 20 ms capture shape and foreground-service sequencing. Audio-Go retains PCM16 for the lowest-latency reverse-mic path; microphone authentication and real-network validation remain deferred until every non-microphone item and playback acceptance gate is complete.
6. **Adaptive quality:** Audio-Go now adapts Opus encoding independently per target on Wi-Fi/LAN UDP. It uses process CPU, bounded capture-queue depth, and expired/lagged frames; UDP also includes incomplete PCM frames, socket backpressure, and send errors. Demotion is immediate; promotion is one tier at a time after a continuous 3-second lower-pressure window. Explicit uncompressed mode is never silently converted. Real congested-LAN validation remains.
7. **Do not import unrelated feature surface:** LAN Audio's EQ and four-client fan-out are not prerequisites for the current scope. They remain candidates only if they solve a demonstrated user problem.

## Validation boundaries

- Automated CI validates compilation, unit tests, frontend checks, and dependency audit. It does not validate perceived latency, physical inaudibility of the digital-silence keepalive path, Android OEM effect quality, or real microphone routing.
- The phone-microphone path requires the separately installed VB-Audio Virtual Cable driver. Audio-Go does not bundle or install that third-party driver.
- Windows desktop and Android APK test artifacts are produced by the `Test Builds` workflow. Physical installation and audio tests remain separate acceptance gates.
