## 2026-12-10 — Audio-Go-owned release signing identity checkpoint

- PR #8 is merged; current protected main at checkpoint: `14e1dd3b761a01c081e2a9e1366837e12a5fe02a`.
- PR #9 (`fix/project-owned-release-signing`) carries the release-identity correction: it replaces the inherited upstream GPG fingerprint, pins the new project key in both release workflows, and changes verifier instructions to import the included `pubkey.asc`. The PR also adds `docs/RELEASE_SIGNING.md`.
- The former fingerprint `39CC5E917268B9C8BCDF8808CD07F0895F742E6F` resolves to an upstream public key whose UID names a different individual. Do not use that private-key identity for Audio-Go.
- New project-owned OpenPGP identity: fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`, UID `Audio-Go Release Signing <release@audiogo.invalid>`, Ed25519 signing key. The `.invalid` email is deliberately non-routable and is not a contact address. Release notes now instruct verifiers to import the shipped `pubkey.asc`, not fetch the inherited key from keys.openpgp.org.
- A new Android JKS keystore was generated for alias `audiogo-release` (RSA 4096, SHA-256, 10,000-day validity). Separate random passwords were generated for the keystore and key.
- The actual generated Android keystore passed keytool store/alias/password checks and temporary PKCS#12 private-key import. The generated GPG private key passed import, fingerprint pin, passphrase unlock, detached signing and verification in an isolated GPG home. The repository preflight-equivalent check passed with these real generated materials.
- These six values exist only in the current secure working environment; they have **not** been uploaded to GitHub. No secret values belong in Git, docs, logs or chat. After PR #9 merges, add the following GitHub Environment secrets under `Production`: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`.
- Do not rerun the failed v1.0.0 tag job until PR #9 has merged and all six Production secrets are saved. Otherwise the old main-branch GPG fingerprint would reject the new project key.
- Signing-key generation and local validation are complete; GitHub Environment secret storage, production preflight, official tag, signed Windows MSI / Android APKs, and public Release remain incomplete. Physical acceptance is still a separate gate.

# Audio-Go — Latest Handoff

Date: 2026-12-10 (Asia/Singapore)
Repository: Dreamboat-Q/AudioGo
Protected main: 5814b66f307ec61728071ce0be42ed5ea2af42b4
Merged source tree: efde3962bb57cff59a1919fa046cc1654bc4cac4
PR #7: merged by Squash through protected main
PR #4: still Draft; do not merge (out-of-scope microphone / USB / ADB paths)

## Exact verification
- PR-head tree d30c7ab02071945d0c1eb9198698458c1fc07d36 and merged main tree are identical (efde3962bb57cff59a1919fa046cc1654bc4cac4).
- CI Validation 48368219469: SUCCESS, all eight jobs passed on this exact source tree.
- Test Builds 48368219479: SUCCESS 4/4. Windows x64 + MSI install-test built; Android Universal + ARM64 debug APKs built; Android API31 and API36 x86_64 emulator lifecycle tests passed.
- Artifacts (debug/test only): Windows x64 16316171708; MSI 16315923060; Opus benchmark 16316771303; Android Universal 16317750478; Android ARM64 16316082289.
- Main push CI 48468802041 was still running on merge SHA. Frontend, Website, dependency audit, rollback-safety and signing-preflight tests passed; Windows and Android backend jobs were in progress at latest poll.
- Production Opus frame remains 10 ms. Encoder benchmark is not ear-to-ear latency.

## Automatic discovery and connection
- Discovery starts during app initialization after native event listeners register.
- Windows discovery uses custom UDP Presence broadcast + multicast 224.0.0.124 and mDNS `_gemacast._tcp.local.`. Android listens for Presence/mDNS and scans current Wi-Fi/SoftAP /24 networks every 5 seconds while not streaming.
- Client identifies already-paired PCs by stable device ID, updates address from fresh Presence after DHCP changes, concurrently probes eligible candidates, selects the lowest measured control-plane HTTPS RTT, and silently falls back to the next host.
- Unknown PCs require explicit first-time approval. Tests cover multi-PC selection, next-host fallback, DHCP change, app reopen, offline launch then Wi-Fi restoration, network changes and paired-device allowlist.
- Probe RTT is not audio or calibrated ear-to-ear latency. Wi-Fi/AP/hotspot physical testing remains outstanding.

## Release status and immediate blocker
- No v1.0.0 tag and no public GitHub Release exist.
- Tag workflow 48468802135 failed before tag creation. Job 148887492679 reports: ANDROID_KEYSTORE_BASE64 is not configured in the Production environment.
- Preflight exits on first missing secret; other inputs remain unverified.
- Required Production secrets: ANDROID_KEYSTORE_BASE64, ANDROID_KEY_ALIAS, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_PASSWORD, GPG_PRIVATE_KEY, GPG_PASSPHRASE. GPG fingerprint 39CC5E917268B9C8BCDF8808CD07F0895F742E6F is pinned in workflow code, not a secret.
- Never send signing secrets in chat. After all six secrets are saved in GitHub Settings → Environments → Production, rerun job 148887492679. If preflight passes, it creates the tag and starts formal signed Release.
- Previous failed Release 47600323899 had AAPT2 launcher-resource and Windows firewall-rule failures; PR #7 fixed icon generation, MSI firewall rules/cleanup and rollback safety. New build/install tests passed.

## Scope and acceptance
- First release: 15 tasks (#1–#7, #18–#20, #22–#26). Microphone #8–#17 and #21 are deferred.
- Tracker records source implementation 15/15. Physical acceptance remains 0/15; emulator results do not count as real handset or PC acceptance.
- Android manifest does not request RECORD_AUDIO/RECORD. Playback foreground-service notification is platform-required; no extra app-authored status/mute popup or flash is intended.
- Android process death/force-stop is not guaranteed to restart playback. API37+ same-configuration AAudio route callback remains parked.
- No task weights exist; report source, CI/build, emulator, physical acceptance and signing separately rather than inventing a total percentage.

## Next actions
1. User configures six Production Environment secrets; do not share secret material in chat.
2. Rerun job 148887492679 and inspect result. If preflight passes, monitor tag creation and formal signed Release.
3. Verify release assets: Windows x64 MSI, Android Universal/ARM64 APKs, package/version identifiers, GPG signatures, APK signature, updater.json and public Release.
4. Complete physical Windows PC + Android handset acceptance using docs/FIRST_RELEASE_ACCEPTANCE.md, recording all 15 tasks as PASS/FAIL/NOT TESTED.
5. Keep PR #4 Draft and out of first-release scope.