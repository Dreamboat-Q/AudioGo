# Current project status

Last reconciled: 2026-12-07  
Repository: `Dreamboat-Q/AudioGo`  
Branch: `work/v1.0.0-release-remediation` · PR #7 open, not merged  
PR head: `20646548dcd5c1d5efff332e1eb4aa489967ff15`  
Main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`

## Exact-SHA gates

| Gate | Run | Result | SHA |
|---|---:|---|---|
| CI Validation | `47748041504` | SUCCESS | `20646548dcd5c1d5efff332e1eb4aa489967ff15` |
| Test Builds | `47748041421` | SUCCESS | `20646548dcd5c1d5efff332e1eb4aa489967ff15` |

Latest CI passed Windows Rustfmt/Clippy/Cargo tests/Volume Reader tests; Android Rustfmt/Clippy/JVM tests; frontend checks; website checks; dependency audit. Latest Test Builds passed Windows MSI build and install/launch/uninstall, Android Universal and ARM64 debug APK builds, and Android x86_64 emulator install/launch/uninstall.

Artifacts:
- Windows x64 test package: `16029106222`
- Windows MSI install-test: `16028274704`
- Android Universal debug APK: `16029187538`
- Android ARM64 debug APK: `16029607310`
- Opus frame benchmark: `16029425356`

## First-release scope

Exactly 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded.

- #1–#7: source and automated regression coverage; physical volume/mute/keepalive and latency calibration remain.
- #18: production Opus frame duration remains 10 ms; codec-only benchmark is not end-to-end evidence.
- #19/#23: adaptive jitter, packet loss, reorder and PLC have automated coverage; congested-LAN and audible quality remain.
- #20: 2 s recovery probe / 2 s request timeout / 60 s budget; separate 5 s HTTPS fallback for missing WebSocket heartbeat.
- #22: discovery worker lifecycle fixed; dynamic mDNS address refresh, DHCP rediscovery and reconnect using fresh IP are implemented and regression-tested. Multi-server lowest-latency selection is not implemented. Physical AP/hotspot transitions remain.
- #24: backend-owned route recovery; API 37+ same-configuration AAudio routing callback remains parked. Physical Windows endpoint and Android speaker/Bluetooth checks remain.
- #25: WASAPI format validation, bounded staging, discontinuity reset and packed signed PCM24 sign extension. New regression passed in Windows CI.
- #26: foreground media playback service and wake/Wi-Fi locks; screen-off, Doze and OEM behaviour remain physical checks. START_NOT_STICKY does not guarantee process-death restart.

## Automatic connection

App startup starts discovery. With auto-reconnect enabled, the app automatically reconnects to the last saved/paired PC when it is rediscovered. The stale IP is discarded after link loss; a fresh mDNS/UDP discovery event supplies the new address after DHCP/network changes. This does not yet choose the lowest-latency server among multiple candidates. Unknown PCs still require explicit six-digit pairing.

## Release and device acceptance

- PR #7 open; main unchanged.
- No public GitHub Release and no `v1.0.0` tag.
- Android release keystore status unconfirmed; formal GPG signing, updater generation and publication not completed.
- Physical acceptance: 0/15 task groups recorded. No Xiaomi 13 Ultra / HyperOS 3 test.
- Local workstation state is unknown through GitHub connector.

## Immediate priorities

1. Multi-server latency selection among already-paired devices, with fallback and tests.
2. Verify signing prerequisites and complete formal release gates.
3. Coordinate one physical Windows + Android acceptance pass across all 15 task groups.
