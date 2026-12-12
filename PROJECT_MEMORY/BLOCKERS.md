# Audio-Go — Active Blocker / Trial Ledger

Updated: 2026-12-12
Authority: live GitHub is authoritative for refs, PRs, checks and artifacts. This file records causes, trials, limits and next proof.

## Trial rules
Record every materially different attempt with exact SHA, command/test, result and reason. Do not repeat a failed route without new evidence. Maximum three materially different attempts per blocker, then pause it and switch workstreams. Remove resolved blockers from this queue while preserving proof in TEST_RESULTS and durable conclusions in WORKING_SET.

## Active — signed v1.0.0 release-resume workflow
**Symptom:** Resume now dispatches the formal Release successfully, but the first production Release run failed at Android APK verification before the emulator test; the Draft remains private.

**Confirmed causes and prior attempts**
1. Run 48702688356: `gh release view v1.0.0` could not find the Draft because its HTML path is `untagged-...`; tag-based CLI lookup was wrong.
2. Run 48711840616, job 149736794476: GET Release ID 476258595 returned HTTP 403 `Resource not accessible by integration`; the resume workflow had `contents:read`, insufficient for the private Draft lookup and tag write.
3. Superseded PR #12 proposed `contents:write` + `actions:write`, fixed Release ID 476258595 / `draft=true` checks, the known-old-target allowlist, peeled-tag verification and dispatch from v1.0.0 with `tag_created=false`. PR #12 was not the merged repair; PR #16 is the replacement route based directly on current main.
4. PR #12 head 71fcb96e3c10bf045f8702b11c47a3af18b2ad33 passed its own CI 48747905548 and Test Builds 48747905489. Those are valid for that old head only.
5. Route audit: PR #12 base was 4eefe5470b04114edc57901c15dd157f420b1a56. Against current main 36a00ebe64522b1df2b1343bff1ede32a7472a61 it is diverged: 7 commits ahead, 3 behind, merge-base 4eefe5470b04114edc57901c15dd157f420b1a56. Do not merge it unchanged.
6. Runs 48803691055 / 48803691048 are PR #15's memory-compaction runs on head f577c8b04a55419e4a184c703cdcfae3d7fa09f6, not PR #12. Do not attribute them to #12.
7. Release signing preflight job `148887492679` on main SHA `5814b66f307ec61728071ce0be42ed5ea2af42b4` (2026-12-10) logged the Production Android keystore, alias, store/key passwords, GPG private key and GPG passphrase as empty; it failed specifically on missing `ANDROID_KEYSTORE_BASE64`. This is confirmed historical evidence, not proof of today's secret state. That old run also logged a superseded GPG fingerprint; current release workflow pins the project-owned fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`.

**Current repair route**
- Independent code audit found a race in the initial guard: an unconditional `git push --force` could overwrite a concurrent annotated-tag ref update occurring after the peeled-target allowlist check. This was a preventative route finding, not a reproduced production incident.
- Hardening commit `7d6bb0cf3e887db5c46f9ef67e8542beb80c108f` captures the annotated tag-object SHA, rechecks the live ref and uses `--force-with-lease=refs/tags/v1.0.0:<expected-object-sha>`. The regression test requires the lease and rejects unconditional force push. Tested source SHA `39676068e3a5e4aba606b5660c6e31f9a86c9cf4` passed CI Validation and Test Builds; see `TEST_RESULTS.md` for exact runs and artifacts. Later marker/memory-only commits created a newer live PR HEAD, which must pass its own exact-head checks before merge. Always query the live HEAD and runs from GitHub; do not copy stale run IDs into this active blocker.
- Replacement branch `fix/resume-release-current-main` is based directly on current main and selectively carries only the release marker, guarded resume workflow, and acceptance-procedure changes. Do not copy PR #12's stale memory files over the compact structure.
- Workflow retains private-Draft checks, least-purpose permissions, exact triggering SHA checkout, fail-closed old-tag allowlist, peeled-tag verification, and dispatch from the exact tag.
- New fail-closed gate: the resume job uses the `Production` environment and runs the existing Android/GPG signing preflight before reading or moving the tag. If any signing secret is missing or invalid, the job must stop with the tag and Draft untouched. Current Production secret availability remains unverified until this guarded workflow runs.
- The acceptance procedure now explicitly includes PC restart/session-reset reconnect verification and release-source provenance.
- Next: inspect the replacement PR diff and ancestry; run CI Validation and Test Builds against its exact latest HEAD; inspect every job and artifact; merge only through the active main ruleset after checks pass.
- After merge, inspect the one-shot resume run and formal Release run. Confirm Draft ID/tag/draft, exact tag peel == triggering merge SHA, Production environment, signed Windows MSI and Universal/ARM64 APKs, apksigner, no microphone permission, GPG signatures, pubkey.asc, updater.json and SHA-256. Keep Draft private on any failure. Never retag a published release.
- Stop condition: if the replacement workflow fails on an unexpected Draft/tag state or cannot prove provenance, keep the Draft private and do not retry by bypassing guards or using a personal token.

## Parked — Android API 37+ active output-route callback
- Existing pre-API37 AAudio disconnect/rebuild recovery and Kotlin output-device inventory callback exist; inventory changes do not prove all active route transitions.
- Current compile SDK is 36 and Rust Oboe 0.6.1 does not expose the required same-config routing callback setter.
- Upgrade SDK/native bridge or extend/fork Oboe only after a reproduced physical gap or explicit API37+ requirement. Current decision: park; avoid speculative wrapper maintenance.

## Separate physical acceptance gate — 0/15
- Real Windows + Android acceptance remains NOT TESTED for volume/mute, PC restart/session expiry, Wi-Fi/AP/hotspot/DHCP/fallback, output routes, background/screen-off/Doze, jitter/loss, conversion and calibrated latency.
- CI, MSI/package builds, emulator lifecycle, source review and encoder benchmarks are not physical acceptance.
- Record device/model/build, app SHA, artifact IDs, steps, observations and result in docs/FIRST_RELEASE_ACCEPTANCE.md.

## Resolved source fixes
- **#20 PC restart reconnect:** PR #13 merged as ab7f85122d82b6f6ad8c2ae884435d7e0a235500. Root cause: volatile active-session Presence was misused as durable pairing trust. Paired-ID allowlist and authenticated certificate/trust handshake remain. Physical reboot/session-expiry proof pending.
- **#1 PC volume default:** PR #14 merged as 9143cf26a727b3eb529a869827371f5a1e8b14e3. New installs/missing settings default matchPcVolume=true; saved explicit OFF remains OFF. Physical volume/mute matrix pending.

## Release facts
- Draft Release ID 476258595: tag_name=v1.0.0, draft=true, unpublished; no public Release.
- Draft currently contains nine assets from the incomplete earlier build. Replace/verify against final source; require signed MSI/APKs, pubkey.asc, updater.json, checksums and GPG signatures.
- Current annotated tag v1.0.0 peels to c410f27ffa49d7456b6f5d3c68e0513e398b35b2, not current main. The replacement resume workflow must align it only under the guarded unpublished-Draft conditions.
- Prior formal Release 48485796156 passed signing preflight and Windows MSI install/launch/uninstall, then failed Android versionCode guard (expected 10000 vs actual 1000000) before apksigner/emulator. PR #10 corrected the guard; a fresh full signed Release is required.
- Project-owned GPG fingerprint: 2F524D87BE62002ECC64F3B191328E45634037AA. Never use inherited upstream signing identity or expose secrets. Android JKS is a long-lived identity.


## 2026-12-12 — Formal Release run blocked by apksigner path resolution

- Resume run `48981696333` passed Production signing preflight and moved `v1.0.0` to exact source `77f367cf029b742cbfbdc96bf612ebb4c36dea81`. Release run `48981722687` checked out that exact commit.
- Production signing inputs are valid: job `150656056753` reported the Android keystore/alias/store+key passwords and pinned GPG fingerprint/passphrase all valid. Do not ask the user to paste secrets into chat.
- Windows cargo-dist build, Draft host, MSI build and MSI install/launch/uninstall passed. Android Universal and ARM64 APKs built, were signed with the configured Android keystore and uploaded to the private Draft.
- Android job `150664923353` failed in “Verify APK metadata, signatures, and first-release permissions”. Package metadata passed (`com.apir.gemacast`, versionName `1.0.0`, versionCode `1000000`), then shell attempted to execute `/usr/share/bash-completion/completions/apksigner` and failed with permission denied / exit 126. Root cause: broad `find /usr` selected a non-executable bash-completion file rather than the SDK executable. The emulator steps were skipped.
- Installer gate `150665449760` failed as expected; GPG signing, `pubkey.asc`, updater generation and announce were skipped. Release ID `476258595` remains `draft=true`, unpublished; annotated tag `v1.0.0` peels to `77f367cf029b742cbfbdc96bf612ebb4c36dea81` (tag object `13de23e0fbeaa9808eac9db2abb5a920544b9fb0`).
- PR #17 corrects tool discovery (PATH first, executable-only Android SDK build-tools fallback), adds a CI regression test, adds safe manual workflow_dispatch from main, and allowlists only this exact failed unpublished tag source for the next guarded retry. Do not manually move the tag or publish the current Draft.
