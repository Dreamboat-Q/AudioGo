# AudioGo — Latest Handoff

## 2026-12-18 — v1.2.0 工作分支交接（未发布，等用户拍板）

分支 `release/1.2.0`（本地 `C:\Users\Administrator\Downloads\audiogo-git`，HEAD `e1cff20`）。`main` 仍是 v1.1.0 状态，未合并、未打 tag、无 Release。

### 已验证（本地，2026-12-18）
- `cargo check -p gemacast-pc --all-targets` Finished（含 tests 目标），唯一 warning 为 `gemacast-core/src/stream/streamer/udp_audio_sender.rs:92 fetch_update` deprecated（与本轮改动无关）。
- `cargo test -p gemacast-core -p gemacast-pc`：479 passed + 78 passed，0 failed，2 ignored。
- 前端 `bun test`：341 pass / 0 fail；`bun run typecheck` 零错误。
- 未验证：Kotlin/Android 编译（无 JDK/SDK/NDK）、NSIS 实际构建（需 makensis）、物理真机听感。

### 本轮产品改动（对应 16 条）
1. 桌面窗口：PC 端是纯 Rust 托盘程序，无 WebView、无 PC 侧可调项 → 不加窗口，改托盘自解释（版本行 + tooltip + 已连接手机子菜单）。
2. 安装包中文乱码：`build-nsis.ps1` 已显式 `/INPUTCHARSET UTF8`，nsi 中文串统一 UTF-8。
3. 改名：所有用户可见字符串改 AudioGo；安装包文件名 `AudioGo-Setup.exe`；可执行文件名仍为 `Audio-Go.exe`（保持升级/防火墙规则兼容，安装目录与注册表项同名保留）。
4. 删除独占模式 / 与电脑音量同步 / 保持屏幕敞亮：UI 三项已移除并强制关闭；音量仍按 PC 与手机叠加调节（`volume.rs` 只去掉静音联动分支）。
5. 增益：-5 dB ~ +24 dB（前端与 Rust 两侧同步 + 测试）。
6. 自动档：连接期每 120 s 重测链路并重算窗口，首页显示如「自动 · 5 GHz 30–400 ms」。
8. 通知栏快捷开关：新增 `AudioGoTileService`（QS 磁贴），空闲点击开 App、播放中点击直接断开。
9. 档位：低延迟 12–25 ms、快速 18–40 ms 等自适应窗口，不再写死 10 ms。
10. 电脑调音量滞后：`volume_watcher` 轮询 250 ms → 100 ms。
11. 眼镜双击唤醒：暂停后进入 dormant（保留 MediaSession 30 分钟 + ongoing 通知）；无 WebView 时 RESUME/STOP/DISCONNECT 由后端直接执行并回发 `backend-playback-state`。
12. PC 侧自动更新检查删除，只保留残留文件清理（`cleanup_stale_update_files`）；托盘不再有「检查更新」。
13. 档位实时调整：连接态改档会走 `update_jitter_config` → core `reload_config_if_changed`（≤ 约 1 s 生效），无需断开。

### 仍未完成
- #9 吞字/叠字根因未定位（用户反馈开自动与快速都叠字、35–40 ms 也叠字）。
- #6 音质下限 / 延迟上限双约束未实现。
- Android 真机 + 打包验证、PROJECT_MEMORY 全量对齐、1.2.0 正式发布。

---

# 历史交接（2026-12-16）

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
