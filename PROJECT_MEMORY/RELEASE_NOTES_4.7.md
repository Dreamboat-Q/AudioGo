# AudioGo 4.7 发布说明

发布日期：2026-12-30

> **修复**：暂停后 AudioGo 的播放器卡片不再被误判成“其他媒体”而退化成普通小通知；单独暂停时保留系统播放器暂停卡片与播放键，点卡片/通知回到主界面并自动恢复/重连；所有对外版本号（托盘、设置页、卸载项、Release/文件名）统一两位如 `4.7`；自动麦结束后必须确认蓝牙 SCO 真正退出才重建 A2DP 播放，避免残留通话窄带把背景音压成一卡一卡。

## 问题根因

- **暂停退化成小通知**：`GemaCastService.evaluatePausedYield()` 用 `activePlaybackConfigurations.any { USAGE_MEDIA }` 判断“其他 App 正在播”，但 AudioGo 自己暂停/静音回收轨的配置在 HyperOS 上会抖动约 450 ms，被误判成其他媒体；一旦 `yieldedToOtherMedia=true`，暂停期间一直撤掉 MediaStyle 且不恢复；`contentIntent` 只负责打开主界面，不带恢复动作；`MainActivity.reconnectOnAppOpen()` 不处理 Paused，`adoptActiveSession()` 又把后端暂停会话映射成 Connected，导致通知点了也不能自动连/恢复。
- **三位数版本号回潮**：PC 托盘 `display_version()` 只去掉末尾 `.0`，`4.6.2` 原样显示成 `4.6.2`；安卓设置页直接显示 `package.json` 的内部 semver。
- **自动麦后“人声清楚、背景音一卡一卡”**：PC 采集链路实测线性、无降噪/噪声门；当前 makeup gain `+20.7~+22.6 dB` 下 10 ms 帧峰值保护 500 帧中触发 0 次，排除限幅泵动；Opus 128k LowDelay/Music、无 DTX，PC 发送 200 packets/s、0 过期帧。时间线显示 PC 日志（UTC 12:00–12:01，本地 20:00–20:01）自动麦反向采集持续约 40 秒，恰好覆盖用户反馈时段；怀疑停麦后 HyperOS 残留蓝牙 HFP/SCO，而旧恢复闸门只看 `MODE_NORMAL + A2DP 出现在设备列表`，可能在 SCO 未退时重建 Oboe 输出/打开声音闸门，把播放绑到窄带 SCO，听感即“人声清楚、背景音效被切/被压”。真机 logcat 证据待插 USB 安装 4.7 后补测。

## 修复内容

- **暂停保留播放器卡片**：新增 `PAUSED_YIELD_SETTLE_MS=1000`、`PAUSED_YIELD_CONFIRM_MS=700`、`SELF_PLAYBACK_SUPPRESS_MS=2000`；`evaluatePausedYield()` 在暂停稳定期后仍要求其他 `USAGE_MEDIA` 配置连续存活 700 ms 才让出 MediaStyle；`updatePlaybackState(false)` 只在首次从播放进入暂停时重置计时；`isPlayingState` 改 `@Volatile` 并提供 `isPlayingNow()`。
- **点通知/卡片自动恢复重连**：通知与 MediaSession 的打开 Intent 统一用 `MainActivity.ACTION_OPEN_PLAYER`（`SINGLE_TOP`）；`MainActivity` 冷/热启动收到动作后清掉一次性 action，并在后台线程最多 20 次×400 ms 经 `.ipc_port` 重放 `TILE_START` 直到原生确认已恢复播放；`PlaybackController.start()` 合并并发恢复请求；`adoptActiveSession()` 把后端暂停会话映射为 `Paused` 而非 `Connected`，让 `TILE_START` 的恢复路径能生效。
- **公开版本号严格两位**：内部 semver `4.7.0`；PC 托盘/崩溃日志 `display_version()` 始终截取 `major.minor`（`4.6.2` → `4.6`、`4.7.0` → `4.7`）；安卓设置页新增 `displayVersion()` 使用同一规则；Android `versionName=4.7`、`versionCode=4007000`；NSIS `DisplayVersion=4.7`；Release/tag/资产名统一 `4.7` / `v4.7`。
- **自动麦后 SCO 路线守卫**：新增纯策略 `A2dpRoutePolicy`，A2DP 路由等待、提前开闸、profile 校验、旧版重连校验和输出设备重建全部要求 `scoOn=false`；检测到停麦后残留 SCO 时主动 `stopBluetoothSco()` + `clearCommunicationDevice()`（API<31 另设 `isBluetoothScoOn=false`）并等待释放；`mediaRestoreHeld` 期间 SCO 未退时延后 `OUTPUT_ROUTE_CHANGED` 并 220 ms 后重查；相关日志增加 `scoOn=`。新增 `A2dpRoutePolicyTest` 5 项 JVM 单测锁定各道闸门。
- 新增前端 `displayVersion` 测试、`PlaybackController` 并发 start 合并测试、`ConnectionController` 暂停会话接管测试；更新 Rust `display_version` 单测。协议与 4.6.x 兼容。

## 验证

- **全量回归**：`run-full-regression.ps1` **11/11 PASS** —— Prettier；ESLint 0 error/1 既有 warning；tsc；bun **364 pass / 808 expects / 38 files**；Vite build；rustfmt；clippy `-D warnings`；cargo test **703 passed / 0 failed / 3 ignored**（500+111+92）；Android aarch64 cargo check；Gradle JVM **69 tests / 0 failed**（含 `A2dpRoutePolicyTest` 5 项）。
- **Windows 4.7 构建与安装**：`AudioGo-4.7-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.7.0`、SHA256 与便携版一致，卸载项 `DisplayVersion=4.7`；启动后 PID 10196、`PriorityClass=AboveNormal`；手机自动重连，`[AudioSend] Window` 200 packets/s、`expired_recv_frames=0`、`expired_frames=0`、`max_queue_depth=0`；`HKCU Run` 自启保留。
- **Android 4.7 构建**：`AudioGo-4.7-android-arm64.apk` 18.76 MB，`versionCode=4007000` / `versionName=4.7`，release 签名 `CN=AudioGo`，内含 `assets/index.html`、hashed JS、`libgemacast_mobile_lib.so` 与 `libc++_shared.so`。
- **Android 真机验证（2026-12-30 22:21–22:25，Xiaomi 13 Ultra `b53cde2a`，小米 AI 眼镜 84D0）**：`adb install -r` 成功（versionCode 4007000 / versionName 4.7）；`MediaSession` 暂停时通知保持 `MediaStyle`、`actions=2`、锁屏媒体卡片显示播放键；`play`/`pause` 切换后暂停等 2.5 s 卡片仍保留；暂停时 `ACTION_OPEN_PLAYER` 触发 `MainActivity onNewIntent` → `start_audio_playback` → `PLAYING`。模拟 Windows `CABLE Output` 占用 5 s 触发自动麦：起麦前 `AudioGo output gate CLOSED`、`setCommunicationDevice bt_sco_hs`，停麦后 `stopBluetoothSco` → A2DP profile 重连 → `A2DP early gate open ... a2dp=true mode=0` → `A2DP profile verify ok=true ... scoOn=false` → `media restore hold released`，最终 `dumpsys audio` 为 `Bluetooth SCO on, requested:false, applied:false`、`mMode=0`、A2DP 在位，PC `AudioSend` 200 packets/s / `expired_recv_frames=0`。手机锁屏未解锁，设置页版本号未做目视截图；APK versionName=4.7、`displayVersion` 单测覆盖。

## 发布资产

| 文件 | 大小 | SHA256 |
| ---- | ---- | ------ |
| `AudioGo-4.7-Setup.exe` | 3,576,431 B | `313D104E531278E3753816948085E08E7D4B1047F1199957908F0A1983326C9D` |
| `AudioGo-4.7-portable.exe` | 8,933,376 B | `0490656480157EA267F07218370B939903F3C430526B5A1687509C673EFED8DD` |
| `AudioGo-4.7-android-arm64.apk` | 19,670,824 B | `D31FF7956146BABA77262891BE99532E913020B30E722120CE840B2F1709BFEA` |

归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.7\`。旧 `4.6.2\` 归档在 4.7 安装/归档完成并核对后已删除。

GitHub：PR #66 squash 合并 main `a4ec5d931d526751eee161f02d5a897624806869`（docs 记录 PR #67 合并 `d28322f85606ac33859323ee20c2e61c7d813a43`）；annotated tag `v4.7`（tag object `47b6bdcd45bde29ae557b00672ff98bb69b818ca`）；公开 Release id `503954917` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.7`（latest，draft=false，prerelease=false，三资产已上传且 API digest 与本地 SHA256 一致）。全量回归 `run-full-regression.ps1 -StrictClean` **11/11 PASS**（working tree clean，HEAD `a4ec5d9` 合并前对应提交 `e284987`；bun 364 tests / 808 expects、cargo test 703 passed / 3 ignored、Gradle JVM 69/0）。
