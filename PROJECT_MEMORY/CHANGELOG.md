# Project memory changelog

## 2026-12-19（第十轮）— v1.2.0 真正发布：本地构建三资产 + REST 上传，tag 触发已隔离

- **发布链路**（本地机器，非 CI）：
  1. PC：`cargo build -p gemacast-pc --release`（`_tools\build-pc-release.bat` 用 cmd 跑会报
     `'pc' is not recognized`，疑似 .bat 编码问题；改 PowerShell 设 PATH 直接跑 cargo）。
  2. Android `.so`：必须在**纯 ASCII 路径**编译（NDK lld 不接受 `豆包本地文件` 的 GBK 字节，
     8.3 短路径和 junction 都会被解析回中文真实路径）。做法是 `robocopy` 仓库到
     `C:\Users\Administrator\Downloads\ag`（排除 target），在那边
     `cargo build -p gemacast-mobile --lib --release --target aarch64-linux-android`。
     还需要把 VS BuildTools 的 `CMake\bin` 与 `CMake\Ninja` 加进 PATH，否则 `audiopus_sys` 报
     `is 'cmake' not installed?`。
  3. 前端 bundle：`bun run build` → 四个文件拷进 `gen/android/app/src/main/assets/`。
     **v1.2.0 早前的 APK 里根本没有前端**（`assets/` 为空，APK 只有 .so），根因就是这一步从没被脚本化。
  4. APK：把 release `.so` 放进 `jniLibs\arm64-v8a\`，在 ASCII 副本里跑
     `gradle assembleArm64Debug -x rustBuildArm64Debug --no-daemon`（跳过 rust 任务，避免它用 debug
     profile 覆盖 release `.so`）。
  5. NSIS：`makensis /NOCD /INPUTCHARSET UTF8 wix\nsis\AudioGo.nsi`，cwd 必须是仓库根。
- **产物**：`AudioGo-1.2.0-Setup.exe` 5.08 MB / `Audio-Go-1.2.0-portable.exe` 12.61 MB /
  `AudioGo-1.2.0-android-arm64.apk` 21.40 MB（versionName 1.2.0、versionCode 1002000、
  label `AudioGo`、native-code arm64-v8a、含 assets 四个文件）。
- **Release**：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.2.0`，id `488785538`，
  三个资产 state=uploaded；GitHub 自己算的 `digest` 与本地 SHA256 一致（可作为下载完整性证据）。
- **tag 触发的第二套发布已隔离**：push `v1.2.0` 同时唤醒了 cargo-dist `release.yml`，它看到 Release
  还不存在（race）就另起一条流水线，`host` 阶段会把**已公开的 Release 翻回 Draft** 并重传不同资产。
  本次手动 cancel（run `50445341559`），Release 未被改动（复查 draft=false、3 资产）。随后把
  `release.yml` 的 `push.tags` 触发删除，只留 `workflow_dispatch`（`388cbac`）。
- **`main` 没有快进**：分支保护要求 PR + 2 个必需检查，直推被拒（`Changes must be made through a
  pull request`）。第九轮里"main 快进"的写法是错的，已改。`main` 仍停在 `1961c24`（v1.1.0）。

## 2026-12-19（第九轮）— 自动档改成算连续深度；查漏补缺；发 1.2.0

- `ccb549f`：`auto` 不再"选档位"，改为按实测算连续 ms（`requiredDepthMs`），再换算成帧
  （`framesForMs` = ceil/10）；界面显示真实生效值「20ms/2帧」，reason 写「需要 ≥16ms → 20ms（2 帧）」。
  1 帧走 `staticTargetMs: 10`（`TargetController::reset_for_config` 的 `.max(2)` 让自适应路径坐不到 1 帧）。
  2 帧以上保持自适应 sentinel（`peakDecayHalflifeMs: 0`、无 `staticTargetMs`），`comfortCap = max(400, ms*8)`。
- `e1773bb`：一帧以内的加深不单独触发重配（每改一次 config 会 `is_prebuffering = true` 并可能冲刷到
  1.5×target，换 10 ms 地板不划算）；≥2 帧立即加深，差 1 帧需连续 2 次（15 s 采样）。
- 全仓复核补：`OPUS_FRAME_SIZE = 480`（10 ms）是深度量化粒度，13/17 ms 经 `ms_to_frames_ceil` 都会落到
  2 帧；要让它们真实存在只能把帧长改 5 ms，方案写在 `PLAN_1.3.md`，不进 1.2.0。
- 基线：core 485（2 ignored）/ mobile 94 / pc 82 / 前端 363 / typecheck 0 / clippy 0 warning（`--all-targets` 三 crate）。
- 发布：tag `v1.2.0`，Release 上传 Setup / portable / apk 三个资产（实际执行见第十轮；`main` 受分支
  保护没有快进，停在 v1.1.0 的 `1961c24`）。

## 2026-12-19（第八轮）— 延迟回归定案：恢复 10 ms 档 + 自动档可降到 10 ms + 保活改 dither

- 根因：v1.1.0 的 `wired` 是固定 10 ms，1.2.0 在 `9bea44a` 改成固定 20 ms，净多 10 ms；
  采集/发送/pacer/码率默认值均与 v1.1.0 同构，`auto` 在 v1.1.0 下限是 25 ms（更高）。
- `8f579a8`：新增 `ultra`「极低延迟」= 固定 10 ms（`minDepth/cap/staticTarget 10`），排在
  `wired` 之前；`session_keepalive.rs` 的 f32/i16 输出由纯数字零改为 ±1 LSB 伪随机 dither
  （−144 dBFS / ±1 LSB），其余格式不变，新增 2 条测试。
- `af88610`：`auto` 的候选链加 `ultra`，新增 `ultraEligible()`（5GHz + 实测抖动 1–2 ms +
  丢包 <0.5%）与专属 60 s 冷却，需连续 3 次达标；任一次不达标立即回 `wired`，抖动回升立即升档。
  前端 353 → 356 passed。
- 迁移坑：路径搬迁后 `cargo test -p gemacast-mobile` 必失败（`target\debug\build\tauri*` 里
  烧着旧 clone 绝对路径），删掉该目录与对应 `.fingerprint\tauri-*` 后恢复。
- 基线：core 485（2 ignored）/ mobile 94 / pc 82 / 前端 356 / typecheck 0 / clippy 0 warning。
- 未发布：等用户说"可以了"再打 1.2.0。

## 2026-12-18 — 1.2.0 工作分支（未发布）

- 分支 `release/1.2.0`。本地 git 仓库 `C:\Users\Administrator\Downloads\豆包本地文件\AudioGo\audiogo-git`，提交序列：
  `34f15fd`(改名/NSIS UTF-8/1.2.0) → `e07505e`(去静音联动、保留叠加调音量) → `9e28969`(删三个开关) →
  `bf3ecb7`(Android 去自动更新) → `4d33df9`(档位自适应重做) → `778ce0f`(增益 -5..+24) →
  `1367e66`(增益测试) → `b0b87df`(自动档定时重测+首页显示) → `46c9a5c`(媒体会话常驻/磁贴/后端兜底/PC 音量轮询/PC 去更新/托盘) →
  `e1cff20`(安装包改名 AudioGo-Setup.exe、清最后一批 Audio-Go 字符串)。
- 2026-12-18 本地验证：`cargo check -p gemacast-pc --all-targets` 通过（唯一 warning 是 core 里 `fetch_update` deprecated）；
  `cargo test -p gemacast-core -p gemacast-pc` = 479 passed / 78 passed / 0 failed；前端 `bun test` = 341 pass / 0 fail，`tsc --noEmit` 零错误。
- 工具链自举：git 2.56.1、Rust 1.100.1 MSVC（MSI 安装版）、cargo（rsproxy 稀疏镜像）、VS BuildTools MSVC + 其自带 cmake 3.31.6、bun 1.4.5。
  JDK / Android SDK / NDK 仍未安装，Kotlin 侧只做了静态审查。
- 新增/改写源码：`core/auto-tier.ts`(+test)、`services/audio/service.rs::refresh_network_link_pair`、
  `services/audio/commands.rs::refresh_network_link_pair`、`services/ipc/server.rs`（整文件重写，含 `CommandRoute` + 4 个路由测试）、
  `AudioGoTileService.kt`、`GemaCastService.kt`（dormant 会话 / 30 分钟保活 / ongoing 通知）、
  `tasks/volume_watcher.rs`（轮询 250ms→100ms）、`tasks/updater.rs`（只剩残留文件清理）、`tray.rs`（版本说明行 + 手机子菜单）。
- 未做/待办：吞字叠字根因（#9）、音质/延迟双约束（#6）、Android 真机与打包验证、1.2.0 Release 发布（用户拍板后才发）。

## 2026-12-04 — Initial persistent project-memory system

- Commit: `227d64e51f48b6f1ca7b8e5d3567bdf5b3c61114` on `work/audio-go-integration` (PR #2 head).
- Added `PROJECT_MEMORY/` entry point, current status, requirements, task tracker, decisions, blockers, test evidence, and session log.
- Captured the known 26-item roadmap and deferred microphone work to the final phase.
- Recorded verified GitHub branch/PR snapshot and separated implementation from CI/build/device acceptance.
- Documentation-only change; no application source change, PR merge, or new feature completion is claimed.

## Previous verified project changes (snapshot only)
- Integration branch `ac8cc84d1fbd4d3d6e58ac27ee2beea4b8256919` contains the project work described in PR #2 snapshot.
- PR #2 description was updated on 2026-12-04 to reflect current priorities and outstanding physical-device acceptance.
- No application code commit was made in the session immediately before this memory-system setup.

## 2026-12-04 — Adaptive playback quality port

- Commit: `2a9bb5187084121677cda45bf03ae9bb5b45e50b` on `work/audio-go-integration`.
- Ported the shared three-tier adaptive Opus policy and Windows process CPU sampler from `work/audio-go-adaptive` into the integration branch.
- Wired pressure-driven bitrate/complexity changes into both Wi-Fi UDP and USB/ADB TCP encoder paths; added MIT attribution and updated roadmap/competitor audit.
- Deliberately excluded microphone-only commits and unrelated platform/style changes.
- CI run `47307422939` and Test Builds run `47307412742` were in progress at handoff; no pass or device acceptance is claimed.

## 2026-12-04 — Windows/Android scope cleanup

- Commit: `a524aea015784d9b4b36b26ed83918589e098eff` on `work/audio-go-integration`.
- Removed unused macOS/Linux Wi-Fi channel-probe implementations and parser tests from `gemacast-core/src/network/link.rs`; retained Windows `netsh` detection and Android's `WifiUnknown` behavior.
- Updated roadmap accuracy: adaptive Opus encoder-load control is implemented, but measured-jitter-driven Android buffer adaptation remains open.
- The repository already had Windows-only cargo-dist release targets and Windows/Android CI/build jobs; this removes remaining app-authored macOS/Linux network detection code found in the audit.
- Test Builds run `47309048714` was in progress at handoff.

## 2026-12-04 — Platform cleanup formatting and validation

- Formatting correction committed as `4e467733a950d2ea898caf148996f81735681fb4` after the first Windows rustfmt check identified only a formatting mismatch in the new `cfg` expression and trailing blank line.
- Latest CI Validation run `47309776745` passed all jobs, including Windows Clippy/Cargo tests/volume-reader tests and Android Clippy/JVM tests.
- Latest Test Builds run `47309769080` passed both Windows x64 and Android arm64 artifacts.

## 2026-12-04 — Android active-network identity for reconnect

- Commit `dadb12b8638ba58db348240e0c8c6eaa62a9b918`: Android `getTransportType()` now appends `Network.getNetworkHandle()`; the Rust network identifier includes it so a new active network is detected even when the IP and interface/MAC are reused.
- Commit `5d33960c1b406a07575162ed670ea48ed7c6b220`: added Rust and frontend regression coverage for active-network changes with a reused local IP; fixed rustfmt output identified by CI.
- CI Validation run `47311470794`: all required jobs passed (frontend, dependency audit, Android Clippy/JVM tests, Windows Clippy/Cargo tests/volume-reader tests); aggregate post-job cleanup was still running at handoff.
- Test Builds run `47311461366`: Windows x64 and Android arm64 builds passed; artifact IDs `15827604682` and `15827639924`.
- Physical Android network-switch acceptance remains outstanding.

## 2026-12-04 — Corrected adaptive jitter-control status

- Code review confirmed the integration branch already contains a complete adaptive jitter-buffer path: `JitterStats::observe` ingests packet arrivals and computes jitter/relative-delay/burst/gap statistics; `TargetController` derives and smooths buffer depth using hysteresis, ramping, and downward probing.
- The adaptive encoder watchdog added in `2a9bb518...` complements that existing buffer controller by adapting Opus bitrate/complexity under CPU/queue/drop pressure.
- Corrected roadmap/task status: #19 is implemented in source and CI/build validated; real congested-LAN and physical-device acceptance remain outstanding.

## 2026-12-04 — Packet-loss path audit

- Audited `ReceiveDiagnostics`, `JitterBuffer`, `JitterBufferManager`, and `FrameDecoder`.
- Confirmed source implementation for sequence-gap/loss diagnostics, duplicate and reorder detection, stale rejection, link-specific reorder tolerance, Opus PLC, and audible concealment; unit tests cover the principal paths.
- Updated task #23 to implemented in source; real congested-Wi-Fi and physical-device acceptance remain open.

## 2026-12-04 — Route-change and background-playback audit

- Confirmed Windows CPAL loopback polls the default output endpoint and restarts capture on endpoint changes/removal; Android playback routes CPAL `DeviceNotAvailable` through the link-loss recovery path. No proactive Android Bluetooth route callback was found.
- Confirmed `GemaCastService` owns playback independently of the Activity task, holds wake/Wi-Fi locks and a media session, and deliberately keeps playback running after recents swipe. `START_NOT_STICKY` does not guarantee automatic recovery after process death.
- Updated #24/#26 as implementation-present but physical-device acceptance pending.

## 2026-12-04 — Volume synchronization and silent keepalive audit

- Audited Windows endpoint dB + Audio-Go process-session gain capture, 250ms volume watcher/resync, Android `VolumeMix` application, mute/zero-volume distinction, and Match Volume With PC capability gating.
- Confirmed keepalive emits digital silence only (F32/I16 zeros; U16 midpoint), not the legacy 20Hz pilot tone. Updated stale roadmap text that incorrectly described a tone.
- Updated #1–#5 implementation status; Windows/Android physical acceptance remains outstanding, especially CPAL fallback gain behavior and actual Mixer session persistence.

## 2026-12-04 — Latency UI and diagnostic audit

- Confirmed the primary path estimate combines phone-buffer residence + RTT/2 + granted Android output queue and maintains a rolling 60-sample sparkline.
- Confirmed the expandable breakdown separates phone buffer, estimated one-way network, RTT, jitter, and Android output queue, and explicitly disclaims calibrated ear-to-ear latency.
- PC capture/encode, decoder, DAC, and Bluetooth latency are not measured. Marked #6/#7 implemented in source with field calibration/measurement gaps documented.

## 2026-12-04 — Disconnect recovery audit

- Confirmed Android `AudioService` probes the last streamer every 2 seconds with a 2-second timeout for up to 60 seconds, emits recovered/give-up events, and the frontend reconnects the retained target.
- Tests cover device ID propagation, successful recovery, budget expiry, and cancellation. Marked #20 implemented in source; physical transient-loss acceptance remains pending.

## 2026-12-04 — Confirmed WASAPI loopback volume semantics

- Microsoft documents the default WASAPI loopback tap as pre-volume/pre-mute; post-volume loopback requires an explicit opt-in path and is not requested by this project. This supports applying the endpoint master gain once to captured PCM rather than assuming CPAL fallback has already applied it.
- Reclassified task #1 as implemented in source with physical Windows acceptance pending; retain a driver-specific verification on the target PC.

## 2026-12-04 — Wireless-only connection policy

- User explicitly rejected daily cable insertion, USB/ADB, recurring pairing/authorization, and all wired phone-to-PC connection modes.
- Wi-Fi/LAN wireless (including hotspot) is the only approved transport. Additional wireless transport requires one-time setup, automatic persistent reconnection, and explicit approval.
- Started a full end-to-end removal gate for USB/ADB, USB tether/RNDIS and wired Ethernet paths, including UI, settings, backend, helper binaries, assets, docs and tests.


## 2026-12-05 — Wireless-only source cleanup and validation

- Removed mobile/frontend/Tauri connection-mode selection and persisted mode state. Network state now exposes Wi-Fi/LAN availability as a boolean.
- Kept the shared connect wire field fixed to `Wifi` for compatibility with existing Windows desktop builds; no alternate connection can be selected.
- Removed the stale network module export and unused connection-mode parameter from PC network-link detection.
- Removed the phone UI's ADB-specific localhost icon/label and its associated component tests.
- Recognized Android Wi-Fi tether P2P interfaces only when they own the local gateway address; added coverage to avoid classifying ordinary P2P clients as hotspots.
- Removed orphaned ScreenCaptureKit capture helper/tests and SCK-only counters; pruned 17 unreachable PipeWire/ScreenCaptureKit dependency packages from Cargo.lock and removed their direct third-party notice rows.
- Updated root README and generated Windows package instructions to describe Wi-Fi/LAN without obsolete transport references.
- Validation on application SHA `04d00b4504fd732995b87979d82e388c24225494`: CI run `47379316452` passed Frontend Checks, Rust Dependency Audit, Android backend and Windows backend; Test Builds run `47379301269` passed Windows x64 and Android arm64.
- Artifacts: Windows `Audio-Go-Windows-x64-test` ID `15863787758` (5,464,196 bytes); Android `Audio-Go-Android-arm64-debug-test` ID `15863996577` (72,034,566 bytes).
- No physical-device acceptance was performed. Microphone work was not started.

Historical note: earlier entries describing alternate wired/TCP encoder paths refer to superseded code; those paths are not part of the current supported application.


## 2026-12-05 — Android output-device inventory change recovery (#24)

- Added a Kotlin AudioDeviceCallback in GemaCastService for output sink additions/removals, with a 350 ms debounce and a sorted device snapshot tracker.
- During active playback, the service sends the internal OUTPUT_ROUTE_CHANGED command; the frontend silently restarts the playback session using the existing exclusive-mode setting. While paused, it defers the rebuild until playback resumes. Stop/destroy paths clear pending work and unregister the callback.
- Added four JVM unit tests for initial snapshot, ordering stability, add/remove and device identity changes.
- No microphone code, user-visible playback state, mute indicator, tray prompt, toast or app-authored notification was added.
- Code commit: c111242e86885597d9f32491323f0c7f11a5d90f; formatting-only follow-up: 3ff1e250feae25050f1931b184e953c287223a4b.
- Final CI on SHA 3ff1e250feae25050f1931b184e953c287223a4b: run 47471358204 success. Final Test Builds on the same SHA: run 47471352440 success.
- Artifacts: Windows 15912068352, Android 15912056602, Opus benchmark 15912485515.
- Scope limitation: Android API-26–36 device inventory callbacks do not guarantee detection of a routed-device switch when the available output set remains unchanged. API-37 AAudio routing callback requires a future SDK/NDK + Oboe/Rust bridge update. Physical route acceptance remains open.

## 2026-12-05 — Audio-Go product scope, website and branding cleanup

- Rewrote the root README and clarified the architecture, contribution guide, development instructions and Cargo workspace metadata for Windows + Android and Wi-Fi/LAN-only phone-to-PC audio.
- Explicitly documented excluded product scope: macOS/Linux/iOS delivery, USB/ADB/USB tether/RNDIS/wired Ethernet paths, and microphone-to-Windows features in the current phase. Microphone support remains a later iteration after playback acceptance.
- Refreshed the website features, connection flow, downloads, FAQ, footer, page metadata and favicon. The page now links to this repository's CI test-build workflow and states that no public stable release is published from this repo.
- Replaced website SVG brand marks with a GO/play/wireless mark; updated Android adaptive launcher artwork and Windows MSI/Tauri ICO artwork. Display name is Audio-Go while the Android application ID, legacy Windows install folder and internal crate names remain unchanged for upgrade compatibility.
- Removed the unused website DemoShot component, retired ADB runtime staging and MSI test/verification steps, and removed unused iOS/Windows Store icon resources. Historic CHANGELOG and PROJECT_MEMORY session logs remain for provenance and recovery.
- Added a Vue/Vite website build job to CI and changed same-ref CI concurrency to avoid cancelling an already-running validation. The newly-added website build check still needs a confirmed successful run before it is recorded as passed.
- GitHub repository About metadata and branch protection could not be edited through the available repository file actions; the exact manual settings are noted in the session handoff.


## 2026-12-05 — GO icon binary repair and local Android route recovery

- Verified the user's saved `Protect main` ruleset is Active and correctly protects only `refs/heads/main`; no configuration changes were needed.
- Replaced the malformed ICO upload by rebuilding a PNG-compressed multi-size ICO from the branch's transparent PNG frames. Applied the same valid blob to Tauri, website favicon and WiX installer icons. Updated Android launcher assets.
- Windows x64 and Android arm64 Test Builds passed on `3304b6b696530ba3cdd92535f7a9a2c6750e5b51` (run `47484055887`). This confirms package generation accepts the current formats, not that the user has inspected icon appearance on real devices.
- Android Oboe `DeviceNotAvailable` now triggers a local session rebuild through `OUTPUT_ROUTE_CHANGED` instead of emitting network link-loss. Added a coordinator that merges concurrent route events and applies a 750 ms cooldown.
- Corrected Prettier formatting in `69d3dc1`; frontend checks, Android backend, dependency audit and website checks passed on that SHA, Windows backend was still running at checkpoint. Windows and Android package builds passed on `69d3dc1` (Test Builds `47492169240`).
- Found and fixed a further route-restart lifecycle issue in `80eb760`: the session manager's `start_session()` aborts the previous WebSocket, so the AudioService now recreates the control WebSocket after audio restart. Added a Rust test requiring the new WS task to be started.
- `80eb760` CI run `47492456531` and Test Builds run `47492452352` were pending/in progress at checkpoint. No validation is claimed until results are inspected.
- #24 remains partial: API-26–36 active-route same-device-set switching, event delivery without the WebView listener, API-37 native route callback, and physical speaker/wired/Bluetooth tests remain open.


## 2026-12-05 — validation checkpoint 26c8323

- CI Validation `47505051800` and Test Builds `47505045658` both passed on exact application SHA `26c83239108c5ef8e407b29551ab7d8d32453b35`.
- Windows/Android backend checks, frontend and website suites, dependency audit, Windows x64 and Android arm64 packages all passed.
- Validated the three #25 WASAPI/resampler hardening fixes and #22 discovery mDNS lifecycle ownership.
- Reconciled #20's 2 s / 2 s / 60 s link-loss recovery with the separate 5 s HTTPS fallback used when WebSocket control heartbeats stop.
- Physical Windows/Android playback and device-transition acceptance remains outstanding.

## 2026-12-05 — jitter audit and adaptive PR scope

- First static pass of #19 adaptive jitter and #23 packet-loss/reorder/PLC found no evidence-backed source edit to make; review coverage and remaining physical tests are recorded in CURRENT_STATUS and SESSION_LOG.
- Corrected the task tracker validation checkpoint to CI `47505051800` / Test Builds `47505045658` on app SHA `26c8323`.
- Recorded PR #4's USB/ADB TCP scope conflict; selective Wi-Fi UDP reuse only, not wholesale merge.

## 2026-12-06 — enforced microphone deferral and Android Wi-Fi lock policy

- `99e38adc` made the microphone deferral real in app entry points: UI unmounted, Tauri commands stubbed, Windows listener disabled, Android recording/microphone FGS permissions removed.
- `62296432` fixed two Rustfmt differences identified by CI.
- `ad5b2e6` corrected Windows test-package README to say PC-to-Android playback only.
- `cd8da28` adds HIGH_PERF alongside LOW_LATENCY on API 29–33; API 34+ avoids the deprecated alias and keeps LOW_LATENCY only.
- Exact-SHA CI/build for `cd8da28` were still pending/in progress at this handoff; no new package or validation pass claimed.
