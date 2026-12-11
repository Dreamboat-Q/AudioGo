# Audio-Go — Active Blockers

Updated: 2026-12-11
Protected main: `4eefe5470b04114edc57901c15dd157f420b1a56`

## Active engineering

### PR #12 — private Draft resume permission
- User impact: formal v1.0.0 Release cannot resume from the existing private Draft.
- Evidence: run `48711840616`, job `149736794476`, GET Release ID `476258595` returned HTTP 403 `Resource not accessible by integration`; earlier tag lookup passed; dispatch skipped.
- Cause: one-shot workflow token had `contents: read`, insufficient to inspect private Draft.
- Fix: PR #12 changes this workflow to `contents: write`; keeps `actions: write`, exact Release ID and `draft=true` safeguards. It also makes the one bounded retry re-point the unpublished annotated tag only from known old commit `c410f27ffa49d7456b6f5d3c68e0513e398b35b2` to the exact triggering merge SHA. It verifies the result, then dispatches `release.yml` on tag `v1.0.0`; unexpected state fails closed.
- CI `48744669096` PASS; Test Builds `48744669253` running at checkpoint. Recheck latest head before merge.

### PR #13 — PC restart auto-reconnect (#20)
- User impact: a PC that rebooted or whose live-session entry expired may appear in discovery but be excluded from auto-connect although the phone remains paired.
- Cause: Android treated probe `device_registered=false` as unpaired. PC derives this field from volatile `DeviceRegistry`, not its persistent trusted-device store.
- Fix: PR #13 removes this false gate; retains local paired-PC allowlist and authenticated connect/trusted-key checks; adds regression for `deviceRegistered=false` after session reset.
- CI `48745681899` and Test Builds `48745681874` running at checkpoint. Do not close #20 until newest exact SHA passes and PR merges through protection.

### Formal signed release
- Tag `v1.0.0` points to `c410f27ffa49d7456b6f5d3c68e0513e398b35b2`; Draft `476258595` remains private (`draft=true`). No public release.
- Prior production signing preflight passed, but fresh formal release has not completed after the Android versionCode guard fix.
- Verify MSI; Universal/ARM64 signed APKs; package/versionCode; no `RECORD_AUDIO` or mic foreground permission; `apksigner`; API31 install/launch/uninstall; every GPG signature; `pubkey.asc`; `updater.json`; asset hashes. Keep Draft private if any step fails.

## Physical acceptance — 0/15

- Actual PC + phone tests remain for audio, Windows/Android volume, mute, output/BT routing, screen-off/OEM/Doze, Wi-Fi/AP/hotspot/DHCP, multiple-PC selection/fallback, jitter/loss, sample conversion and calibrated ear-to-ear latency.
- Cloud CI, debug builds, emulators and Opus encoder-only benchmarks do not count as physical acceptance.

## Known caveats

- Android API37+ same-configuration output-route callback remains parked because the Rust Oboe 0.6.1 wrapper does not expose the required callback setter.
- Android service uses `START_NOT_STICKY`; do not promise restart after OS process death.
- Network change handling: online/offline + visibility events, 3s foreground polling and native interface/multicast refresh. No explicit native `registerDefaultNetworkCallback` was found in inspected MainActivity source; verify on real hardware.

## Scope exclusions

- Only #1–#7, #18–#20, #22–#26 in v1.0.
- Mic #8–#17 and #21 deferred; PR #4 stays Draft.
- Windows + Android, Wi-Fi/LAN/phone hotspot only. No USB, ADB, USB tethering, RNDIS, Ethernet, recurring manual pairing or status/mute flashes/Toast/tray prompts.
- Opus production frame length fixed at 10ms.
