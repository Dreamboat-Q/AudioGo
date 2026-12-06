# Current project status

Last reconciled: 2026-12-06  
Repository: `Dreamboat-Q/AudioGo`  
Main SHA: `a587fc2d4a31eeb7cca1f22783350061785d1bde`  
Memory branch: `work/audio-go-integration`

## GitHub state

- PR #2 merged at `af4bc60ba5b61268535b22d4f58df3b22ff1e2bf`.
- PR #5 merged at `a587fc2d4a31eeb7cca1f22783350061785d1bde`; this is current main.
- PR #4 remains Draft and contains USB/ADB-related changes outside the wireless-only product scope.
- PR #6 is open on `fix/cloud-audit-release`.
- PR #7 is open on `work/v1.0.0-release-remediation`, latest head `c285d6e6a491b20b27118f1580f690346bc1219d`.
- Main CI `47600305096`: SUCCESS on exact main SHA.
- PR #7 latest exact-head CI `47654210068` and Test Builds `47654210058`: running; earlier run IDs are superseded and must not be inherited.

## Release state and failure analysis

Release run `47600323899` failed. Plan, cargo-dist Windows archive, global artifacts, host staging and Windows MSI build succeeded. Android release build failed at AAPT2 due damaged xxxhdpi PNG icons. Windows MSI install test failed because its old firewall assertion did not match the installed TCP/UDP rules. The installer gate failed, Android install test was skipped, GPG signing and updater generation were skipped, announce failed, and rollback failed.

Old rollback successfully deleted the GitHub Release and remote `v1.0.0` tag, then incorrectly treated the first release as a 0.0.0 baseline. It pushed commit `04c0afc9200c86153ac1f3010463f7da1e89da53` to isolated branch `rollback-1.0.0`; PR creation was denied by repository policy. Main remains at version 1.0.0. Current tag list is empty and the v1.0.0 Release endpoint returns 404. No false/public release remains.

The current PR #7 rollback script refuses to delete a public Release, deletes only an unverified Draft Release/tag, preserves all version files, and never creates a rollback branch or PR. It fails closed on Release API and remote-tag lookup errors. The old rollback branch is not merged.

## PR #7 exact validation history

- Prior head `b18e23f05a9b6db505f0969b2787d7e982910bc0`: CI `47631105583` SUCCESS.
- Test Builds `47631105588`: Windows MSI built and installed; custom and default install, TCP/UDP LocalSubnet rules, app launch, uninstall, cleanup and user-owned firewall rule preservation all PASS. Android Universal + ARM64 debug APK builds PASS. Emulator booted and artifact download succeeded, but the script failed before install because relative `find android-apk` returned no path.
- Follow-up commit `4d934db3329c84044a7ee86132e42f71d1a2bcf0` changed APK lookup to absolute workspace path.
- Follow-up commit `6c64440a36ff232a85fafe35eb443b458f487bb8` made the Test Builds lookup POSIX-shell-safe and kept find/export/test in one shell command. Commit `8244933231a887f4e6c3b3623c6c4a49cb5d7504` changed the formal Release emulator script invocation to an absolute workspace path.
- Latest exact-head CI `47652998223` and Test Builds `47652998250` are running. Only their final results can validate `c285d6e`.

PR #7 also regenerates Android icons from canonical `assets/logo.svg`; previous build logs show `tauri icon ../assets/logo.svg` ran before both APK builds, and both debug APK variants were produced. WiX rules are scoped to LocalSubnet and uninstall removes only installer-owned rules. Source changes extend #5 keepalive silence format coverage and #25 WASAPI float64/PCM8/PCM64 conversion coverage.

## Product scope and task accounting

First-release denominator is exactly **15 tasks**: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded from release, progress percentage and workload.

The merged main source contains the first-release implementation baseline. PR #7 adds pending source refinements; until merged, those changes are not main. Current source/automated coverage is not physical acceptance.

- #1–#5: Windows/app volume, Android playback volume, independent gain, mute sync and silent keepalive. Prior source/tests exist; real Volume Mixer, gain/mute and inaudibility checks remain.
- #6–#7: latency estimate, history and expandable breakdown. Not a calibrated acoustic ear-to-ear value.
- #18: production frame remains 10 ms; benchmark alone cannot change frame contract.
- #19/#23: adaptive jitter, packet-loss/reorder/PLC and 512-slot jitter buffer have automated coverage; congested LAN and audible quality remain.
- #20: link-loss recovery 2 s probe / 2 s request timeout / 60 s budget; separate 5 s WebSocket-heartbeat fallback.
- #22: mDNS/network-interface lifecycle is supervised; physical AP/hotspot transition and rebind tests remain.
- #24: backend-owned route recovery; API 37+ same-config AAudio routing callback remains parked due wrapper gap.
- #25: bounded staging, strict WASAPI parsing, resampler discontinuity reset; PR #7 adds PCM8/64 and float64 decoding coverage.
- #26: foreground playback service and Wi-Fi/wake locks exist; OEM screen-off/Doze and process-death limits remain. `START_NOT_STICKY` does not guarantee restart.

## Cloud vs physical acceptance

- Windows MSI cloud install/launch/uninstall passed on PR #7 prior head `b18e23f`; latest head rerun pending.
- Android Universal and ARM64 debug APK builds passed on prior head; latest head rerun pending.
- Android emulator install/launch/uninstall has not passed yet; latest run pending after the path fix.
- Production APK signature, GPG signing, updater manifest and public Release remain untested because Release gates failed before signing.
- No physical Windows + Android Wi-Fi audio acceptance is recorded.
- Xiaomi 13 Ultra / HyperOS 3 is not tested; ARM64 ABI compatibility is not device acceptance.

## Signing and release gates

- Android signing secrets and GPG private key/passphrase have not yet been tested by a completed release run. Do not infer they are missing: the prior release run skipped GPG because installer gates failed.
- GPG fingerprint must remain `39CC5E917268B9C8BCDF8808CD07F0895F742E6F`.
- The tag workflow validates Cargo.toml, Cargo.lock workspace packages, mobile package, Tauri config and release manifest; all currently read 1.0.0.
- The prior tag workflow run `47600305078` created `v1.0.0` against main SHA `a587fc2d4a31eeb7cca1f22783350061785d1bde`; rollback later deleted it. Because rollback deleted the tag and no version file needs changing, run `publish-release-tag.yml` with workflow_dispatch after PR #7 merges, then explicitly dispatch `release.yml`.
- Do not publish unsigned assets or bypass cloud install gates.

## Local workspace

GitHub tools cannot see the local workstation checkout. Local working-tree state is **unknown**, not assumed clean.

## Next actions

1. Inspect every job in CI `47652998223` and Test Builds `47652998250` until terminal.
2. If all exact-head jobs pass, merge PR #7 via protected PR flow; do not merge PR #6 as a second overlapping patch without a specific need.
3. Recreate annotated v1.0.0 tag on the merged main SHA through the tag workflow, then explicitly dispatch Release.
4. Check Windows MSI, Android Universal/ARM64 signed APKs, aapt metadata/no-microphone permissions, cloud installs, GPG fingerprint/signatures, updater.json, release notes and public state.
5. Once Release is public, perform the single physical Windows + Android acceptance described in `docs/FIRST_RELEASE_ACCEPTANCE.md`.
