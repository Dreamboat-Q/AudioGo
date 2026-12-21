# Session handoff log

Append a dated entry for each substantial work session. Keep prior entries; do not rewrite history.

## 2026-12-04 — Persistent memory setup

### Work completed
- Committed the nine-file memory bootstrap as `227d64e51f48b6f1ca7b8e5d3567bdf5b3c61114` on `work/audio-go-integration`; PR #2 now points to this commit.
- Recovered available project context from prior session summaries and current GitHub state. Full historical chat transcripts for every Audio Share comparison session were not available; do not claim complete transcript recovery.
- Rechecked integration branch head and PR #2 head: both `ac8cc84d1fbd4d3d6e58ac27ee2beea4b8256919`.
- Rechecked PR #4: open draft, head `87e3e6eaa8265c080b788fda25ca04dabbd82cb0`, currently targets `main`.
- Inspected adaptive implementation patches and confirmed it is not safe to wholesale merge into integration.
- Reconfirmed PR #2 CI and Windows/Android test-build success at recorded run IDs; no physical-device test.
- Created this persistent project-memory system.

### Not done
- No application code changed in this memory-setup session.
- No adaptive implementation ported.
- No platform cleanup performed.
- No physical-device tests performed.
- No PR merged.

### Next action
Re-query current refs, then safely port adaptive #19 into a new branch based on the latest integration head. Preserve integration-only work and run targeted checks before committing.

### Evidence caveat
Historical personal-context retrieval returned summaries, not complete raw transcripts for all prior project chats. This log records only verifiable details and must not fill missing conversation history by inference.

## 2026-12-04 — Adaptive playback quality integration

### Work completed
- Rechecked PR #2/#4 and branch ancestry. PR #4's adaptive branch contained extensive microphone commits; wholesale merge would violate the user's requirement to defer microphone work.
- Compared adaptive and integration source. Selectively ported only the adaptive watchdog, CPU sampler, UDP/TCP encoder wiring, MIT attribution, and related roadmap/audit updates.
- Committed as `2a9bb5187084121677cda45bf03ae9bb5b45e50b` on `work/audio-go-integration`; updated PR #2 head.
- No microphone code was newly ported. No physical-device tests were performed.

### Validation state
- CI Validation run `47307422939`: in progress at handoff.
- Test Builds run `47307412742`: in progress at handoff.
- Congested-LAN behavior and physical-device playback acceptance remain unverified.

### Next action
Inspect CI and build results for `2a9bb5187084121677cda45bf03ae9bb5b45e50b`; fix demonstrated failures, then continue the next non-microphone item.

## 2026-12-04 — Platform-scope cleanup and validation update

### Work completed
- Verified CI workflow matrix is Windows PC + Android only, `dist-workspace.toml` release target is Windows x64 only, and the root README contains no macOS/Linux product-support instructions.
- Removed remaining app-authored macOS/Linux Wi-Fi channel detection, command invocations, parsers, and parser tests from `gemacast-core/src/network/link.rs`; committed as `a524aea015784d9b4b36b26ed83918589e098eff`.
- Reclassified roadmap item #19 as partial: adaptive Opus encoder-load control is implemented, but measured-jitter-driven Android buffer adaptation remains open.
- For adaptive code SHA `2a9bb518...`, frontend checks, dependency audit, Android Clippy/JVM tests, Windows Clippy/Cargo tests, and Windows volume-reader tests passed. Windows and Android test builds also succeeded; artifact IDs are recorded in TEST_RESULTS.md.

### Validation still pending
- Test Builds run `47309048714` for platform-cleanup commit `a524aea...` was in progress.
- The adaptive commit's aggregate CI workflow was still in post-job cleanup when last checked; required individual test jobs had succeeded.
- No physical-device or congested-LAN acceptance was performed.

### Next action
Verify the new platform-cleanup build and CI, then continue remaining non-microphone work.

## 2026-12-04 — Final verification of platform cleanup

### Work completed
- First Windows CI attempt for the platform cleanup failed only at `cargo fmt --check`; exact rustfmt diff was inspected from job logs.
- Corrected the `cfg(not(any(...)))` formatting and removed the trailing blank line; committed as `4e467733a950d2ea898caf148996f81735681fb4`.
- Confirmed PR #2 head equals `4e467733...` and still targets `main`.

### Validation evidence
- CI Validation run `47309776745`: all jobs passed. Windows Rustfmt, Clippy PC, Cargo workspace tests, and Windows volume-reader tests passed. Android Rustfmt, Clippy Android, and JVM unit tests passed. Frontend checks and dependency audit passed.
- Test Builds run `47309769080`: Windows desktop build and Android arm64 debug APK both passed.
- Artifacts: Windows ID `15828052152` (~9.5 MB); Android ID `15827844529` (~69.4 MB).
- No physical-device or congested-LAN acceptance was performed.

### Next action
Continue non-microphone work. Keep item #19 partial until measured-jitter-driven Android buffer adaptation and real network/device acceptance are addressed.

## 2026-12-04 — Wi-Fi/interface switch detection hardening

### Work completed
- Found a blind spot in the Android network identifier: interface name + MAC + local IP can remain identical after switching to another AP/network that reuses the same DHCP address.
- Added `Network.getNetworkHandle()` to the Android transport string and included the fourth field in `DiscoveryService::get_network_identifier`; no SSID/BSSID/location permission required.
- Added Rust regression coverage for same IP/MAC with different network handles and frontend coverage proving a changed network ID triggers discovery stop/start while local IP remains unchanged.
- Implementation commit `dadb12b8638ba58db348240e0c8c6eaa62a9b918`; test + formatting commit `5d33960c1b406a07575162ed670ea48ed7c6b220`.

### Validation
- CI run `47311470794`: frontend, dependency audit, Android Clippy/JVM tests, Windows Clippy/Cargo tests, and Windows volume-reader tests passed; aggregate post-job cleanup was still in progress at last check.
- Test Builds run `47311461366`: Windows x64 and Android arm64 builds passed.
- No physical Android network-switch or congested-LAN test was performed.

### Next action
Continue non-microphone work. Verify Wi-Fi/AP/hotspot/cellular transitions on a physical Android device when available.

## 2026-12-04 — Re-audited jitter-buffer implementation

- Inspected `JitterBufferManager::ingest_packets`, `JitterStats::observe`, `TargetController::target_breakdown`, and `TargetController::advance` in the integration branch.
- Confirmed the project already has packet-arrival jitter, variance, relative-arrival-delay histogram, burst clustering, sliding-window gap tracking, adaptive target depth, hysteresis, ramping, and downward probing.
- Therefore the previous note that measured-jitter-driven Android buffer adaptation remained unimplemented was incorrect. Item #19 is now recorded as implemented in source, with physical-device/congested-LAN acceptance still outstanding.
- The newly added Opus encoder watchdog complements the existing jitter-buffer adaptation rather than replacing it.

## 2026-12-04 — Packet-loss/reordering implementation audit

- Inspected `ReceiveDiagnostics`, `JitterBuffer`, `JitterBufferManager`, and `FrameDecoder`.
- Confirmed bounded sequence history and loss/duplicate/reorder/too-late/queue-drop diagnostics; 512-slot reorder buffer; 30ms clean-link and 60ms 2.4GHz tolerance; stale-packet rejection; Opus PLC and concealment state management.
- Confirmed automated unit tests cover reordering, missing sequences, duplicates, too-late packets, local queue drops, stale rejects, and concealment behaviour. CI run `47311470794` and Windows/Android Test Builds run `47311461366` passed.
- Marked task #23 implemented in source; congested-LAN and physical-device acceptance remain open.

## 2026-12-04 — Audio-route and background-playback audit

- Reviewed Windows `CpalLoopbackCapture` default-output monitor and Android `SessionPlayer` device-unavailable handling. Windows route changes restart capture; Android CPAL device-unavailable errors enter link-loss/reconnect handling. A proactive Android Bluetooth route callback is not present.
- Reviewed `GemaCastService`: foreground service owns playback independently of Activity, holds wake/Wi-Fi locks, retains media session, and `onTaskRemoved` does not stop playback. `START_NOT_STICKY` means process-death restart is not guaranteed.
- Marked #24 partial and #26 implementation-present/field-acceptance-pending. Physical route, screen-off, Doze, and vendor battery tests remain outstanding.

## 2026-12-04 — Volume and keepalive implementation audit

- Confirmed PC volume state combines default render endpoint master dB with the Audio-Go process-session level, sends linear gain and mute over the websocket, and Android applies it only when Match Volume With PC is enabled while preserving independent user gain.
- Confirmed mute is distinct from zero volume and has automated transition tests.
- Confirmed `session_keepalive.rs` fills F32/I16 buffers with zeros and U16 buffers with midpoint values. It emits digital silence; the roadmap's old 20Hz tone description was stale and has been corrected.
- Marked #2/#3/#4/#5 as source-implemented with physical acceptance pending; #1 remains partial until CPAL fallback double-application and Windows hardware behavior are verified.

## 2026-12-04 — Latency metrics audit

- Reviewed `ConnectionMetrics`, `latency-utils`, and their UI tests.
- Confirmed the main value is explicitly a path estimate from phone buffer residence + RTT/2 + Android output queue, with a rolling 60-sample sparkline; when network data is unavailable it shows a known lower bound.
- Confirmed the expandable breakdown labels estimated network one-way separately from measured RTT and Android output queue, and states that the result is not calibrated ear-to-ear latency.
- Marked #6/#7 implemented in source and UI-tested. PC capture/encode, decoder, final DAC, and Bluetooth timings remain unavailable; physical calibration remains pending.

## 2026-12-04 — Disconnect recovery audit

- Reviewed `AudioService::run_link_recovery`, `start_link_recovery_paced`, frontend `linkLost`/`linkRecovered`, and controller tests.
- Confirmed a 2-second probe interval, 2-second per-probe timeout, 60-second recovery budget, retained target device ID, recovery/give-up events, and automatic reconnect on recovery.
- Tests cover device ID propagation, successful recovery, budget expiry, and cancellation. Marked #20 implemented in source; physical Wi-Fi/USB/ADB loss acceptance remains pending.

## 2026-12-04 — Windows loopback volume semantics research

- Checked Microsoft Learn's WASAPI loopback and audio endpoint documentation. Default loopback taps before endpoint volume/mute; post-volume loopback is a separate opt-in path. The current project does not request post-volume loopback.
- This supports the existing design of multiplying the captured stream by endpoint master gain once, then combining it with the Audio-Go process-session gain. No code change was required. Marked #1 implemented in source; target-driver/real-Windows acceptance remains pending.

## 2026-12-04 — User clarified wireless-only connection requirement

- User clarified that unobtrusive operation includes the connection itself: Wi-Fi/LAN wireless only by default; other wireless paths are eligible only if configured once and then work persistently without daily actions.
- Explicitly rejected USB data cable, daily plug/unplug, manual ADB, repeated pairing/authorization, USB tether/RNDIS, Ethernet tether and all other recurring/wired paths. Remove code and UI rather than retain as fallback.
- Manual IP entry may remain only as a Wi-Fi/LAN discovery alternative.
- This is now a hard cross-cutting product requirement; next work is systematic source/asset/dependency/test cleanup, preserving UDP Wi-Fi streaming.


## 2026-12-05 — Wireless-only integration cleanup and validation

### Recovery / GitHub truth

- Re-read the repository memory entry and current files from `work/audio-go-integration`; the old memory snapshot was stale at application SHA `5d33960c...`.
- Verified `main` = `6f49a5b5686f00f4af9000dff4280dee07767bea`; validated application SHA = `04d00b4504fd732995b87979d82e388c24225494`.
- PR #2 remains open draft targeting `main`; PR #4 remains a separate open draft targeting `main`. Do not merge PR #4 wholesale.
- GitHub remote refs do not establish whether a local checkout has uncommitted changes; local working-tree state was not verifiable in this session.

### Source changes

- Removed mobile connection-mode state from settings, store, persistence, Tauri connect/discovery API and discovery dispatch. Network state now exposes Wi-Fi/LAN availability as a boolean.
- Kept the shared connect wire field fixed to `Wifi` only for compatibility with existing Windows desktop builds.
- Removed the stale network module export and mode parameter from network-link detection.
- Removed the phone UI's ADB-specific icon/label and component tests; localhost peers display their IP.
- Removed orphaned ScreenCaptureKit helper/tests and its counters, pruned PipeWire/ScreenCaptureKit-only dependencies, and updated third-party notices.
- Android hotspot classification covers P2P tether interfaces only when they own the local gateway IPv4 `.1`; a P2P client address is not sufficient.
- Root README and portable package instructions now describe Wi-Fi/LAN positively.
- No microphone source or UX changes were made.

### Validation evidence

- CI Validation `47379316452` on SHA `04d00b4504fd732995b87979d82e388c24225494`: all required jobs passed — frontend, dependency audit, Android Rustfmt/Clippy/JVM tests, Windows Rustfmt/Clippy/Cargo tests/Volume Reader tests.
- Test Builds `47379301269` on the same SHA: Windows x64 and Android arm64 builds passed.
- Artifact IDs: Windows `15863787758`; Android `15863996577`.
- No physical-device acceptance occurred. Do not infer playback success from CI or package creation.

### Next action

- Start task #18: add a reproducible Opus frame-duration benchmark (2.5/5/10/20 ms) measuring encode CPU/time, packet size, packets per second and estimated UDP overhead. Do not change production frame duration without measured evidence.
- Follow with #24 Android route-change detection gap and #25 hardware resampling/clock-drift validation.
- Keep microphone work deferred until every non-microphone task and the coordinated Windows + Android playback acceptance pass are complete.


## 2026-12-05 — GitHub recovery, #18 reconciliation, Android route-change implementation and long-run diagnosis

### Repository recovery / actual state

- Followed PROJECT_MEMORY/START_HERE.md on work/audio-go-integration and read CURRENT_STATUS.md, REQUIREMENTS.md, TASK_TRACKER.md, DECISIONS.md, CHANGELOG.md, TEST_RESULTS.md, BLOCKERS.md, and the latest SESSION_LOG.md.
- Verified main = 6f49a5b5686f00f4af9000dff4280dee07767bea. The development branch was work/audio-go-integration; its validated application-source SHA is now 3ff1e250feae25050f1931b184e953c287223a4b.
- PR #2 remains open Draft targeting main; PR #4 remains a separate Draft on work/audio-go-adaptive and must not be merged wholesale.
- At recovery, memory incorrectly said #18 was the next task. Actual source/history already had the 2.5/5/10/20 ms Opus benchmark, its Windows CI step, the results document and a completed CI run. Tracker and blocker entries were stale; source/history took precedence.
- GitHub connector cannot report a local working tree. No local Audio-Go checkout was mounted in this execution environment, so local uncommitted modifications remain unknown.

### #18 latency benchmark reconciliation

- Confirmed the benchmark implementation and its Windows CI results. Encoder-only results do not include capture buffer, sender pacing, jitter residence, decoder or final audio path.
- Kept production at 10 ms because packet pacing, loss/PLC sequence accounting, PCM chunk reassembly and decoder buffering use the same fixed 10 ms unit.
- Retained 2.5/5 ms as future experimental lower-packetization candidates rather than removing them or promoting them without full-path compatibility and device evidence. No production frame-size change was made.

### #24 source changes

- Commit c111242e86885597d9f32491323f0c7f11a5d90f added Android output-device inventory tracking to GemaCastService, a 350 ms debounce, a silent internal OUTPUT_ROUTE_CHANGED command, pause/resume deferral, unregister/cleanup, a TypeScript handler reusing tauriBridge.restartSession, and four Kotlin/JVM tracker tests.
- Commit 3ff1e250feae25050f1931b184e953c287223a4b fixed Prettier formatting only; it is the fully validated application-source SHA.
- No microphone code or user-visible state UI was changed.
- Remaining limit: an active-route switch among already available devices may not change the AudioManager device inventory. API 37 adds an AAudio routing-changed callback; project currently compiles with API 36 and uses Rust oboe 0.6.1. A full API-37 callback needs newer SDK/NDK plus a native Oboe/Rust bridge. Current change is partial coverage, not complete route observability.

### Long-running work diagnosis

- The latest workflow before this recovery completed at 2026-12-05 01:23 (UTC+08). The repository then had no further source commit until this session; this is the last GitHub-recorded activity, not proof of the precise moment the previous chat execution stopped.
- ci.yml runs validation on pushes to main, PRs to main and manual dispatch; test-builds.yml builds on integration-branch pushes and manual dispatch. No schedule, coding-agent job or workflow exists that writes the next task.
- A completed CI/build does not restart a ChatGPT coding turn. The chat execution is not a persistent background coding daemon. A future long session must checkpoint code and memory, then explicitly resume from the repository.
- ci.yml uses cancel-in-progress=true on same-ref concurrency. The first CI run on c111242e was cancelled after the formatting-only follow-up 3ff1e250 superseded it. The later CI on 3ff1e250 completed successfully. This cancellation behaviour affects validation runs, not whether feature coding continues.

### Validation evidence — application source SHA 3ff1e250feae25050f1931b184e953c287223a4b

- CI Validation 47471358204: success — Frontend, Rust dependency audit, Android backend, Windows backend and aggregate CI job all succeeded.
- Test Builds 47471352440: success — Windows x64 build, Android arm64 debug APK, and Opus frame benchmark all succeeded.
- Artifacts: Windows 15912068352; Android 15912056602; benchmark 15912485515.
- These are automated test/build results only. No physical Windows/Android device acceptance occurred.
- Next concrete action: continue #24 by evaluating an API-37/native Oboe routing callback upgrade without disturbing API-26–36 support; if that integration is disproportionate, document the bounded fallback and proceed to the remaining non-microphone acceptance plan for #25/#26.

## 2026-12-05 — Product scope, website, logo and repository housekeeping

- Updated the root README, architecture, contributor guide, development constraints, Cargo workspace metadata, project website content and SEO metadata to define the supported product as Windows desktop sender + Android player over Wi-Fi/LAN only.
- Clearly listed excluded scope: macOS/Linux/iOS delivery; USB/ADB-over-USB, USB tether/RNDIS, Ethernet tether and other cable-dependent phone paths; microphone-to-Windows streaming remains deferred to a later phase after playback acceptance.
- Website About/features/how-it-works/download/FAQ/footer now describe current behaviour and point to the repository's Test Builds workflow. It explicitly says the repository has no public stable release yet. Website deployment to an external domain has not been performed.
- Replaced GO logo SVGs, favicon and Windows ICO. Android adaptive launcher icon now uses a GO vector drawable. Display names changed to Audio-Go while the Android applicationId, legacy Program Files install directory and internal crate names remain to preserve upgrades and existing data.
- Removed obsolete ADB packaging/test scaffolding, the unused DemoShot component, and unused iOS / Windows Store icon assets. Kept CHANGELOG and PROJECT_MEMORY history, LICENSE / third-party notices, vendor sources, Cargo.lock and files still used by supported Windows/Android targets.
- Added a Vue/Vite build job to CI and set `cancel-in-progress: false` so a newer push does not cancel an in-progress same-ref validation. Current website build result must be checked against the latest branch head before claiming success.
- GitHub repository About description, branch protection rulesets and legacy branch protection could not be changed through the available file-oriented GitHub actions. Recommended manual configuration: protect `main` from deletion/force-push, require PRs and the current CI checks; protect the integration branch from deletion/force-push but allow direct development commits.
- Latest fully verified code evidence remains SHA `3ff1e250...`, CI `47471358204`, Test Builds `47471352440`. Later product-surface changes require their own green CI; no physical-device acceptance occurred.


## 2026-12-05 — Protect-main check, binary icon repair and Android route control recovery

### Ruleset / branch state
- Canonical GitHub repo now resolves to `Dreamboat-Q/AudioGo`; `Dreamboat-Q/Audio-Go` is a redirect. Use the canonical name for future calls.
- Verified `Protect main` via its saved ruleset record: `Active`, target only `refs/heads/main`, empty bypass list, deletion and force-push blocked, PR required, required approval count 0, stale approvals dismissed, conversation resolution required, Squash only, up-to-date branch required, required checks `CI` and `Website Checks (Vue / Vite)`. No mismatch found. User created the ruleset in GitHub UI; no further mutation required.
- Main remains `6f49a5b5686f00f4af9000dff4280dee07767bea`. PR #2 stays open Draft against `main`; do not merge or mark Ready without user instruction.

### Logo asset repair
- User-approved GO mark is a G and O with three unequal-height vertical bars inside the O; no play triangle or extra outside decoration. Transparent background is preferred; black fill is used only where the Android adaptive launcher requires a background.
- SVG and vector artwork were present, but the first manually uploaded `.ico` was not the exact verified local file and still contained old DIB frames; Windows resource compiler returned RC2176.
- Rebuilt an ICO from PNG frames read from the repository itself and replaced `gemacast-mobile/src-tauri/icons/icon.ico`, `web/public/favicon.ico`, and `wix/assets/Product.ico` with the identical PNG-compressed multi-resolution blob. Android launcher and density assets were updated too.
- Test Builds `47484055887` on `3304b6b` passed Windows x64 and Android arm64 package generation. This is not physical icon appearance acceptance.

### #24 route recovery
- Commit `3304b6b696530ba3cdd92535f7a9a2c6750e5b51` changed Oboe device-unavailable on Android to emit `OUTPUT_ROUTE_CHANGED`, and added a frontend coordinator that coalesces overlapping event sources with a 750 ms cooldown. Added two TS unit tests.
- CI `47484058878` on `3304b6b`: Android backend, Windows backend, Rust dependency audit and Vue/Vite succeeded; only Prettier failed on `app-events-controller.ts`. Style-only correction `69d3dc145892a5763cae32d72b6253ea9f82a5e2` resolved the formatting check.
- CI `47492173600` on `69d3dc1`: frontend, Android backend, dependency audit and website checks passed; Windows backend was still running at last observation. Test Builds `47492169240` on `69d3dc1`: Windows and Android jobs both passed.
- Lifecycle audit found `TokioSessionManager::start_session()` first stops the previous session and aborts its WebSocket task. The original route rebuild restored audio but did not recreate that WebSocket, risking loss of PC volume/mute updates. Commit `80eb76020e33f9a947eaeb5bf0b43506ddd2f053` now re-establishes the WebSocket using the remembered target IP/device ID after the new playback session succeeds; Rust regression test added.
- CI run `47492456531` and Test Builds `47492452352` were queued/in progress on `80eb760` at checkpoint; no pass is claimed.

### Remaining route limits
- Android NDK's `AAudioStreamBuilder_setRoutingChangedCallback` is documented as API 37. Upstream Oboe 1.11.0 adds that callback, but the Rust crate in the project is `oboe` 0.6.1 and does not expose the routing callback. A full API-37 path requires a native/Rust binding upgrade, not just changing compile SDK.
- Android API-26–36 AudioManager device-inventory callbacks still do not guarantee notification when the active route changes among the same available-device set.
- The Kotlin service sends route events through the Rust IPC listener into a Tauri `service-command` event; delivery after the Activity/WebView listener is removed is not yet verified. A backend-owned route restart path or physical background evidence is still needed.
- No physical Windows/Android playback or audio-route acceptance has been performed. Microphone work remains deferred.


## 2026-12-05 — Handoff repair: close resolved route bugs and reconcile CI

### Repository snapshot
- Rechecked GitHub live state: integration branch `work/audio-go-integration` at `0d5a335a52c333e56fb496d6a557771fa2bf587c`; main `6f49a5b5686f00f4af9000dff4280dee07767bea`; PR #2 remains open Draft.
- Prior entry/status still used `80eb760` and said current CI/builds were pending. That was stale and has been replaced in START_HERE, CURRENT_STATUS, TASK_TRACKER, BLOCKERS and TEST_RESULTS. This entry supersedes those old status statements.

### #24 issue → cause → fix → test → remaining limit
- **Activity/WebView route delivery — RESOLVED:** native event now enters a backend-owned Rust restart channel instead of relying on Tauri JS. Test `output_route_change_is_dispatched_to_backend_not_webview`.
- **Repeated/concurrent route restarts — RESOLVED:** callback debounce plus backend coalescing/cooldown/session serialization. Test `output_route_restart_loop_coalesces_duplicate_native_notifications`.
- **Route change while paused — RESOLVED:** defer pending recovery until explicit resume. Test `output_route_restart_received_while_paused_waits_for_user_resume`.
- **Stale event after stop — RESOLVED:** stopped stream is not revived. Test `stopped_stream_ignores_a_queued_output_route_notification`.
- **WebSocket control channel lost on session rebuild — RESOLVED:** restore with previous IP/device ID. Test `restarting_session_should_restore_the_websocket_control_channel`.
- **Oboe DeviceNotAvailable treated as network loss — RESOLVED:** local audio-session recovery is used.
- **Remaining:** API 26–36 inventory callback cannot guarantee same-device-set route switching; API-37 callback not integrated (compile SDK 36 / oboe 0.6.1); physical Windows endpoint + Android speaker/wired/BT tests not performed. Do not reopen the resolved issues without new evidence.

### #25 and #26 handoff
- #25 WASAPI conversion source includes WAVEFORMATEXTENSIBLE channel-mask-aware downmix, non-48 kHz resampling and native 48 kHz stereo bypass; synthetic tests exist. Review edge cases, then leave hardware clock drift/driver quality for the unified acceptance pass.
- #26 foreground-service/background playback source exists; screen-off, Doze and vendor battery behaviour remain unverified. `START_NOT_STICKY` does not guarantee process-death restart.

### Exact-SHA evidence
- CI `47496796083`: SUCCESS on `0d5a335a52c333e56fb496d6a557771fa2bf587c` — frontend, Windows, Android/JVM, dependency audit and website checks.
- Test Builds `47496793058`: SUCCESS on `0d5a335a52c333e56fb496d6a557771fa2bf587c` — Windows x64, Android arm64 and Opus benchmark.
- Artifacts: Windows `15922864063`; Android `15922504716`; Opus `15922988960`.
- No physical installation/playback test. Local working tree cannot be inspected through GitHub connector.

### Next action
1. Evaluate API-37 routing callback bridge/upgrade cost with API 26–36 compatibility intact; maximum three distinct approaches, then park if needed.
2. Review #25 channel-mask/downmix/resampler edge cases and patch only evidence-backed defects.
3. Finish non-microphone automated checks, then perform one combined Windows + Android playback acceptance. Microphone remains last.


## 2026-12-05 — #25 hardening, #24 platform correction and Git-tree recovery

### #25 findings and fixes
- **Resampler staging growth on capture thread:** `CaptureResampler::remainder` reserved only ~two FFT chunks, although one `process_interleaved` call is designed to accept a full capture-ring-sized packet. This left a large-packet allocation path in `extend_from_slice`; the old test only asserted the output buffer did not grow. Commit `be048bef68a5dd50ca1165fa127330a772f242e7` reserves the maximum design-bound packet plus one partial FFT block with checked arithmetic. Regression test `should_not_grow_staging_or_output_buffers_on_a_full_ring_packet` leaves a partial block, sends a maximum packet and asserts staging capacity and output length remain unchanged.
- **Unknown WASAPI format silently treated as integer PCM:** the old parser set `is_float = (SubFormat == IEEE_FLOAT)`, making every other extensible GUID look like PCM; it also treated a truncated WAVEFORMATEXTENSIBLE extension as PCM. Commit `a5b58f2be16d4456dbee04fdaac6993621944dfe` now explicitly allows PCM / IEEE-float legacy tags and extensible GUIDs and rejects unsupported or short formats. Tests cover extensible PCM acceptance, unknown GUID rejection and truncated extension rejection.
- **Both changes present at current head:** resampler blob `9766b4b00f708bb8876d82bf2d26ceefc328458b`; WASAPI parser blob `81ab115e4935157e3190182e35c283fc488e0123`.

### Git-tree assembly error — caught and corrected
- Commit `a5b58f2` was initially built from an old base tree instead of the tree belonging to its actual parent. GitHub's commit comparison showed it had unexpectedly reverted the preceding resampler change (its file list included both `wasapi_common.rs` and `resampler.rs`).
- This was a **repository tree assembly error**, not a Rust/test failure. It was corrected in `a6e2c2c10fdc25f102a33b74e0d47a4a8ce9aaa6`, built from actual parent tree `e54091c2b6e3a06b25946b7977c7adb44a3a03bf`. Both files were re-fetched at the repaired commit and matched the expected blob IDs above.
- Prevention rule added to START_HERE: base every tree on the exact current parent's `tree.sha`; after commit, inspect changed-file list and fetch every modified path to verify intended content. Do not proceed on branch-update success alone.

### #24 platform correction
- The old note that API 26–36 could miss a same-device-set route change was too broad for AAudio. Oboe's current official guide says before Android API 37, AAudio disconnects the stream when routed devices change; the app's `DeviceNotAvailable` local recovery path is intended to handle that.
- API 37 introduces the no-disconnect case when stream configuration stays compatible and a routing-changed callback is fired. This is not wired. Native Oboe 1.11.0 adds it; Rust crate `oboe 0.6.1` is still the latest documented published release and its builder API has no route-callback method.
- Options assessed: wait for maintained Rust wrapper; fork/update Rust wrapper + native Oboe + FFI; or keep pre-37 disconnect recovery and park the API-37-only no-disconnect callback. Option 3 selected until API-37 hardware or a stable low-risk wrapper path exists. Physical output-route acceptance remains.

### Exact-SHA validation
- CI `47503627155`: pending on `a6e2c2c10fdc25f102a33b74e0d47a4a8ce9aaa6`.
- Test Builds `47503621894`: in progress on `a6e2c2c10fdc25f102a33b74e0d47a4a8ce9aaa6`.
- Do not reuse green results from `f8bf5c3` as validation of the new application code.
- No physical device test; local checkout/dirty state remains unknown through GitHub connector.

### Next
1. Finish current-SHA CI/build and fix any failures.
2. Review #26 lifecycle edges and remaining non-microphone gates.
3. Perform one combined Windows + Android physical playback acceptance after non-microphone automation stabilizes. Microphone remains last.


## 2026-12-05 — CI Rustfmt failure found and fixed

- Current parser-hardening commit `a6e2c2c` failed CI at the first `cargo fmt --check` step on both Android and Windows. The logs showed one exact formatter diff in `wasapi_common.rs`: rustfmt required the unknown GUID constructor on a single line. Because formatting stopped each backend job, Clippy and backend tests were **skipped**, not failed.
- Applied the exact rustfmt layout in commit `0f4e03217d658c69b684f1d8181ac06a8bdd03d2` (only `wasapi_common.rs` changed). Re-fetched the file and verified its blob SHA after commit.
- New CI Validation `47504064781` and Test Builds `47504061473` target `0f4e032`; both were in progress at this handoff. Do not close #25 until those runs finish with success.


## 2026-12-05 — WASAPI discontinuity recovery and Android background lifecycle review

### #25 — third audio-path defect
- **Symptom:** AUDCLNT_BUFFERFLAGS_DATA_DISCONTINUITY was fetched into flags but never handled. Only SILENT (bit 1) was checked. CaptureResampler::reset() already documented this exact case but said it was not wired.
- **Cause:** the capture loop passed samples on both sides of a reported gap into the same Rubato filter and retained any partial input block, so interpolation could cross a discontinuity and click.
- **Fix:** reset_resampler_for_capture_flags() checks DATA_DISCONTINUITY (0x1), clears the resampler before processing the current packet, and keeps SILENT (0x2) separate. Updated reset documentation to remove the stale “not wired” note.
- **Regression:** resets_resampler_only_when_wasapi_reports_data_discontinuity builds a pre-gap remainder, proves SILENT alone preserves contiguous output, then proves that after a discontinuity the output is exactly that of a fresh resampler.
- **Commit:** 62b2b5fbef0bb1fbab62eda610773eca8eb85b19; changed only wasapi_loopback.rs and resampler.rs. Both files were fetched back and their blob SHAs matched the intended blobs.

### #26 — Android background playback review (no code change justified)
- Confirmed Activity unbinding does not stop the started foreground service; onTaskRemoved deliberately leaves playback alive after recents swipe; the service acquires a partial wake lock and Wi-Fi lock for playback and releases them on pause/stop.
- Distinguish two acceptance cases: recents-swipe/background operation is implemented; process-death restart is **not** guaranteed because START_NOT_STICKY is used and the Rust stream state is not reconstructed from a sticky null-intent restart. Screen-off, Doze and OEM power-management behaviour still requires physical device verification. No new source edit was warranted from static review alone.

### Validation checkpoint
- Current SHA 62b2b5f: CI 47504422456 pending; Test Builds 47504419299 in progress when recorded.
- Immediately preceding SHA 0f4e032: Rustfmt passed for Android and Windows; Android backend checks passed; Windows reached Volume Reader tests; Windows and Android package builds passed. This predates the discontinuity flag wiring.
- The earlier Rustfmt-only failure on a6e2c2c is fixed in 0f4e032; see TEST_RESULTS.md. Do not repeat the formatting investigation.
- No physical device tests performed; no local working-tree claim.

### Next
1. Finish CI/build on 62b2b5f; investigate any compiler, Clippy or regression-test failures.
2. Finish remaining non-microphone automated gates, then one combined Windows + Android physical acceptance. Microphone remains last.


## 2026-12-05 — #22 discovery task leak fixed; #25 formatter recovery recorded

### #22 network discovery lifecycle
- **Symptom:** `start_listening_for_streamers` launched mDNS with a detached Tokio task before `PresenceListener::new` bound UDP port 23555. Stop/restart cancelled only the stored outer discovery handle, not the detached mDNS daemon; a bind failure could also return while mDNS was already running.
- **Cause:** the mDNS task did not belong to the discovery supervisor's task set.
- **Fix:** pass the mDNS sender into `DiscoveryListener::spawn`; spawn the mDNS listener inside its `JoinSet` beside UDP receive, heartbeat and subnet probe. Dropping the outer task drops the `JoinSet` and aborts children. Move mDNS launch after successful UDP `PresenceListener::new` bind.
- **Files:** `gemacast-mobile/src-tauri/src/services/discovery/commands.rs` and `listener.rs`, fix commit `f1e5acf0560dc03fcf6a6a620d1e83e9e03cd877`. Both files were fetched back and their blob SHAs verified at descendant `26c8323`.
- **Remaining:** physical AP/hotspot/cellular route switch, repeated start/stop and discovery rebind timing; CI on current exact SHA pending.

### #25 Rustfmt issue — exact recovery trail
- `62b2b5f` failed Rustfmt on both Windows/Android due formatting differences in the new discontinuity helper/test. `4b99fa4` applied the main diffs, but CI still showed one blank line before `mod discontinuity_tests`.
- The first follow-up patch accidentally removed the first matching blank line before another test module; the target module still had its blank line. This was detected by re-fetching the exact file after commit and checking the target marker's prefix.
- `26c8323` removed the extra newline relative to the unique `mod discontinuity_tests` marker; re-fetch confirmed the file blob and target prefix. Latest CI `47505051800` is in progress and will determine whether Rustfmt is now green.

### Current validation
- CI `47505051800` and Test Builds `47505045658` target `26c8323`; both were in progress at handoff.
- Prior full CI/build green `47504064781` / `47504061473` on `0f4e032`; it predates the discontinuity and mDNS lifecycle changes.
- Windows/Android Test Builds on `62b2b5f` succeeded (`47504419299`), but backend test workflows at that SHA stopped at Rustfmt.
- #26 source audit: started foreground service survives Activity unbind/recents removal; wake/Wi-Fi locks acquired during playback and released on pause/stop; START_NOT_STICKY does not guarantee process-death restart. Physical Doze/OEM acceptance remains.
- No physical device tests performed; local checkout/dirty state is unknown through GitHub connector.

### Next
1. Get current CI and Windows/Android builds green on `26c8323` (or fix exact logged failures).
2. Continue other non-microphone reliability review; keep #24 API37 same-config case parked, and finish #22 physical acceptance later.
3. One coordinated Windows + Android physical acceptance after all non-mic code and automation stabilize. Microphone remains last.


## 2026-12-05 — final validation on #25/#22 fixes; #20 recovery timers reconciled

### Exact source and validation
- Application-code SHA: `26c83239108c5ef8e407b29551ab7d8d32453b35`.
- CI Validation `47505051800`: SUCCESS. Windows Rustfmt, Clippy PC, Cargo tests, Windows Volume Reader tests; Android Rustfmt, Clippy Android, JVM tests; frontend Prettier/ESLint/TypeScript/Bun tests; website checks/build; Rust dependency audit all passed.
- Test Builds `47505045658`: SUCCESS; Windows x64 artifact `15925793981` (5,440,716 bytes), Android arm64 artifact `15926377493` (72,163,649 bytes), Opus benchmark `15925569371` (909 bytes).
- This exact SHA includes all three #25 changes (input staging preallocation, strict WASAPI PCM/float format parsing, DATA_DISCONTINUITY resampler reset) and #22 mDNS JoinSet lifecycle ownership. Both Windows and Android CI validate the shared Rust and platform-specific code paths.
- No physical install/listen/route/network/background acceptance was performed. Package artefacts are not proof of audible playback. Local checkout/dirty state remains unknown through GitHub connector.

### #20 — two separate probe loops, not conflicting requirements
- The link-loss recovery path in `AudioService` uses 2 s probe interval, 2 s request timeout and a 60 s budget; tests assert recovery, device ID, 30 failures before give-up, cancellation on forced teardown and no stacked second loop.
- `TokioSessionManager::run_probe_loop` uses a different 5 s HTTPS fallback only when WebSocket acknowledgements stop. It keeps the PC device registry alive if the control WebSocket heartbeat is not arriving. Do not change its 5 s period merely because the user-facing link-loss recovery policy is 2 s.
- PC watchdog checks every 2 s and evicts after 15 s without probes; this is another distinct registry-liveness mechanism, not the phone's 60 s recovery loop.

### #22 lifecycle fix now validated
- mDNS was previously detached before UDP bind and not cancelled by the supervisor. It is now a child in the discovery `JoinSet`; UDP binds first, and stop/restart cancels all workers. Current CI on `26c8323` passes on Windows and Android. Physical AP/hotspot/cellular transition and rediscovery remain.

### Next
1. Continue source review for non-microphone tasks, prioritizing reliability gaps that can be demonstrated in source/tests.
2. Keep #24 API-37 same-config route callback parked unless hardware or stable Rust binding changes the risk calculation.
3. Once all non-microphone work is stable, do one combined Windows + Android physical acceptance pass; microphone remains last.


## 2026-12-05 — #23 packet-loss / jitter receive path first-pass audit

- Reviewed `receive_diagnostics.rs`, `packet_receiver.rs`, `pcm_assembly.rs`, jitter `buffer.rs`, `manager.rs`, `flow.rs`, `stats.rs` and their test modules on application SHA `26c8323`.
- Confirmed existing coverage for provisional sequence-gap recovery by reordered packets, duplicates, too-late packets, reordered origin, separate local queue drops, PCM chunk reordering/duplicate/expiry/generation boundaries, stale packets, playhead fast-forward, small-gap decoder continuity, single loss PLC, sustained starvation/rebuffer, permanent outage reset, stream restart reanchor and bounded concealment.
- The jitter buffer has fixed 512-slot capacity; PCM fragment assembly has 16 slots and a 100ms incomplete-frame expiry; network diagnostics use a bounded 513-slot sequence history. Queue drops are counted separately from sequence gaps.
- **No source change justified in this first pass.** No demonstrated defect was found in the inspected loss/reorder/PLC path. This is not physical network validation: burst loss, reordering, congestion and heard PLC quality remain for the single field acceptance pass.
- Do not rerun this entire static review on the next handoff unless new code, CI regression or user field evidence changes the path.

## 2026-12-05 — #19 adaptive jitter first-pass audit and PR #4 scope check

- Reviewed `jitter/stats.rs`, `target.rs`, `flow.rs`, `timescale.rs`, and the manager test suite at application SHA `26c8323`.
- Observed bounded state: 100-packet IAT history; 65-bin relative-delay histogram; 24-second sliding delivery-gap ring with 8-second fresh horizon; 500 ms concealment tumbling window and recovery guard; starvation timestamps aged out after 30 seconds; preallocated/fixed WSOLA staging windows.
- Regression tests cover delay/gap expiry, recurring-gap refresh, burst expiry/clamp, target cap and downward floor relaxation, hysteresis/ramp, starvation re-arm, concealment aging, pitch-period continuity and decline-safe output slices.
- **No demonstrated source defect in this first pass; no code edit.** Congested LAN, actual Wi-Fi DTIM/Doze and heard jitter/PLC quality still require physical testing. Do not repeat this static pass absent code/test/field evidence.
- Rechecked PR #4 `work/audio-go-adaptive` at SHA `87e3e6e`: it is still Draft and includes adaptation for USB/ADB TCP senders in addition to Wi-Fi UDP. This conflicts with the approved wireless-only transport. Keep separate; no wholesale merge. If its adaptive logic is needed, selectively port only Wi-Fi/LAN UDP logic and keep required MIT attribution.
- PR #2 remains active integration branch `work/audio-go-integration`; current app SHA is `26c8323`, CI/builds are green.

## 2026-12-05 — first-release automated gates green; physical acceptance prepared

- First-release denominator: **15 tasks** (#1–#7, #18–#20, #22–#26). Microphone #8–#17 and #21 are future iteration only and excluded from progress/workload/acceptance.
- Application SHA `b66ba1873ecfcb77caf65f92445a4b7776e24977`; PR #2 head at the time of this handoff is documentation-only.
- CI `47532080793`: SUCCESS across Windows Rustfmt/Clippy/Cargo/Volume Reader, Android Rustfmt/Clippy/JVM, frontend, website and dependency audit.
- Test Builds `47532076638`: SUCCESS. Windows x64 `15937753166` (5,440,883 bytes), Android arm64 `15938147137` (72,131,634 bytes), Opus benchmark `15937907856` (912 bytes).
- Closed Windows Clippy `unused_mut` failure from `ddf955c` with immutable config binding in `b66ba18`; exact-SHA CI confirms all green.
- Reconnect/volume, host-state clearing, gain validation, keepalive, mute fail-closed, latency history and silent startup fixes are all present at latest application SHA.
- Added `docs/FIRST_RELEASE_ACCEPTANCE.md` for one coordinated Windows + Android physical pass.
- No physical device result recorded. API 37+ same-config routing callback remains explicitly parked.


## 2026-12-06 — first-release code audit, mic isolation and Wi-Fi power policy

### Exact changes / commits
- `99e38adc986b100b7d5b14c20cbe944b1cf03088` — enforced first-release microphone deferral:
  - removed PhoneMicrophone from AppShell;
  - Tauri microphone commands return a deferred error instead of requesting permission or starting capture;
  - Windows background bootstrap no longer starts the reverse-mic TCP server, and its module is no longer exported;
  - Android manifest no longer declares RECORD_AUDIO or FOREGROUND_SERVICE_MICROPHONE; playback service is mediaPlayback only.
- `6229643287799695752649933a9c44f89978a30e` — corrected Rustfmt-only differences found in the first CI attempt.
- `ad5b2e6b8160785fc6991002a80949fc04f0fb63` — corrected generated Windows test-package README to describe playback-only scope and remove stale VB-Audio microphone instructions.
- `cd8da28debc7aacc36d8d2a61bd81fdcd435e205` — Android Wi-Fi lock policy: API 29–33 acquire LOW_LATENCY + HIGH_PERF; API 34+ only LOW_LATENCY because HIGH_PERF is aliased to LOW_LATENCY.

### Audit results
- Mic mismatch was real: component was still mounted; Android permissions/service type were present; Windows listener started automatically at bootstrap. Above commits disable those first-release paths. Future prototype source remains dormant.
- Android API review identified a low-latency lock screen-off limitation. API 29–33 dual-lock behaviour follows Android WifiManager documentation. API 34+ has no benefit from requesting deprecated HIGH_PERF because it maps to LOW_LATENCY; do not claim screen-off low-latency guarantee.
- Current UI keeps the existing latency estimate, sparkline/history and expandable component breakdown. No playback/mute flashing indicator or custom state notification was added. Microphone level meters remain deferred with microphone.
- Third-party review remains constrained by prior audit: LAN Audio MIT and Audio Share Apache-2.0 may be selectively reused with notices preserved; AudioRelay is behaviour reference only; Audio Plus/AS2P license/source not verified; PR #4 must not be merged wholesale because it contains USB/ADB transport work.

### Validation state at handoff
- Latest application SHA: `cd8da28debc7aacc36d8d2a61bd81fdcd435e205`.
- CI run `47545107928`: pending.
- Test Builds run `47545102147`: in progress (Windows x64 and Android arm64 jobs started; no artifact upload yet).
- Earlier SHA `99e38adc` failed Windows/Android Rustfmt only; exact diff was reviewed and corrected in `62296432`. Do not classify that failed attempt as current-code failure or as a pass.
- No physical Windows, Android or Xiaomi 13 Ultra acceptance has been performed.

### Next action
1. Confirm exact SHA `cd8da28` CI and both build jobs.
2. Download and inspect only artifacts generated from that SHA.
3. Complete project-memory reconciliation and retain PR #2 as Draft until physical acceptance is complete.
4. Run one coordinated Windows + Android acceptance and record PASS / FAIL / NOT TESTED per group.


## 2026-12-06 — final CI/build gate passed on current app source

- PR #2 head: `1c8c0c0892d14bff2794907661365d14d379d157`; app-code SHA: `cd8da28debc7aacc36d8d2a61bd81fdcd435e205` (docs-only commit after source).
- CI Validation `47545465366`: SUCCESS. Windows Rustfmt, Clippy PC, Cargo workspace tests, Windows Volume Reader tests; Android Rustfmt, Clippy Android and JVM tests; Frontend formatting/lint/typecheck/Bun tests; website tests/build; dependency audit; aggregate CI all passed.
- Test Builds `47545459429`: SUCCESS. Artifacts: Windows `15943247497`, Android `15943815112`, Opus benchmark `15943477033`.
- Current package inspection: Windows ZIP contains PE32+ x64 EXE and playback-only README. Android APK is arm64-v8a, package `com.apir.gemacast`, version 0.6.0/code 6000, min SDK 26/target 36; compiled manifest has mediaPlayback FGS only and no microphone recording permissions.
- APK is a debug build with retained JNI symbols: 305,745,443 bytes; Rust .so 291,731,320 bytes. Functional test only; not production-size nor final latency benchmark. No release signing keystore available.
- No physical device test performed. Xiaomi 13 Ultra / HyperOS 3 is compatible at ABI level only; screen-off/reconnect/OEM policy must be measured.
- The repository requirement confirms latency UI only. Audio-reactive flashing/spectrum was not specified in project memory or implemented. No mute/status flash was introduced.
- PR #2 remains Draft, no merge, no GitHub release. The only remaining product gate is physical acceptance and, later, a properly signed/optimized release package.

## 2026-12-07 — DHCP rediscovery, packed PCM24 and current build gates

Morning comparison baseline PR head: `480d02cd2b398f19d3accb49905eda08c39d6295`. GitHub compare to current head reports 13 commits ahead, 0 behind, 14 changed files.

### Completed
- `de4ec472`: emulator KVM setup support.
- `9310d406`: Android app-owned multicast-lock diagnostics/test setup.
- `a763370`: Windows packed signed PCM24 sign extension + regression test.
- `00f1c2e`: reconnect using freshly discovered PC address instead of stale cached IP.
- `6b0dabe`, `41e35f5`: DHCP/network address-change regression coverage.
- `098ec85`: manual pairing now persists the real PC identity.
- `5b6b1de`, `14740ce`, `b9c19af`: dynamic mDNS interface-address publication, tests and usable IPv4 selection.
- `2064654`: Android emulator test waits for app startup before triggering debug FGS action.
- CI `47748041504` and Test Builds `47748041421` passed on exact current head `20646548`.
- Current artifacts: Windows test package `16029106222`; MSI test `16028274704`; Android Universal `16029187538`; Android ARM64 `16029607310`; Opus benchmark `16029425356`.

### Not completed
- Lowest-latency selection among multiple discovered/paired PCs is not implemented; current automatic reconnect selects the last saved PC only.
- Physical Windows/Android acceptance remains 0/15.
- No public v1.0.0 tag/Release; Android release keystore remains unconfirmed; GPG signing and updater generation not run.
- Do not infer local working-tree cleanliness from GitHub.

### Next
1. Implement and test latency-based selection/fallback among already-paired servers.
2. Verify signing prerequisites and finish release gates.
3. Perform one coordinated physical Windows + Android acceptance pass.

## 2026-12-07 — current progress reconciliation and automatic server selection

- Morning baseline: PR #7 head `480d02cd2b398f19d3accb49905eda08c39d6295`; CI run `47656718234` green; Test Builds `47656718186` had Windows desktop and Android ARM64 builds pass but Android emulator install/launch/uninstall failed.
- Compare from morning head to current code SHA `415a54430f288ae9bf5b9c839adb122fa92db61d`: 21 commits ahead, 0 behind, 24 files changed.
- Current PR #7 remains open; main remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- Auto discovery: automatic startup discovery; mDNS live interface address refresh; DHCP reconnect using fresh address and stable PC ID; new lowest-RTT selection among already-paired PCs; fallback to next measured candidate. New tests exist but have not run on latest SHA.
- Probe uses HTTPS control RTT, not calibrated acoustic end-to-end latency; probe timeout 2 seconds.
- Microphone code files are removed in PR #7; AndroidManifest has no RECORD_AUDIO or FOREGROUND_SERVICE_MICROPHONE permission string.
- Current SHA `415a544`: Windows and Android backend checks pass; dependency audit and website pass; frontend formatting gate fails; Windows MSI install/launch/uninstall passes; Android APK build still running at last check.
- PR #6 open and diverged from PR #7 (8 commits unique to #6, 54 unique to #7); PR #4 remains Draft. Do not merge PR #6 blindly.
- No public Release/tag; Android signing and GPG secret availability unconfirmed; physical acceptance 0/15.
- Next: resolve frontend formatting gate, run frontend tests, finish Android build/emulator, verify signing prerequisites, perform physical acceptance.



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


## 2026-12-08 — exact PR #7 build and release readiness audit

### Work completed
- Recovered live repository state rather than relying on the previous handoff: protected main `a587fc2d4a31eeb7cca1f22783350061785d1bde`; PR #7 head `90c11ad9eb32c6b3a1364f5da6b02c356141bdff`, open and unmerged.
- Verified exact-head CI Validation `47884484237` and Test Builds `47884484375` are both successful.
- Inspected Windows MSI logs: install, app launch, uninstall, installer-owned TCP/UDP firewall creation/removal, preservation of a user-owned firewall rule, and TCP/UDP port exclusion cleanup all passed.
- Inspected Android emulator logs: Universal APK installed/launched/uninstalled; Activity multicast lock, foreground playback service and service multicast lock were verified while playing/paused/screen-off-paused; stop released locks cleanly.
- Inspected auto-discovery tests: reconnect without cached last-PC address, offline startup and Wi-Fi recovery, DHCP fresh-address reconnect, paired-server lowest measured probe RTT, fallback to next available paired PC, unpaired-PC rejection, dynamic mDNS address, AP change with same local IP, and USB/RNDIS exclusion.
- Inspected Android AudioFocus handling. `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` is explicitly a no-op ("just mix over it"); no actual ducking and no dedicated test exists. Current first-release 15-task scope does not include audio ducking.
- Confirmed no public Release/tag exists. Current build artifacts are debug/test only; formal release workflow needs Android keystore and GPG secrets and has not run.

### Exact-SHA evidence
- Frontend: 344 tests across 36 files passed.
- Windows Rust: test groups 480, 91 and 77 passed; Windows Volume Reader groups 20 and 8 passed.
- Android Clippy/JVM test task passed; Website 4 tests passed; dependency audit and 5 release rollback scenarios passed.
- Artifacts: portable Windows x64 `16089561011`, Windows MSI install-test `16089286454`, Android Universal `16090351285`, Android ARM64 `16090550322`, Opus benchmark `16088947140`.

### Not done / not claimed
- No physical PC + Android phone end-to-end acceptance (0/15 groups).
- No calibrated acoustic ear-to-ear latency measurement.
- No screen-off/OEM battery-policy, AP/hotspot handover, real packet-loss audio quality, physical route switching or real hardware volume/mute test.
- No signed production APK, public Release, GPG signatures or updater manifest.
- Audio ducking is not implemented/tested and remains outside current 15-task scope unless explicitly added.

### Next
1. Do not publish stable release until physical acceptance is recorded.
2. Ask for the coordinated real-device acceptance when user can run it; do not pretend emulator is physical handset.
3. If ducking is desired in v1.0.0, define behavior and add source + regression tests before release.
4. After acceptance, merge through protected PR path and run the formal tag-driven Release workflow; share actual EXE/MSI and signed APK assets from the public Release.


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


## 2026-12-08 — continued release-remediation review and exact-head verification

### Work completed
- Rechecked PR #7 and branch protection: PR #7 remains open; branch `work/v1.0.0-release-remediation` head `4849b137660e9e330a27cdba5bbc40b107ef6e9d`; protected `main` remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`. No merge, tag or release was performed.
- CI Validation `48025615054` passed all seven jobs on the exact PR head.
- Test Builds `48025615062` attempt 1 hit Maven Central HTTP 429 while Gradle resolved Kotlin 2.0.21. Reran only the failed Android job; attempt 2 built Universal + ARM64 APKs and the Android x86_64 emulator lifecycle gate passed.
- Audited discovery/mDNS/UDP worker ownership, Wi-Fi-only interface classification, active-network identity, paired-server probe ranking/fallback, Windows endpoint + Audio-Go session volume handling, volume propagation, output-route restart coalescing, Android foreground service and lock lifecycle.
- The multi-server metric is HTTPS control-probe RTT, not audio UDP RTT or calibrated end-to-end latency.
- No reproducible new source defect was demonstrated; no product code was changed solely to create a commit. Documentation records were synchronized with exact run/artifact evidence.
- Artifact IDs: Windows x64 `16151984162`; MSI `16151448843`; Android Universal `16155346607`; Android ARM64 `16153693916`; Opus benchmark `16151879865`.

### Not done / remaining
- No physical Windows/Android playback or Wi-Fi/AP/hotspot handover acceptance: 0/15.
- No release signing run; Android keystore and GPG secret access remain unverified.
- Android API 37+ same-configuration routing callback remains parked. AudioFocus CAN_DUCK remains a known no-op outside the fixed first-release task list.
- No PR merge, tag or public GitHub Release.

### Next
Complete the single coordinated physical acceptance procedure in `docs/FIRST_RELEASE_ACCEPTANCE.md`; only then proceed to formal signing/release verification.


## 2026-12-08 — exact-head verification and Android build resiliency hardening

### Completed before workflow edit
- PR head `e1131f4727a5060942e63b23cf728f0b968ff568` passed CI `48033540914` (all seven jobs) and Test Builds `48033540789` (attempt 1).
- Windows x64 build/MSI test, Android Universal and ARM64 debug APKs and API 31 x86_64 emulator install/launch/service-lock/screen-off-paused/stop/uninstall all passed.
- Artifacts: Windows x64 `16155976624`; MSI `16155571600`; Android Universal `16156053089`; Android ARM64 `16156013544`; Opus benchmark `16155788266`.
- Corrected the MSI artifact byte count in the prior test-results entry from 4,700,470 to 4,702,153 bytes.

### Workflow changes made in this candidate
- Test Builds Universal and ARM64 APK retry waits changed from fixed 25s to exponential 60s/120s across three attempts.
- Formal Release Universal and ARM64 APK generation now also uses three bounded attempts and 60s/120s backoff.
- Third failure still exits non-zero. No test assertions, acceptance gates, audio code or signing behavior were altered.
- The current candidate's CI and Test Builds are triggered on push/PR and must be inspected before treating this workflow change as validated.

### Remaining
- Physical Windows + Android acceptance remains 0/15.
- No PR merge, tag, public Release or formal signing test. Android API 37+ same-configuration routing callback remains parked.


## 2026-12-09 — full progress reconciliation against prior report

### Baseline and exact delta
- Recovered the last reliable progress-report baseline from the branch history: PR #7 code head `7c7ec3fd77aba93c277d83440357dc1bf57edebd`. At that head, CI run `47992762002` failed one UDP capture test (479 passed, 1 failed); Test Builds `47992762126` was cancelled.
- No trustworthy weighted overall percentage was present in the prior report or task tracker. Task weights have never been agreed; do not invent one.
- Commits since baseline:
  1. `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`: bounded UDP capture test retry; product runtime behavior unchanged.
  2. `4849b137660e9e330a27cdba5bbc40b107ef6e9d`: documentation-only project-memory synchronization.
  3. `e1131f4727a5060942e63b23cf728f0b968ff568`: documentation-only test/build reconciliation.
  4. `deac92e0b050b7766f34ad76ba11d1a28f790559`: bounded 60s/120s Android Gradle retry/backoff in Test Builds and Release; documentation updates.
- No new first-release user-facing feature was added. No first-release item moved into physical acceptance. This delta repaired pipeline reliability and validation evidence, not the user-facing feature count.

### Exact latest validation
- PR #7 head `deac92e0b050b7766f34ad76ba11d1a28f790559`, application-source SHA `0cb9ef215b154aebab9e24ffd40bb9663ea12dfb`. Protected main remains `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- CI `48035914541`: SUCCESS, 7/7 jobs.
- Test Builds `48035914523`: SUCCESS, 3/3 jobs. Windows MSI install-test, Android Universal/ARM64 APKs and API 31 x86_64 emulator lifecycle all passed.
- Frontend 344/0 across 36 files; Windows Cargo groups 480 + 91 + 77; Volume Reader 20 + 8; website 4; release rollback 5 scenarios.
- Artifacts: Windows `16155433749`; MSI `16155184976`; Android Universal `16155244290`; Android ARM64 `16157865148`; Opus benchmark `16156389775`.
- The Android retry logic was validated by the successful normal run but was not forced through an induced HTTP 429 retry. Prior Maven Central 429 on `48025615062` was recovered by rerunning only the failed Android job; the newer full build `48033540789` and latest build `48035914523` succeeded on first attempt.

### Current PR and release status
- PR #7 open, non-draft, clean/mergeable; no merge. Main remains protected/unchanged.
- PR #6 open and diverged, with 8 commits on #6 versus 88 commits on #7 from main; overlapping release/emulator/service/microphone-scope files. It has not been merged or closed. Do not wholesale merge.
- PR #4 remains Draft/dirty on an outdated base. Do not merge wholesale.
- No version tag and no public Release. No formal release/signing run; Android keystore and GPG secret availability remain unverified.
- Physical acceptance remains 0/15. API 37+ same-config AAudio routing callback remains parked; AudioFocus ducking remains out of first-release scope.

### Progress accounting
- The first-release denominator is unchanged at 15 (#1–#7, #18–#20, #22–#26). Microphone #8–#17 and #21 remain excluded.
- Source/automated work exists across the 15 task items, but no item can be marked physically accepted from CI or emulator evidence alone. Physical acceptance is 0/15 now and was 0/15 at baseline.
- No weighted overall percent or workstream percentages are stored; task weights are undefined. Report stage results separately (source, automated, package, physical).


## 2026-12-09 — validation closeout and PR cleanup

- Current documentation head before this closeout: `d81265469a0456b1db50756f2bbb8bbf3033a0ec`. Its CI `48116772158` passed 7/7 and Test Builds `48116772197` passed 3/3.
- Artifacts: Windows x64 `16194510226`; MSI `16191858828`; Android Universal `16194705420`; Android ARM64 `16192164056`; Opus `16192063675`.
- PR #6 was closed as superseded by PR #7, not merged. Its branch history remains. PR #7 has no formal review submissions yet. PR #4 remains Draft/dirty.
- No application source changed; physical acceptance remains 0/15; no Release/tag/signing run.


## 2026-12-09 — continued exact-head audit and handoff synchronization

### Verified state
- PR #7 branch `work/v1.0.0-release-remediation` exact head before this documentation checkpoint: `5a3ac799f51ec48244a75855b409f1280a5fe4d9`; protected `main`: `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- CI Validation `48119694131`: SUCCESS, 7/7 jobs. Test Builds `48119693839`: SUCCESS, 3/3 jobs.
- Windows MSI install/launch/uninstall, firewall rule checks and preservation sentinel passed. Android Universal/ARM64 debug APKs built; API31 x86_64 emulator install/launch/uninstall passed.
- Artifacts: Windows x64 `16195151255`; MSI `16193403667`; Android Universal `16193819570`; Android ARM64 `16195562246`; Opus benchmark `16194986390`.
- PR #7 has no submitted formal reviews. PR #6 is closed unmerged; PR #4 remains Draft/dirty.

### Audit performed
- Sampled the MSI firewall ownership/scope implementation and its preservation test; Android emulator test hook and BuildConfig.DEBUG guard; CPAL digital-silence sample formats; WASAPI PCM8/24/64 and float64 decoder paths; updater required-asset/signature checks; and release rollback fail-closed logic.
- No new defect was demonstrated in this review sample; no application source edit was justified.
- The debug-only emulator service hook is gated by BuildConfig.DEBUG. The formal signed APK is separately smoke-tested for package startup and uninstall; neither test claims PC-to-phone audio streaming.

### Remaining hard gates
- Physical Windows + Android acceptance remains 0/15. Emulator and MSI cloud tests do not establish audible playback, hardware volume/mute, Wi-Fi handover, OEM screen-off/Doze, packet-loss audio quality or calibrated latency.
- No public tag/Release or formal signing run. Android release keystore and GPG secret access remain unverified.
- Do not merge or publish until physical acceptance and protected review are complete. Do not merge PR #4 wholesale; microphone remains deferred and USB/ADB remains prohibited.
- Local working-tree cleanliness cannot be determined through GitHub; state remains unknown.


## 2026-12-09 — progress reconciliation and Android lifecycle test work

Baseline head `9c92b62b2732dbc7a760e04d557da40f3cf81033`; final head `f571ad471a201e186b383f6bb813f96282b86766`. 19 commits across 11 files.

- Added Android service task-removal diagnostics and explicit `stopWithTask=false`; increased emulator memory; added process exit/memory diagnostics.
- Added Google Maven Central mirror fallback to Android Gradle repositories.
- Added native playback-service state query and Tauri ExitRequested guard; direct validation of this exact path remains outstanding.
- Automated Recents swipe approaches did not remove the task. A Home/background emulator check passed; current test remains on this deterministic path and physical Recents dismissal is explicitly required.
- Current CI `48262226217` SUCCESS 7/7; Test Builds `48262226101` SUCCESS 3/3. Windows MSI install/launch/uninstall, Windows x64, Android Universal/ARM64 builds, and Android API31 emulator Home/background FGS lifecycle passed.
- No first-release feature task newly completed; source implementation remains 15/15 and physical acceptance 0/15. No tag or public Release.
- Full comparison: `PROJECT_MEMORY/PROGRESS_RECONCILIATION_2026-12-09.md`.


## 2026-12-09 — restore, discovery audit and release remediation continuation

- Confirmed live GitHub: protected main a587fc2d4a31eeb7cca1f22783350061785d1bde; PR #7 open/unmerged; PR #4 draft; no v1.0.0 tag or public Release.
- Fixed rustfmt-only failure on PR #7 in native discovery code; commit 304ed96f69c2b1e76a586dc3fdffd7993ada5688.
- Investigated current auto-discovery code: UDP broadcast/multicast plus mDNS; Android Wi-Fi interface listener and 5-second subnet probe. Fresh presence updates DHCP IP; reconnect uses stable device identity and does not use stale cached address.
- Verified automatic selection probes paired devices concurrently by HTTPS control RTT, chooses the lowest measurement, falls back if selected host disappears, and never auto-pairs unknown PCs. Tests cover DHCP changes, offline recovery, same-IP network changes, multi-PC selection/fallback and pairing guard.
- Fixed startup ordering race: event listeners register before discovery starts; first network snapshot is not misinterpreted as a network change. Added tests. Source commits culminate in ffa9604615092f4d48fbafecd42a29db518b115f.
- Frontend gate on ffa960 passed: Prettier, ESLint, TypeScript, Bun; 0 failures and 652 expect calls. Website, dependency audit and rollback safety passed. Windows/Android backend and package builds were still in progress at checkpoint (CI 48279859027, builds 48279859504).
- Previous exact code SHA 304ed96 has green 7/7 CI and 3/3 Test Builds, MSI install/firewall/uninstall and API31 emulator lifecycle. Test/debug only, not physical acceptance.
- Verified production 10 ms Opus frame and Android manifest without microphone permission. Android mediaPlayback FGS has its standard platform notification; do not remove the required service mechanism.
- PR #4 still contains mic/reverse-mic and USB/ADB paths; not eligible for wholesale first-release merge. Fixed 15-task scope and physical acceptance 0/15 unchanged.
- No release/tag/signing completed. Next: poll latest exact SHA workflows, fix any real failures, record artifacts, then physical acceptance and gated signing.


## 2026-12-09 — continuous recovery and delivery session

- Live repository verified; main stayed at a587fc2d4a31eeb7cca1f22783350061785d1bde; PR #7 remains open/unmerged.
- Fixed Rustfmt formatting in native discovery code; then fixed app startup race by awaiting native event listeners before discovery starts; first network snapshot now establishes a baseline.
- Made streamer-discovered event registration fail closed with cleanup of all successfully registered listeners; added regression test.
- Corrected project memory to distinguish custom UDP Presence 224.0.0.124 from standard mDNS 224.0.0.251:5353.
- Latest source is b2cea6544a7e95ff72e3c78e342d9754751a724f. CI 48282632161 passed 7/7 and Test Builds 48282632544 passed 3/3.
- Frontend: 347 tests / 37 files / 0 failures; Windows test groups 480, 91, 77, 20 and 8 passed respectively; Android JVM, Clippy and formatting passed; website 4 tests passed; dependency audit no critical vulnerabilities; rollback safety passed.
- Windows MSI test passed custom folder, TCP/UDP LocalSubnet firewall, port exclusions, launch, uninstall, cleanup and preservation of user-owned firewall rule. Windows x64 portable package and Opus benchmark uploaded.
- Android Universal and ARM64 debug APKs uploaded. API31 x86_64 emulator passed install/launch, foreground service through Home, UI reopen, multicast lock lifecycle and uninstall.
- Artifacts: MSI 16273281182; Windows x64 16272557483; Opus 16271888396; Android Universal 16271908810; Android ARM64 16272664853.
- Opus production remains fixed 10 ms. Benchmark is encoder-only, not ear-to-ear latency. Android manifest has no microphone recording permission; platform mediaPlayback notification remains a system requirement.
- First-release source status remains 15/15 according to tracker; physical acceptance 0/15. No task weights available for a defensible overall percentage. No signing credentials verified; no public signed Release. PR #4 remains Draft with out-of-scope microphone and USB/ADB code.


## 2026-12-09 — Gradle dependency fix and dual-API emulator validation

### Work completed
- Investigated exact Test Builds failure on head `74410805`: Universal Android APK build exhausted three attempts after Maven Central returned HTTP 429 for Kotlin 2.0.21 dependencies. Windows build passed; emulator jobs were skipped because APK dependency failed.
- Inspected Gradle root settings and the separate `buildSrc` build. Root project had the Google-hosted Maven Central mirror, but buildSrc plugin resolution had no settings-level plugin/dependency repository configuration.
- Added `gemacast-mobile/src-tauri/gen/android/buildSrc/settings.gradle.kts` on commit `b05ba8aab49f4bb6a4ad6dd0a72d7e9c987edadb`; re-fetched the exact file and branch head to verify.
- Exact-head CI `48289618118`: SUCCESS 7/7. Exact-head Test Builds `48289618272`: SUCCESS 4/4. Universal + ARM64 APK builds passed without HTTP 429.
- Windows MSI install/launch/uninstall passed, including LocalSubnet firewall scoping, port exclusions, cleanup and preservation of a user-owned firewall rule. Windows portable artifact and Opus benchmark uploaded.
- API 31 and API 36 x86_64 emulators both passed install, Activity launch, mediaPlayback FGS and multicast-lock lifecycle through Home/background, UI reopen, paused/screen-off paused state, clean stop/release and uninstall.
- Opus benchmark at 10 ms: 100 packets/s, p50 204.40 µs, p95 233.30 µs, mean payload 161.02 B, estimated IPv4/UDP 158.41 kbps. Encoder-only; not acoustic latency.
- Updated PR #7 body with exact-head CI/build evidence and artifact IDs.
- Corrected the emulator script's hard-coded API 31 success banner to report `adb shell getprop ro.build.version.sdk`; the matrix had in fact provisioned API 36 and passed.

### Artifacts
- Windows x64: `16278130109`
- MSI: `16275514630`
- Opus benchmark: `16277725418`
- Android Universal: `16277630842`
- Android ARM64: `16277635891`

### Remaining
- No v1.0.0 tag/public Release; Android keystore and GPG signing secrets unverified.
- PR #7 open/unmerged; PR #6 closed; PR #4 Draft and out of first-release scope.
- Physical acceptance 0/15. It is user-owned final acceptance and does not block continued engineering. No weighted overall percentage because no task weights are defined.


## 2026-12-10 — release signing preflight and exact-head validation

### Work completed
- Added `.github/scripts/preflight-release-signing.sh` to validate Android keystore data, alias, store/key passwords, GPG private key against the pinned fingerprint, and GPG passphrase using a temporary workspace. It emits only pass/fail diagnostics and does not print/upload the credential values.
- Added `.github/scripts/test-release-signing-preflight.sh`, generating disposable JKS and GPG keys and testing valid credentials plus invalid/missing alias, wrong Android key password, wrong GPG fingerprint and wrong GPG passphrase.
- Wired the preflight into `.github/workflows/ci.yml`, the Production Release workflow before Draft staging/builds, and the v1.0.0 tag workflow before tag creation.
- Commit: `dd358219947686c424746ead66b050e2dff14bdc`.
- Exact-head CI `48365591455`: SUCCESS; seven validation gates plus aggregate CI passed. Signing preflight test job passed.
- Exact-head Test Builds `48365591437`: SUCCESS 4/4. Windows x64 and MSI test passed; Android Universal/ARM64 APKs built; API31/API36 emulator lifecycle both passed.
- Frontend 347 tests / 37 files; Windows test groups 480 + 91 + 77 and volume-reader groups 20 + 8; Android JVM Gradle BUILD SUCCESSFUL; website 4 tests.
- Windows MSI passed install/launch/uninstall and cleanup checks, including preservation of user-owned firewall rule.
- Android emulators passed install, Activity, foreground service, multicast lock, Home/background, UI reopen, paused/screen-off-paused, stop/release and uninstall.
- Uploaded artifacts: Windows x64 16314243613; MSI 16315595470; Opus 16315980001; Android Universal 16313099147; Android ARM64 16312924497.
- PR #7 body updated with preflight and exact-head evidence. No tag or public Release was created.

### Remaining
- The preflight used generated ephemeral CI keys; actual Production signing credentials remain unverified.
- PR #7 still requires protected review/merge. PR #4 remains Draft/out of scope.
- Physical acceptance remains 0/15 and belongs to the user's final acceptance pass; engineering continues without waiting for that pass.

## 2026-12-10 — protected merge, discovery audit and release gate

### GitHub state and merge
- Verified repository `Dreamboat-Q/AudioGo`. Protected main was `a587fc2d4a31eeb7cca1f22783350061785d1bde`.
- PR #7 was non-draft, mergeable, and had no unresolved review threads. Active main ruleset #28804009 required a PR, CI + Website Checks, review-thread resolution and Squash only; no bypass actors.
- Merged PR #7 using the standard Squash path. Main is now `5814b66f307ec61728071ce0be42ed5ea2af42b4`. Merge commit parent is old main; tree is `efde3962bb57cff59a1919fa046cc1654bc4cac4`.
- The merged tree matches byte-for-byte the tested PR-head tree `d30c7ab02071945d0c1eb9198698458c1fc07d36`.

### Discovery audit
- Automatic reconnect is enabled by default and triggered from app initialization, app visibility/resume and fresh discovery events.
- Windows advertises custom UDP Presence over per-interface broadcast and multicast 224.0.0.124 and mDNS `_gemacast._tcp.local.`. Android listens for Presence/mDNS, refreshes Wi-Fi multicast membership and probes current Wi-Fi/SoftAP /24 ranges every 5 seconds while not streaming.
- Presence records are matched by stable device ID. Fresh Presence updates the address, so DHCP changes do not require a fixed IP.
- Client filters to already-paired device IDs, concurrently probes candidates over HTTPS, sorts by measured control-plane RTT, then silently attempts candidates in order. If the fastest disappears/fails, it tries the next one. Unknown PCs are never auto-paired.
- Tests cover multiple paired candidates with different probe times, no prior selected PC, fastest-server disappearance/fallback, unpaired-device rejection, DHCP `.31` → `.86`, app reopen, offline app start followed by Wi-Fi restoration, network changes and auto-reconnect opt-out/suspended states.
- Automatic connection applies to already-paired hosts, not silent first-time pairing. Control-probe RTT is not audio delay. Physical Wi-Fi/AP/hotspot transitions remain untested.

### Exact CI/build evidence and release
- PR-head CI Validation 48368219469: SUCCESS 8/8. Test Builds 48368219479: SUCCESS 4/4.
- Test artifact IDs: Windows x64 16316171708; MSI 16315923060; Opus 16316771303; Android Universal 16317750478; Android ARM64 16316082289.
- Main push CI 48468802041 had frontend, website, dependency audit, release rollback safety and generated-key signing-preflight tests passed; Windows/Android backend jobs remained in progress at latest poll.
- Tag workflow 48468802135 / job 148887492679 failed before tag creation: Production environment was missing `ANDROID_KEYSTORE_BASE64`. Other signing inputs have not been validated because preflight stops at first missing input.
- No v1.0.0 tag or public Release exists. Required Production secrets are ANDROID_KEYSTORE_BASE64, ANDROID_KEY_ALIAS, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_PASSWORD, GPG_PRIVATE_KEY and GPG_PASSPHRASE. GPG fingerprint is pinned in workflow code, not an Environment secret.
- After user configures these values in Production, rerun failed tag-release job 148887492679 and monitor formal signed Release, updater metadata and public Release.

### Scope and test boundary
- Fixed first-release scope remains 15 tasks (#1–#7, #18–#20, #22–#26); microphone #8–#17 and #21 remain future backlog.
- Source implementation 15/15 per tracker; physical acceptance 0/15. No weighted total because task weights are undefined.
- No actual handset or PC acoustic test has run. Emulator lifecycle and encoder-only Opus measurements must not be described as end-to-end latency or physical acceptance.

## 2026-12-10 — project-owned signing key generation and PR #9

- Inspected the hardcoded upstream fingerprint `39CC5E917268B9C8BCDF8808CD07F0895F742E6F` against keys.openpgp.org. The returned public key UID was `Echa Apriliyanto (Windows)`, not an Audio-Go project identity; it must not be used to sign the fork's release.
- Generated Android JKS keystore: RSA 4096 / SHA256withRSA, alias `audiogo-release`, 10,000-day validity. Generated independent random store and key passwords.
- Generated Ed25519 GPG signing identity `Audio-Go Release Signing <release@audiogo.invalid>`, fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`. The `.invalid` UID address is a non-routable label, not a contact address.
- Actual local Android checks passed: Base64 decode, keytool list/alias/store password, and key password import into a temporary PKCS#12 store.
- Actual local GPG checks passed: import, exact fingerprint pin, passphrase unlock, detached sign and verify. The preflight-equivalent test completed with PASS; no credential value was printed into repo files.
- Opened PR #9: `fix(release): use project-owned signing identity`. It updates both `.github/workflows/release.yml` and `.github/workflows/publish-release-tag.yml`, changes release notes to import `pubkey.asc`, and adds `docs/RELEASE_SIGNING.md`.
- Production GitHub Environment secret upload remains pending. Do not rerun failed tag job until PR #9 is merged and all six Production secrets are saved.

## 2026-12-11 — PR #10 merge, release-resume failure and PR #11

- PR #10 exact head 8717019951affb642868e43d082a41050ab5b119 passed CI 48593576993 8/8 and Test Builds 48593576915 4/4.
- Merged PR #10 via protected Squash as 54da0dd9aaa6b46f1fb8f9c9e150124fbfb64d96; main CI 48702688329 passed.
- One-shot Resume workflow 48702688356 triggered automatically but failed at `gh release view v1.0.0` with `release not found`.
- Direct API GET Release ID 476258595 succeeds and confirms tag_name v1.0.0/draft=true; its html_url uses an untagged route.
- Opened PR #11 to replace CLI tag lookup with Release ID API and validate tag_name/draft, plus update marker to re-trigger.
- PR #11 current recorded head 9be6c8effe31f84a02a2904ccbb380b8920917e6; re-check newest SHA and pass CI/Test Builds before merge.
- No public Release. GPG asset signatures, pubkey.asc, updater.json and publish still pending; physical acceptance 0/15.

 
## 2026-12-11 — merge reconnect + default PC-volume work; prepare memory compaction
- Merged PR #13 after exact-head CI 8/8 and Test Builds 4/4. It fixes the PC-restart bug caused by confusing volatile active-session Presence with persistent pairing trust; paired-ID allowlist and authenticated trust checks remain.
- Rebased PR #14 onto the new main after detecting the original branch had diverged. Replayed only the same six files and preserved the merged #13 task-tracker update. Exact rebased head CI 8/8 and Test Builds 4/4 passed, including Windows MSI install/launch/uninstall and Android API31/API36 emulator lifecycle. Merged PR #14 by protected Squash.
- Main is now `9143cf26a727b3eb529a869827371f5a1e8b14e3`; PR #13 and #14 source fixes are merged. Physical acceptance remains separate and untested.
- Next: rebase/compact docs PR #15 on this main; then rebase PR #12's release-resume workflow/marker onto the final main while preserving compact memory files and the physical acceptance additions. Keep the v1.0.0 Draft private until full signed-release verification.

 
## 2026-12-11 — PR #15 rebase and handoff self-audit
- Rebased the seven-file memory update onto main after PR #13/#14 merges. New checkpoint branch was ahead 1 / behind 0 and changed only PROJECT_MEMORY documents.
- Independent review caught that the copied LATEST_HANDOFF still said PR #15 needed rebasing. Corrected the handoff to reflect the rebased state and require live exact-HEAD CI/Test Builds verification; this intentional documentation correction creates a new PR #15 head and invalidates the previous head's running checks.
- PR #15 body and live PR status must be refreshed after the correction. Merge only when the new exact HEAD's CI Validation + Test Builds pass.

## 2026-12-12 — compact recovery, independent GitHub audit and release-route correction

- Read only START_HERE, LATEST_HANDOFF, WORKING_SET and BLOCKERS; confirmed PR #15 is merged, so compact memory is already live on main.
- Reconciled main SHA/tree, active ruleset, main CI jobs, PRs, branch ancestry, annotated tag peel and private Draft asset metadata. Main CI run 48805655692 passed 9/9 on exact SHA 36a00ebe64522b1df2b1343bff1ede32a7472a61.
- Found PR #12 stale/diverged (7 ahead, 3 behind; merge-base 4eefe547...). Its old exact-head runs 48747905548 / 48747905489 passed only the old SHA. Corrected an attribution hazard: runs 48803691055 / 48803691048 and artifacts 1653... belong to PR #15 branch docs/compact-project-memory, not PR #12.
- Inspected PR #12's changed files. Its memory snapshots would overwrite the compact memory structure; only the marker, resume workflow and release-provenance/PC-restart acceptance changes are eligible to carry forward.
- Current tag still peels to c410f27...; Draft 476258595 is private and contains nine old assets. No public release or physical acceptance.
- No local repository/worktree was mounted, so local uncommitted changes remain unverified.
- Replacement branch fix/resume-release-current-main is prepared from current main with the selective changes and updated compact blocker/handoff/test/session records. Exact-head CI + Test Builds and merge are still pending.


## 2026-12-12 — release tag compare-and-swap hardening
- Audited PR #16's guarded resume workflow after its first CI pass. Found a race: the workflow validated the peeled tag target, then used unconditional `git push --force`; a concurrent annotated-tag ref update between those operations could be overwritten.
- Added capture of the annotated tag-object SHA, live ref recheck, and `git push --force-with-lease` against the expected old object SHA. Added a regression assertion requiring the lease and rejecting unconditional force push.
- New branch HEAD: `7d6bb0cf3e887db5c46f9ef67e8542beb80c108f`. The prior HEAD `94ca277...` CI passed 9/9; Test Builds was still running. Neither run validates the new HEAD. Await fresh exact-head CI + Test Builds.


## 2026-12-12 — final exact-head validation queued
- After tag-ref lease hardening and immediate blocker/test record updates, current PR #16 HEAD is `871e72ce12a85ba0949d2924ded334cb0b5cbb25`, base main `36a00ebe64522b1df2b1343b3ff1ede32a7472a61`.
- CI Validation `48976828437` and Test Builds `48976828373` were queued on that exact SHA. The previous `94ca277...` Test Builds run was cancelled by the newer commit; its Windows outputs are retained only as historical artifacts, not final-head validation.


## 2026-12-12 — handoff state reconciled to final PR head
- Corrected memory after audit found it still named the intermediate `871e72ce...` head. That head's CI/Test Builds `48976828437` / `48976828373` were cancelled by the final memory commit.
- Current exact PR #16 head is `c15546e7dd8813c9035906c58c0fbafef268e9e4`; current exact-head CI `48976900773` and Test Builds `48976900693` are in progress. This documentation commit is the final intended branch change before checks complete.


## 2026-12-12 — remove stale live SHA/run IDs from compact handoff
- Independent handoff audit found repeated documentation commits made the stored PR HEAD/run IDs stale immediately after each update. Changed LATEST_HANDOFF/BLOCKERS to treat live PR HEAD, mergeability and Actions runs as GitHub-authoritative dynamic state rather than asserting a self-invalidating SHA.
- Recorded that runs on `871e72ce...` and `c15546e...` were cancelled after subsequent commits. Final validation must be run on the live branch HEAD after this documentation correction.


## 2026-12-12 — PR #16 exact-head validation milestone

- Independently reviewed the release-resume workflow, tag provenance allowlist, annotated-tag compare-and-swap lease, static regression contract, rollback behavior and physical acceptance procedure.
- On source SHA `39676068e3a5e4aba606b5660c6e31f9a86c9cf4`, CI Validation `48977180964` passed 9/9 and Test Builds `48977180976` passed 4/4. Windows MSI install/launch/uninstall and Android API 31/API 36 emulator install/launch/uninstall passed. All artifacts were verified against that exact SHA; detailed IDs/digests and Opus benchmark data are in TEST_RESULTS.md.
- Handoff audit found stale PR #12 wording in the release marker, an obsolete main SHA in START_HERE and superseded PR #16 SHA/run IDs in BLOCKERS. These are being corrected before final validation. The memory-only correction will create a new PR HEAD, so that new exact HEAD must pass its own CI and Test Builds before merge.
- Physical Windows + Android acceptance remains 0/15. No public Release, tag movement or formal signing run has been initiated in this milestone.


## 2026-12-12 — Release signing secret audit and pre-retag guard

- Retrieved the actual failed Production signing-preflight job log `148887492679` from main SHA `5814b66f307ec61728071ce0be42ed5ea2af42b4` (2026-12-10). The Production Android keystore, alias, passwords, GPG private key and GPG passphrase were all empty; the first reported failure was missing `ANDROID_KEYSTORE_BASE64`. The log's fingerprint value belonged to an older workflow revision; current `release.yml` pins project-owned GPG fingerprint `2F524D87BE62002ECC64F3B191328E45634037AA`.
- This means signing material may still block v1.0.0. The release-resume workflow now needs to validate the Production environment with the existing `preflight-release-signing.sh` before it mutates the unpublished tag. This is fail-closed: missing/invalid secrets must leave both the existing tag and private Draft unchanged.
- Do not ask the user to paste signing secrets into chat. If the guarded preflight reports a missing value, stop and report the exact secret name so it can be configured directly in GitHub Production environment settings.


## 2026-12-12 — Release-resume preflight regression test correction

- Exact-head CI run `48980631204` exposed a test-script quoting bug in the new secret-presence assertions: double-quoted Bash strings interpreted GitHub's literal `${{ secrets.* }}` syntax as Bash parameter expansion and failed with `bad substitution`.
- Corrected those assertions to single-quoted literal strings. The workflow itself had not run and no Production secret was accessed; no tag or Draft was changed. Re-run all checks against the corrected live PR HEAD.


## 2026-12-12 — v1.0.0 production release attempt and Android verifier failure

- PR #16 merged protected Squash as `77f367cf029b742cbfbdc96bf612ebb4c36dea81`; main CI `48981696456` passed 9/9.
- Resume run `48981696333` passed the Production preflight, confirmed all Android/GPG signing inputs and pinned GPG fingerprint, verified Draft ID `476258595`, moved the annotated `v1.0.0` tag to the exact merge SHA and dispatched Release run `48981722687`.
- Release plan, Production signing preflight, Windows cargo-dist build, host-to-private-Draft, MSI build and MSI install/launch/uninstall passed. Android Universal + ARM64 APKs built and were Android-keystore signed/uploaded.
- Android APK verifier failed before emulator launch because `find /usr` selected the non-executable bash-completion stub `/usr/share/bash-completion/completions/apksigner`; execution returned exit 126. Package ID/version/versionCode passed first. No GPG asset signing, pubkey, updater or publication occurred; Draft remains private and tag stays on the failed unpublished source.
- PR #17 fixes resolver discovery, adds a regression test, and provides a guarded re-run route from main. The resume workflow accepts only the original source or this exact known failed unpublished source, still uses compare-and-swap tag update, and still preflights Production secrets before touching the tag.


## 2026-12-12 — v1.0.0 public release and independent route/security audit

- Recovered the previous formal progress baseline: PR #17 had already merged as `4b6531fde33e76338eb3de66212a35e9bcf21728`; the formal Release workflow had only just started. Therefore the delta to the release checkpoint is publication/verification, not new source features or commits on main.
- Rechecked main tree, active ruleset, all recent PRs, branches, exact-head workflow runs, release jobs and assets. Main tree is `fcaecf06a5886b48c94ca70a2ee5594434250439`; main ruleset `28804009` remains active.
- Main CI `48987345531` passed 10 jobs; release resume `48987345534` passed; formal Release `48987366888` passed with matching `head_sha`. v1.0.0 published from exact main SHA with signed Windows/Android assets, GPG detached signatures, public key, checksums and updater metadata.
- Inspected actual Windows MSI, Android APK and GPG signing logs rather than relying only on run summaries. Windows custom install/launch/uninstall/firewall cleanup passed. Android metadata, v2/v3 signature and no-microphone-permission checks passed; API31 emulator install/launch/uninstall passed. GPG signing reported four assets signed; independent verification was not present in the script.
- Route audit of PR #4: 220 commits ahead / 12 behind current main, 57 changed files, draft and not mergeable. It includes microphone permissions/code, USB/ADB TCP transport and a pilot-tone keepalive regression. CPU sampler and UDP sender blobs are already identical to main, so wholesale merge or duplicate port is wrong.
- Independent code audit identified GPG signer selection/verification gap; follow-up changes pin the project fingerprint as local user and verify every detached signature before upload. Add a disposable-key CI test with an unrelated second key and tamper/wrong-fingerprint negative cases.
- Updated release, acceptance, tracker and blocker memory. Physical acceptance remains 0/15; no local repository/worktree was mounted.


## 2026-12-13 — PR #18 signing hardening exact-source verification

- Reviewed the v1.0.0 release job and found a signing assurance gap: the script used GPG's implicit default key and did not verify each detached signature before upload. This is not evidence that published v1.0.0 signatures are invalid.
- PR #18 pins `--local-user` to the project fingerprint, verifies each signature immediately and requires the GPG `VALIDSIG` signer or primary fingerprint to match. Added disposable-key tests with a forced unrelated GPG default, asset tampering and an unavailable fingerprint.
- Code SHA `f5d8365acc507c98c6f9d932629700bd528ffc71` passed CI Validation 9/9 and Test Builds 4/4. Windows MSI install/launch/uninstall/firewall checks and Android API31/API36 emulator install/launch/uninstall passed. Artifact IDs and digests are in TEST_RESULTS.md.
- PR #18 remains open pending final exact-live-HEAD checks and protected merge. Physical acceptance remains 0/15.


## 2026-12-13 — PR #18 merged and post-merge validation complete

- PR #18 exact HEAD `2b1273fabf4cf5ec5652c056dcb3f52201157570` passed CI 9/9 and Test Builds 4/4, including Windows MSI install tests, Android Universal/ARM64 builds, API31/API36 emulator lifecycle, and disposable GPG key pinning/tamper/wrong-fingerprint checks.
- Merged by protected Squash as `d843feed6837fac6fc758d3f33bf5460c60b11d6`. Post-merge main CI `49062660770` passed 9 jobs.
- Reconciled the roadmap to remove stale claim that PR #2 is active; PR #2 was already merged. Clarified that PR #4's mic/USB/ADB code is draft-only and its CPU sampler/UDP sender already match main.
- Removed the GPG signing hardening item from active blockers; recorded the pinned signer and per-asset VALIDSIG verification as durable policy. v1.0.0 remains public and unchanged. Physical acceptance remains 0/15.


## 2026-12-15 — Release pipeline recovery and Windows CI hardware-test isolation
- PR #21 merged to main as `785703d5104671f845b8efb08329648963973a53`. The v1.1.0 tag workflow passed Production signing preflight and created annotated tag `v1.1.0`, but release planning failed because cargo-dist 0.32 accepts only `allow-dirty = ["ci", "msi"]`; the config contained unsupported `nsis`, `assets`, and an icon path.
- PR #23 created from main to set `allow-dirty = ["ci"]`, add an exact cargo-dist plan check to CI, and provide fail-closed recovery for the known failed unpublished tag. Retag recovery requires the exact old annotated tag-object SHA, the exact known failed source commit, a 404 for the release lookup (no draft/public release), and `git push --force-with-lease`.
- On PR #23 SHA `8877790a818630c9f2ebf0423874ffe472f7712e`, CI release-plan validation passed; Windows build/install/migration/uninstall passed; Android APK builds and API 31/36 emulator lifecycle tests passed. Windows backend CI stalled in the focused WASAPI volume test step on both main and PR runs. Source inspection identified two tests that query a real Windows audio endpoint; these are being made opt-in and time-bounded, with a physical-PC PowerShell diagnostic script.
- Do not claim release completion or physical-device acceptance. Next: validate the WASAPI CI isolation fix on its exact SHA, merge PR #23, safely retarget the unpublished v1.1.0 tag, and continue the signed release workflow.


## 2026-12-16 — v1.1.0 release recovery and Windows CI isolation

### Work completed
- Recovered current repository state from all eight requested project-memory files and re-queried GitHub. Main is `05f78692af0c735a64fab5acbae3d9a6ac7c3e7f`; PR #23 merged.
- Verified PR #23 final head `689672423dfdb17b33f1a509d080aa7f14a8e557` has the same Git tree as main. Exact-head CI `49472340702` passed 9/9; Test Builds `49472340723` passed 4/4. Main CI `49473861560` passed 10/10 on exact main SHA.
- Confirmed Windows hosted CI no longer depends on a real default WASAPI endpoint: only hardware probes are ignored and bounded, with a dedicated physical-PC PowerShell diagnostic. Windows installer tests and Android API31/API36 emulator lifecycle passed on the same tested tree.
- Confirmed v1.0.0 remains public and unchanged. v1.1.0 tag exists but still points to the known failed unpublished source; no v1.1.0 Release/Draft exists. The guarded recovery workflow is ready with the exact expected tag-object SHA.

### Not done / evidence boundaries
- No local repository/worktree was mounted; local dirty state is unknown.
- No physical Windows/Android device acceptance was performed; remains 0/15.
- The v1.1.0 tag-recovery workflow has not been dispatched. Do not bypass its tag-object compare-and-swap, known-source and no-Release checks.
- No signed v1.1.0 assets or public v1.1.0 release are claimed.

### Next action
Dispatch `.github/workflows/publish-release-tag.yml` from `main` with `retarget_unpublished=true` and `expected_tag_object_sha=eaf703dbc74745afa36d0913a66c208884271836`. Then inspect the resulting tag and exact-source signed Release workflow; continue fixing only demonstrated failures.

## 2026-12-18 — 1.2.0 工作分支：16 条问题批量落地
- 环境：Windows 本机，PowerShell 7.6.4，full_access。本地 git 仓库 `C:\Users\Administrator\Downloads\doubao\AudioGo\audiogo-git`（`git clone` 走 gh-proxy），分支 `release/1.2.0`。
- 工具链自举：Rust 1.100.1 MSVC（MSI 版 rustc/cargo）、VS BuildTools（MSVC + 自带 cmake 3.31.6）、bun 1.4.5；crates 走 rsproxy 稀疏镜像。JDK / Android SDK 未装。
- 首次 `cargo check` 因 PATH 无 cmake 在 `audiopus_sys` build script panic，把 VS 自带 cmake 目录加入 PATH 后通过。
- 完成：改名、安装包 UTF-8、1.2.0 版本号、删三开关（保留叠加调音量）、增益 -5..+24、Android/PC 去自动更新、档位自适应重做、自动档定时重测+首页显示、媒体会话常驻+后端兜底、QS 磁贴、PC 音量轮询 100 ms、托盘自解释、安装包改名 AudioGo-Setup.exe。
- 验证：cargo check 通过；cargo test 479+78 全绿；前端 341 测试全绿 + tsc 无错。
- 未完成：#9 吞字叠字根因、#6 音质/延迟双约束、Android 打包与真机、发布。

## 2026-12-20 — v1.3.0 发布
- 版本号定 1.3.0，发布提交 `bf44688`，tag `v1.3.0`（annotated），分支 `release/1.3.0` 已推。
- GitHub Release id 489247540（Setup 4,743,248 B / portable 11,727,872 B / APK 19,618,448 B，均 uploaded 且 digest 匹配）。
- PC 已静默覆盖安装 1.3.0 并拉起（pid 22812）；adb 无设备，APK 未推手机。

## 2026-12-20 — 1.3.0 真机日志验收：Auto 两帧地板修复（测试包装机）
- 日志：`_tools\logs\audiogo_phone_130*.log`、`audiogo_pc_130.log`；覆盖 10:57–11:47 与 14:05–14:21 两段连接。
- 验收通过项：PC `expired_frames=0 / lagged_frames=0 / send_errors=0`（3,960 个 1s 窗口）；手机 SPSC ring full 警告 0（fix10 为 14,560）；`too_late=0 / queue_drops=0 / reordered=0 / expired_pcm=0`；全天 `pitch_conceals=5`（每次 1 帧），上午 50 分钟自动档为 0；自动响度补偿 113 条日志中位 19.3 dB（范围 12.1–22.6）。
- 发现问题：14:06:24 Auto 从 2 帧切到 1 帧 → `static=Some(10)` 固定 10ms；2.5 分钟内 21 次 starvation、conceal 峰值 22%、1 次 pitch_conceal；14:08:54 回到 20–400ms 自适应后恢复。
- 修复（commit `bba5040`）：`gemacast-mobile/src/core/auto-preset.ts` Auto 永不低于 2 帧（20ms），删除自动 1 帧/static 10ms 路径；手动极低延迟档保留；`auto-preset.test.ts` 更新。`bun test` 366 pass / 0 fail，`tsc --noEmit` exit 0。
- 测试包装机：`_tools\out\AudioGo-android-arm64.apk` 19,618,272 B SHA256 `376E702EEF75DD9DF061A9B740D7089B34FFBAFD209085A3CB65AC92FCEEC09B`，14:41:30 `adb install -r` 成功（1.3.0 / 1003000）；PC 未重装，Release v1.3.0 未动。

## 2026-12-20 18:07 — fix2 测试包真机日志（15:44–18:07，2h23m）
- 修复生效：6,040 条 Depth 全部 `min_depth=2`，无 `static_target`；`effective_target=2` 占 5,657（93.7%），其余为 4–40 帧突发自适应；自动补偿中位 19.4dB（范围 13.4–22.6）。
- 手机：`too_late=0 / queue_drops=0 / reordered=0 / expired_pcm=0 / SPSC=0`；31 次 starvation（15 个分钟点），16 帧 pitch_conceal（共 160ms），52 次静音 `Stream reset`（良性）。
- 音质毛刺集中在两段 Wi-Fi 突发：16:36–16:52（每秒 70–90ms 周期 gap，3 段）与 16:46:32 / 18:04:55 两次 630–676ms 批量到达（timeouts=5–6，rebuffer 608–672ms，conceal 峰值 8%）；PC 同期发包正常（除 15:44:29 一次 48ms 调度卡顿 expired_frames=1），属手机 Wi-Fi 侧。
- PC：14:40:28（装机前）与 15:44:29 各 1 次 48ms 卡顿（各 expired_frames=1 / recvAge 40ms），其余全程 0；无 send_errors/lagged；约 88% 窗口 q=0（age<1ms），其余多为 q=1（age≈10ms），卡顿后会自动回落。
- 15:44–15:56 有 8 对 `Restart session`（WS 重连/切前后台），15:45–15:56 共 13 次 starvation；16:00–16:35、17:21–18:04 等时段安静。未改代码、未发版。

## 2026-12-20 18:30–18:57 — 眼镜双击无法暂停：AVRCP 状态缓存 + onPlay no-op（已修，测试包装机）
- 复现：18:30:15/20 两次眼镜操作，logcat `AvrcpTargetService: key=68 pushed=true to null`、`PlayStatus: 0 musicActive: true`，系统向 `com.apir.gemacast/GemaCastSession/201` 发 `KEYCODE_MEDIA_PLAY(126)`；播放未停。根因是旧 `/200` 在 14:41 覆盖安装时被移除后 MIUI `MediaPlayerList` 无 active player → 眼镜按 STOPPED 发 PLAY；AudioGo 原 `onPlay()` 只发 `RESUME`，播放中为空操作。18:31 的暂停实为 systemui MediaController.pause。
- 修复 `GemaCastService.kt`：重写 `MediaSessionCompat.Callback.onMediaButtonEvent`，对 126/127/85/79 在 DOWN repeat=0 按 `isRunning && isPlayingState` toggle（STOP_STREAM / RESUME），消费 DOWN/UP，加 `AudioGoMediaKey` 日志；onPlay/onPause/onStop 加日志。未改 Rust/前端。
- 构建/安装：`_tools\out\AudioGo-android-arm64.apk` 19,618,272 B SHA256 `ED2CD82C…58BE6448`，18:56:29 `adb install -r`（1.3.0/1003000）；18:56:43 启动自动连回 PC，MIUI `setActivePlayer()` 已切回 `com.apir.gemacast`。
- 真机 adb 验证：播放中 `dispatch play` → `AudioGoMediaKey ... playing=true` → STOP_STREAM → `SYNC_PAUSED` → 会话 PAUSED；暂停中 `dispatch play` → RESUME → `SYNC_PLAYING` → 会话 PLAYING 且 AudioReceive 恢复；`dispatch pause` / `dispatch play-pause` 同样通过，无重复 onPlay。
- 待用户用眼镜物理双击复验；已提交推送 `62ae0e1`；Release v1.3.0 未动。

## 2026-12-20 20:00–20:22 — 音量解耦（PC 音量只管外放；手机/眼镜独立 + 自动补偿对齐 audio-share 22 dB）
- 19:16–19:27 声音变小原因：PC 输出从 linear 0.3025（50.4%）降到 0.1054（27.5%）并静音；1.3.0 PC 端 AutoMakeupGain 已顶住采集（10.4→22.6 dB，手机解码 avg_rms 仍 0.11–0.15），但手机端仍硬编码 `matchPcVolume=true` 再乘 `pc_level`（×0.35，约 -9 dB），故听感骤降。
- 修复：`persistence.ts` 默认与 `sanitizeSettings` 强制 `matchPcVolume=false`；新增 `gemacast_volume_calibration` v2 迁移首次加载把旧 `gainDb` 重置 0 dB（旧手动增益按乘 PC 音量校准，避免残留过响；滑杆之后仍可用）；`commands.rs` 的 `apply_playback_settings` 加日志。
- 测试：`bun test` 367 pass / 0 fail；`tsc --noEmit` 0。静默构建 APK 19,619,648 B SHA256 `33AED63B…C72219`；20:20 `adb install -r` 成功并自动连回 PC。
- 真机：日志 `[Cmd] apply_playback_settings: gain_db=0, linear=1.0000, match_pc_volume=false`；手机输出路由 `bt_a2dp`（小米 AI 眼镜）+ 手机 `bt_a2dp` 音量 30/150（3 格）；测试中 PC 音量被连续调到 33%→27.5%→23%（`VOLUME_CHANGED` 0.3025→0.13215→0.10544→0.08136，仍 muted），自动补偿 17.9–22.6 dB 跟随采集，手机 `avg_rms` 随内容波动无台阶下跌；PC 当前 23% 仍静音，自动补偿约 21 dB。
- 未改 PC/Rust 音量语义、未发 Release；待用户听感确认。

## 2026-12-20 20:38–20:52 — 恢复 PC↔手机音量联动（31.3% 锚点归一化，测试包装机）
- 用户否定解耦：“就是要能相互影响”；参考 audio-share 手机 3 格 + 22 dB + 电脑 30–35%；并说明 20:34 “没声音”是眼镜断联、手机在出声，不是代码故障。
- 实现：`VolumeMix::effective` 在 `match_pc=true` 时返回 `user_gain × min(pc_level/0.13215, 3.0)`（0.13215 = PC 滑块 31.3% / linear / -17.58 dB），锚点倍率 1.0 → 手机增益 0 dB + PC AutoMakeupGain 对齐 audio-share 22 dB 参考；PC 滑块上下调时手机/眼镜按比例跟随（上限 3×），手机音量键与增益滑杆继续叠加；PC mute 仍忽略，level=0 静音。`persistence.ts` 硬强制 `matchPcVolume=true`，校准版本升 v3（一次性重置旧 gainDb=0）。
- 测试：`bun test` 367 pass / 0 fail，`tsc --noEmit` 0；`cargo test -p gemacast-mobile --lib` 96 passed / 0 failed。
- 测试包：`_tools\out\AudioGo-android-arm64.apk` 19,619,740 B SHA256 `C889D702F9EE2267AE72EF055EE9D63E96534E18046F24360D8D06DB10B5B434`；20:50 `adb -s b53cde2a install -r` 成功并自动连回 PC，手机日志 `apply_playback_settings: gain_db=0, linear=1.0000, match_pc_volume=true`。20:50:06 PC 握手推送 `level=0.10543755 muted=true`（用户把 PC 调到约 27.5%），手机端倍率≈0.798。
- 未发 Release；待用户听感确认。`_build` 待清。


## 2026-12-20 21:00–22:40 — Auto 精准化：1 帧靶向 + 去掉 TS 粗档升级 + 实际目标回传（测试包装机）

- 旧 Auto 诊断（_tools\logs\audiogo_phone_auto_check.log）：1,612 条 Depth 有 1,500 条 aw_target=3、112 条 raw4，但 ffective_target=2 被 quantum=2/hysteresis=3 死区永久挡住；20ms 档周期 starvation。第一次仅改 Rust 装机后（14:12–14:17）：eff3/raw3 稳定 164 条、eff4/raw4 16 条、0 starvation；但 81ms 停顿触发外层 TS selector 把 min_depth 20→70ms 保持约 50s，再回 20ms，暴露外层粗档+冷却才是“不够精准”的另一半。
- 最终改动：JitterConfig.precise_target（Auto=true）→ Rust quantum=1 帧、hysteresis=0、probe 不低过当前量化证据；PlaybackTelemetry.target_ms 通过 target_metric 回传实际 effective target；TS uto-preset.ts 只按频段选 20/30ms 弹性底+cap400ms 的稳定配置，jitter/loss 波动不再改配置；首页 utoResolution 标签由 telemetry 	argetMs 实时更新。固定手动档 precise=false 保持原样。
- 测试：core 504 pass/0 fail（新增 precise_auto_target 两测）；mobile lib 96 pass/0 fail；bun 352 pass/0 fail；tsc exit0。
- 测试包：19,622,540 B SHA256 55C1B43846E8E8E4F114A99904AFAA9195E38A4B93F43D665CE8C17DD6F22839；14:34:57 已 db install -r 并自动连回 PC；日志确认 min20/cap400、1s 内 eff2→eff3、0 starvation/0 conceal/无额外配置变更；验证时 PC 输出为静音（fmt=sil，5s 后 SourceIdle suspend 属正常）。
- 未改 PC、未发 Release；v1.3.0 Release 未动。

## 2026-12-21 09:58–11:35 — PC 重启后通知栏点播放没声音：启动项修复 + 后台 Presence 重绑 + 无会话重建（测试包 1.3.0-fix1）

- 现场：PC 开机后 AudioGo 没运行（HKCU Run 无 `Audio-Go`），且 IP 由 `192.168.0.29` 变为 `.31`；手机锁屏/后台时旧会话仍连 `.29`，JS 处理 linkLost 后 `kill_playback` 清空 active_route，PC 重启后 linkRecovered 触发但 WebView 冻结没自动 connect，通知栏 play 报 `No active session`。
- 修复：NSIS 无条件写 Run 键（仅源码，本机 Run 键已写回）；Rust `AudioService` 增加持久 `last_route`，`on_peer_presence` 无会话时也更新其 IP；活跃会话 IP 变化/静默 ≥12s 回归后台重绑；`start_audio_playback` 无 live session 用 `last_route` 重建并返回 IP；TS `playback-controller` 按返回 IP 重新挂载 `lastConnectedStreamer`；`kill_playback` 保留 last_route，显式断开清空。
- 测试：cargo mobile lib 102 pass/0 fail；bun 354 pass/0 fail；tsc exit 0。APK 19,682,940 B SHA256 `F8569E1A…A15C2E0`，`install -r` 成功。
- 真机闭环：app 在 launcher 后台、媒体 PAUSED、session 已被 kill；重启 PC 后 `Link recovered` 6 秒内无自动 connect；`cmd media_session dispatch play` → `Resume without active session — rebuilding ... at 192.168.0.31` → `First audio packet` → `PLAYING`，PC `AudioSend` 200 包/秒正常。
- 提交 `6f4f561`（release/1.3.0），未发新 Release；换 IP 路径由单测覆盖，待下次 PC 真重启验证自启。

## 2026-12-21 12:20–12:40 — 离开 WiFi 自动休眠 + 回归 WiFi 自动续播；播放/暂停耗电实测（测试包 1.3.0-fix2）

- 耗电实测（`dumpsys battery unplug` 约 3min，screen off）：播放中 App UID `u0a363` 2.11mAh/3m02s ≈41.6mAh/h（0.76%/h）；暂停仍收包 0.696mAh/3m17s ≈12.7mAh/h（0.23%/h）。App 差约 +29mAh/h（0.5–0.6%/h），含蓝牙/眼镜总差约 0.7–0.9%/h；4h 约 3–4%，8h 约 6–8%。离开 WiFi 本来收不到流，持续播放只是空耗。
- 实现：Rust `AudioService` 新增播放意图 `play_intent` 与 `auto_resume_pending`；`kill_playback` 在有播放意图且有 `last_route` 时保持服务 Paused/dormant（不释放 MediaSession/通知，释放 wake/WiFi/multicast locks）；同 PC Presence 回来时后台 `schedule_auto_resume()` 用 `last_route` 重建会话并 emit `auto-resumed`（退避 2→60s，`connect_to_streamer` 幂等防竞态）；`stop_audio_playback`/`notify_streaming_stopped`/`disconnect_from_streamer`/新 `user_disconnect` 清意图，显式暂停/断开不自动恢复。TS `network-controller` 在无 WiFi 时走 `linkLost` 保留 last route；`linkLost` 不再 `notifyStreamingStopped`；`connection-controller.adoptAutoResumed()` 消费事件恢复 Playing；`app-events-controller` 监听 `auto-resumed`。
- 测试：cargo mobile lib 104 pass/0 fail；bun 354 pass/0 fail；tsc exit 0。APK `1.3.0-fix2` 19,722,444 B SHA256 `5740556B6B251F0F3A338A1030594AA43639C7A5A829C42B283519479F199E8E`，已 `install -r`。
- 真机闭环（锁屏 Dozing）：12:33:49 `svc wifi disable` → `Kill playback (resume_on_return=true)` → `SYNC_PAUSED` + `enterDormant`，`dumpsys media_session PAUSED`；12:34:02 `svc wifi enable` → 12:34:02.297 `Auto-resume: rebuilding...` → .498 `Auto-resumed playback from remembered route` → .570 `First audio packet` → `dumpsys media_session PLAYING`。另一次启动 App 时 kill 后 270ms 内自动恢复。
- 提交 `ade92d8`（release/1.3.0，已 push）；`_build` 已清理；未发新 GitHub Release。

## 2026-12-21 13:00–13:03 — source-idle 时 MediaSession 镜像 PAUSED，修复眼镜双击失效/无声（测试包 1.3.0-fix3）

- 现场：12:35–12:49 PC 大量 `AudioSend bytes=1800` 纯静音包；手机 5s 后 `SourceIdleDetector` 挂起 AudioTrack（A2DP STOPPED），但 MediaSession 仍 PLAYING；12:41:38 后未再收到 AVRCP media key，判断眼镜双击被当成语音助手/唤醒。12:38 PAUSED 状态下眼镜 media key 曾正常送达，证明链路可达。
- 实现：`PlaybackControl` 增加 `source_idle` 原子状态；Android `PlaybackState::SourceIdle` → action `SYNC_SOURCE_IDLE`；`service.rs` 每 200ms `run_source_idle_sync_loop` 镜像 `SYNC_SOURCE_IDLE`/`SYNC_PLAYING`；`GemaCastService.kt` 收到 `SYNC_SOURCE_IDLE` 只 `updatePlaybackState(false)`（MediaSession+通知 PAUSED），不释放 wake/WiFi/multicast locks、不 dormant、不结束 session，通知显示“电脑端无声音，出声后自动继续”；`PAUSED`/`PLAYING`/`enterDormant`/`stopStreaming` 重置 sourceIdle。
- 测试：cargo mobile lib 104 pass/0 fail；core 504 pass/2 ignored。APK `1.3.0-fix3` 19,743,404 B SHA256 `C958DD48F0AE6DC46B46D32429282D845D628E0A7F8E98BFF2C745284276B3CB`，`adb install -r` 成功。
- 真机：静音下 13:01:14 `SYNC_SOURCE_IDLE` → `dumpsys media_session PAUSED(2)`，服务 `isForeground=true`/`active=true` 且仍是 Media button session；13:02:52 `cmd media_session dispatch play` 在 PAUSED 下 `AudioGoMediaKey playing=false toggle -> RESUME`（不再发 STOP/不被语音助手截获），仍因 PC 静音保持 PAUSED；有声包回归日志见 `SYNC_PLAYING`。未改 TS、未发 Release、`_build` 待清。提交 `a4643ca`（fix）+ `852b984`（memory），已 push `release/1.3.0`。

## 2026-12-21 16:xx — 5s source-idle 频率/耗电分析 → 30s（1.3.0-fix4）

- 原因日志：40/78 次 source-idle wake 需 0.6–1.2s 到 `Prebuffer complete`（`occupied` 57–114，随后 `Rebuffer clamp` 丢弃初始音频），因 A2DP STOPPED 后 `requestStart` 拉起耗时；其余 38 次 0.02–0.3s（`occupied` 2–19）。用户听到的“开头 1 秒没有”对应慢恢复。
- 频率：10:56–15:22 4.45h PC 日志，真实音频 5935s（44%）、静音 7585s；≥5s 停顿 67 次，39 次（58%）为 5–30s（5–10s 21、10–20s 7、20–30s 11），28 次 >30s（含 53.7/27.3/17.3/7.9min 长离座）。5s idle 158.1min；30s idle 141.0min，少 17.1min 与 39 次拉起。
- 耗电：按此前实测 41.6 vs 12.7 mAh/h（差 28.9 mAh/h≈0.53%/h，含系统蓝牙 0.7–0.9%/h），5s 省 1.3–2.4%/日，30s 省 1.2–2.1%/日，两者差仅 0.14–0.26%/日（8–14mAh）。保留挂起因 HyperOS 约 60s 静音 AudioTrack 风险。
- 改动：`listener.rs` `SOURCE_IDLE_SUSPEND_AFTER` 5s→30s，`commit 1d98eb0`。core 504/2 ignored、mobile 104 pass；APK `1.3.0-fix4` 19,743,404 B SHA256 `DE3E09D98E34BDBF15C091A9E7E670692EC31DFD72DD8770DC1C38B6AFF2C2DB` 已 `adb install -r`。真机 16:53:45.060 `SYNC_PLAYING` → 16:54:15.157 `idle=true`（静音 30.10s 才挂起）→ 16:54:15.248 `SYNC_SOURCE_IDLE`。

## 2026-12-21 17:xx — 彻底关闭静音自动挂起（1.3.0-fix5）+ 音量核对

- 用户要求：只有自己暂停才停，不要为一点电自动停；并问“完全没有此功能”多耗多少电。按此前实测播放 41.6 vs 暂停/收包 12.7 mAh/h：静音期多耗约 28.9 mAh/h≈0.55%/h（App），含系统蓝牙约 0.7–0.9%/h；今天静音约 2.6h → 多耗 1.8–2.4%/天（≈100–130mAh）；4h≈3–4%、8h≈6–8%。无挂起实测未单独做（PC 正在播放）。
- 改动 `listener.rs`：`SOURCE_IDLE_SUSPEND_AFTER: Option<Duration>=None`（不再 30s），Android 永不自动 source-idle；静音时 MediaSession 保持 PLAYING、双击走显式暂停。commit `fa5d0d8`；core 504/2 ignored、mobile 104 pass；APK `1.3.0-fix5` 19,743,404 B SHA256 `2545330831105EC6E0A7118F2F1CCCFD42279A1549C22ECDF0BC95767ED6B15B` 已装并启动（17:08:30 `apply_playback_settings: gain_db=0, match_pc_volume=true`，MediaSession PLAYING）。HyperOS >60s 静音 AudioTrack 风险留待真机长静音后回归。
- 音量现状：APP gain_db=0（校准后 0dB 等价旧 +22dB，PC AutoMakeupGain 已承担）；match_pc_volume=true；PC scalar 23.7%/linear 0.08136 → 手机乘 0.616≈-4.2dB（PC 锚点 33%=0.13215）；PC muted 不压手机。AutoMakeupGain 今日 164 条：13.5–24.1dB、中位 20.5、近值 19.4–21.4，与 +22dB 参考一致，暂不调。

## 2026-12-21 18:30–19:14 — 静音 60s 被 HyperOS 静音 AudioTrack 导致“又没声” → 静音抖动保活（1.3.0-fix6）

- 现场：18:30:40 PC 停止播音（`AudioSend bytes=1800`）后，手机 `AudioTrackImpl` 从 `[fine]` 变 `[zero]`；18:31:40.443 连续 60s 全零触发 `isLongTimeZeroData out of time 60S 1mS` + `noteMuteAudioInNeed(0)`，最后 `[JitterMgr] Depth` 18:31:39.813，18:31:50.994 起 `SPSC ring buffer full` 永久刷屏；MediaSession 仍 PLAYING、A2DP 眼镜连接但已无声。确认是 HyperOS 对连续 60s 零样本 AudioTrack 的系统级静音（关闭 source-idle 后暴露），不是网络/眼镜断联。
- 修复 `stream.rs`：`add_silence_dither()` 在 Oboe 渲染回调（及 Android cpal 回退）`fill_output` 后检测整块输出峰值 `<1e-6` 时填入峰值 `3e-4`（≈-70.5 dBFS）的确定性 xorshift 均匀抖动；有真实音频时原样不动，使 AudioTrack 静音期仍保持非零且不暂停/不 flush。新增 2 条单测。
- 测试/真机：core full 506 pass/2 ignored，mobile 104 pass；APK `1.3.0-fix6` 19,743,188 B SHA256 `C43EF9CEF5501521BBFDA1C67200A3374F1991A163B0672FD224810EBA39B6AE` 已装并启动。19:11:29 起 PC 持续静音 >2 分钟，AudioTrackImpl 全程 `[fine]`（z:0），`[zero]`/`isLongTimeZeroData out of time`/SPSC full 均 0 条；19:13:30 PC 1s 测试音回归 `AudioReceive bytes=11621→24018`，无 starvation，随后继续静音仍 `[fine]`。本轮 A2DP 眼镜 18:38:55 已断开，验证走手机扬声器路由。
