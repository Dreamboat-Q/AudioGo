# Audio-Go — Latest Handoff

Date: 2026-12-10 (Asia/Singapore)
Repository: Dreamboat-Q/AudioGo
Protected main: 14e1dd3b761a01c081e2a9e1366837e12a5fe02a
PR #9: fix(release): use an Audio-Go-owned signing identity
PR branch: fix/project-owned-release-signing
Latest validated PR head: 79b0e6b7752efc423126fc598446bf2b39cf308b

## Verified PR state
- PR #9 is open, non-draft and mergeable. Main ruleset #28804009 is active: PR required, CI + Website Checks required, Squash only, no bypass, zero required approvals.
- CI Validation 48481039279: SUCCESS 8/8 on PR head 79b0e6b7752efc423126fc598446bf2b39cf308b.
- Test Builds 48481039301: SUCCESS 4/4 on the same exact head.
- Windows portable app built; Windows MSI built and passed install/launch/uninstall; Android Universal and ARM64 debug APKs built; Android API31 and API36 x86_64 emulator lifecycle passed.
- Test artifacts: Windows x64 16369862930; MSI 16369793836; Opus benchmark 16370626946; Android Universal 16370729274; Android ARM64 16371487652. These are debug/test artifacts only.
- cargo-dist release targets Windows x64 only; Android builds Universal and ARM64. Linux/macOS release targets are not configured.

## Signing
- Audio-Go GPG fingerprint: 2F524D87BE62002ECC64F3B191328E45634037AA; UID Audio-Go Release Signing <release@audiogo.invalid>.
- Do not use inherited upstream fingerprint 39CC5E917268B9C8BCDF8808CD07F0895F742E6F.
- Android keystore: JKS, alias audiogo-release, RSA-4096. Local keytool store/alias/key-password tests and GPG import/fingerprint/passphrase/signature tests passed.
- User confirmed six GitHub Production secrets were saved. GitHub does not reveal values after saving. They are not technically verified until the hosted preflight passes.
- PR #9 adds a one-time marker .github/release/first-production-release.ready to the tag workflow path filter. Merging PR #9 starts preflight automatically. The workflow validates all six values before pushing v1.0.0; on failure it stops without creating a tag. On success it tags main and dispatches release.yml.
- No v1.0.0 tag or public Release exists yet. Do not rerun stale tag workflow run 48468802135; it used the old fingerprint.

## Next actions
1. Wait for validation on the new PR head with one-time marker + memory updates.
2. Squash merge PR #9 using the exact validated head SHA.
3. Inspect the automatically triggered Production preflight/tag workflow; if preflight fails, report only the exact missing/invalid secret name, never its value.
4. Confirm v1.0.0 points to the merge commit and release.yml has started.
5. Verify all release gates and public assets: Windows MSI, Android Universal/ARM64 APK, APK package/version/signatures, GPG signatures, pubkey.asc, updater.json, install tests, and public Release.

## Product scope and physical acceptance
- First-release tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 deferred.
- Source implementation 15/15; physical acceptance 0/15.
- Physical PC + handset audible playback, gain/mute, app background/screen-off, Wi-Fi/AP/hotspot/DHCP, multi-PC fallback, route changes and calibrated acoustic latency remain unverified.
- API31/API36 emulators establish lifecycle only, not physical playback, OEM Doze behavior, RF quality or ear-to-ear latency. Opus benchmark is encoder-only; 10 ms remains production frame.
- Keep PR #4 Draft/out of scope. Do not invent an overall progress percentage because task weights are undefined.
