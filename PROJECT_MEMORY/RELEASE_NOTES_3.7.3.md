# AudioGo 3.7.3

发布时间：2026-12-25

本版修复 3.7.2 实测暴露的一个关键回归：音频/界面退到后台、WebView 已被系统回收后，眼镜双击、锁屏媒体键或通知栏播放/暂停只在本地“假切换”，暂停后再也无法恢复，表现为“音频和麦克风都没声了、双击也没反应”。同时用真机日志核实了“点播放器卡片进不去 App”和“麦克风没声”两项反馈。Windows 端与 Android 端统一为 3.7.3。

## 修复内容

### 1. 无 WebView 时媒体键/通知暂停后无法恢复（核心修复）

- 根因：3.7.2 的“过夜播放器卡片”修复仍依赖 Kotlin 服务把媒体键/通知命令发给 Rust 后，再由 Rust 通过 WebView 的 `SYNC_PLAYING` / `SYNC_PAUSED` 回写状态。但当 AudioGo 界面退后台、Activity 被系统回收后，Rust 日志报 `Failed to find main webview window during playback-state query`，命令本身已在后端执行（`STOP_STREAM executed in backend (no WebView)`），回写却失败。Kotlin 侧的 `isPlayingState` 永远停在 `true`：第一次双击发出 `STOP_STREAM` 把 AAudio 流暂停后，后续每次双击仍然判定“正在播放”并继续发 `STOP_STREAM`，永远不会发 `RESUME`，音频就永久停住；MediaSession 却还显示 `PLAYING`，所以系统卡片看起来仍在播放。
- 修复（`GemaCastService.kt`）：
  - 媒体会话的 `onPlay` / `onPause` / `onStop` / `onMediaButtonEvent` 以及通知栏 `USER_PAUSE` / `USER_RESUME` / `USER_DISCONNECT` 命令改为在 Kotlin 服务内**立即、确定地**更新本地状态，不再等 WebView/Rust 的 `SYNC_*` 回执：
    - 暂停：发 `STOP_STREAM`，释放播放锁，发布 `PAUSED`，安排待机看门狗。
    - 恢复：发 `RESUME`，取消待机看门狗，重新武装播放状态（WakeLock、音频焦点、MediaSession active，必要时加载自动麦配置），发布 `PLAYING`。
    - 停止/断开：发 `DISCONNECT` 后本地 `stopStreaming()`。
  - WebView 仍在时，Rust 的 `SYNC_PLAYING` / `SYNC_PAUSED` 依然会覆盖本地状态，保持原有的源空闲、自动暂停语义。
  - 用户在本地点断开后，迟到的 Rust `SYNC_STOPPED` 不再把服务拖回 `enterDormant()` 复活暂停面板。
  - `Output route check` 日志末尾增加 `devices=[id:type,...]`，便于后续继续追踪 3.7.2 现场 `changed=true a2dp=true` 的真实设备变化。
- 附带影响：3.7.2 现场 `dumpsys audio` 里 AudioGo AAudio 为 `paused`、MediaSession 却是 `PLAYING`，就是这条链路造成的；修复后暂停/恢复两侧状态一致。

### 2. “音频和麦克风都没有”

- 现场日志（3.7.2，13:29）显示麦克风采集链路仍在工作：自动麦依次采集 4.6 s、6.4 s、5.6 s，系统记录 `rec start ... not silenced`，没有出现 `App op 27 missing`、`Microphone FGS type rejected` 或 `Mic yielded to local app`。
- 3.7.3 真机再次抓到**真实人声采集电平**：内置麦与蓝牙眼镜麦都能随 PC 语音输入启动/停止，停采后 A2DP 重连、输出硬闸打开、预缓冲完成并恢复收包（见下方验证记录）。
- 因此“都没有”的直接原因是上面的媒体键状态卡死把 AAudio 播放流停住，而不是麦克风被改坏；修复 3.7.3 媒体键状态后，音频与麦克风链路都恢复正常。

### 3. 点系统播放器卡片进不去 App

- 手机系统日志（`adb logcat -b events`，3.7.2 现场）显示系统媒体面板确实通过 AudioGo 的 `PendingIntent` 三次拉起 `com.apir.gemacast/.MainActivity`（13:22:48.918、13:22:56.470、13:23:01.157，`realCallingUid=1000`，`FLAG_ACTIVITY_SINGLE_TOP`），AudioGo 每次都进入了前台。
- 同期另一套 adb 自动化（`python.exe test_generic.py 淘宝`、`adb uiautomator dump` 等）在 13:22:53、13:22:59、13:23:03、13:23:05、13:23:09 连续把淘宝和 HOME 拉到前台，2–4 秒内把 AudioGo 盖掉，造成“点了进不去”的体感；13:30 之后另一套自动化又在操作小红书和安装 APK。
- 3.7.3 保留 `setSessionActivity(...)`，`dumpsys media_session` 中 `launchIntent=PendingIntent ... startActivity` 仍在；该项不是 AudioGo 代码拒绝启动，本版未改动卡片点击逻辑。

## 验证

- 版本配置：`3.7.3`（Android versionName `3.7` / versionCode `3007003`）。
- 自动测试：前端 `bun test` 355 pass / 0 fail；Android JVM 单测 25 tests / 0 failures。
- 真机（Xiaomi 13 Ultra `b53cde2a`，Android 17，12-25 13:51 安装 3.7.3，PID 4132）：
  - 安装后自动连上 PC（192.168.0.31），`AudioReceive` 持续收包，MediaSession `GemaCastSession/4` 为 `PLAYING(3)`，AAudio `type:AAudio ... state:started`。
  - **无 WebView 场景**：通过 `adb shell am stack remove <task>` 移除 AudioGo 任务根，`MainActivity` 被销毁而服务与 Rust 播放进程存活；日志持续出现 `Failed to find main webview window` / `Activity exit requested while playback service is active; preserving background playback`，精确复现用户环境。
  - **无 WebView 双击 STOP → RESUME**：
    - 13:53:02.740 keyCode 127，`playing=true running=true` → `toggle -> STOP_STREAM` → Rust `[IPC] STOP_STREAM executed in backend (no WebView)`、`[AudioService] Pause playback`、`[Playback] Pausing and flushing output stream`；本地 action up 记录 `playing=false running=true`，`dumpsys media_session` 变为 `PAUSED(2)`。
    - 13:53:27.186 再次 keyCode 127，`playing=false running=true` → `toggle -> RESUME` → Rust `[IPC] RESUME executed in backend (no WebView)`、`[AudioService] Resume playback`、`Restart session`、`[Oboe] Stream opened ... 48000Hz LowLatency`、`[Player] First audio packet received from 192.168.0.31:60718`；action up 记录 `playing=true running=true`，MediaSession 回到 `PLAYING(3)`。
    - 13:55:27.006 / 13:55:37.409 复测一轮：`STOP_STREAM` 后本地 `playing=false`；再按恢复 `RESUME executed in backend (no WebView)`、`Starting output stream`、action up `playing=true`，MediaSession `PLAYING(3)`，AAudio `piid:1247 deviceIds:[664] state:started`，证明第二次双击可以稳定恢复。
  - **实时麦克风（真实 PC 语音输入触发，非脚本模拟）**：
    - 13:51:29.852 `PC microphone demand -> auto capture started`，内置麦路由；`Mic level` 记录真实人声 `inPeakDb=-25.76/-25.21/-29.46`；13:51:44.089 采集停止，`Media volume restore` 0→42 并稳定。
    - 13:53:05 起蓝牙眼镜路由：`Bluetooth recorder uses VOICE_COMMUNICATION route: 蓝牙眼镜/耳机（Xiaomi AI Glasses 84D0）`，`Bluetooth route ready after 1157 ms`，`Mic level` 记录真实人声峰值约 `-9.0 dB`；停采后 `A2DP early gate open ok=true`、`AudioGo output gate OPEN ... early rebuilt stream on A2DP`、`Prebuffer complete`、`A2DP profile verify ok=true`、`Media volume restore stable at 30`，收包与 AAudio 播放恢复。
  - **播放器卡片启动**：3.7.3 `dumpsys media_session` 确认 `GemaCastSession/4` 仍带 `launchIntent`（指向 `MainActivity`）；本版未改 `setSessionActivity`，3.7.2 的系统日志已证明点击事件会拉起 AudioGo，当时是被同期其他 adb 自动化覆盖。
  - 收尾恢复屏幕方向锁 `lock 0 / accelerometer_rotation=0 / user_rotation=0`；未改动妙想桌面。
- 构建产物：
  - APK：19,822,728 B / SHA256 `D9D10463224C6D8B2E5145F61E5A4E014DFADB0F9B7C476C694777621706846D`；versionCode `3007003` / versionName `3.7`；签名 `CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`。
  - Windows Setup：4,800,367 B / SHA256 `CA349B755BCB4DB3C61A76D3D0FE8F38F90E33E5741C6AB64D727C563C93B3CF`。
  - Windows portable：11,914,752 B / SHA256 `63C39CA6CD6E8E63A77F5B136FD4647B6B51112E6CA0E633632EA7750FBE1DC6`，ProductVersion `3.7.3`。

## 已知限制

- 无 WebView 时，用户主动的媒体键/通知播放、暂停、断开已本地立即生效；但 Rust 侧纯内部状态变化（例如源空闲自动静音）仍无法回写 MediaSession 卡片，需要等界面重新连接后再同步。
- 3.7.2 已记录的两项系统限制仍在：全新开机或进程被杀后需让 AudioGo 界面在前台一次才能拿到 `microphone` 前台服务类型；HyperOS 低内存仍可能按 `killBackgroundUserProcessesWithAudioRecordPermission` 结束进程。
- 本轮未在无其他自动化抢占的条件下重新用手点击系统播放器卡片；如关闭其他自动化后仍无法进入，请再反馈具体时间和复现步骤。

## 发布资产

- `AudioGo-3.7.3-Setup.exe`（4,800,367 B / SHA256 `CA349B755BCB4DB3C61A76D3D0FE8F38F90E33E5741C6AB64D727C563C93B3CF`）
- `AudioGo-3.7.3-portable.exe`（11,914,752 B / SHA256 `63C39CA6CD6E8E63A77F5B136FD4647B6B51112E6CA0E633632EA7750FBE1DC6`）
- `AudioGo-3.7.3-android-arm64.apk`（19,822,728 B / SHA256 `D9D10463224C6D8B2E5145F61E5A4E014DFADB0F9B7C476C694777621706846D`）

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.3`（发布 commit `60800035d73f1b252e5e7ad6ad9949f28193e21f`）。