# Audio-Go — Quick Recovery / Current Checkpoint

Updated: 2026-12-11
Repository: `Dreamboat-Q/AudioGo`
Protected `main`: `4eefe5470b04114edc57901c15dd157f420b1a56`

## Live state

- PR #11 is merged through protected main. Main CI `48711840564`: PASS on exact SHA `4eefe5470b04114edc57901c15dd157f420b1a56`.
- Open engineering PR #12: `fix/resume-draft-release-contents-write`; includes permission repair, revision-3 marker, fail-closed Draft/tag alignment and source-matched Release dispatch. Verify its newest head and exact-SHA CI/Test Builds live. Merge it only after PR #13's app fix is merged, so the one bounded retry ships the corrected app.
- Open engineering PR #13: `fix/autoreconnect-after-pc-restart`; head `035b48413a11f64885aaee1fe1f7393cace1627c`. CI `48745681899` and Test Builds `48745681874`: in progress at checkpoint.
- Resume run `48711840616`, job `149736794476`, failed with HTTP 403 while reading private Draft Release ID `476258595`. PR #12 raises this workflow's `contents` permission to `write`; it retains `actions: write` and all tag/ID/Draft checks.
- Tag `v1.0.0` points to `c410f27ffa49d7456b6f5d3c68e0513e398b35b2`; Draft `476258595` has `tag_name=v1.0.0`, `draft=true`. No public Release is confirmed.
- PR #4 remains Draft and outside v1.0 scope.

## Automatic discovery — current source facts

- Upstream is `apirJS/gemacast` (main `830a0a7547a5d7319505d9636875cd2ba44b31ca`). It already has UDP broadcast/mDNS and basic last-device reconnect.
- Audio-Go uses per-interface + global UDP broadcast, multicast `224.0.0.124`, and mDNS `_gemacast._tcp.local.`. Android refreshes Wi-Fi/SoftAP multicast membership every 3s and probes Wi-Fi /24 subnets every 5s while not streaming. Discovery workers are supervised/cancelled together.
- Audio-Go adds stable-ID DHCP rediscovery, a locally paired-PC allowlist, concurrent HTTPS control probes ranked by measured RTT, and fallback to the next candidate if the fastest disappears. Tests cover DHCP address change, multiple PCs, fallback, unpaired-PC exclusion, Wi-Fi return after offline start, app reopen and network changes.
- **#20 reopened:** Android excluded servers returning `device_registered=false`. PC Probe derives this from the volatile active-session registry, not persistent pairing trust; after PC restart/session expiry a still-paired phone can legitimately receive false. PR #13 removes this false pairing gate, retains paired-ID filtering and real authentication, and adds the restart regression. Do not close #20 before exact-head CI/build pass and merge.
- Network changes use online/offline + visibility events, 3s foreground polling and native interface/multicast refresh. No explicit Android native `registerDefaultNetworkCallback` was found in inspected MainActivity source. Real AP/hotspot/DHCP behaviour remains untested.
- Probe RTT is control-plane RTT, not ear-to-ear delay. Android process-death restart is not guaranteed.

## Fast but complete read order

1. Read this top checkpoint.
2. Read all of `LATEST_HANDOFF.md` and `BLOCKERS.md`.
3. Read only the newest header in `CURRENT_STATUS.md`; read `TASK_TRACKER.md` header plus the 15 in-scope rows (#1–#7, #18–#20, #22–#26).
4. Read only the newest dated section at the end of `TEST_RESULTS.md`.
5. Read `DECISIONS.md` only if a decision is changing or being questioned.
6. Read only the latest append at the end of `SESSION_LOG.md`; search old entries only for a specific historical question.
7. Read `docs/FIRST_RELEASE_ACCEPTANCE.md` for acceptance procedure, not as proof the procedure ran.
8. Independently verify live GitHub main, PR heads, exact-SHA CI/Test Builds, Release tag/Draft/public state and artifact IDs.

## Progress accounting

- Implementation tasks currently considered complete: **14/15**; #20 reopened pending PR #13. This is a count, not a weighted global percentage.
- Physical Windows + Android acceptance: **0/15**.
- No task weights are defined. Never invent a weighted overall percentage.
- Fixed scope: #1–#7, #18–#20, #22–#26. Mic #8–#17 and #21 deferred. Windows + Android only; Wi-Fi/LAN/hotspot only; no USB/ADB/RNDIS; Opus production frame fixed at 10ms.

## Immediate gates

1. Finish PR #13 exact-head Test Builds and merge #13 first. Then merge PR #12 by branch protection; its revision-3 marker verifies the private Draft, aligns the unpublished tag only from the known old commit to the exact merge SHA, and dispatches formal `release.yml` from that tag.
2. Finish PR #13 exact-head CI + Test Builds, review and merge by branch protection.
3. Verify fresh formal Release: Windows MSI, signed Universal/ARM64 APKs, metadata, no mic permission, apksigner, GPG signatures, `pubkey.asc`, `updater.json`, then public release.
4. Keep physical acceptance at 0/15 until actual device results are recorded against exact artifact SHA/IDs.

---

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

## 2026-12-10 — authoritative post-merge checkpoint

- Repository: `Dreamboat-Q/AudioGo`; protected `main` is now `5814b66f307ec61728071ce0be42ed5ea2af42b4`. The squash merge parent is the previous main `a587fc2d4a31eeb7cca1f22783350061785d1bde`; merged tree `efde3962bb57cff59a1919fa046cc1654bc4cac4`.
- PR #7 (`work/v1.0.0-release-remediation`) was merged through the protected PR path with Squash. Main ruleset #28804009 remains active: PR required, CI + Website Checks required, squash-only, no bypass. PR #4 remains Draft and is not eligible for wholesale merge because it contains out-of-scope microphone and USB/ADB paths.
- The merged tree is identical to the latest tested PR-head tree at `d30c7ab02071945d0c1eb9198698458c1fc07d36`. The source validated on the PR head is byte-for-byte the same source tree now on main.
- Exact PR-head CI Validation run `48368219469`: SUCCESS; all eight jobs passed. Exact PR-head Test Builds run `48368219479`: SUCCESS 4/4. It built Windows x64 + MSI install-test, Android Universal + ARM64 debug APKs, and passed Android API 31 + API 36 x86_64 emulator lifecycle tests.
- Latest test-only artifacts: Windows x64 `16316171708`; MSI install-test `16315923060`; Opus benchmark `16316771303`; Android Universal debug `16317750478`; Android ARM64 debug `16316082289`. These are not signed production downloads.
- Main push CI run `48468802041` is the post-merge check on `5814b66f307ec61728071ce0be42ed5ea2af42b4`. Frontend, website, dependency audit, rollback-safety and generated-key signing-preflight tests passed; Windows and Android backend jobs were still running at latest poll. Record final result only after polling the exact run.
- Release-tag workflow `48468802135`, job `148887492679`, failed before pushing any tag. Its exact log says `ANDROID_KEYSTORE_BASE64 is not configured in the Production environment`. The job stops at the first missing value, so other Production secrets have not yet been checked.
- Required Production Environment secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`, `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`. `SIGNING_KEY_FINGERPRINT` is pinned in workflow code as `2F524D87BE62002ECC64F3B191328E45634037AA`; it is not a missing Environment secret.
- No remote `v1.0.0` tag exists and Releases API is empty. After all six Production secrets are populated, rerun job `148887492679`; successful preflight will create the annotated tag and dispatch the formal Release workflow.
- Automatic discovery audit: Android discovery starts at app initialization after native event listeners are registered. Windows advertises custom UDP Presence over per-interface broadcast and multicast `224.0.0.124`, plus mDNS `_gemacast._tcp.local.`. Android listens for Presence/mDNS and probes current Wi-Fi/SoftAP /24 networks every 5 seconds while not streaming. Stable device ID links discoveries; fresh Presence updates the address after DHCP changes.
- Only already-paired PCs are eligible for unattended connection. The client concurrently probes eligible paired candidates over HTTPS, ranks by measured control-plane RTT, and silently tries the next candidate if the fastest disappears. Network/interface changes restart discovery; app resume and Wi-Fi restoration trigger recovery. Unknown PCs are not automatically paired.
- Automated discovery regressions cover lowest measured RTT among multiple paired PCs, no cached last-PC, fastest-host disappearance/fallback, unknown-PC pairing guard, DHCP `.31` → `.86`, app reopen, launch while offline then Wi-Fi restoration, network changes, and disabled/suspended auto-reconnect. Probe RTT is control-plane latency, not ear-to-ear audio latency. Physical Wi-Fi/AP/hotspot/DHCP behaviour remains untested.
- Android manifest has no `RECORD_AUDIO` or `RECORD` permission. First-release scope remains 15 tasks (#1–#7, #18–#20, #22–#26); microphone #8–#17 and #21 remain deferred. Production Opus frame remains 10 ms.
- Existing tracker records source implementation at 15/15. Physical acceptance remains 0/15. Emulator checks do not prove real-device playback, OEM background survival, actual route changes, congested-Wi-Fi performance or calibrated acoustic latency. No task weights exist; do not invent a weighted overall completion percentage.
- Immediate external blocker: user configures Production signing secrets. Real PC + handset acceptance remains separate from cloud CI.
## 2026-12-09 — latest verified engineering checkpoint (PR #7 head b05ba8a)

- Repository: `Dreamboat-Q/AudioGo`; protected `main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`; branch `work/v1.0.0-release-remediation`; PR #7 is open, non-draft, mergeable and unmerged. PR #6 is closed; PR #4 remains Draft and must not be merged wholesale.
- Exact PR head: `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`.
- CI Validation `48289618118`: SUCCESS, 7/7 jobs.
- Test Builds `48289618272`: SUCCESS, 4/4 jobs (Windows desktop/MSI; Android Universal + ARM64 APK; API 31 + API 36 x86_64 emulator lifecycle).
- Fixed the previous Android build failure: Maven Central returned HTTP 429 for Kotlin 2.0.21 artifacts because Gradle `buildSrc` plugin resolution did not inherit the root project's mirror. Added `buildSrc/settings.gradle.kts` with plugin and dependency repositories including the Google-hosted Maven Central mirror. Both APK builds then completed without HTTP 429.
- Windows MSI install/launch/uninstall passed: custom install path, LocalSubnet TCP/UDP firewall rules bound to installed EXE, port exclusions 23555–23559, Start Menu shortcut, process termination and cleanup; user-owned firewall rule survived uninstall.
- Android API 31 and API 36 emulator jobs both passed: install, Activity launch, mediaPlayback foreground service, multicast lock during playing/paused/screen-off paused, Home/background continuity, UI reopen, clean stop/lock release and uninstall. This is emulator lifecycle evidence only, not physical audio acceptance.
- Artifacts (debug/test only): Windows x64 `16278130109`; MSI `16275514630`; Opus benchmark `16277725418`; Android Universal `16277630842`; Android ARM64 `16277635891`.
- Opus encoder-only benchmark, 48 kHz stereo / 128 kbps: 10 ms production frame = 100 packets/s, p50 encode 204.40 µs, p95 233.30 µs, mean payload 161.02 B, estimated IPv4+UDP 158.41 kbps. It does not measure capture, network, jitter, decode, DAC/Bluetooth or ear-to-ear latency. Production frame remains fixed at 10 ms.
- First-release scope remains 15 tasks (#1–#7, #18–#20, #22–#26); source work exists across the 15 according to the tracker. Physical acceptance remains 0/15. No agreed task weights exist; do not invent a single overall percentage.
- Responsibility split: engineering continues independently. Real Windows PC + Android handset acceptance is the user's final acceptance pass, not an engineering blocker. Cloud emulator work remains assistant-owned and has passed API 31 + API 36.
- No `v1.0.0` Git tag or public Release exists (both API lookups returned 404). Android keystore and GPG signing secret availability remain unverified; do not dispatch production release until signing preflight is established. No unsigned/partial public release.
- API 36 was actually provisioned (`system-images;android-36;default;x86_64`) and the job passed. The test script's success banner was hard-coded to say API 31; this commit changes it to print the emulator's actual SDK level.

## 2026-12-09 — final exact-source checkpoint
- Repo Dreamboat-Q/AudioGo; protected main remains a587fc2d4a31eeb7cca1f22783350061785d1bde. Work branch work/v1.0.0-release-remediation. PR #7 open, non-draft, mergeable and unmerged. Main was not modified.
- Application source SHA: b2cea6544a7e95ff72e3c78e342d9754751a724f.
- CI Validation 48282632161: SUCCESS 7/7. Frontend Prettier, ESLint, TypeScript and Bun; Windows backend; Android backend; website; dependency audit; release rollback safety all passed.
- Test Builds 48282632544: SUCCESS 3/3. Windows desktop/MSI, Android ARM64 and Universal debug APKs, and Android x86_64 emulator install/launch/uninstall passed.
- Frontend log: 347 tests across 37 files, 0 failures. The required streamer-discovered listener fail-closed test and partial-listener cleanup test passed.
- Windows backend: Rustfmt, PC Clippy, Cargo test groups (480, 91, 77, 20 and 8 passed respectively; each reported group had zero failures), and Windows Volume Reader tests passed.
- Android backend: Rustfmt, Android Clippy and JVM/Gradle unit-test job passed (BUILD SUCCESSFUL). Website: 2 files / 4 tests passed. Dependency audit found no critical vulnerabilities. Release rollback safety tests passed.
- Windows MSI test: custom install directory and persisted path worked; TCP/UDP firewall rules bound to installed EXE and scoped LocalSubnet; TCP/UDP port exclusions 23555–23559; Start Menu shortcut; app launch; uninstall terminated process, removed app files/rules/port exclusions, and preserved a user-owned firewall rule. All MSI checks passed.
- Android API31 x86_64 emulator: Universal debug APK installed and Activity launched; mediaPlayback foreground service survived Home backgrounding and UI reopen; multicast lock held during playback and released at STOPPED; app process survived Home; APK uninstalled. Emulator lifecycle checks passed, not physical phone acceptance.
- Debug/test artifacts: MSI ID 16273281182 (4,701,432 bytes); Windows x64 portable ID 16272557483 (5,410,642 bytes); Opus benchmark ID 16271888396 (908 bytes); Android Universal ID 16271908810 (269,723,090 bytes); Android ARM64 ID 16272664853 (72,296,822 bytes).
- Opus encoder-only benchmark at 48kHz stereo/128kbps, fixed 10ms frame: 100 packets/sec, p50 encode 204.30us, p95 243.40us, average payload 161.02B, estimated IPv4+UDP 158.41kbps. This does not measure capture/network/jitter/decode or ear-to-ear latency. Production frame remains exactly 10ms, 480 samples/channel / 960 interleaved.
- Discovery channels are distinct: custom UDP Presence broadcast plus multicast 224.0.0.124; standard mDNS is 224.0.0.251:5353, service _gemacast._tcp.local.
- Auto-connect only selects previously paired PCs by stable device identity. Fresh discovery supplies changed DHCP IP; stale cached IP is not used. Candidates are concurrently measured by HTTPS control-plane RTT; lowest valid RTT is selected, with silent fallback if host vanishes. Unknown PCs still require explicit pairing. Control RTT is not audio-path or ear-to-ear latency.
- Startup improvements: await all 15 native event listeners before LAN scan; first network read becomes a baseline rather than causing a spurious restart; if required streamer-discovered listener fails, clean up successful registrations and fail closed. Regression tests passed.
- Windows PC login autostart defaults enabled and synchronizes the Windows Run entry on launch. Android manifest has no microphone recording permission. Android mediaPlayback uses the platform foreground-service notification; this is not an additional app-authored toast/status lamp. Android OS process death is not guaranteed to restart service.
- First release fixed scope is 15 tasks: #1–#7, #18–#20, #22–#26. Tracker source implementation is 15/15; physical acceptance is 0/15. There are no agreed task weights, so do not invent one weighted overall percentage.
- Remaining blockers: physical Windows PC + Android handset acceptance, real Wi-Fi/AP/hotspot/DHCP changes, physical multiple-host failover, physical screen-off/Doze/OEM behavior, audio routes/volume, measured acoustic/ear-to-ear latency, signing-credential preflight, and protected PR review/merge.
- Android keystore and GPG key/passphrase have not been verified. No signed public Release has been produced. PR #4 remains Draft and contains microphone/reverse-microphone and USB/ADB paths; do not merge it wholesale.

## 2026-12-09 — live engineering checkpoint; application/source SHA ffa9604615092f4d48fbafecd42a29db518b115f

- Repo `Dreamboat-Q/AudioGo`; protected `main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. Working branch `work/v1.0.0-release-remediation`, PR #7 open/unmerged. No main update.
- Exact-source CI `48279859027`: Frontend PASS (Prettier, ESLint, TypeScript, Bun; 0 failures, 652 expect calls), Website PASS, dependency audit PASS, rollback safety PASS. Windows and Android backend checks were still running at checkpoint.
- Exact-source Test Builds `48279859504`: Windows x64 package and Android APK jobs were still running; emulator is downstream of Android APK and had not yet reported for this SHA. Do not call this SHA fully green.
- Previous exact source SHA `304ed96f69c2b1e76a586dc3fdffd7993ada5688`: CI `48276978394` SUCCESS (7/7), Test Builds `48276978408` SUCCESS (3/3). Windows/MSI and Android Universal/ARM64 debug packages plus API31 x86_64 emulator lifecycle passed. Artifacts: Universal `16270897271`, MSI `16270398849`, ARM64 `16270083087`, Windows x64 `16269722534`, Opus benchmark `16269198503`. Debug/test only.
- Fixed Android startup race: all 15 Tauri event listeners register before LAN discovery starts; first network state is treated as baseline rather than a network transition. Added listener/cleanup and initial-network-snapshot tests; front-end gate passed on current source.
- Auto-discovery: Custom UDP Presence uses per-interface/global broadcast plus multicast `224.0.0.124`; separately, mDNS advertises/browses `_gemacast._tcp.local.` on standard mDNS `224.0.0.251:5353` (RFC 6762). Android Wi-Fi/SoftAP interface listener, dynamic multicast memberships, UDP/mDNS and 5-second /24 probe. Stable PC device ID—not cached IP—is reconnect key; fresh presence supplies changed DHCP IP.
- Auto-connect probes already-paired PCs only, concurrently measures HTTPS control-endpoint RTT, ranks measured candidates and silently falls back if one disappears. Unknown PCs still require explicit pairing approval. This is control-plane RTT, not audio/ear-to-ear latency.
- Regression cases include DHCP IP change, stale-address refusal, same-IP network switch, offline launch then Wi-Fi return, lowest RTT with/without saved PC, fallback if fastest host disappears, and unpaired-host rejection.
- Production Opus: 48 kHz stereo, 480 samples per channel / 960 interleaved samples per frame = 10 ms. Encoder validates exact frame length.
- Android manifest has no `RECORD_AUDIO` or microphone FGS permission. MediaPlayback service uses the platform foreground-service notification; this is not an app-authored toast/status lamp. `START_NOT_STICKY` does not guarantee process-kill restart.
- PR #4 is Draft and includes microphone/reverse-mic and USB/ADB paths; do not merge wholesale.
- First-release scope remains #1–#7, #18–#20, #22–#26 (15 groups). Tracker source implementation is 15/15; physical acceptance 0/15. No agreed task weights exist, so no defensible weighted overall percentage can be computed.
- No `v1.0.0` tag/public Release or successful signing run. Keystore and GPG credentials remain unverified. Physical PC+handset acceptance not recorded.
- Physical checks remain Windows mixer/device/mute/keepalive; Android volume/gain; real audio and calibrated latency; Wi-Fi/router/hotspot/DHCP change; multi-PC selection; jitter/loss; screen-off/Doze/OEM policy; Bluetooth/output routes; capture formats and Recents swipe. API37+ same-config AAudio callback remains parked.
# Current verified checkpoint — 2026-12-09

- Current PR #7 head: `f571ad471a201e186b383f6bb813f96282b86766`; application-source changes are included in this branch; the latest commit itself updates the deterministic emulator test and acceptance note.
- Protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde` (unchanged).
- PR #7 open / not merged / mergeable; PR #4 remains an open draft.
- Exact-head CI `48262226217`: SUCCESS (7/7). Exact-head Test Builds `48262226101`: SUCCESS (3/3).
- Windows MSI install/launch/uninstall and Android API 31 x86_64 emulator Home/background FGS lifecycle passed. Recents swipe is NOT automated; it must be tested physically.
- First-release denominator remains 15: source implementation 15/15; physical acceptance 0/15. No weighted overall percentage is defined.
- No v1.0.0 tag, signed release or public Release. Signing secret availability is unverified.
- Read `PROGRESS_RECONCILIATION_2026-12-09.md` for the exact baseline/delta, artifacts, blockers and estimates.



---

# Audio-Go — recovery entry

Updated: 2026-12-09 (Asia/Singapore)  
Repository: https://github.com/Dreamboat-Q/AudioGo  
Active branch: `work/v1.0.0-release-remediation`  
Active PR: [#7](https://github.com/Dreamboat-Q/AudioGo/pull/7) → `main`  
Latest application-code SHA: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`  
Latest fully validated PR / workflow head before the current documentation-only checkpoint: `5a3ac799f51ec48244a75855b409f1280a5fe4d9` (no application audio code change after the application SHA).  
Protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde` (unchanged).

## Current exact-head gates

- PR #7 head `deac92e0b050b7766f34ad76ba11d1a28f790559`; application source remains `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- CI Validation `48035914541`: **SUCCESS**, all seven jobs passed (Windows backend, Android backend, frontend, website, dependency audit, rollback safety and aggregate CI).
- Test Builds `48035914523`: **SUCCESS**, all three jobs passed (Windows x64/MSI test, Android Universal + ARM64 debug APKs, API 31 x86_64 emulator install/launch/stop/uninstall).
- Frontend: **344 passed, 0 failed** across 36 files. Windows backend groups: 480 + 91 + 77; Windows Volume Reader: 20 + 8. Website: 4 tests. Release rollback safety: 5 scenarios.
- Artifacts: Windows x64 `16155433749`; MSI install-test `16155184976`; Android Universal Debug `16155244290`; Android ARM64 Debug `16157865148`; Opus benchmark `16156389775`.
- Android emulator checked the app-owned foreground playback service and multicast lock while playing/paused/screen-off-paused, then stop/release and uninstall. This is emulator lifecycle evidence, not physical handset audio/network acceptance.
- Android APK retries now use three attempts and 60s/120s backoff in Test Builds and formal Release; the third failure remains fatal.
- Physical acceptance remains **0/15**. No tag, public Release, formal signing run or confirmed signing-secret availability.


## Recovery order

1. Read `LATEST_HANDOFF.md`.
2. Read `CURRENT_STATUS.md`, `TASK_TRACKER.md`, `BLOCKERS.md`, `TEST_RESULTS.md`.
3. Read the newest dated entry in `SESSION_LOG.md`.
4. Query GitHub live before coding. CI/build results apply only to the exact code SHA they tested.
5. After every code or memory commit, verify branch head, tree, changed files and blob contents.

## Product constraints

- Windows + Android only.
- Wi-Fi/LAN and phone hotspot only. No USB, ADB, USB tether/RNDIS, wired fallback or other platforms.
- No daily cable insertion, repeated manual IP entry, repeated pairing or manual helper startup.
- No custom mute flash, status light, toast or tray status prompt.
- First-release scope is 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded and their dormant implementation files are removed from PR #7.
- Keep production Opus frame duration at 10 ms until end-to-end evidence justifies a change.
- CI, emulator and cloud install are not physical-device acceptance.
- Check open-source license, notices, security and compatibility before reusing code.
- At most three genuinely different attempts per blocker; then park it and move to another workstream.
- Commit coherent work promptly and update this memory.

## Automatic discovery acceptance

- Start discovery when the Android app opens.
- Automatically reconnect to previously paired/saved PCs without entering an IP.
- On DHCP changes, discard stale IP and reconnect using a fresh discovery result for the stable PC device ID.
- Recover after Wi-Fi/network changes and rescan after a server disappears.
- Among multiple eligible paired PCs, measure control-probe RTT, choose the fastest usable candidate and fall back to the next if it disappears.
- Never silently pair an unknown PC; first-time identity confirmation remains explicit.
- Test DHCP changes, stale server, multiple servers, network loss/recovery, app reopen and fallback.

## Memory map

- `LATEST_HANDOFF.md`: current SHA, CI/build and next actions.
- `CURRENT_STATUS.md`: release and validation status.
- `TASK_TRACKER.md`: 15 first-release tasks.
- `BLOCKERS.md`: unresolved gaps.
- `TEST_RESULTS.md`: exact-SHA evidence.
- `SESSION_LOG.md`: append-only history.
- `DECISIONS.md`: durable technical rationale.
- `docs/FIRST_RELEASE_ACCEPTANCE.md`: Windows + Android physical acceptance.

Never infer local working-tree cleanliness from GitHub. Never reuse an old percentage without recalculating it.


## 2026-12-08 live checkpoint — cbabafa25ecd663d2a2cf6b82e00ef874dedd597

- PR #7 remains open against main; protected main SHA remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. No direct push or merge performed.
- Automatic connection correction: already-paired PC discovery no longer requires a cached last-PC record; the paired-device identity list remains the allowlist, so unknown PCs are never silently paired. App-open discovery events can select among paired PCs by measured control-probe RTT and fall back to the next reachable candidate.
- Wi-Fi recovery correction: when the app was opened offline and the saved target was therefore not loaded into memory, the network controller now restores that saved PC identity from local persistence when Wi-Fi returns.
- Retry correction: a scan that has not discovered any eligible paired PC no longer starts the 3-second failure cooldown; this avoids suppressing the first presence event after app startup.
- The preceding head exposed three failing frontend tests (offline-start recovery, reconnect without cached last-PC state, and fastest paired-PC selection). They were repaired by the current source changes, not deleted or skipped.
- Exact-head CI Validation run `47876500644`: Frontend Checks PASS (Prettier, ESLint, TypeScript and Bun tests; **344 passed, 0 failed**); Website Checks PASS; Rust Dependency Audit PASS. Windows and Android backend checks were still running at this checkpoint.
- Exact-head Test Builds run `47876500680`: Windows desktop test build and Android arm64 test APK were still running; no artifact or emulator acceptance is claimed yet.
- Physical Windows/Android acceptance remains NOT TESTED (0/15 groups). No public v1.0.0 release or tag is claimed. Android keystore/GPG secret availability remains unconfirmed.
- Next: wait for Windows/Android backend checks and both package builds; inspect failures on this exact SHA; verify Android emulator lifecycle gate if included in the build workflow; then update exact-SHA evidence. Continue release-signing and physical-device gates separately.


## 2026-12-08 — exact-head progress reconciliation — `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`

- Live GitHub confirms PR #7 remains open against protected `main` `a587fc2d4a31eeb7cca1f22783350061785d1bde`; no merge, tag or public Release. Current branch head is `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- Since the immediately preceding code head `7c7ec3fd77aba93c277d83440357dc1bf57edebd`, one code commit was added: `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb` — bounded UDP capture test retry (5-second overall deadline, 250 ms receive slices, continues to require a real packet with payload length >9 bytes). It does not change product behavior or complete a new first-release feature.
- Previous exact-head CI run `47992762002` failed because `capture_instance_should_encode_and_send_udp_packets` timed out after 500 ms (479 passed, 1 failed). Exact-head CI run `47993812554` on `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb` now passes all seven jobs. Exact-head Test Builds run `47993812533` passes Windows desktop build, Android arm64 APK build and Android x86_64 emulator install/launch/uninstall.
- Windows backend groups: 480 + 91 + 77 passed; Windows Volume Reader groups: 20 + 8 passed. Frontend: 344 tests across 36 files passed. Android JVM/Clippy and website checks passed; release rollback safety passed. Android emulator verified install, Activity launch, multicast lock, foreground playback service lock through playing/paused/Activity pause, clean stop and uninstall.
- Artifacts on this SHA: Windows x64 test `16138306461`; Windows MSI install-test `16137939994`; Android Universal debug `16138576433`; Android ARM64 debug `16137633808`; Opus benchmark `16137887602`. These are test/debug artifacts, not signed production assets.
- Automatic discovery implementation and regression coverage remain in source: app-open discovery, offline-start recovery, DHCP fresh-IP refresh for stable paired PC identity, lowest measured HTTPS control-probe RTT among already-paired servers, fallback to next available server, unknown-PC pairing rejection, network/AP changes and Wi-Fi-only interface filtering. The 344-test frontend suite passed on this exact SHA. Physical network transitions and real-device reconnect remain unverified.
- First-release denominator remains 15. The task tracker reports source implementation for all 15, but that must not be reported as 15/15 physically accepted: physical acceptance remains 0/15. No percentage baseline with agreed task weights exists in the tracker; do not invent a weighted overall percentage. Report implementation, automated verification, cloud/emulator and physical acceptance separately.
- No formal Release or `v1.0.0` tag exists. Android release keystore and GPG signing secret availability remain unverified. No physical Windows + Android acceptance has been recorded.
- Previous numeric progress report baseline could not be recovered from chat history. The closest evidence-backed code baseline for the immediate delta is `7c7ec3f`; the previous fully green packaged/emulator checkpoint was `90c11ad`.


## 2026-12-08 — PR #7 validation refresh

- Current PR head `4849b137660e9e330a27cdba5bbc40b107ef6e9d`; application source remains `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`.
- CI `48025615054` and Test Builds `48025615062` attempt 2 passed. See `TEST_RESULTS.md` for exact artifact IDs and the Maven Central retry history.
- The source review of connection discovery, network handover, Windows session-volume reading, volume watcher, Android output-route recovery and foreground-service lifecycle found no evidence-backed reason for an additional source change. Do not change code merely to create a commit.
- Next release blockers are physical Windows + Android acceptance (0/15), Android/GPG signing verification, and the documented API 37+ route callback limitation.


## 2026-12-08 — Maven Central retry hardening

- The previous exact PR head `e1131f4727a5060942e63b23cf728f0b968ff568` passed CI run `48033540914` and Test Builds run `48033540789`; both APKs and the API 31 x86_64 emulator lifecycle test passed.
- This commit increases Test Builds Android retry cooldowns from 25 seconds to exponential 60/120 seconds and adds the same bounded three-attempt retry to both Universal and ARM64 APK builds in the formal Release workflow.
- Third failure remains a hard failure. No tests are removed, no acceptance thresholds are changed, and no signing secrets are read or exposed. Exact validation of this workflow change will be reported after its triggered runs complete.


## 2026-12-09 — progress baseline and latest validation

- Baseline used for the comparison: PR #7 code head `7c7ec3fd77aba93c277d83440357dc1bf57edebd`; CI `47992762002` failed one UDP capture test (479 passed / 1 failed), Test Builds `47992762126` was cancelled. No reliable weighted overall percentage was recorded; no task weights have been agreed.
- Since that baseline: `0cb9ef2` fixed only the UDP test's flaky 500ms wait (5s total deadline, 250ms receive slices; still requires a real packet payload >9 bytes); `4849b13` and `e1131f4` synchronized docs; `deac92e` added bounded 60s/120s Gradle retry backoff to Test Builds and Release APK builds.
- No new first-release user-facing feature was added in this delta. Full physical acceptance remains 0/15.
- Latest exact-head CI `48035914541` and Test Builds `48035914523` both SUCCESS on `deac92e0b050b7766f34ad76ba11d1a28f790559`.
- Open PRs: #7 clean/mergeable; #6 open but diverged from #7 (8 commits on its branch versus 88 on #7, common base main); #4 remains Draft/dirty with an outdated base. Do not merge #6 or #4 wholesale.
- Tags and Releases collections are empty. Protected `main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- See `LATEST_HANDOFF.md`, `TASK_TRACKER.md`, `BLOCKERS.md` and `TEST_RESULTS.md` for remaining acceptance and release gates.


## 2026-12-09 — final validation / PR hygiene

- PR #7 head `d81265469a0456b1db50756f2bbb8bbf3033a0ec`: CI `48116772158` SUCCESS 7/7; Test Builds `48116772197` SUCCESS 3/3.
- Artifacts: Windows x64 `16194510226`; MSI `16191858828`; Android Universal `16194705420`; Android ARM64 `16192164056`; Opus benchmark `16192063675`.
- Android API 31 x86_64 emulator lifecycle passed. This is not physical audio acceptance.
- PR #6 closed as superseded, not merged. PR #7 remains active; PR #4 remains Draft/dirty. No Release/tag.


## 2026-12-09 — overnight continuation checkpoint

- Latest docs-only commits: `4d08f0d32f5a8e0357c8cf45e2c8fdaf3fb2c731` (LATEST_HANDOFF) and `cc047c8508ad77bc33e8847b1760d0de81f00be0` (SESSION_LOG). Current branch head is the latter.
- Exact parent PR head `5a3ac799f51ec48244a75855b409f1280a5fe4d9` passed CI `48119694131` (7/7) and Test Builds `48119693839` (3/3). The two documentation commits above require their own exact-head CI/build validation before being called validated.
- No application source changed in this continuation. Physical acceptance remains 0/15; no release/tag/signing run. Keep PR #7 open until device acceptance and protected review.
