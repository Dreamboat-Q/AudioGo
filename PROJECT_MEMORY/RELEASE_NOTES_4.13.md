# AudioGo 4.13 发布说明

## 2027-01-02（第七十三轮）— 4.13：收口 4.12 兜底、熄屏不再自动暂停、IPC 重放统一并提速

**背景**

用户要求后续改进不能再靠补丁叠补丁，并给出两条验收标准：① 使用中不复发历史问题、不引入新问题；② 延迟越来越低、加载速度越来越快。对 4.12 审计后确认了几处仍然像补丁/兜底的实现，本轮优先收口这些路径，同时把磁贴/通知恢复的本地 IPC 轮询统一并缩短。

**改动内容**

- **熄屏 `onStop` 不再暂停**（`GemaCastService.kt`、`AudioGoLifecyclePolicy.kt`）：4.12 把 `MediaSession.Callback.onStop` 从“断开 + 1.5 秒后杀进程”改成“只暂停”，但如果夜里系统清理发的是 `onStop` 而不是熄屏 `USER_DISMISS`，App 虽不退出却会停播。现在 `shouldPauseOnMediaSessionStop(isRunning, isPlaying, screenInteractive)` 仅在亮屏且正在播放时返回暂停；熄屏的 `onStop` 忽略并补回通知，保持原播放状态和 PID。亮屏 `onStop` 仍只暂停、不断开、不退出。
- **让出恢复二次确认**（`GemaCastService.kt`）：4.12 在被其他媒体让出后每 5 秒调一次 `scheduleMediaButtonReclaim("yielded_recheck")`，单次采样没有其他媒体就直接恢复卡片；若抖音等 App 在切歌/缓冲/广告瞬间活跃播放列表短暂为空，可能提前恢复 AudioGo 暂停卡片、下一轮再让出，造成卡片闪烁。现在要求连续两个确认点（`PAUSED_YIELD_CONFIRM_MS=700ms`，加 `scheduleMediaButtonReclaim` 内再次检查）都没有其他媒体才恢复；期间重新检测到其他媒体会清零候选并回到 5 秒兜底节奏。
- **overlay 权限门控改回 Android 15+**（`AudioGoTileService.kt`、`AudioGoLifecyclePolicy.kt`）：4.12 在 API 34+ 都要求 `Settings.canDrawOverlays`，但 Android 14 的 `PendingIntent` 后台启动走 creator-side BAL opt-in，不需要这个权限。现在仅 `requiresOverlayForTileBehindLaunch(sdkInt) = sdkInt >= 35` 时检查 overlay，Android 14 不再被误要求授权。
- **本地 IPC 重放统一到 `LocalIpc.kt`**：删除 `AudioGoTileService` 和 `MainActivity` 里三份重复的 UDP 重放循环（磁贴热启动 350ms×6、通知点击 400ms×20、磁贴冷启动 500ms×20），统一为 `LocalIpc.replayTileStart(...)`，轮询间隔 `120ms`、保留原有总超时（2.5s / 8s / 10s），线程改为 daemon。磁贴热启动/通知点击首次 `TILE_START` 落空时，最坏等待从 350–500ms 降到 120ms。
- **通知点击恢复不再空转 8 秒**（`GemaCastService.kt`、`MainActivity.kt`）：真机发现通知点击时 `MainActivity` 绑定可能尚未就绪，`gemaCastService?.isPlayingNow()` 在 worker 线程读到 null，导致恢复后仍继续每 120ms 发 IPC 满 8 秒（实测 sent=67、8001ms）。新增进程级 `@Volatile playingNow`，`isPlayingState` 写入时同步更新，`MainActivity` 改为读 `GemaCastService.isPlayingNowGlobal()`；复测恢复后 `sent=2、elapsedMs=244、done=true`。
- **更新过时注释**（`AudioGoProcessExit.kt`）：明确只有亮屏主动划掉播放器卡片才安排退出，磁贴停止与熄屏清理不再杀进程。
- **版本**：内部 `4.13.0`，对外 `4.13`；Android `versionName=4.13` / `versionCode=4013000`；协议与 4.12 兼容。

**测试与全量回归**

- `AudioGoLifecyclePolicyTest` 更新为 5 个 JVM 单测：媒体会话停止仅在亮屏播放时暂停、熄屏 dismiss 忽略、磁贴后台启动权限门控、overlay 门控从 Android 15（API 35）开始、重复任务判定。
- 全量回归 `run-full-regression.ps1 -StrictClean`（HEAD `c487650`，工作树 clean）**PASS**：Prettier；ESLint 0 error / 1 既有 warning；TypeScript；Bun 364 tests / 808 expects；Vite build；rustfmt；clippy `-D warnings`；cargo workspace **710 passed / 0 failed / 3 ignored**（507+111+92）；Android aarch64 cargo check；Gradle JVM **83 tests / 0 failures**。

**Android 真机验证（Xiaomi 13 Ultra `b53cde2a`，HyperOS 4 / Android 17 SDK 37）**

- 安装 `AudioGo-4.13-android-arm64.apk`（`adb install -r` Success，`versionName=4.13` / `versionCode=4013000`）。
- 冷启动磁贴：`cold start: send behind without collapsing shade sdk=37 overlayRequired=true` → `MainActivity onCreate tileStart=true background=true`，清理旧任务 `ids=[29245] kept=29247`，`AudioGoTileReplay local IPC finished sent=14 elapsedMs=1771 done=true`，仅 1 个任务且 `PLAYING`。
- 磁贴停止/热启动：`onClick running=true`，重复回调 `duplicate ignored deltaMs=3/25`，`disconnect_from_streamer` 后无自动重连；再点走 `warm start: replaying TILE_START over IPC`，`AudioGoTileWarm local IPC finished sent=3 elapsedMs=366 done=true`，恢复 `PLAYING`，不开界面。
- 熄屏停止指令：`input keyevent 26` 熄屏后 `cmd media_session dispatch stop`，日志 `callback onStop ignored running=true playing=true screenInteractive=false`，PID `29210` 不变，MediaSession 保持 `PLAYING`；唤醒后继续播放。
- 亮屏停止指令：日志 `callback onStop -> pause (never disconnect/exit)` → `STOP_STREAM` → `PAUSED`，PID 不变；随后暂停态打开通知点击入口（`ACTION_OPEN_PLAYER`）`AudioGoNotificationOpen local IPC finished sent=2 elapsedMs=244 done=true`，恢复 `PLAYING`；真实点击通知栏 AudioGo 播放器卡片后任务 `#29247` 置前，截图确认完整首页渲染（非白屏，显示已连接 5 GHz、`~43 ms 路径估算`、`30ms/3帧`）。
- 暂停态通知栏截图为 AudioGo 系统媒体播放器卡片（GO 封面、来自电脑的实时音频、AudioGo 实时音频、中央播放键）；无其他媒体时保持 MediaStyle。未新增对真实抖音播放/暂停瞬间的连续截图自动化回归（本项由代码二次确认逻辑和单测覆盖，待在真实使用中观察）。

**Windows 验证（4.13.0）**

- `AudioGo-4.13-Setup.exe /S` exit=0；安装 `C:\Program Files\Audio-Go\Audio-Go.exe` 8,935,424 B，SHA256 `FAB13B627DE0CBA8530B58F325FB20FE73683301904AD0557485DA97661F6D43`，FileVersion/ProductVersion `4.13.0`；静默启动 PID 10528 `AboveNormal`。
- 日志 `[Capture] Auto makeup gain 24.1 dB`、`Low-level lift 16.0 dB`；`[AudioSend] Window` 198–202 packets/s、33.5–34.6 KB/s、`expired_recv_frames=0`、`max_queue_depth=1`；手机端 `[AudioReceive] Window` 200–202 datagrams/s、`missing=0`、`loss 0.0%`，`JitterMgr effective_target=3`、`skips=0`、`conceal_run=0`，AudioTrack `latency_estimate=8ms`。

**产物与校验**

| 文件 | 大小 | SHA256 |
| --- | ---: | --- |
| `AudioGo-4.13-Setup.exe` | 3,577,687 B | `37ECFC435A10757280354EB866E39A038C5E4938752EF9D0BE7A29760E192BC8` |
| `AudioGo-4.13-portable.exe` | 8,935,424 B | `FAB13B627DE0CBA8530B58F325FB20FE73683301904AD0557485DA97661F6D43` |
| `AudioGo-4.13-android-arm64.apk` | 19,671,084 B | `4EEF71C05E83F6BA76E9BF5BB30EA7D16142D31EAD538D5C39360E4F76FF718E` |

APK 签名证书：`CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`（SHA-256 `16c13d02ee02964a56ee0cbdbf14c9d9d3c204f1a342e6fb87fc041030a4863b`）。归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.13\`。

**发布**

- 代码 PR：#80（聚合 `CI` success；Android arm64 test APK / Windows desktop test build 非必需检查当时仍 in_progress）squash 合并 main `ce420f3a7ac8f932e9f236d842bd43bb90062b33`。
- GitHub Release：id `507414166` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.13`（draft=false，prerelease=false，latest；三资产 API digest 与本地 SHA256 一致）；annotated tag `v4.13`（tag object `51a63e41d132d391baf17a4afc0e556a2de40449`）；docs PR 另提。
- 已知/未覆盖：Android 8–11（API 26–30）没有 `singleInstancePerTask` 真机验证（清单沿用 4.12 的 API 31+ 属性）；Android 14 的 overlay 门控改动未在真实 Android 14 设备复测；真实第三方媒体（抖音）暂停/切歌瞬间的卡片恢复未做自动化连续截图。
