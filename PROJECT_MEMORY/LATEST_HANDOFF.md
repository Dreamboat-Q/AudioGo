# Audio-Go — Latest Handoff

Updated: 2026-12-12
Repo: `Dreamboat-Q/AudioGo`
Live refs, PR HEADs, CI runs, artifacts and release state must be queried from GitHub; do not store self-invalidating run IDs as current truth.

## Verified release checkpoint
- Protected `main`: `4b6531fde33e76338eb3de66212a35e9bcf21728`; tree: `fcaecf06a5886b48c94ca70a2ee5594434250439`.
- PR #17 merged by protected Squash. Its exact source head `206d651cb6ef538520df947671dbf24950124b8b` passed CI Validation run `48985223750` (9/9) and Test Builds run `48985223754` (4/4). Windows MSI install/launch/uninstall and Android API 31/API 36 emulator install/launch/uninstall passed.
- Post-merge main CI run `48987345531`: SUCCESS, 10 jobs. Release-resume run `48987345534`: SUCCESS, source/head SHA equals main merge commit. Formal Release run `48987366888`: SUCCESS, exact `head_sha` equals main merge commit.
- Release ID `476258595`, tag `v1.0.0`: public (`draft=false`, `prerelease=false`), published 2026-12-12 15:17:16 UTC. Annotated tag object `819ace75b8920fc30aa8a97d1a9e53daa2b855c9` peels directly to main SHA above.
- Release jobs: plan, Production signing preflight, Windows/Android build, Draft hosting, MSI build/test, APK build/signature/metadata/permission test, Android API 31 emulator install/launch/uninstall, GPG asset signing, public key export, updater generation and announce all succeeded. Rollback was skipped because publication succeeded.
- Production assets include Windows x64 MSI + ZIP, Android Universal + ARM64 APK, detached `.sig` files, `pubkey.asc`, `sha256.sum`, per-archive checksums, source archive, `dist-manifest.json` and `updater.json`. Published GPG fingerprint: `2F524D87BE62002ECC64F3B191328E45634037AA`.
- Release APK log confirmed package `com.apir.gemacast`, versionName `1.0.0`, versionCode `1000000`, APK Signature Scheme v2/v3, and no microphone permission. Windows MSI test covered custom path, launch, uninstall, firewall-rule cleanup and preservation of a user-owned rule.
- Exact production release asset IDs/digests and job evidence are in `PROJECT_MEMORY/TEST_RESULTS.md`.

## Current product and acceptance state
- Source implementation checklist remains 15/15 for first-release tasks #1–#7, #18–#20, #22–#26. This is source status, not an overall completion percentage.
- Physical Windows + Android acceptance remains **0/15**. CI, Windows MSI tests, Android emulator tests and signed release assets do not prove real-device audio playback, Wi-Fi/DHCP recovery, OEM screen-off behavior, route changes or calibrated ear-to-ear latency.
- Product contract unchanged: Windows + Android only; wireless Wi-Fi/LAN/hotspot only; no USB/ADB/RNDIS/wired phone transport; paired-device identity required; no app-authored status/mute flashes or toasts; microphone #8–#17 and #21 deferred; production Opus frames remain 10 ms.
- No local repository/worktree was mounted in this session. Do not claim local status or clean working tree.

## Open work and route audit
- PR #4 remains Draft, head `87e3e6eaa8265c080b788fda25ca04dabbd82cb0`, based on stale `6f49a5b5686f00f4af9000dff4280dee07767bea`; compared with current main it is 220 commits ahead / 12 behind, 57 files changed, and not mergeable. It contains microphone permissions/code, USB/ADB TCP transport, and a keepalive patch that restores a 20 Hz tone instead of main's digital silence. Do not merge wholesale.
- PR #4's `cpu_sampler.rs` and `udp_audio_sender.rs` blobs are already identical to main; its adaptive.rs and engine/keepalive changes differ. Avoid re-porting existing code or accepting mic/USB/tone regressions. Any future extraction must be selective, based on current main, and independently tested.
- PRs #13/#14/#15/#16/#17 are merged. PR #18 is the only new open non-draft PR; its GPG signature hardening code SHA `f5d8365acc507c98c6f9d932629700bd528ffc71` passed CI Validation 9/9 and Test Builds 4/4. Query the live PR #18 HEAD before merge because a subsequent docs-only memory commit may require fresh exact-head checks. PR #4 is the other open PR and remains Draft. PR #12/#6/#3/#1 closed unmerged.
- Main ruleset `28804009` is active: PR required, squash only, required CI + Website Checks, review-thread resolution required, no bypass actors. Main is protected.
- Resolved release blocker: PR #17 repaired executable apksigner resolution and bounded resume; formal release now passed. New audit finding: GPG asset signing must explicitly pin the key and verify each generated signature before upload. PR #18 implements the fix and its code SHA passed CI + Test Builds; merge only after the final live PR HEAD has its own required checks.
- Parked, not blocking v1.0.0: Android API 37+ same-config output-route callback; revisit only after a reproduced physical route gap or explicit requirement.

## Next executable task
1. Validate the pinned-key GPG sign-and-verify change and its disposable-key regression test on the exact PR HEAD.
2. Merge only through the active protected-main ruleset after exact-head CI.
3. Continue non-microphone engineering and physical-acceptance readiness; do not wait idle for the user. Keep physical acceptance at 0/15 until actual device evidence is recorded.
