# Current project status

Last reconciled: 2026-12-06  
Repository: `Dreamboat-Q/AudioGo` · Branch: `work/audio-go-integration` · PR #2 open Draft

## Live checkpoint

| Item | Value |
|---|---|
| Latest application-code SHA | `cd8da28debc7aacc36d8d2a61bd81fdcd435e205` |
| PR head | Re-query on each recovery; docs-only commits may advance it |
| CI Validation | Run `47545107928` — pending at this reconciliation |
| Test Builds | Run `47545102147` — in progress at this reconciliation |
| Windows / Android artifact IDs | Not yet published for this SHA |
| Last fully verified code+CI+build baseline | `b66ba1873ecfcb77caf65f92445a4b7776e24977` |
| Physical Windows/Android acceptance | Not performed |
| Local working-tree dirty state | Unknown via GitHub connector |

Do not treat pending/in-progress runs as pass. Earlier CI/build success on `b66ba18` is a baseline, not validation of later release-scope and Wi-Fi-lock changes.

## First-release scope

Exactly **15 tasks**: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded from first release and are not counted in progress or workload.

## Current implementation status

- **#1–#5 volume/mute/keepalive:** source implementation and regression coverage exist. Persisted Gain + Match PC restores before stream creation; restore failure aborts. New PC handshake replaces old state; absent capability clears old PC volume/mute. Invalid gains/remote levels are handled safely. Keepalive is digital silence only, U16 midpoint 32768, endpoint keyed by CPAL DeviceId, mute read errors fail closed. Physical Volume Mixer/device behaviour remains unverified.
- **#6–#7 latency:** main readout, recent-history sparkline and expandable breakdown exist. Known minimum is separate from a full path estimate; history accepts only complete samples with valid UDP RTT. This is a partial estimate, not calibrated ear-to-ear latency.
- **#18:** production remains 10 ms. Codec-only Opus benchmark does not justify changing the packet/frame contract.
- **#19/#23:** bounded adaptive jitter, sequence/loss/reorder/PLC and assembly recovery have source/regression coverage; physical congested-Wi-Fi and audible quality remain.
- **#20:** link-loss recovery is 2 s probe / 2 s request timeout / 60 s budget; separate 5 s HTTPS loop is WebSocket-heartbeat fallback.
- **#22:** mDNS task is supervised with discovery lifecycle; physical AP/hotspot/rebind remains.
- **#24:** backend-owned route recovery covers duplicate events, pause/stop and WebSocket restore. API 37+ same-configuration AAudio routing callback remains parked.
- **#25:** bounded staging, strict WASAPI format validation and DATA_DISCONTINUITY resampler reset; physical driver layout/drift/audio quality remain.
- **#26:** Android foreground media service and wake/Wi-Fi locks exist. Source now acquires LOW_LATENCY on API 29+ and also HIGH_PERF on API 29–33; Android 14+ aliases HIGH_PERF to LOW_LATENCY, so only LOW_LATENCY is used. LOW_LATENCY itself is restricted to screen-on/foreground; Doze/OEM behaviour and process-death policy remain physical acceptance items.

## First-release microphone isolation

The audit found microphone was documented as deferred but still had a live main-screen component, Android recording/FGS permissions, a registered Rust command path, and a Windows TCP listener. Commits `99e38adc` and `62296432` now:
- unmount the PhoneMicrophone UI;
- turn microphone Tauri commands into explicit deferred stubs;
- stop spawning/exporting the Windows reverse-microphone listener;
- remove Android RECORD_AUDIO / FOREGROUND_SERVICE_MICROPHONE permissions and leave only mediaPlayback service type.

The underlying prototype source remains dormant for a later phase; microphone is not available in this first-release package.

## Next

1. Confirm CI and both build jobs for exact SHA `cd8da28`; record artifacts only when uploaded.
2. Reconcile status with exact completed runs and current PR head.
3. Run one combined Windows + Android physical acceptance using `docs/FIRST_RELEASE_ACCEPTANCE.md`, including Xiaomi 13 Ultra / HyperOS 3.
4. Do not mark the first release physically accepted until that pass is recorded.
