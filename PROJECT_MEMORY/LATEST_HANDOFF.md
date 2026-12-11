# Audio-Go — Latest Handoff

Date: 2026-12-10
Repository: Dreamboat-Q/AudioGo
Protected main: c410f27ffa49d7456b6f5d3c68e0513e398b35b2
Merged PRs: #7, #8, #9
Open PR: #10 — fix(release): derive Android versionCode from Tauri SemVer
Branch: fix/android-release-version-code-check
Last code-verified PR #10 head: 99dc1df0d2474daed7714fa642486ab8e7a115d4
Latest branch head after one-shot resume workflow: 921796a81f8b57aebf52985c2d6b5940871bdf7b (must be revalidated)

## Verified main / release state
- PR #7 merged as 5814b66; PR #8 merged as 14e1dd3; PR #9 merged as c410f27.
- Main CI run 48485771134: SUCCESS 8/8.
- PR #9 exact head d7e10f54b2c77062a818fd270b184a39f8c63529: CI 48484328352 SUCCESS 8/8; Test Builds 48484328334 SUCCESS 4/4.
- Production signing preflight passed twice: tag run 48485771103 and formal Release run 48485796156. JKS store/alias/key password and GPG fingerprint/passphrase/detached signature were validated on hosted runners.
- Annotated tag v1.0.0 points to c410f27. Private Draft Release ID 476258595 remains unpublished.
- Formal Release 48485796156: plan, signing preflight, Windows x64 cargo-dist, global artifacts, Draft host, MSI build, MSI install/launch/uninstall and Android APK build/sign succeeded. Android metadata guard failed because it expected versionCode 10000; actual Tauri APK metadata is package com.apir.gemacast, versionName 1.0.0, versionCode 1000000.
- The faulty guard stopped before apksigner verification and API31 emulator installation. GPG signatures, pubkey.asc, updater.json and public announce were skipped.

## PR #10 fix and validation
- Guard now derives Android versionCode from explicit bundle.android.versionCode or Tauri SemVer formula major*1,000,000 + minor*1,000 + patch; it verifies app version equals the release tag.
- Exact code head 99dc1df0d2474daed7714fa642486ab8e7a115d4: CI 48585540199 SUCCESS 8/8; Test Builds 48585540189 SUCCESS 4/4.
- Windows desktop/MSI installation, launch, uninstall passed; Android Universal and ARM64 debug APK builds passed; API31 and API36 x86_64 emulator install/launch/uninstall passed.
- Test artifacts: Windows x64 16424277105; MSI 16426325168; Opus 16422984929; Android Universal 16425513458; Android ARM64 16425372563.
- A one-shot resume workflow with marker .github/release/resume-v1.0.0-ready is included in PR #10. On merge, it checks the corrected guard, existing tag and private Draft, then dispatches release.yml on main. It uses GITHUB_TOKEN with actions:write; no credentials are added.
- Current branch head 921796a adds the dispatcher. CI/Test Builds must be rerun for this exact head before merge.

## Next steps
1. Verify CI + Test Builds on current PR #10 head 921796a.
2. Squash merge PR #10 through protected main.
3. Verify resume-v1.0.0-release workflow dispatched a new release.yml run with ref main and tag v1.0.0.
4. Verify both formal APKs: package, versionName, derived versionCode, apksigner, no microphone permission, API31 emulator install/launch/uninstall.
5. Verify MSI gate, GPG signatures for all assets, exported pubkey.asc fingerprint, updater.json, then publish the Draft.
6. Verify public Release URL, asset list and digests; append final evidence to memory.

## Scope and acceptance
- First-release tasks: #1–#7, #18–#20, #22–#26. Source implementation remains 15/15; physical acceptance remains 0/15.
- CI, debug builds and emulators do not prove physical playback, RF quality, OEM Doze, Bluetooth route behavior or calibrated ear-to-ear latency.
- Production Opus frame remains 10 ms; encoder-only benchmark is not end-to-end latency.
- Keep PR #4 Draft/out of scope (microphone and USB/ADB). No agreed task weights; no weighted overall percentage.