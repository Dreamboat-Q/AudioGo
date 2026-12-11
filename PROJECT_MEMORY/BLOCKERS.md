# Audio-Go — Active Blocker / Trial Ledger

Updated: 2026-12-11
Authority: refresh live GitHub before acting; this file records root causes, attempts, results and the next untried proof.

## Trial rules
For each unresolved issue, keep: symptom/task, exact evidence/SHA, confirmed root cause (or "not isolated"), materially different attempts and outcomes, current fix and limits, next untried check, dependencies and stop condition.
Update immediately after each attempt. Never repeat a failed route without new evidence. Maximum three materially different attempts per blocker, then record and switch workstreams. On resolution, remove it from the active queue and retain a one-line conclusion in the task/working set; preserve exact proof in test history.

## Active — PR #12: resume signed v1.0.0 from the existing private Draft
**User-visible failure:** The one-shot release-resume workflow does not dispatch the signed Release.

**Confirmed causes and attempts**
1. Resume run `48702688356`: `gh release view v1.0.0` said release not found. The Draft exists by API ID, but its HTML path is `untagged-...`; CLI lookup by tag was the wrong lookup.
2. Resume run `48711840616`, job `149736794476`: direct GET of Release ID `476258595` returned HTTP 403 `Resource not accessible by integration`. The workflow had `contents:read`; access to this private Draft and retagging require write permission.
3. PR #12 changes the workflow to `contents:write` while retaining `actions:write`, looks up the fixed Release ID and verifies `tag_name=v1.0.0` plus `draft=true`.
4. It also fixes source provenance: checkout exact triggering `github.sha`; accept only the known old peeled tag target `c410f27ffa49d7456b6f5d3c68e0513e398b35b2` or a tag already at the exact triggering SHA; retag the still-unpublished annotated tag; verify the peeled tag; dispatch `release.yml` from `v1.0.0` with `tag_created=false`. Unexpected targets fail closed.
5. Previous PR #12 head `71fcb96e3c10bf045f8702b11c47a3af18b2ad33` passed CI `48747905548` and Test Builds `48747905489`, but those results are pre-rebase and do not validate the final source.

**Next proof**
- After PR #15 merges, rebase #12 onto the resulting main. Preserve the workflow and marker exactly; do not overwrite the new compact `START_HERE`, `LATEST_HANDOFF`, `BLOCKERS` or `WORKING_SET` with its stale versions. Retain the added release-provenance and PC-restart steps in `docs/FIRST_RELEASE_ACCEPTANCE.md`.
- Run exact-head CI Validation + Test Builds. Then merge #12 last through protected Squash.
- Inspect the resume workflow run: verify Draft ID/tag/draft; confirm old peeled tag target is exactly the known commit; confirm updated tag peels to the merge-trigger SHA; confirm formal Release run checks out the same tag commit and uses the intended Production environment.
- Keep Draft private on any failure. Do not use a personal token or bypass permission/provenance guards. Never force-move a published tag.

## Parked — Android API 37+ active output-route callback
- Existing pre-API37 AAudio disconnect/rebuild recovery and Kotlin output-device inventory callback exist; inventory changes do not prove every active route transition is detected.
- API37+ can preserve a compatible stream and report routing changes. Current project uses Android compile SDK 36 and Rust Oboe `0.6.1`; the required routing callback setter is not exposed by the current binding.
- Reviewed routes: upgrade SDK/NDK and implement native/Rust bridge; extend/fork Oboe binding; park pending a reproduced device gap or explicit API37+ requirement. Current choice: **park**. Do not start a wrapper fork without new evidence; it adds native maintenance.
- Physical Android speaker/wired/BT and Windows endpoint route matrix remains untested.

## Separate physical acceptance gate — 0/15
- #1 volume/mute, #20 PC restart/session expiry, #22 Wi-Fi/AP/hotspot/DHCP/fallback, #24 output routes, #26 screen-off/background, and remaining first-release audio quality items still need real Windows + Android device testing.
- CI, debug packages, emulator install/launch/uninstall, source review and encoder benchmark never count as physical PASS.
- Do not start the user's device test until the non-microphone implementation/release engineering is ready for the coordinated acceptance pass. Record actual device/model, source/package SHA, steps, observations and result in `docs/FIRST_RELEASE_ACCEPTANCE.md`.

## Resolved source fixes (not active blockers)
- **#20 PC restart reconnect:** PR #13 merged as `ab7f85122d82b6f6ad8c2ae884435d7e0a235500`. Root cause was a volatile active-session Presence flag misused as durable pairing trust. The fix retains the local paired-ID allowlist and authenticated certificate/trust handshake. Physical reboot/session-expiry/Wi-Fi recovery proof remains pending.
- **#1 PC volume default:** PR #14 merged as `9143cf26a727b3eb529a869827371f5a1e8b14e3`. New installs/missing settings default `matchPcVolume=true`; prior saved boolean choice remains intact. Physical PC master/app-session volume and mute propagation remain pending.

## Release facts
- Private Draft Release ID: `476258595`, `tag_name=v1.0.0`, `draft=true`; no public release.
- The Draft holds nine old assets from an incomplete earlier run. Re-run must replace/verify them against the final tag/source and include signed artifacts, `pubkey.asc`, `updater.json`, checksums and GPG signatures.
- Earlier formal Release `48485796156` passed signing preflight and Windows MSI install/launch/uninstall, then failed Android versionCode guard (expected 10000 vs actual 1000000) before apksigner/emulator. PR #10 corrected the guard; a new complete signed run is required.
- Project-owned GPG fingerprint: `2F524D87BE62002ECC64F3B191328E45634037AA`. Never use inherited upstream identity. No credential values in Git, docs, logs or chat.
- Android JKS is a long-lived app signing identity; do not replace after distribution without a designed signing-key upgrade path.
