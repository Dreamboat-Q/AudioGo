## 2026-12-16 current checkpoint — supersedes stale release state below

- **v1.1.0 tag recovery is complete.** Protected-push fallback PR #26 is merged. Tag object `9bf540530ace1c6a63e724ac3468220574487ab6` points to current main `fee41771550e9f547ab2a4788a21e58c4d48fc4b`. Tag workflow run `49711818966` succeeded and its log confirms exact-object `--force-with-lease` recovery after Release 404.
- **v1.1.0 publication is still in progress.** Release run `49711846421`: plan succeeded; Production signing-material preflight succeeded; Windows cargo-dist build was in progress at this checkpoint. No Draft/public Release yet. Continue this run; do not create a second release path unless it fails.
- Main CI `49711824088` passed 9/9 on exact main SHA. PR #26 CI `49710978351` passed 9/9. PR #26 Test Builds Windows EXE install/migration/launch/firewall/uninstall passed; Android build still in progress. Previous exact application-source tree passed Android API 31/36 emulator tests.
- **Physical acceptance remains 0/15.** Emulator, CI and installer tests do not prove actual audio playback, real Windows WASAPI device behavior, phone OEM background survival, reconnect recovery or calibrated ear-to-ear latency. Keep these NOT TESTED until the user exercises real devices.
- **PR #4 remains unsafe to merge wholesale** because it contains USB/ADB and microphone scope contrary to the product constraints.
- Manual `workflow_dispatch` was unavailable through the connected GitHub interface; PR #26 supplies a protected-main, exact-SHA one-shot trigger. Keep the original dispatch path and all fail-closed guards. Do not manually force-push tags.
- TinyFish wallet was negative. Free Search/Fetch remained available; no paid browser automation, auto-reload or payment binding was used.

# Audio-Go — Active Blocker / Trial Ledger

Updated: 2026-12-16
Authority: GitHub is authoritative for live refs, PRs, checks, artifacts and release state. This file records durable causes, trials and next proof.

## Trial rules
Record each materially different attempt with exact SHA, command/test, result and reason. Do not repeat a failed route without new evidence. Maximum three materially different attempts per blocker, then pause it and switch workstreams. Remove resolved blockers from the active queue while preserving concise proof in TEST_RESULTS and durable conclusions in WORKING_SET.

## Separate physical acceptance gate — 0/15
- Real Windows + Android acceptance remains NOT TESTED for volume/mute, PC restart/session expiry, Wi-Fi/AP/hotspot/DHCP/fallback, output routes, background/screen-off/Doze, jitter/loss, conversion and calibrated latency.
- CI, MSI/package builds, emulator lifecycle, source review, release signatures and encoder benchmarks are not physical acceptance.
- Record device/model/build, app SHA, artifact IDs, steps, observations and result in `docs/FIRST_RELEASE_ACCEPTANCE.md`. The user owns final physical-device listening/acceptance; engineering continues independently.

## Parked — Android API 37+ active output-route callback
- Existing pre-API37 AAudio disconnect/rebuild recovery and Kotlin output-device inventory callback exist; inventory changes do not prove all active route transitions.
- Current compile SDK is 36 and Rust Oboe 0.6.1 does not expose the required same-config routing callback setter.
- Upgrade SDK/native bridge or extend/fork Oboe only after a reproduced physical gap or explicit API37+ requirement. Avoid speculative wrapper maintenance.

## Resolved — GPG release-asset signing assurance
- Root cause: previous `.github/scripts/sign-release-assets.sh` relied on GPG's implicit default secret key and did not immediately verify each generated detached signature.
- PR #18 merged by protected Squash as `d843feed6837fac6fc758d3f33bf5460c60b11d6`. The script now selects `--local-user "$SIGNING_KEY_FINGERPRINT"`, verifies each signature immediately and requires the GPG `VALIDSIG` signing/primary fingerprint to match the pinned Audio-Go key.
- CI regression test uses two disposable secret keys and forces the unrelated key as GPG's default; verifies the pinned signer, rejects tampered asset content, and rejects a nonexistent fingerprint.
- Exact PR HEAD `2b1273fabf4cf5ec5652c056dcb3f52201157570`: CI 9/9 and Test Builds 4/4 passed; post-merge main CI on `d843feed...` passed 9 jobs. Do not re-sign or mutate already published v1.0.0 assets.

## Resolved — v1.0.0 release resume and publication
- PR #16 replaced stale PR #12; PR #17 repaired executable apksigner resolution and added a regression test. PR #17 merged as protected Squash; exact tested source head passed CI 9/9 and Test Builds 4/4.
- First formal Release attempt failed closed because broad `find /usr` selected the non-executable Bash-completion stub `/usr/share/bash-completion/completions/apksigner` (exit 126). The fix resolves executable PATH tools first and only falls back to executable Android SDK build-tools.
- Resume run verified the private Draft, Production signing materials, known unpublished prior tag target and annotated-tag compare-and-swap lease, then moved the tag to the exact merge SHA and dispatched Release from the tag.
- Final Release run passed Windows MSI install/launch/uninstall, Android Universal/ARM64 signing and APK verification, no-microphone-permission checks, API 31 emulator install/launch/uninstall, GPG asset signing, public-key export, updater generation and final announce. Release ID 476258595 is public; tag v1.0.0 peels to `4b6531fde33e76338eb3de66212a35e9bcf21728`.
- The old apksigner failure, private Draft state and release-resume task are closed. Do not retag or mutate published v1.0.0.

## Route audit — PR #4 (do not merge wholesale)
- PR #4 remains Draft; head `87e3e6eaa8265c080b788fda25ca04dabbd82cb0`, merge base `6f49a5b5686f00f4af9000dff4280dee07767bea`; current main comparison: 220 ahead / 12 behind, 57 changed files, mergeable=false.
- It includes `RECORD_AUDIO` and microphone foreground-service permissions/code, USB/ADB TCP transport, and a `session_keepalive.rs` change that restores a 20 Hz pilot tone (main uses digital silence). This conflicts with fixed product requirements.
- Its `cpu_sampler.rs` and `udp_audio_sender.rs` blobs already exactly match main; these are not missing features to port again. `adaptive.rs` and several engine/keepalive changes differ and require a fresh, selective review before any extraction.
- Do not merge or rebase the entire PR just to make its old checks green. No new PR should carry microphone, USB/ADB, or pilot-tone changes into v1.0 scope.

## Other resolved source fixes
- **#20 PC restart reconnect:** PR #13 merged as `ab7f85122d82b6f6ad8c2ae884435d7e0a235500`. Root cause: volatile active-session Presence was misused as durable pairing trust. Paired-ID allowlist and authenticated certificate/trust handshake remain; physical reboot/session-expiry proof pending.
- **#1 PC volume default:** PR #14 merged as `9143cf26a727b3eb529a869827371f5a1e8b14e3`. New installs/missing settings default matchPcVolume=true; saved explicit OFF remains OFF. Physical volume/mute matrix pending.


## 2026-12-15 — Hosted Windows WASAPI hardware probes
- On main SHA `785703d5104671f845b8efb08329648963973a53` and PR #23 SHA `8877790a818630c9f2ebf0423874ffe472f7712e`, the Windows backend CI reached `Windows Volume Reader Tests` and remained there; both runs showed the same step in progress. The ordinary workspace tests had passed on main. The focused CI step includes tests that call the real Windows WASAPI default endpoint, which is not a reliable dependency on hosted runners.
- Fix in progress: keep deterministic volume logic tests in CI; mark only the two real-endpoint probes opt-in, add 5s/15s time bounds, and provide a PowerShell script for a physical Windows PC. This does not count as real-device acceptance.
- Remaining acceptance: run the optional WASAPI probes and full Audio-Go playback/volume checks on a real Windows PC.


## 2026-12-16 — Hosted Windows WASAPI CI dependency resolved; v1.1.0 retarget pending
- Root cause: two Windows volume tests queried the real default WASAPI endpoint and could hang on hosted runners. PR #23 marks only those probes opt-in, adds 5s/15s bounds, and adds `.github/scripts/test-windows-volume-hardware.ps1` for a physical Windows PC. Deterministic gain/mute tests remain in CI.
- Final PR #23 head `689672423dfdb17b33f1a509d080aa7f14a8e557`: CI `49472340702` SUCCESS 9/9; Test Builds `49472340723` SUCCESS 4/4. Its tree `d2d34b4b03d99cd87f6a09442c71a19377e68018` is identical to merged main `05f78692af0c735a64fab5acbae3d9a6ac7c3e7f`. Main CI `49473861560` SUCCESS 10/10 on that exact SHA.
- This closes the hosted-CI WASAPI hang; it does **not** count as physical Windows audio acceptance. Run the opt-in script on the actual PC during device acceptance.
- Release continuation: tag object `eaf703dbc74745afa36d0913a66c208884271836` still points to the known failed unpublished source `785703d5104671f845b8efb08329648963973a53`; v1.1.0 has no Release/Draft (tag lookup 404). Current main is `05f78692af0c735a64fab5acbae3d9a6ac7c3e7f`. Use the guarded `publish-release-tag.yml` dispatch with `retarget_unpublished=true` and the exact expected tag-object SHA above. Do not manually force-push or bypass its checks.
