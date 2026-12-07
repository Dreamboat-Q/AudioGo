# Latest Audio-Go handoff

Updated: 2026-12-07
Repository: Dreamboat-Q/AudioGo
Main: a587fc2d4a31eeb7cca1f22783350061785d1bde
PR #7 branch: work/v1.0.0-release-remediation
PR #7 head: b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4
Memory branch: work/audio-go-integration

## Exact GitHub state

| Item | State |
|---|---|
| PR #2 / #5 | Merged; main remains a587fc2d4a31eeb7cca1f22783350061785d1bde |
| PR #4 | Open Draft; do not merge wholesale |
| PR #6 | Open alternate branch; do not merge wholesale because it includes out-of-scope microphone work |
| PR #7 | Open, mergeable, 47 commits ahead of main; head b9c19af5ea13d581dd6ec1a72cfa95a2922f88b4 |
| CI Validation | 47745741131: all 6 jobs SUCCESS on exact PR #7 head |
| Test Builds | 47745741134: Windows desktop build SUCCESS; Android APK job still running at Universal APK build |
| Public Release | No tags; v1.0.0 Release API returns 404; not published |

## Work completed on PR #7

- Release pipeline: canonical Android icon generation, Windows MSI firewall/install/uninstall gates, draft-only Release staging, strict updater/signature gates and safe rollback without creating a rollback PR.
- Android emulator: KVM permission preflight with TCG fallback is shared by Test Builds and Release workflows.
- Android background service: app-owned MulticastLock.isHeld instrumentation validates PLAYING/PAUSED/screen-off held and STOPPED release on an earlier emulator run.
- Windows PCM: packed signed 24-bit PCM now sign-extends correctly and normalizes by 2^23; regression covers negative full scale, zero, positive full scale and -1 LSB.
- DHCP-safe reconnect: link loss drops the stale discovered address; recovery waits for a fresh Presence event and reconnects by stable PC deviceId.
- Manual IP fallback: successful probe_streamer returns the real PC deviceId and name, which are persisted instead of an IP-derived manual-IP pseudo-ID.
- mDNS: mdns-sd 0.19.2 now uses an empty address set plus enable_addr_auto(); listener selects usable private IPv4 and ignores loopback/unspecified addresses. UDP Presence broadcast and Android subnet probing remain fallbacks.
- Microphone: first-release branch removes dormant microphone prototypes; #8–#17 and #21 remain deferred.

## Exact validation evidence on head b9c19af

- CI 47745741131: Android backend, Windows backend, frontend, website, dependency audit and aggregate CI all SUCCESS.
- Frontend: 338 tests passed, including DHCP address change, stale-IP recovery and manual identity persistence.
- Windows Cargo workspace: 476 passed, 0 failed; mDNS auto-address and IPv4 selection tests included.
- Windows Volume Reader: 20 passed; volume watcher: 8 passed.
- Android Clippy and JVM tests: SUCCESS.
- Windows MSI job in Test Builds 47745741134: 0 WiX warnings; install, launch, firewall, uninstall cleanup and preservation of user-owned firewall rule all PASS.
- Windows artifacts: MSI install test 16028381236; Windows x64 test package 16028275974; Opus benchmark 16027373521.
- Android Universal/ARM64 APK build: still running at checkpoint; no Android artifacts or emulator result yet.
- Earlier Android emulator run 47734124051 passed on SHA de4ec4721b925902a67bb326e539caf3e78ffef5, including app-owned multicast lock held in PLAYING/PAUSED/screen-off and released in STOPPED. This is not a pass for current head b9c.
- Previous Test Builds run 47744260829 was cancelled when a newer commit superseded its SHA; cancellation is not failure.

## Auto-discovery behaviour and limitations

- autoReconnect default is true. On app open, the app searches the local network and reconnects to the last paired PC by stable deviceId; first pairing/selection is required once.
- PC UDP Presence broadcasts refresh interface broadcast addresses; Android mDNS listener and 5-second subnet probe discover local hosts. Android monitors network changes and restarts discovery. Activity resume holds multicast lock; playback service holds its own lock while streaming.
- No static Windows IP is required. DHCP address changes should preserve PC identity and update the connection address.
- Manual IP remains a fallback, not a recurring requirement. New manual connections persist the real PC identity from the probe response.
- It does not choose the lowest RTT among arbitrary discovered PCs; it intentionally reconnects to the last paired PC rather than silently selecting an unknown device. It is local Wi-Fi/LAN discovery, not internet server discovery.
- mDNS is link-local and will not cross VLAN/router boundaries; AP/client isolation can block local discovery. Physical Wi-Fi/AP/hotspot/DHCP transition tests remain NOT TESTED.

## Release and physical acceptance

- No public v1.0.0 tag or Release exists.
- GPG signing/fingerprint and Android keystore secret availability have not yet been proven by a successful Release run.
- Physical Windows + Android audio acceptance remains 0/15. Xiaomi 13 Ultra / HyperOS 3 remains NOT TESTED.
- Do not treat CI, debug APKs, emulator lifecycle tests or Windows cloud MSI tests as physical audio acceptance.

## Immediate next actions

1. Finish Android Universal + ARM64 APK build on 47745741134; capture artifact IDs and exact SHA.
2. Run and inspect Android x86_64 emulator install/launch/service-lock/uninstall gate on the same SHA. Diagnose any FGS failure from full log; do not weaken the gate.
3. If all Test Builds pass, review PR #7 one last time, then merge through repository policy (never bypass branch protection).
4. Recreate annotated v1.0.0 tag from merged main and run formal Release. Verify Android signing, GPG fingerprint, updater.json signatures, install gates and published assets.
5. Perform the coordinated physical acceptance in docs/FIRST_RELEASE_ACCEPTANCE.md; record PASS/FAIL/NOT TESTED per task.
6. Keep handoff memory updated after every reliable checkpoint.
