# Current project status

Last reconciled: 2026-12-06  
Repository: `Dreamboat-Q/AudioGo` · Branch: `work/audio-go-integration` · PR #2 open Draft  
Current PR head: `1c8c0c0892d14bff2794907661365d14d379d157`  
Latest application-code SHA: `cd8da28debc7aacc36d8d2a61bd81fdcd435e205` (PR head adds documentation only)

## Exact-SHA validation

| Gate | Run | Result | SHA |
|---|---:|---|---|
| CI Validation | `47545465366` | **SUCCESS** | `1c8c0c0892d14bff2794907661365d14d379d157` |
| Test Builds | `47545459429` | **SUCCESS** | `1c8c0c0892d14bff2794907661365d14d379d157` |

CI job groups all passed: Windows Rustfmt, Clippy PC, Cargo tests and Windows Volume Reader tests; Android Rustfmt, Clippy Android and JVM unit tests; frontend Prettier/ESLint/TypeScript/Bun tests; website unit tests/typecheck/build; Rust dependency audit; aggregate CI.

Build artifacts, all from the same PR head:
- Windows x64 portable package: `15943247497` (5,405,260 bytes).
- Android ARM64 debug APK package: `15943815112` (72,134,452 bytes compressed; APK 305,745,443 bytes).
- Opus frame benchmark: `15943477033` (910 bytes).

The APK was inspected: package `com.apir.gemacast`, version 0.6.0 / code 6000, ABI arm64-v8a, minSdk 26, targetSdk 36, mediaPlayback service type only, no RECORD_AUDIO or FOREGROUND_SERVICE_MICROPHONE. The large debug APK contains a 291,731,320-byte native Rust library with debug symbols retained; this is for functionality testing, not a production-size/performance benchmark.

## Last fully verified release-source work

- `99e38adc`: microphone first-release paths disabled in UI, Tauri command entry points, Windows listener startup/module export and Android manifest permissions/service type.
- `62296432`: corrected Rustfmt differences caught by CI.
- `ad5b2e6`: updated Windows package README to describe playback-only scope.
- `cd8da28`: Android Wi-Fi lock policy: API 29–33 acquires LOW_LATENCY + HIGH_PERF; API 34+ LOW_LATENCY only because HIGH_PERF aliases to it.

## First-release scope and task state

Exactly **15 tasks**: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 remain future backlog. Source, automated CI and dual-platform test builds are complete for the candidate; **physical acceptance remains NOT TESTED**.

- #1–#5 volume/mute/keepalive: implementation and regression coverage; Windows Volume Mixer and real device behaviour still require acceptance.
- #6–#7 latency: estimate, history sparkline and expandable breakdown implemented; not a calibrated acoustic measurement.
- #18: production remains 10 ms; codec-only benchmark is insufficient to change frame contract.
- #19/#23: adaptive jitter, packet-loss/reorder/PLC path has automated coverage; congested Wi-Fi/audio quality need physical check.
- #20: 2 s probe / 2 s timeout / 60 s link recovery budget; distinct 5 s HTTPS WebSocket-heartbeat fallback.
- #22: mDNS lifecycle supervised; AP/hotspot/rebind acceptance remains.
- #24: backend route recovery implemented; API 37+ same-config AAudio callback remains parked.
- #25: bounded staging, strict WASAPI format validation, discontinuity reset.
- #26: foreground playback service and wake/Wi-Fi locks; OEM screen-off/Doze behaviour and process-death policy remain.

## First-release microphone isolation

The source audit found mic was documented as deferred but still had a mounted UI, Android recording permissions, native command path and a Windows TCP listener. The above fixes now disable those entry points. Prototype code remains dormant for a later phase. Microphone is not available in this build.

## Xiaomi 13 Ultra / HyperOS 3

Xiaomi's 64-bit Snapdragon 8 Gen 2 is architecture-compatible with ARM64. This is not a device test. API 29–33 Wi-Fi lock behaviour has a HIGH_PERF fallback; API 34+ HIGH_PERF maps to LOW_LATENCY, which itself is foreground/screen-on only. HyperOS screen-off behaviour must be measured on the actual phone. If the test shows screen-off network interruptions, inspect the app's battery policy and consider "No restrictions" only if needed.

## Release state

- PR #2 remains open Draft; base `main`; not merged.
- No public GitHub Release exists.
- Windows package is a portable x64 EXE folder, not MSI.
- Android package is a debuggable, JNI-debuggable test APK, not a signed stable release.
- No physical Windows, Android or Xiaomi 13 Ultra acceptance is recorded.
- Local workstation uncommitted changes cannot be observed through GitHub connector; state is **unknown**, not assumed clean.

## Next

1. One coordinated Windows + Android physical acceptance, using `docs/FIRST_RELEASE_ACCEPTANCE.md`, including Xiaomi 13 Ultra / HyperOS 3.
2. Record PASS / FAIL / NOT TESTED by task group, device build, AP band, observed RTT/jitter, route and logs.
3. For a production release APK, configure a release signing keystore and run the optimized release build; do not treat the 292 MiB debug APK as final performance evidence.
4. Keep PR #2 Draft until all 15 first-release groups pass physical acceptance.
