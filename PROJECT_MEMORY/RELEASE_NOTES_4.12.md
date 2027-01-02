# AudioGo 4.12 发布说明

## 2027-01-02（第七十二轮）— 4.12：修复通知栏播放器卡片、夜间自动退出、点通知白屏与两个 AudioGo 任务

**用户反馈（4.11 安装后）**

1. 通知栏仍不是播放器卡片；
2. 晚上 App 好像自动关了；
3. 刚开 App 再点通知，App 白屏；
4. 点通知栏按钮仍会先收起通知栏再启动；
5. 最近任务里有 2 个 AudioGo（“两个 GO”）；用户补充“两层声音”可能是自己开了抖音，但任务列表确实有两个 GO。

**调查结论**

- **① 通知不是播放器**：4.11 实测在播/暂停独自占卡时都是 HyperOS 系统媒体播放器卡片（截图确认 GO 封面、标题“来自电脑的实时音频 / AudioGo 实时音频”、中央播放/暂停键）。13:22:59 用户暂停 AudioGo，13:23:01 日志 `yield panel to other media reason=paused paused=true usages=[1]`（`USAGE_MEDIA` 对应抖音）；这是 4.4 起用户要求的让出规则（暂停且其他 App 真在播时让出，其他 App 停止后恢复），与用户补充“在手机 App 上开了抖音”吻合。本轮保留该规则，并增加每 5 秒兜底重查，防止系统漏回调导致卡片一直不回来。
- **② 夜间自动关 App**：01:55:05 Rust `[Cmd] disconnect_from_streamer`，1.5 秒后 01:55:07 进程被 SIGKILL（`exit-info reason=2 SIGNALED status=9`），正是 `AudioGoProcessExit.schedule()` 的窗口。唯一能发 `DISCONNECT` 并自杀的路径是 `MediaSession.Callback.onStop()`（或熄屏系统清通知的 `USER_DISMISS` / 磁贴停止）。本轮让 `onStop` 只暂停、熄屏 `USER_DISMISS` 忽略并补回通知、磁贴停止不杀进程，仅亮屏用户主动划掉播放器卡片保留原有断开退出。
- **③ 白屏**：13:23:06 点通知（`OPEN_PLAYER from SystemUI`）时，旧任务 `#29231`（`TILE_START` + `NEW_DOCUMENT`）被启动器/通知忽略，在 Launcher 任务 `#29067` 里新建了第二个 `MainActivity`（`onCreate tileStart=false`），与稍早 13:22:38 创建的 `MainActivity` 并存，两个 Tauri WebView 冲突，13:25:51 窗口重建后全白无 crash。
- **④ 先收通知栏再启动**：实际触发是 13:22:37 点 Quick Settings 的 AudioGo 磁贴（不是媒体卡片暂停键；实测点媒体卡暂停键不打开 Activity、通知栏保持）。冷启动 `pending.send()` 被 Android 15+ `BAL_BLOCK` 拦截，1.2s 后回退 `startActivityAndCollapse` 导致收栏并弹出界面；临时授予 `SYSTEM_ALERT_WINDOW` 后实测 `pending.send()` 62ms 内后台启动成功、通知栏不收。
- **⑤ 两个 GO**：`#29067`（MAIN/LAUNCHER）与 `#29231`（`TILE_START` + `NEW_DOCUMENT`）并存；4.11 测试还留下 `#29235` + `#29067`，旧任务不会自动清理。

**修复内容**

- **进程/会话生命周期（`GemaCastService.kt`、`AudioGoLifecyclePolicy.kt`）**
  - `MediaSession.Callback.onStop()`：正在播放时只调用 `pauseFromNativeControl()`（`STOP_STREAM`），暂停/待命时直接忽略；不再 `DISCONNECT`、不再 `AudioGoProcessExit.schedule("media_session_stop")`。
  - `onStartCommand`：`USER_DISMISS` 在 `PowerManager.isInteractive == false`（熄屏/AOD 系统清通知）时忽略并 `buildAndShowNotification()` 补回通知，不设 `disconnectRequested`、不发 `DISCONNECT`。
  - 亮屏用户主动划掉卡片保留原有 `DISCONNECT` + `stopStreaming()` + `schedule("player_dismissed")`。
  - `AudioGoTileService.onClick` 停止不再 `AudioGoProcessExit.schedule("tile_stop")`，保留进程/WebView 供下次热启动。
- **单任务/单实例（`AndroidManifest.xml`、`MainActivity.kt`）**
  - `MainActivity` `launchMode` 从 `singleTop` 改为 `singleInstancePerTask`（不在 `launchTaskBehind` 排除的 `singleTask/singleInstance` 之列，仍支持磁贴/开机 `NEW_DOCUMENT` 后台启动）。
  - `onCreate`/`onNewIntent` 调 `removeOtherAppTasks()`：通过 `ActivityManager.appTasks` 过滤同包任务，`finishAndRemoveTask()` 非当前 `taskId` 的残留任务。
  - `activeInstances` 集合代替 `hasInstance` 布尔值与 `isUiVisible` 布尔值；`uiFocused` 单实例标记，旧实例 `onDestroy` 不会误清当前实例；IPC 重放线程检查 `isFinishing/isDestroyed/activeInstances.contains(this)`。
- **快捷开关（`AudioGoTileService.kt`）**
  - 顶层点击去重：`lastClickHandledAt` + `TILE_CLICK_COALESCE_MS = 800ms`，过滤 HyperOS 单次点击约 3 次回调，修复“第一次停止、下一次立刻启动/取消 PendingIntent”。
  - API 34+ 冷启动：`Settings.canDrawOverlays(this)` 为真时 `pending.send()` 后台启动（`ActivityOptions.makeTaskLaunchBehind` + Android 15 creator BAL opt-in），超时放宽 2s；无权限时不再空等，直接 `startActivityAndCollapse(pending)`。
  - `MainActivity` 增加一次性引导弹窗「让快捷开关在后台连接」→「去开启」跳到 `ACTION_MANAGE_OVERLAY_PERMISSION`，说明只用于后台启动、不显示悬浮窗；「暂不」写入 SharedPreferences 不再提示（仅在无电池弹窗时显示，onResume 记录 `overlayPermission`）。
- **播放器卡片兜底恢复（`GemaCastService.kt`）**
  - `evaluatePausedYield` 在 `yieldedToOtherMedia` 时每 5s 调 `scheduleMediaButtonReclaim("yielded_recheck", 0)` 并重新排 5s 检查；其他媒体停止后恢复 MediaStyle 暂停卡片并启动静音回收轨；保留 4.4/4.9 让出规则与 `NotificationUpdatePolicy` 纯函数。

**测试与真机验证**

- 新增 `AudioGoLifecyclePolicyTest`（4 个 JVM 单测）：媒体会话停止只暂停、熄屏 dismiss 忽略、磁贴后台启动权限门控、重复任务判定。
- 全量回归 `run-full-regression.ps1 -StrictClean`（HEAD `56fd209`，工作树 clean）**PASS**：Prettier / ESLint / tsc；Bun 364 tests / 808 expect；Vite build；Rust fmt / clippy；cargo workspace **710 passed / 0 failed**；Android Rust check aarch64；Gradle JVM unit tests **82 tests / 0 failures**。
- Android 真机 Xiaomi 13 Ultra `b53cde2a`（HyperOS 4 / Android 17，APK `versionName=4.12` / `versionCode=4012000`，`adb install -r` Success）：
  - 首次启动：引导弹窗正常显示；点「去开启」真实进入系统设置并打开开关，`appops get com.apir.gemacast SYSTEM_ALERT_WINDOW` 为 `allow`，回 App 日志 `onResume overlayPermission=true`；旧任务 `#29067` 被清理，只剩 1 个 GO。
  - 冷启动磁贴：`cold start: overlay allowed; send behind without collapsing shade` → `MainActivity onCreate tileStart=true background=true`，top 仍是 Launcher，通知栏保持展开（截图确认 AudioGo 播放器卡片 + 快捷面板未收起），仅 1 个任务，自动连接并 `PLAYING`。
  - 磁贴停止：一次点击只处理 `onClick running=true`，两条重复回调 `duplicate ignored deltaMs=2/11`；`disconnect_from_streamer` 后服务/会话消失，PID 不变，等待 12s 无自动重连；再点磁贴走 `warm start: sending TILE_START over IPC`，不弹界面、不收栏、恢复 `PLAYING`。
  - 点播放器卡片（播放中/暂停中）：均走 `MainActivity onNewIntent`，复用同一任务（无新任务），截图确认界面正常渲染不白屏；暂停点卡片 `notification open resume replay finished sent=1`，恢复 `PLAYING`。
  - 从桌面图标进入：复用同一任务 `onNewIntent`，recents 仅 1 个 GO。
  - `cmd media_session dispatch stop`（播放中）：`callback onStop -> pause (never disconnect/exit)` → `STOP_STREAM` → `stop_audio_playback`，无 `disconnect_from_streamer`，PID 不变，会话 `PAUSED`，通知仍为 `Notification$MediaStyle` + `android.mediaSession` Token；暂停态再次 stop：`callback onStop ignored running=true playing=false`，PID 不变、保持 `PAUSED`。
  - 暂停态通知栏截图为 AudioGo 播放器卡片（GO 封面、中央播放键）；未开其他媒体时不被让出。
- Windows 4.12.0：`AudioGo-4.12-Setup.exe /S` 退出码 0；安装 `C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.12.0`、SHA256 与 portable 一致；启动 PID 17804 `AboveNormal`；日志 `Auto makeup gain 24.1 dB`、`Low-level lift 7.7 dB`；`[AudioSend] Window` 199–200 packets/s、33.8–34.0 KB/s、`expired_recv_frames=0`；PC 重启后手机自动恢复 `PLAYING`，`AudioReceive Window` 200–202 datagrams/s、`missing=0`、`loss 0.0%`。

**产物与校验**

| 文件 | 大小 | SHA256 |
| --- | ---: | --- |
| `AudioGo-4.12-Setup.exe` | 3,577,163 B | `F304783D7DB4F3DFD1DB4AF6B643627FA7442213D1D19D9DDD5E0ADFC6D9FA21` |
| `AudioGo-4.12-portable.exe` | 8,935,424 B | `E587085179A27DFBD63AA6A8A3EDE3BF9DF3534A54AD6CE0FC0DC45E0F659CCF` |
| `AudioGo-4.12-android-arm64.apk` | 19,671,084 B | `B94957E20EB4E98D6B40315BE57C90DD68F221653C99E724C38D4C4F57F6DEFE` |

归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.12\`。

**发布**

- 代码 PR：#78 squash 合并 main `167dce91aad0cd5f00389cebff771b275bee16ba`（CI 聚合 `CI` success；Android arm64/Windows desktop 非必需检查当时仍 in_progress）。
- GitHub Release：id `507323719` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.12`（draft=false，prerelease=false，latest；三资产 API digest 与本地 SHA256 一致）；annotated tag `v4.12`（tag object `931795d0f510851f20706bd84cf083b0e24de05f`）；docs PR 另提。
- 已知事项：快捷开关冷启动不收通知栏依赖用户授予「显示在其他应用上层」；未授权时会回退为弹出界面并收栏（App 内已一次性引导）。通知栏播放器卡片在 AudioGo 暂停且抖音等 `USAGE_MEDIA` 真在播时仍按 4.4 规则让出，对方停止后 0.6–5s 自动恢复。
