# AudioGo 3.7.4

发布时间：2026-12-25

本版是 3.7.3 发布后的全量自检修复。用户反馈“修一个出另一个”之后，对 3.7.3 的媒体键/通知状态机、音频焦点、Rust IPC 回退与前端恢复流程重新通读，发现 4 类此前没有覆盖到的残留缺陷，并补上“每版必跑全量回归”的清单和自动化门禁。

## 为什么 3.7.2 会“修一个出另一个”

3.7.2 的过夜播放器修复只验证了“前台能暂停/继续”，没有把“Activity 被系统回收、没有 WebView”的完整状态路径纳入回归；3.7.3 修复无 WebView 媒体键后又只复测了双击暂停→恢复，没有同时检查音频焦点、通知按钮、快速连按、恢复失败等其他入口。它们共用同一套 `isPlayingState` / 音频焦点 / IPC 命令链路，改动一处却只测一条路径，就会把问题推到相邻入口。本版起每次改动都先跑 `_tools\run-full-regression.ps1` 的全量自动化门禁，再按 `PROJECT_MEMORY/FULL_REGRESSION_CHECKLIST.md` 做真机清单，不再只测改动点。

## 修复内容

### 1. 音频焦点状态机（最严重的残留缺陷）

- **暂停时不释放焦点**：旧代码只在 `stopStreaming()` 里放弃焦点，手动暂停/待机只改本地播放状态。AudioGo 暂停后仍占着 `AUDIOFOCUS_GAIN`，用户打开其他音乐/视频 App 时系统给 AudioGo 发永久 `AUDIOFOCUS_LOSS`，旧监听器立刻 `DISCONNECT`，把本来要留到下次双击的待机面板整条拆掉。
- **手动暂停被误自动恢复**：旧 `AUDIOFOCUS_GAIN` 只判断 `isRunning && !isPlayingState`，不区分“被电话打断暂停”和“用户自己暂停”，任何迟到的 GAIN 都会发 `RESUME`。
- **瞬断暂停不同步**：旧 `AUDIOFOCUS_LOSS_TRANSIENT` 只发一条 raw `STOP_STREAM`，不更新本地 `isPlayingState`；无 WebView 时音频被暂停而服务仍以为在播放，打断结束的 GAIN 永远不会恢复。
- **修复**：新增纯 Kotlin 状态 `AudioFocusGuard`（附 4 个 JVM 单测）；仅在正在播放时响应瞬断并记录“因瞬断暂停”，只有匹配的 GAIN 才恢复且只恢复一次；手动暂停/停止/永久丢失会清掉该标记；播放时申请焦点、暂停/休眠/源空闲/停止时释放焦点；永久丢失改为带令牌的 300 ms 宽限清理（新恢复或新同步会取消这次清理），且暂停状态收到迟到的 LOSS 不再断开待机会话。

### 2. 媒体命令乱序

- 旧 `sendUdpCommand` 每次 `scope.launch { ... }` 到多线程 IO 池，快速连按“暂停→恢复→暂停”时 UDP 包可能后发先至；Rust 侧每个后端命令又各自 `spawn` 一个异步任务，进一步放大乱序。
- 修复：Kotlin 所有原生媒体命令改走单线程 FIFO `mediaCommandExecutor`（`AudioGoMediaCommand`）；Rust IPC 后端命令改由单个顺序消费 worker 执行，UDP 收包循环仍即时处理麦克风输出硬闸；`onDestroy` 关闭 `outputGateExecutor` 和新执行器。

### 3. 恢复失败仍显示“正在播放”

- 无 WebView 且后端 `RESUME` 失败（PC 断网、没有可恢复路由等）时，3.7.3 的乐观 `PLAYING` 不会回滚，通知/媒体面板继续显示“正在播放”，下一次双击又被当成暂停。
- 修复：`RESUME` 带 `#epoch` 发送，Rust 在后端执行后通过同一 UDP 回 `RESUME_RESULT #epoch OK|FAIL`（有 WebView 转发前端时回 `FORWARDED`）；Android 异步等待回执，只有 epoch 仍是最新且当前为 PLAYING 时，`FAIL` 才回滚为暂停并刷新通知。前端 `start_audio_playback` 失败则调用新增的 `sync_native_playback_paused` Tauri 命令回写 `SYNC_PAUSED`，两条路径都能让面板与真实状态一致。Rust 收到带序号 `RESUME` 后先回 `ACCEPTED`，执行完再回 `OK/FAIL`；Android 在 350 ms 内收不到 `ACCEPTED` 时自动回退发送普通 `RESUME`（防止升级后残留旧后端进程不认带序号命令），收到 `ACCEPTED` 后若 20 秒内没有最终结果或回执通道异常，也会回滚为暂停，不再停在虚假的“正在播放”。

### 4. 生命周期清理

- 服务未运行且没有 MediaSession 时收到迟到的 `SYNC_PAUSED` / `SYNC_SOURCE_IDLE`，现在直接 `stopSelf()`，不再启动一个不退出、没有通知的空服务。
- `onDestroy` 关闭 `outputGateExecutor` 并释放音频焦点；`sendUdpCommand` 在服务销毁后安全丢弃命令。

### 5. 回归流程落地

- 新增 `PROJECT_MEMORY/FULL_REGRESSION_CHECKLIST.md`：列出自动化门禁和 9 组真机必测项（无 WebView 两轮 STOP→RESUME、前台/后台/通知按钮、音频焦点、快速连按与失败回滚、过夜卡片、麦克风、播放链路、方向锁与发布同步）。
- 新增 `_tools/run-full-regression.ps1`：一条命令跑 Prettier（容忍本地 CRLF）、ESLint、tsc、bun test、Vite build、`cargo fmt --check`、`cargo clippy --workspace --all-targets -D warnings`、`cargo test --workspace`、Android aarch64 `cargo check`、Gradle JVM 单测，并汇总到 `_tools/full_regression_report.log`；发布前加 `-StrictClean`。

## 验证

### 自动化全量回归（`_tools\run-full-regression.ps1`，11/11 PASS）

- 前端：Prettier 格式检查、ESLint（0 error）、`tsc --noEmit`、`bun test` 355 通过 / 777 断言、Vite 生产构建全部通过（新增 `PlaybackController` 失败回写 `sync_native_playback_paused` 断言）。
- Rust：`cargo fmt --check`、`cargo clippy --workspace --all-targets -- -D warnings`、`cargo test --workspace` 全部通过（core 509、mobile 107、另有 87 等，总计 703 通过、0 失败、3 ignored；IPC 新增 `parse_service_command` / `format_resume_result` 用例）。
- Android：`cargo check -p gemacast-mobile --lib --target aarch64-linux-android` 通过；Gradle `:app:testUniversalDebugUnitTest` 29 个 JVM 单测全部通过（含新增 `AudioFocusGuardTest` 4 个用例）。
- 构建：APK `versionCode=3007004`、`versionName=3.7`，含 `assets/index.html` + 前端 bundle + arm64 release `.so`（与编译产物逐字节一致）+ `libc++_shared.so`，签名 `CN=AudioGo` 非调试签名；Windows PE 文件版本 `3.7.4.0`。

### 真机回归（Xiaomi 13 Ultra `b53cde2a`）

（真机验证完成后回填）

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-3.7.4-Setup.exe` | 4,800,209 B | `88F8AA8FBD5A9EFC100BE88785D6597EDA9E487A0ABC6188049EF6545F8045AD` |
| `AudioGo-3.7.4-portable.exe` | 11,914,240 B | `DB1F6FA8B0B6E9D0E6528D4A1AA536B91FAE354CE485F5C6F9D4CA8B2EBC6A2C` |
| `AudioGo-3.7.4-android-arm64.apk` | 19,823,480 B | `8C2FBACEC8C58EFCB901884AAD0BD67ED770143C3BC6242CA06AA4ECF727D985` |

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.4`。