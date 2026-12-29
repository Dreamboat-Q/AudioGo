# AudioGo 4.3 发布说明

发布日期：2026-12-29

> 修复 4.2 实测的三个通知栏/媒体播放器交互问题：点通知按钮导致通知栏收起、暂停时划掉播放器卡片 AudioGo 没关闭、暂停的音乐播放器卡片被 AudioGo 抢走。协议无变化，可与 4.2/4.1 兼容混连。

## 根因（2026-12-29 真机日志与源码对照）

1. **点通知按钮面板收起**：`GemaCastService.startForegroundWithTypes()` 每次构建通知都无条件调用 `startForeground()`；播放/暂停、刷新通知都会走这里。HyperOS 上重复 `startForeground()` 重建 MediaStyle 通知会触发通知栏收起。另外 4.2 的看门狗每 15 秒重发一次通知，暂停/待命期间也会反复刷新。
2. **划掉播放器不关闭**：4.2 媒体通知设置 `setOngoing(true)` 且没有 `deleteIntent`；系统/HyperOS 媒体卡划掉只移除通知卡片，`GemaCastService`、Rust 播放器与 WebView 进程仍存活，Wi-Fi 回来或空闲自动重连还会再次连上电脑。对照 `_tools\audit-share` 的 Media3 `DefaultMediaNotificationProvider`：通知 `setOngoing(false)`、`setDeleteIntent(...COMMAND_STOP)`，暂停时退出前台并保留可划掉的暂停通知。
3. **暂停音乐被抢播放器卡片**：4.2 的 15 秒看门狗在 `dormant`/非播放状态仍调用 `reclaimMediaPanel()`，发布一个新的 `PAUSED` 状态（`audiogo_state_sequence` 递增）把 AudioGo 推到 `MediaSessionStack` 顶部；锁屏/解锁、耳机重连与 `MainActivity` 的 `service_connected`/`window_focus` 也会触发相同 reclaim。用户暂停音乐后，AudioGo 的轮询/亮屏把面板抢回自己，而 audio-share 不会。

## 修复

- **同类型通知原地更新**（`NotificationUpdatePolicy.kt`、`GemaCastService.kt`）：新增纯策略 `shouldCallStartForeground(foregroundShown, activeTypes, requestedTypes)`，只有首次或 FGS types 变化才 `startForeground()`；同类型更新改走 `NotificationManager.notify(NOTIFICATION_ID, notification)`。通知加 `setOnlyAlertOnce(true)`；播放/暂停按钮 PendingIntent 改为 `FLAG_IMMUTABLE`，disconnect/dismiss 加 `FLAG_UPDATE_CURRENT`。`stopMicrophoneForegroundIfIdle()` 与 `stopStreaming()` 退出前台时重置前台状态字段。
- **划掉即关闭**（`AudioGoProcessExit.kt`、`PlaybackStateReducer.kt`、`GemaCastService.kt`）：媒体通知改为 `setOngoing(false)` 并添加 requestCode 7 的 `setDeleteIntent`（`USER_DISMISS`）；`MediaSessionCompat.Callback.onStop()` 与 `USER_DISMISS` 都发送 `DISCONNECT`、`stopStreaming()`，再由 `AudioGoProcessExit.schedule(...)` 延迟 1.5 秒 `Process.killProcess` 彻底退出进程，避免残留 WebView 自动重连。`AudioGoTileService` 改为复用同一个退出工具；`MainActivity` 的 `cancelPendingProcessKill()` 语义保留（进入界面会取消待退出）。`PlaybackStateReducer` 将 `USER_DISMISS` 归约到 `STOPPED` + `DISCONNECT` + `cleanup=true`。
- **暂停不抢面板**（`NotificationUpdatePolicy.kt`、`GemaCastService.kt`）：删除 `MEDIA_PANEL_WATCH_MS` 15 秒看门狗、`scheduleMediaPanelReclaim()` 及 `SCREEN_OFF`/`USER_PRESENT` 的面板 reclaim；`reclaimMediaPanel()` 仅在 `shouldReclaimMediaPanel(isRunning, isPlayingState, sourceIdle)`（正在播放且非电脑静音）时执行，暂停/待命/休眠只打 `panel reclaim skipped ... not_playing` 日志并返回。`MainActivity` 的 `service_connected`/`window_focus` 仍可调用，但同样受保护；眼镜双击的静音 AudioTrack 按键路由 reclaim（`scheduleMediaButtonReclaim`）保留且不发布播放状态。`enterDormant()` 仅在 AudioGo 自己停止时保留原有一次 PAUSED 状态（眼镜双击仍可唤醒），不再定时重发。
- **版本**：内部 `4.3.0`（`version.txt`、`.release-please-manifest.json`、`Cargo.toml`、`Cargo.lock`、`gemacast-mobile/package.json`、`src-tauri/tauri.conf.json`），对外两位 `4.3`（NSIS `DisplayVersion`、Android `versionName`、README、CHANGELOG、Release tag `v4.3` 与资产名）。

## 验证

- **全量回归** `_tools\run-full-regression.ps1`：**11/11 PASS** —— Prettier 通过；ESLint 0 error / 1 个既有 `use-pull-to-refresh.ts:181` warning；TypeScript `tsc --noEmit` 通过；bun **355 tests / 777 expects** 通过；Vite 生产构建通过；cargo fmt 通过；clippy `-D warnings` 通过；cargo test **700 passed / 0 failed / 3 ignored**；Android aarch64 cargo check 通过；Gradle JVM **51 passed / 0 failed**（原 46 + 新增 `NotificationUpdatePolicyTest` 5；`PlaybackStateReducerTest` 同步补 `USER_DISMISS` 断言）。
- **Windows 端**：`AudioGo-4.3-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.3.0`，8,899,584 B，SHA256 与 `AudioGo-4.3-portable.exe` 一致；卸载项 `DisplayVersion=4.3`；开始菜单快捷方式 `%APPDATA%\Microsoft\Windows\Start Menu\Programs\AudioGo\AudioGo.lnk` 保留，Shell verb 仍含“从‘开始’屏幕取消固定(&P)”；新进程 PID 20912（12:26:52 启动），装好 4.3 手机后自动重连，`AudioSend` 持续 **200 packets/s**、`send_errors=0`、`expired_recv_frames=0`。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r AudioGo-4.3-android-arm64.apk` 成功，`versionName=4.3` / `versionCode=4003000`（release 签名 `CN=AudioGo`）；PID 23234、24470 两次启动均 `GemaCastService` 前台 `types=0x82`；方向锁保持 `accelerometer_rotation=0 / user_rotation=0 / lock 0`；无 FATAL/ANR。
- **通知状态（dumpsys）**：4.3 通知 flags 为 `ONLY_ALERT_ONCE|NO_CLEAR|FOREGROUND_SERVICE|SILENT`（4.2 的 `ONGOING_EVENT`、`NO_DISMISS` 已消失），`deleteIntent` 为 `PendingIntentRecord{... com.apir.gemacast startService ...}`，两个动作“暂停/断开连接”存在，`vis=PUBLIC`、`category=transport`。Android 13+ FGS 通知默认允许划掉，仅 `setOngoing(true)` 才不可划掉。
- **交互链路真机验证（`cmd media_session dispatch` 触发系统媒体键，非手指点按）**：
  - 播放中发 `pause`：4 秒内 `MediaSession` 变 `PAUSED`，PID 23234 与服务仍存活；等待 18 秒后 `PlaybackState.updated` 保持 `346322093` 不变，4.3 进程无任何 `panel reclaim reason=watchdog` 日志（logcat 里 15 秒看门狗日志只来自 4.2 旧进程 32065，12:34:55 后随覆盖安装消失），证明暂停后不再轮询重发通知/状态；发 `play` 后日志 `toggle -> RESUME`、`backend RESUME FORWARDED (seq=4)`，恢复 `PLAYING`，`AudioReceive` 200–202 datagrams/s、`missing=0`、`loss=0.0`、`queue_drops=0`。
  - 播放中发 `stop`（等价于系统媒体卡停止路径）：日志 `callback onStop -> DISMISS`，1.5 秒后 `AudioGoExit(23234): media_session_stop settled: exiting background process`，PID 与 `GemaCastService` 均消失；PC 同步记录 `HTTP POST /disconnect`、`ControlCommand::Disconnect`、`[Engine] Unsubscribe`，AudioSend 停止。重新打开 AudioGo 后 PID 24470 自动重连并恢复 200 packets/s；`deleteIntent` 走同一 `USER_DISMISS -> stopStreaming + AudioGoProcessExit` 路径，由 `PlaybackStateReducerTest` 与代码审阅覆盖。
- **未做的手指操作**：为避免抢用户前台/模拟点击，本轮没有用自动化手指点通知栏按钮或手划媒体卡；通知栏不收起依赖“同类型改 `notify` 不重复 `startForeground` + 去掉 15 秒看门狗”的机制验证与单测，卡片刻掉后实际退出服务由 `onStop` 等价路径真机验证，待用户日常点按/划掉确认观感。

## 已知边界

- 暂停（PAUSED/dormant）时 `MediaSession` 仍是 `active=true`，以便眼镜双击/通知“继续播放”能唤醒；本轮保证的是不再自动重发状态抢占面板。若 AudioGo 自己刚暂停，面板仍会显示 AudioGo 的暂停卡片；随后其他音乐 App 播放/暂停会凭自己的状态更新排到最前。真正断开/销毁时 `stopStreaming()` 仍会设 `session.isActive=false` 并释放 MediaSession。
- 划掉通知后 1.5 秒退出进程是硬退出；若用户马上再次打开 App，会取消待退出并正常冷启动。带自动麦武装时划掉播放器同样会退出，自动麦监听由系统/下次启动恢复（与磁贴停止语义一致）。
- 4.3 通知保留 `NO_CLEAR` 标志（前台服务/系统添加，防“清理全部”误清），但已无 `NO_DISMISS`；是否可划以 HyperOS 媒体卡实测为准。
- 4.2 的重复 datagram 统计（约 50% duplicate，但 missing=0、loss=0%）与开麦首帧 `dropped_frames=1` 边界保持原样，未在 4.3 改动。

## 发布资产

| 文件                            | 大小         | SHA256                                                             |
| ------------------------------- | ------------ | ------------------------------------------------------------------ |
| `AudioGo-4.3-Setup.exe`         | 3,561,356 B  | `9F32EDBE896B1F62DF09D20589A993A1EFC40116D4CA596470F40E405821BAB0` |
| `AudioGo-4.3-portable.exe`      | 8,899,584 B  | `ECDC28FD9C188E82DA3C4849D03BACECC39EEE5B863438E053873C4EBA149950` |
| `AudioGo-4.3-android-arm64.apk` | 19,657,200 B | `AA032DC3F0DF1154A5A842D3914655EDCFA7B79A37222755F96DDE61FDDD24DE` |

`AudioGo-4.3-portable.exe` 与已安装的 `C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 完全一致。

GitHub PR：#53（head `b87554a8fcff5e26191e11d50fbba2a9a07edde6`，CI Validation + Test Builds 共 **13 项**检查全部 success：Frontend Checks、Backend Checks (Windows PC)、Backend Checks (Android)、Windows desktop test build、Android arm64 test APK、Android API 31 x86_64 emulator install/launch/uninstall、Android API 36 x86_64 emulator install/launch/uninstall、Rust Dependency Audit、Release Resume/Rollback Safety、Release Signing Preflight Tests、Website Checks 等），squash 合入 main `8f63dec54e9e630f72c713b1ef11a80188943000`；annotated tag `v4.3` 指向该 commit。

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.3`（id `501893315`，latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）。
