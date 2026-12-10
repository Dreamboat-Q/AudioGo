## Current classification — 2026-12-10 (post-merge main 5814b66)

### Resolved engineering and code validation
- PR #7 is merged into protected main using the required Squash merge. Merged source tree is identical to the exact PR-head tree validated by CI and Test Builds.
- Exact-tree CI 48368219469 passed all eight jobs. Exact-tree Test Builds 48368219479 passed 4/4, including Windows MSI install/launch/uninstall cleanup, Android Universal/ARM64 APK builds and API31/API36 emulator lifecycle.
- Main push CI 48468802041 had frontend, website, dependency audit, rollback-safety and generated-key signing-preflight tests passed; Windows and Android backend jobs were still in progress at latest poll.
- Earlier Android AAPT2 launcher-resource and Windows TCP/UDP firewall-rule failures are fixed; new exact-tree build/install tests passed.

### Release blocker — missing Production signing secrets
- Tag workflow 48468802135 / job 148887492679 failed before tag creation because Production environment does not contain ANDROID_KEYSTORE_BASE64.
- Preflight exits on first missing input; presence and validity of other secrets have not yet been checked.
- Production Environment must contain: ANDROID_KEYSTORE_BASE64, ANDROID_KEY_ALIAS, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_PASSWORD, GPG_PRIVATE_KEY, GPG_PASSPHRASE. GPG fingerprint is pinned in workflow code as 39CC5E917268B9C8BCDF8808CD07F0895F742E6F.
- No v1.0.0 tag or public Release exists. After all six secrets are configured in GitHub Settings → Environments → Production, rerun job 148887492679. It validates material before pushing a tag, then dispatches the formal Release workflow.
- Never request or expose signing secrets in chat. Do not publish unsigned APKs or incomplete Windows/Android assets as substitute.

### User-owned physical acceptance — still NOT TESTED (0/15)
- Actual Windows PC + Android handset acceptance remains outstanding: audible wireless playback; independent PC/phone/app gain and mute; silent keepalive and device-route changes; app reopen/background/screen-off; Wi-Fi/AP/hotspot and DHCP changes; multi-PC automatic selection/fallback; jitter/loss/PLC; sample-format conversion; calibrated acoustic latency.
- API31/API36 emulators prove lifecycle only, not actual audio, OEM background policies or RF/network quality.
- First-release source tracker records 15/15 implementation, but physical acceptance is 0/15. No overall weighted percentage can be calculated without agreed task weights.

### Scope exclusions and parked limitations
- PR #4 remains Draft and contains out-of-scope microphone/reverse-microphone and USB/ADB paths; do not merge it wholesale.
- Microphone tasks #8–#17 and #21 remain deferred. Android manifest has no microphone RECORD permission.
- Android process death/force-stop is not guaranteed to restart playback. Android API37+ same-configuration AAudio routing callback remains parked.
## 2026-12-10 — Production signing configuration

- Real project-owned Android and GPG signing credentials have been generated and locally validated. GitHub Production environment storage is still pending. Merge PR #9 before uploading these values so the workflow fingerprint matches the new GPG key.
- Do not reuse the inherited upstream GPG key. The current Audio-Go fingerprint is `2F524D87BE62002ECC64F3B191328E45634037AA` (pending PR #9 merge).
- Six secrets still need to be added to GitHub `Production`: ANDROID_KEYSTORE_BASE64, ANDROID_KEY_ALIAS, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_PASSWORD, GPG_PRIVATE_KEY, GPG_PASSPHRASE. No public tag or signed release exists yet.
