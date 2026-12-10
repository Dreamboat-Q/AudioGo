## Current blockers — 2026-12-10

### Resolved
- PR #7, #8 and #9 merged into protected main.
- Audio-Go-owned GPG signing identity pinned: 2F524D87BE62002ECC64F3B191328E45634037AA.
- All six Production secrets passed two hosted preflights (48485771103 and 48485796156).
- Windows x64 formal artifacts and MSI install/launch/uninstall passed.
- PR #10 code head 99dc1df passed CI 8/8 and Test Builds 4/4, including Android Universal/ARM64 builds and API31/API36 emulator install/launch/uninstall.

### Active release gate
- First formal Release run 48485796156 failed only at the Android versionCode assertion: expected 10000, actual Tauri 1.0.0 value 1000000. The step stopped before apksigner and emulator checks.
- PR #10 fixes the guard using configured override or Tauri SemVer formula and checks versionName against the tag.
- A one-shot resume workflow is added to PR #10; on merge it will dispatch a fresh release.yml only after verifying corrected guard, v1.0.0 tag and private Draft.
- The latest PR #10 branch head 921796a includes workflow additions and has not yet been revalidated. Do not merge until its exact-head CI and Test Builds both pass.
- Draft Release 476258595 remains private. GPG asset signatures, pubkey.asc, updater.json and public announce remain uncompleted. Do not publish any staged assets before all gates pass.

### Physical acceptance — NOT TESTED (0/15)
- Real Windows PC + Android handset validation remains outstanding: audio playback, volume/mute, background/screen-off, Wi-Fi/AP/hotspot/DHCP, multiple PCs/fallback, output routes, jitter/loss and calibrated ear-to-ear latency.
- API31/API36 emulators are cloud lifecycle evidence only, not physical playback or RF acceptance.
- API37+ same-config audio-route callback remains a compatibility caveat.

### Scope exclusions
- PR #4 stays Draft. Microphone/reverse-microphone and USB/ADB remain excluded from v1.0.0.