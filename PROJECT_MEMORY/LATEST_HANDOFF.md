# Audio-Go — Latest Handoff

Updated: 2026-12-13
Repo: `Dreamboat-Q/AudioGo`
Live refs, PR HEADs, CI runs, artifacts and release state must be queried from GitHub; do not store self-invalidating run IDs as current truth.

## Verified main and release state
- Protected `main`: `d843feed6837fac6fc758d3f33bf5460c60b11d6`; tree: `7b94b5e36589c1e5f844fe0c1f91caa8910866ce`.
- PR #18 merged by protected Squash. It pins future GPG asset signing to the Audio-Go fingerprint via `--local-user`, immediately verifies each detached signature, and requires `VALIDSIG` to match the pinned signing/primary fingerprint.
- PR #18 exact HEAD `2b1273fabf4cf5ec5652c056dcb3f52201157570`: CI Validation run `49061805560` SUCCESS (9 jobs); Test Builds run `49061805564` SUCCESS (4 jobs). Both `head_sha` values matched exactly. Disposable-key test forced an unrelated default GPG key, verified MSI/ZIP/APK signatures with the pinned key, rejected tampered content and rejected an unavailable fingerprint.
- Post-merge main CI run `49062660770`: SUCCESS, 9 jobs on exact main SHA `d843feed6837fac6fc758d3f33bf5460c60b11d6`.
- PR #18 changed code only for future release signing; it did not re-sign or mutate v1.0.0 assets. Main README, signing docs, acceptance provenance, roadmap and compact project memory were reconciled.
- Release ID `476258595`, tag `v1.0.0` remains public, not prerelease; 15 published assets. Annotated tag peels to the earlier release source `4b6531fde33e76338eb3de66212a35e9bcf21728`. Do not retag or mutate published v1.0.0.
- Main ruleset `28804009` remains active: PR required, squash only, required CI + Website Checks, review-thread resolution, no bypass actors.

## Current product and acceptance state
- Source capability checklist remains 15/15 for first-release tasks #1–#7, #18–#20, #22–#26. This is not a weighted completion percentage. #18 production remains at the required 10 ms frame contract pending end-to-end field evidence; #24 API37+ same-config route callback remains parked.
- Physical Windows + Android acceptance remains **0/15**. CI, MSI install tests, emulator lifecycle, GPG tests and signed release assets do not prove real-device audio, Wi-Fi/DHCP recovery, OEM screen-off behavior, output-route changes or calibrated ear-to-ear latency.
- Product contract unchanged: Windows + Android only; wireless Wi-Fi/LAN/hotspot only; no USB/ADB/RNDIS/wired phone transport; paired-device identity required; no app-authored status/mute flashes or toasts; microphone #8–#17 and #21 deferred; production Opus frames remain 10 ms.
- No local repository/worktree was mounted in this session. Do not claim local status or clean working tree.

## Open PR and route audit
- PR #4 is the only open PR and remains Draft: head `87e3e6eaa8265c080b788fda25ca04dabbd82cb0`, base `6f49a5b5686f00f4af9000dff4280dee07767bea`, 220 commits ahead / 12 behind current main, 57 files changed, not mergeable. It contains microphone permissions/code, USB/ADB TCP transport and a keepalive patch restoring a 20 Hz tone instead of main's digital silence. Do not merge wholesale.
- PR #4's `cpu_sampler.rs` and `udp_audio_sender.rs` blobs already match main; its adaptive.rs and engine/keepalive changes differ. Avoid duplicate porting and any mic/USB/tone regressions.
- PRs #13–#18 are merged. PR #12/#6/#3/#1 closed unmerged. No other open PR was returned by the latest PR listing.
- Resolved release blockers: apksigner path and bounded release-resume route (PR #17); GPG signer selection and per-asset verification (PR #18). See TEST_RESULTS for exact evidence.
- Parked, not blocking v1.0.0: Android API 37+ same-config output-route callback; revisit only after a reproduced physical gap or explicit requirement.

## Next executable work
1. Continue independent non-microphone audit of #18/#19/#22–#26, beginning with adaptive/jitter policy and latency measurement boundaries; do not merge PR #4 wholesale.
2. Prepare a practical physical acceptance run from the signed v1.0.0 assets, but keep all 15 results NOT TESTED until the user runs actual Windows + Android devices.
3. Keep memory concise and dynamic GitHub status queried live; do not create docs-only commits merely to record new run IDs.
