# Current project status

Last reconciled: 2026-12-07
Repository: Dreamboat-Q/AudioGo
Main SHA: a587fc2d4a31eeb7cca1f22783350061785d1bde
PR #7 head: b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4
Memory branch: work/audio-go-integration

## GitHub / release

- PR #2 and #5 merged; main unchanged at a587fc2d4a31eeb7cca1f22783350061785d1bde.
- PR #4 remains Draft. PR #6 remains open and should not be merged wholesale. PR #7 is open and mergeable.
- PR #7 has 47 commits ahead of main. It includes release remediation, KVM/TCG emulator setup, Android service-lock tests, Windows 24-bit PCM fix, DHCP-safe auto-reconnect and mDNS address auto mode.
- CI Validation 47745741131: all 6 jobs SUCCESS on exact head b9c.
- Test Builds 47745741134: Windows desktop build SUCCESS; Android Universal/ARM64 build still in progress at checkpoint.
- Windows artifacts: MSI install test 16028381236, Windows x64 test 16028275974, Opus benchmark 16027373521.
- GitHub tags list empty; v1.0.0 Release endpoint 404. No formal release exists.

## First-release scope

Exactly 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are deferred and excluded. PR #7 removes dormant microphone prototype files.
Physical acceptance remains 0/15. Xiaomi 13 Ultra / HyperOS 3 has not been tested.

## Auto-discovery and reconnect

- autoReconnect defaults true; app open restores the last paired PC by stable deviceId.
- Local discovery uses UDP Presence broadcast, mDNS _gemacast._tcp.local., and Android subnet probing every 5 seconds.
- PC broadcast destinations are refreshed from active interfaces; Android detects local network/IP changes and restarts discovery.
- Android Activity acquires multicast lock while resumed; playback foreground service holds its own multicast/wake/Wi-Fi locks during playback.
- mdns-sd 0.19.2 service registration now uses enable_addr_auto() and empty address set, allowing automatic host-IP refresh. The listener chooses a valid private IPv4.
- Manual-IP fallback now saves the real PC ID/name returned by probe_streamer, not an IP-based pseudo-ID.
- Link-loss handling discards stale address state and waits for fresh discovery before reconnecting.
- No static IPv4 address is required. Auto-connect uses the last paired PC, not lowest-RTT selection among arbitrary devices.
- Source/unit tests simulate DHCP change; physical router DHCP/AP/hotspot tests remain NOT TESTED.

## Latest exact-SHA tests

- Frontend: 338 tests passed.
- Windows Cargo workspace: 476 passed, 0 failed; includes mDNS auto-address and IPv4 selection tests.
- Windows Volume Reader: 20 passed; volume watcher: 8 passed.
- Android Clippy and JVM unit tests: SUCCESS.
- CI Validation 47745741131: 6/6 SUCCESS.
- Windows MSI test build: 0 WiX warnings; custom install, launch, firewall, uninstall and preservation checks PASS.
- Android APK build: in progress; emulator gate not yet started on this SHA.
- Previous emulator pass 47734124051 applies to SHA de4ec4721b925902a67bb326e539caf3e78ffef5, not current head.

## Known product limits

- Production Opus frame length remains 10 ms.
- Latency readout is a path estimate, not calibrated acoustic ear-to-ear latency.
- Android API 37+ same-config AAudio route callback remains parked due current Rust Oboe binding limitations.
- START_NOT_STICKY does not guarantee process-death auto-restart.
- Android screen-off/Doze and Xiaomi OEM restrictions require physical validation.
- mDNS is link-local; it does not cross routers/VLANs. AP client isolation can block local discovery.

## Immediate blockers / next actions

1. Finish Android Universal/ARM64 APK build and record artifact IDs.
2. Complete x86_64 emulator install/launch/foreground-service multicast-lock/uninstall gate on exact b9c SHA.
3. Recheck PR #7 and merge only through repository policy after all required jobs pass.
4. Run formal Release after merge; verify Android keystore availability, GPG fingerprint/signatures, updater manifest and install gates.
5. Run physical Windows + Android acceptance; do not infer PASS from CI or emulator.
