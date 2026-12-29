# AudioGo 4.4 发布说明

发布日期：2026-12-29

> 修复 4.3 真机实测遗留的三个通知栏/系统媒体播放器交互问题：点通知栏媒体卡按钮后通知栏仍会收缩、暂停时划掉卡片 AudioGo 未退出或误伤/连带错误对象、暂停音乐后播放器卡片被 AudioGo 抢走且音乐暂停后媒体键回不到 AudioGo。协议无变化，可与 4.3/4.2 等旧版混连。

## 根因（2026-12-29 真机日志与源码对照）

1. **点通知按钮面板收缩**：4.3 把 `startForeground()` 改成同类型 `notify()`，但通知仍是带 `MediaStyle` 的前台通知，HyperOS 在点 MediaStyle 通知动作后仍会收起面板；半展开布局与全展开 QS 均可复现。
2. **划掉不关闭 / 暂停时被抢卡**：4.3 暂停时 AudioGo 仍保留带 `MediaStyle` 的暂停通知并保持 `MediaSession` 活跃，导致：① 暂停时独自占卡，左滑只是移除卡片、服务未走 `USER_DISMISS`（或需要再露 X 才删），AudioGo 与 PC 连接还在；② 暂停其他音乐 App 后其取消前台通知/暂停，系统 `MediaSessionStack` 回落到 AudioGo 的暂停卡，媒体键也随之归 AudioGo；③ BiliPai 等播放时虽然会排到前面，但 AudioGo 的 `scheduleMediaButtonReclaim()` 开头用 `isRunning` 拦截，暂停状态下“音乐停后回收媒体键”从未执行，且 `audioManager.isMusicActive` 在暂停后短暂残留 true 导致跳过回收。
3. **暂停归属**：用户要求播放器卡片与当前实际在播的 App 绑定：AudioGo 在播时卡片归 AudioGo，划掉就断开并退出；音乐 App 在播时卡片归音乐 App，划掉只停音乐、AudioGo 保留；暂停音乐后 AudioGo 不能顶替其卡片，且媒体键/眼镜双击要回到 AudioGo。对照 audio-share / Media3 行为。

## 修复

- **暂停让卡（yield）**（`NotificationUpdatePolicy.kt`、`GemaCastService.kt`）：新增纯策略 `shouldAttachMediaStyle(isPlaying, yieldedToOtherMedia)` 与 `shouldYieldPausedCard(isPlaying, alreadyYielded, hasActiveMediaPlayback)`。AudioGo 暂停/待命时用 `AudioManager.registerAudioPlaybackCallback` 监听 `activePlaybackConfigurations`，一旦检测到任何 `USAGE_MEDIA` 的其他 App 正在播放，置 `yieldedToOtherMedia=true`，通知去掉 `MediaStyle` 改为普通前台通知（保留标题、播放/暂停/断开动作、MediaSession、连接和眼镜双击），系统媒体卡只显示音乐 App；恢复播放 `applyPlayingState()` 时 `yieldedToOtherMedia=false` 收回 `MediaStyle` 卡片。`stopStreaming()`/`onDestroy()` 注销回调并清状态。
- **暂停后回收媒体键**（`GemaCastService.kt`）：`scheduleMediaButtonReclaim()` 仅判断 `isPlayingState || mediaSession == null`，不再被 `isRunning`（暂停时故意为 true）拦截；回调内无条件安排 600ms 后检查真实活跃播放列表（`activePlaybackConfigurations.any { usage == USAGE_MEDIA }`），不再依赖易残留的 `isMusicActive`；若仍有音乐在播记录 `reclaim skipped reason=... other_audio=true` 并跳过，音乐一停立即 `reclaim ok`，媒体按钮会话与眼镜双击回到 `GemaCastSession`。新增 `@Volatile mediaButtonReclaimTrackActive` 保护静音 AudioTrack 播放期间的回调时序，期间收到变化改为延迟 900ms 再评估，避免音乐在回收窗口内开始播放时漏掉 yield；`updatePlaybackState(false)` 与 `enterDormant()` 安排 450ms 后 `evaluatePausedYield()`；若正在永久焦点恢复则 `abortPermanentFocusRecovery("other media playing")`。
- **通知栏不收缩 / 划掉即关闭**：保留 4.3 的同类型 `notify()`、去掉 15 秒面板看门狗、`setOngoing(false)`、`setDeleteIntent(USER_DISMISS)`、1.5 秒 `Process.killProcess` 与 `MediaSessionStop -> USER_DISMISS` 路径；暂停让卡后通知不再是 `MediaStyle`，实测在半展开布局点击动作按钮面板保持展开；暂停独自占卡时左滑卡片触发 `USER_DISMISS`，PC 收到 `DISCONNECT`、1.5 秒后进程退出；音乐占卡时左滑+点 X 只移除音乐 App 通知并停其播放服务，AudioGo PID/服务/通知/连接保留。
- **版本**：内部 `4.4.0`（`version.txt`、`.release-please-manifest.json`、`Cargo.toml`、`Cargo.lock`、`gemacast-mobile/package.json`、`src-tauri/tauri.conf.json`），对外两位 `4.4`（NSIS `DisplayVersion`、Android `versionName`、README、CHANGELOG、Release tag `v4.4` 与资产名）。

## 验证

- **全量回归** `_tools\run-full-regression.ps1`：**11/11 PASS** —— Prettier 通过；ESLint 0 error / 1 个既有 `use-pull-to-refresh.ts:181` warning；TypeScript `tsc --noEmit` 通过；bun **355 tests / 777 expects** 通过；Vite 生产构建通过；cargo fmt 通过；clippy `-D warnings` 通过；cargo test **700 passed / 0 failed / 3 ignored**；Android aarch64 cargo check 通过；Gradle JVM **53 passed / 0 failed**（原 51 + 新增 `NotificationUpdatePolicyTest` 2：`mediaStyleIsDroppedOnlyWhenPausedAndYielded`、`pausedCardYieldsOnlyOnceToRealOtherMediaPlayback`）。
- **Windows 端**：`AudioGo-4.4-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.4.0`，SHA256 与 `AudioGo-4.4-portable.exe` 一致；卸载项 `DisplayVersion=4.4`；新进程 PID 20780（14:31:25 启动），手机重开后自动重连，`AudioSend` 持续 **200 packets/s**。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r AudioGo-4.4-android-arm64.apk` 成功，`versionName=4.4` / `versionCode=4004000`（release 签名 `CN=AudioGo`）。
- **交互真机验证**：
  - ① 展开 QS 与半展开通知栏点 AudioGo 暂停/播放按钮：截图确认面板保持完全展开不收缩，`dumpsys window` 的 `mCurrentFocus` 仍为 `NotificationShade`，图标即时切换，logcat `callback onPause -> STOP_STREAM`。
  - ② AudioGo 暂停且独自占卡时左滑卡片：`USER_DISMISS -> stopStreaming`，PC `WS Event sent {"type":"DISCONNECT"}`，1.5 秒后 PID 3529 退出；系统 2 秒后为 `AudioGoTileService` 重新拉起空进程（无 `GemaCastService`/通知/连接，属系统磁贴绑定）；重开 App 自动重连 200 packets/s。BiliPai 播放占卡时左滑并点 X：仅 BiliPai 通知消失、状态 `PAUSED`、其播放服务停止，AudioGo PID/服务/通知/连接均保留，媒体键回到 AudioGo。
  - ③ BiliPai 播放时 AudioGo 日志 `yield panel to other media reason=playback_changed paused=true usages=[1]`，通知变普通 FGS，通知栏只有 BiliPai 卡片，下方为 AudioGo 普通通知“已暂停（点播放或双击眼镜继续）”；BiliPai 暂停后无 AudioGo 暂停卡回落，`AudioGoMediaKey: reclaim ok reason=other_media_stopped`，约 0.6 秒内 `Media button session` 由 BiliPai 切回 `GemaCastSession`；`cmd media_session dispatch play` 把 AudioGo 恢复为 PLAYING，PC `AudioSend` 恢复 200/s，BiliPai 保持 PAUSED；期间 BiliPai 仍在播时记录 `reclaim skipped ... other_audio=true` 正确跳过。
- **边界**：BiliPai 暂停时会取消自身前台通知（`am force-stop com.apir.gemacast` 基线同样卡片直接消失），因此验证的是“不回落 AudioGo 且媒体键归 AudioGo”，其他保留自身通知的音乐 App 会留在自己卡片上；暂停时 `MediaSession` 仍保持 `active=true` 供眼镜双击唤醒；静音 AudioTrack 回收媒体键逻辑保留。

## 发布资产

| 文件                            | 大小         | SHA256                                                             |
| ------------------------------- | ------------ | ------------------------------------------------------------------ |
| `AudioGo-4.4-Setup.exe`         | 3,561,731 B  | `04D9080CDF02D1B74DB8F55740F1CE81DFE5BB005A5E5F45792D1E3D1EF32531` |
| `AudioGo-4.4-portable.exe`      | 8,899,584 B  | `4B67B6822E6D906A25643039ECBB3FF0C4846BBBA070DD32691369D193D6D191` |
| `AudioGo-4.4-android-arm64.apk` | 19,657,180 B | `06BC18DADC311C75F06F80B0D6AF550CA6A14747F47E8B5819C273452CD36455` |

`AudioGo-4.4-portable.exe` 与已安装的 `C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 完全一致。

GitHub PR：#55（head `956a798b1c79ac36ac8226ad2f4a9de977f91033`，CI Validation + Test Builds 共 **13 项**检查全部 success：Frontend Checks、Backend Checks (Windows PC)、Backend Checks (Android)、Windows desktop test build、Android arm64 test APK、Android API 31 x86_64 emulator install/launch/uninstall、Android API 36 x86_64 emulator install/launch/uninstall、Rust Dependency Audit、Release Resume/Rollback Safety、Release Signing Preflight Tests、Website Checks 等），squash 合入 main `0f6f22c8a707fd142ad3f3d7971b25ea291fbaf5`；annotated tag `v4.4` 指向该 commit。

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.4`（id `502001350`，latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）。