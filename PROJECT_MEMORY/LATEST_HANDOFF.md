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

## Current PR #16 verification checkpoint
- PR #16 current head is `c15546e7dd8813c9035906c58c0fbafef268e9e4` (code hardening commit `7d6bb0cf3e887db5c46f9ef67e8542beb80c108f`), based on main `36a00ebe64522b1df2b1343bff1ede32a7472a61`; mergeable, not merged.
- Previous PR #16 head `94ca277ab2f1f3ef59a2c90d13a7fc98fdafa27d`: CI Validation run `48975222581` passed 9/9. Test Builds run `48975222520` was still running at last check: Windows desktop/MSI/Opus jobs passed and produced artifacts `16617132542`, `16616922819`, `16617092571`; Android Universal/ARM64 build was still on Universal APK. These results do not validate the newer lease-hardening commit.
- Independent review found unconditional remote tag force-push could race a concurrent tag-ref change. New HEAD uses annotated-ref SHA + `--force-with-lease` and regression test rejects unconditional force. Intermediate runs `48976828437` / `48976828373` on `871e72ce...` were cancelled by the final documentation update. Current exact-head CI `48976900773` and Test Builds `48976900693` are in progress on `c15546e...`; inspect every job and artifact against this SHA.
- Release ID `476258595` remains private Draft; tag `v1.0.0` still peels to `c410f27ffa49d7456b6f5d3c68e0513e398b35b2`. Do not trigger resume or publish until the new PR is merged and the complete signed-release gates are inspected.
- Physical Windows + Android acceptance remains 0/15.

## Next executable work
1. Verify exact-head CI Validation + Test Builds for `c15546e...` (runs `48976900773` / `48976900693`); inspect every job, including API 31/36 emulator matrix, and all artifact IDs/digests/expiry.
2. If any job fails, inspect that exact job log and fix only the demonstrated cause. Do not use `94ca277...` CI as evidence for the new HEAD.
3. Independently review final diff, test script, tag compare-and-swap behavior, memory consistency and PR review threads.
4. Merge PR #16 only through protected Squash after all required checks pass.
5. Inspect one-shot resume + formal signed Release source SHA, signatures, APK signing/permissions, updater metadata and checksums. Keep Draft private on any failure.
6. Run the combined 15-group physical Windows + Android acceptance only when release packages are ready.

No local repository/worktree is mounted; only remote GitHub state was verified.
