# Audio-Go — Latest Handoff

Updated: 2026-12-12
Repo: `Dreamboat-Q/AudioGo`
Current main: `36a00ebe64522b1df2b1343bff1ede32a7472a61`
Main tree: `c6ac864fc2d87e27fd13a1e43acffe698d5bcae2`

## Verified live state
- PR #15 memory compaction is merged. The four-file compact recovery structure is live on main.
- PR #13 reconnect fix and PR #14 default PC-volume matching are merged.
- Main CI run `48805655692` passed all 9 jobs on exact main SHA `36a00ebe64522b1df2b1343bff1ede32a7472a61`.
- Active Repository Ruleset `28804009` protects `refs/heads/main`: no deletion/non-fast-forward, PR required, unresolved review threads blocked, Squash only, strict required checks CI + Website Checks. Required approving review count is 0.
- PR #12 is still open but stale: head `71fcb96e3c10bf045f8702b11c47a3af18b2ad33`, merge-base `4eefe5470b04114edc57901c15dd157f420b1a56`; compared with current main it is 7 ahead / 3 behind and diverged. Do not merge unchanged.
- Replacement branch `fix/resume-release-current-main` carries only the release-resume marker/workflow and physical-acceptance procedure changes onto current main. Verify its live PR/HEAD before acting.
- PR #4 remains Draft and out of v1.0 scope; its branch contains microphone/USB/ADB-related work. Do not merge it.

## Release gate
- No public v1.0.0 Release. Draft ID `476258595` remains private (`draft=true`) with nine old assets.
- Annotated tag `v1.0.0` currently peels to `c410f27ffa49d7456b6f5d3c68e0513e398b35b2`, not current main. The new resume workflow must only realign it from this known old target to the exact triggering source SHA while the Draft remains private.
- Require exact-head CI + Test Builds for the replacement PR. After merge, verify the resume workflow, exact tag peel, signed Release workflow source SHA, Windows MSI, signed Universal/ARM64 APKs, apksigner, no mic permission, GPG signatures, pubkey.asc, updater.json and checksums. Keep the Draft private unless all gates pass.

## Product / acceptance
- Source capability groups: 15/15 implemented by checklist; physical Windows + Android acceptance remains **0/15**.
- Only Windows PC + Android; wireless Wi-Fi/LAN/phone hotspot; no USB/ADB/RNDIS or recurring manual pairing. Unknown hosts require explicit trust.
- Microphone #8–#17 and #21 deferred. Opus production frames remain 10 ms. HTTPS control RTT is not ear-to-ear latency. Android START_NOT_STICKY is not process-death restart.
- CI, test artifacts and emulators are not real-device acceptance.

## Next executable work
1. Verify replacement PR diff, branch ancestry and no stale memory files; obtain exact latest HEAD.
2. Run/inspect CI Validation + Test Builds on that exact HEAD, including every job and artifact SHA/expiry.
3. Merge via protected Squash only if all required checks pass.
4. Inspect the one-shot resume and formal signed Release runs end-to-end; never publish early.
5. Keep physical acceptance blocked until the non-microphone release package is ready, then run the combined 15-group Windows + Android procedure.

No local repository/worktree is mounted in this session; local uncommitted changes cannot be assessed. GitHub remote state only was verified.
