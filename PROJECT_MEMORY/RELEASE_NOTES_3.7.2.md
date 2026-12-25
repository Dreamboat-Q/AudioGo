# AudioGo 3.7.2

发布时间：2026-12-25

本版修复 3.7.1 白天反馈的三个问题：自动麦克风在后台变“没声”、锁屏过夜后系统播放器卡片里 AudioGo 消失、以及电脑看视频时音频反复断续/叠字。Windows 端与 Android 端统一为 3.7.2。

## 修复内容

### 1. 后台自动麦克风没声（Android 17 前台服务类型）

- 根因：手机以 `mediaPlayback` 前台服务在后台待命，PC 语音输入触发 `micDemand` 时，再想把前台服务类型加上 `microphone` 会被 Android 17/HyperOS 拒绝（`Microphone FGS type rejected in background; kept foreground types=2`）。随后 audioserver 以 `App op 27 missing` 将 `AudioRecord` 静音；自检发现自己的录音被系统静音（`isClientSilenced`），误判成“手机本地应用占用麦克风”而主动停采（`Mic yielded to local app`），PC 端只看到 `ReverseMic ... early eof`。
- 修复：只要 App 窗口真正在前台（`MainActivity` 获得窗口焦点）或用户刚点过快捷磁贴，就让服务立即重新发布带 `microphone` 的前台通知并记录 `microphoneFgsTypeHeld`；以后所有通知更新、播放停止回到麦克风待命时都保留这个已获批的类型。后台 `micDemand` 到来时直接沿用已持有的类型启动录音，不再临时申请被拒。
- 注意：全新开机或进程被系统杀掉后，必须先让 AudioGo 界面处于前台一次（打开 App 或点一下通知/磁贴后留在前台），服务才能拿到麦克风前台服务类型；这是 Android 14+ 对后台启动麦克风前台服务的系统限制。

### 2. 过夜后系统媒体播放器卡片里没有 AudioGo

- 根因：日志显示 AudioGo 的 MediaSession 一直在系统栈里，但夜里 `piliplus` 和系统语音朗读在 03:33–10:42 多次发布播放状态被 `MediaSessionStack` 推到栈顶；AudioGo 从 10:46 重建 session 后长时间不再发布状态（源空闲静音流仍算 PLAYING），于是播放器卡片只显示别的 App。另有 12:10:48 进程被 HyperOS 以 `killBackgroundUserProcessesWithAudioRecordPermission` 杀掉导致会话直接消失。
- 修复（参考 audio-share 的常驻媒体会话做法）：
  - `MediaSessionCompat` 增加 `setSessionActivity(...)`，点击系统播放卡片会打开 AudioGo。
  - 每次发布播放状态都带递增的 `audiogo_state_sequence`，保证系统 `onPlaybackStateChanged` 一定会把 AudioGo 推回栈顶。
  - 注册 `ACTION_USER_PRESENT`（解锁）并在 350 ms 后 reclaim 播放器卡片；锁屏、Activity 获得焦点、服务刚绑定、以及待机/源空闲时的 15 秒看门狗也会重新发布。
  - 新增 `RECLAIM_MEDIA_PANEL` 服务命令用于 adb 验证。

### 3. 早上电脑看视频疑似“叠字”（不是错觉）

- 根因：小米 AI 眼镜的 HFP/SCO 通话通道每 2–3 秒通断一次，而 A2DP 媒体输出一直在线。AudioGo 把 `getDevices(GET_DEVICES_OUTPUTS)` 里 SCO sink 的出现/消失当成了输出路由变化，11:59–12:04 短短 4 分多钟触发 14 次以上 `Output route check changed=true` → `OUTPUT_ROUTE_CHANGED` → Rust `Restart session` → 重开 Oboe 流。音频流反复重启、预缓冲重放，听起来就是叠字/重复。
- 修复：路由变更跟踪只统计真正的媒体输出——当 A2DP 存在且处于正常媒体模式（非通话）时，过滤掉 `TYPE_BLUETOOTH_SCO` 这个通话/麦克风端点；A2DP 真正掉线/上线以及内置扬声器、BLE 耳机等其他输出变化仍然照常触发重建。新增单元测试覆盖“只增删 SCO 不触发变化”“A2DP 掉线仍触发变化”“通话模式下 SCO 仍被跟踪”。

## 验证

- 版本配置：`3.7.2`（Android versionName `3.7` / versionCode `3007002`）。
- 自动测试：前端 `bun test` 355 pass / 0 fail；Android JVM 单测 25 tests / 0 failures（新增 `OutputDeviceChangeTrackerTest` 2 个回归用例：A2DP 在线时只增删 SCO 不触发变化、A2DP 掉线及通话模式仍触发变化）。
- 真机（Xiaomi 13 Ultra，Android 17，12-25 12:43 安装 3.7.2）：
  - 前台打开 AudioGo 后日志 `Microphone FGS type held (types=130)`；按 HOME 退到后台，直接向 UDP 17879 发送 `micDemand` 后 `PC microphone demand -> auto capture started`，蓝牙眼镜麦克风路由 1110 ms 就绪，采集持续到信标结束；期间无 `App op 27 missing`、无 `Microphone FGS type rejected in background`、无 `Mic yielded to local app`；电脑端日志 `[ReverseMic] Android microphone connected: 192.168.0.11:45806`，只在信标结束后按预期断开。
  - `dumpsys media_session` 中 `GemaCastSession com.apir.gemacast` 位于 Sessions Stack 首位，`launchIntent=PendingIntent... startActivity` 已设置；打开界面触发 `AudioGoMediaKey: panel reclaim reason=window_focus playing=true running=true`，PlaybackState 的 `updated` 从 `1441087` 变为 `1498765`；已注册 `USER_PRESENT` 广播接收器。
  - 安装后持续流媒体期间（含一次真实 SCO 激活→释放周期）未再出现 `Output route check changed=true force=false` 的伪路由重建；A2DP 真正重建时仍正常出现 `force=true a2dp=false` 恢复流程。
- 构建产物：APK 19,807,080 B / SHA256 `932A96AAD44C24FD7353FEDE12FB7CF9348DC88CDEEBB41D81429B9CEA2E9C47`；Windows Setup 4,800,415 B / SHA256 `E6FB2D1F8EDD42AF1F266B5928B37A5B726BF8D174E12C3018DF37577CCB068E`；Windows portable 11,914,240 B / SHA256 `639E6E3849F3C5E088DF7C412B17303EDB405A6E5A0C4D38D79FB6C19FF73A76`；APK 签名 `CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`。

## 发布资产

- `AudioGo-3.7.2-Setup.exe` — Windows x64 安装程序
- `AudioGo-3.7.2-portable.exe` — Windows x64 便携版
- `AudioGo-3.7.2-android-arm64.apk` — Android 8.0+ ARM64，覆盖安装需与此前 AudioGo 使用同一发布签名

## 已知限制

- Android 14+ 禁止后台服务新增 `microphone` 类型，开机自启后若从未在前台打开过 AudioGo，自动麦克风需要等 App 回到前台一次（或用户点开通知）才能恢复后台采集。
- HyperOS 在低内存或锁屏清理时仍可能用 `killBackgroundUserProcessesWithAudioRecordPermission` 杀进程；建议在系统设置里给 AudioGo 关闭电池优化。进程被杀后 MediaSession 会随进程消失，重新打开 App 或点磁贴即可恢复。
- 蓝牙眼镜 HFP 抖动本身仍会让系统音频路由短暂抖动；本版只阻止 AudioGo 因 SCO 端点假变化而重建输出，不修改系统蓝牙配置。