# Audio-Go — Latest Handoff

Updated: 2026-12-16
Repository: `Dreamboat-Q/AudioGo`
Formal branch: `main`
Live GitHub refs, PRs, checks, artifacts and release state must be queried before each handoff.

## Verified main and release state
- Protected `main`: `05f78692af0c735a64fab5acbae3d9a6ac7c3e7f`; tree: `d2d34b4b03d99cd87f6a09442c71a19377e68018`.
- PR #23 is merged. Its final tested head `689672423dfdb17b33f1a509d080aa7f14a8e557` has the **same tree** as merged main.
- Exact PR #23 head: CI Validation `49472340702` SUCCESS (9 jobs); Test Builds `49472340723` SUCCESS (4 jobs). Main push CI `49473861560` SUCCESS (10 jobs) on exact main SHA `05f7869...`.
- PR #23 corrects cargo-dist 0.32 configuration, adds exact release-plan validation and guarded recovery for the known failed unpublished v1.1.0 tag, and removes real WASAPI endpoint probes from hosted CI. The two hardware probes are opt-in and time-bounded; `.github/scripts/test-windows-volume-hardware.ps1` runs them on a physical Windows PC.
- Exact PR #23 artifacts: Windows portable `16846609449`; Windows EXE install-test `16847144022`; Android ARM64 `16847633646`; Android Universal `16847718475`; Opus benchmark `16848046014`. All were produced from the tested tree above. The Windows install-test artifact expires 2026-12-18; these are test artifacts, not signed release assets.
- v1.0.0 remains public and unchanged (15 assets); never retag or mutate it.
- Repository version is `1.1.0`. Annotated tag `v1.1.0` currently has tag-object SHA `eaf703dbc74745afa36d0913a66c208884271836` and still peels to the known failed unpublished source `785703d5104671f845b8efb08329648963973a53`. GitHub Releases lookup for v1.1.0 returns 404; no Draft or public v1.1.0 Release exists.
- The guarded recovery is ready on main. Dispatch `.github/workflows/publish-release-tag.yml` from `main` with `retarget_unpublished=true` and `expected_tag_object_sha=eaf703dbc74745afa36d0913a66c208884271836`. The workflow must confirm the exact old tag object, known failed peeled commit, and absence of a Release/Draft before its compare-and-swap retarget and release dispatch. Do not manually force-push the tag or bypass these guards.
- `dist-workspace.toml` now uses `allow-dirty = ["ci"]`; the exact cargo-dist 0.32 release-plan check passed in CI.

## Product and acceptance state
- v1.1.0 product work merged in PR #21 includes the Chinese-first Android UI, Windows NSIS EXE installer, GO icon cleanup, updater feed alignment and version 1.1.0 / Android versionCode 1001000. PR #23 is release/CI hardening, not a new playback feature.
- Windows + Android only; wireless Wi-Fi/LAN or phone hotspot only. No USB, ADB, RNDIS or wired phone transport.
- Automatic reconnect is limited to already paired identities; unknown devices still require explicit approval.
- No app-authored Toast, mute flash, status lamp or extra prompt. Microphone remains deferred. Production Opus frames remain exactly 10 ms.
- Do not label control RTT as ear-to-ear latency.
- First-release source capability map remains 15/15 groups; physical Windows + Android acceptance remains **0/15**. CI, installers and emulators are not physical acceptance.

## Open PRs and exclusions
- PR #24 is a documentation-only correction to the Chinese README's release status and is being used to carry this memory refresh.
- PR #4 remains Draft and must not be merged wholesale: it includes microphone and USB/ADB paths and restores a pilot tone; some of its files already match main.
- PR #22 is closed as superseded by PR #23.
- No local repository/worktree was mounted in this session; local uncommitted changes cannot be claimed or verified.

## Next executable work
1. Run the guarded v1.1.0 tag-recovery workflow with the exact inputs above; inspect its result and the subsequent signed Release workflow.
2. Fix only demonstrated release/build failures, with at most three materially different attempts per blocker. Keep exact-SHA evidence and memory current.
3. Prepare physical Windows + Android acceptance. Keep every item NOT TESTED until real devices are exercised; the user owns final listening/acceptance, while engineering can continue independently.
