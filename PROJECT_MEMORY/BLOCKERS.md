## Current blockers — 2026-12-11

### Resolved
- PR #7/#8/#9/#10 merged; main `54da0dd9aaa6b46f1fb8f9c9e150124fbfb64d96`.
- Production Android JKS and Audio-Go GPG credentials passed two hosted preflights.
- Windows formal MSI build/install/launch/uninstall passed.
- PR #10 exact head `8717019`: CI8/8, Test Builds4/4 including Windows MSI, both Android debug APKs and API31/API36 emulator lifecycle.
- Post-merge main CI `48702688329` passed.

### Active Release blockers
- Formal Release `48485796156` failed Android metadata assertion (expected 10000; actual 1000000) before apksigner/emulator. PR #10 corrected that guard and was merged; a fresh formal Release is still needed.
- Resume workflow `48702688356` was triggered after PR #10 merge but failed because `gh release view v1.0.0` could not find the Draft.
- Draft Release ID `476258595` is present by direct API, with tag_name v1.0.0 and draft=true. PR #11 changes the lookup to use this ID and modifies the marker for another attempt.
- Do not merge PR #11 until its exact latest SHA has CI and Test Builds success.
- After formal Release retry, verify apksigner, no microphone permission, API31 emulator; GPG signatures for all assets, pubkey.asc, updater.json and public announcement. Keep Draft private until every gate passes.

### Physical acceptance — 0/15
- Real Windows PC + Android handset: audio output, volume/mute, background/screen-off, Wi-Fi/AP/hotspot/DHCP, multi-PC fallback, routing, jitter/loss and calibrated ear-to-ear latency remain unverified.
- API31/API36 emulator checks are lifecycle evidence only, not physical acceptance.
- API37+ same-config audio-route callback remains a compatibility caveat.

### Scope exclusions
- PR #4 remains Draft; microphone/reverse microphone and USB/ADB remain excluded from v1.0.0.