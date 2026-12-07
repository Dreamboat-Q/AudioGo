# Latest Audio-Go handoff

Updated: 2026-12-07  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Branch: `work/v1.0.0-release-remediation` · PR [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7) open, not merged  
Latest code SHA: `415a54430f288ae9bf5b9c839adb122fa92db61d`  
Main: `a587fc2d4a31eeb7cca1f22783350061785d1bde` (unchanged)  
Morning baseline PR head: `480d02cd2b398f19d3accb49905eda08c39d6295`  
GitHub compare: 21 commits ahead, 0 behind, 24 files changed.

## Current exact-SHA status (code SHA 415a544)

- CI Validation `47776013103`: aggregate FAILURE because Frontend Checks stopped at `bun run format:check`; Website Checks PASS; Windows backend checks PASS; Android backend checks PASS; Rust dependency audit PASS. Frontend unit tests were not reached.
- Test Builds `47776013086`: Windows desktop/MSI job PASS, including MSI build, install, launch and uninstall. Android ARM64/Universal debug APK job was still in progress at the latest check; emulator gate had not run yet.
- Android Tauri build reached Gradle's Universal APK build step, which means `bun run build` / TypeScript compilation completed successfully on code SHA 415. This is compile evidence, not unit-test evidence.
- New automatic paired-server selection tests compile as part of TypeScript build but have **not yet been executed** because the frontend CI job stops at formatting.
- Do not claim current SHA 415 has a fully green CI or Android APK build.

## Last fully green code checkpoint before the new auto-selection work

- Code SHA `20646548dcd5c1d5efff332e1eb4aa489967ff15`.
- CI Validation `47748041504`: SUCCESS.
- Test Builds `47748041421`: SUCCESS, including Windows MSI install/launch/uninstall and Android Universal/ARM64 debug APK plus x86_64 emulator install/launch/uninstall.
- Windows packed signed PCM24 regression `should_decode_packed_signed_pcm24_with_sign_extension` passed on ancestor `a763370073d1527d6ab84fb7e74fa4eafb5f1208`.

## Work completed since morning

- 13 initial commits through `20646548`: dynamic mDNS address refresh, DHCP rediscovery using stable PC ID, packed signed PCM24 correction, Android emulator test startup/KVM fixes and related tests.
- 8 further commits through `415a544`: project memory reconciliation; automatic lowest-RTT paired-PC selection; fallback to next candidate; retry cooldown; 2-second HTTPS probe timeout; type/test fixes and code cleanup.
- Current auto-selection code measures HTTPS control-probe RTT, filters candidates to already-paired PC IDs, chooses the fastest usable candidate and silently falls back if connection fails. This is not acoustic end-to-end latency.
- Four dormant microphone implementation files are removed in PR #7: `reverse_mic_output.rs`, `reverse_mic_server.rs`, `MicrophoneDsp.kt`, `MicrophoneDspTest.kt`. AndroidManifest has no `RECORD_AUDIO` or `FOREGROUND_SERVICE_MICROPHONE` string.

## Automatic discovery status

- App startup automatically starts mDNS/UDP discovery.
- Auto-reconnect to the saved/paired PC runs when a fresh presence event arrives.
- Windows mDNS publishes current interface addresses; after DHCP change, Android drops the stale IP and uses the newly discovered address for the same stable PC ID.
- New multi-server RTT selection and fallback are implemented in source but not yet unit-tested on the current head.
- Unknown PCs still require explicit first-time identity confirmation.
- Physical router/hotspot and Xiaomi 13 Ultra / HyperOS 3 checks remain unverified.

## Release and physical acceptance

- PR #7 open; main unchanged.
- PR #6 is also open and diverged from PR #7 (8 commits unique to #6; 54 unique to #7); it overlaps many of the same workflow and installer files. Do not merge it blindly.
- PR #4 remains Draft.
- No public GitHub Release and no `v1.0.0` tag.
- Release workflow requires Android secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`; GPG secrets `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`. Secret presence cannot be read through the GitHub API; status remains unconfirmed.
- No physical Windows/Android acceptance recorded (0/15).
- Local checkout/uncommitted state is unknown through GitHub tools.

## Next actions

1. Resolve the outstanding Prettier formatting failure without changing project-wide formatting policy; rerun frontend checks so unit tests execute.
2. Complete the current exact-SHA Android Universal/ARM64 build and emulator install/launch/uninstall gate.
3. Verify new multi-server selection tests pass, then update exact-SHA evidence.
4. Verify signing prerequisites and complete formal Release gates.
5. Perform coordinated physical Windows + Android acceptance for all 15 task groups.


## 2026-12-08 live checkpoint — cbabafa25ecd663d2a2cf6b82e00ef874dedd597

- PR #7 remains open against main; protected main SHA remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. No direct push or merge performed.
- Automatic connection correction: already-paired PC discovery no longer requires a cached last-PC record; the paired-device identity list remains the allowlist, so unknown PCs are never silently paired. App-open discovery events can select among paired PCs by measured control-probe RTT and fall back to the next reachable candidate.
- Wi-Fi recovery correction: when the app was opened offline and the saved target was therefore not loaded into memory, the network controller now restores that saved PC identity from local persistence when Wi-Fi returns.
- Retry correction: a scan that has not discovered any eligible paired PC no longer starts the 3-second failure cooldown; this avoids suppressing the first presence event after app startup.
- The preceding head exposed three failing frontend tests (offline-start recovery, reconnect without cached last-PC state, and fastest paired-PC selection). They were repaired by the current source changes, not deleted or skipped.
- Exact-head CI Validation run `47876500644`: Frontend Checks PASS (Prettier, ESLint, TypeScript and Bun tests; **344 passed, 0 failed**); Website Checks PASS; Rust Dependency Audit PASS. Windows and Android backend checks were still running at this checkpoint.
- Exact-head Test Builds run `47876500680`: Windows desktop test build and Android arm64 test APK were still running; no artifact or emulator acceptance is claimed yet.
- Physical Windows/Android acceptance remains NOT TESTED (0/15 groups). No public v1.0.0 release or tag is claimed. Android keystore/GPG secret availability remains unconfirmed.
- Next: wait for Windows/Android backend checks and both package builds; inspect failures on this exact SHA; verify Android emulator lifecycle gate if included in the build workflow; then update exact-SHA evidence. Continue release-signing and physical-device gates separately.
