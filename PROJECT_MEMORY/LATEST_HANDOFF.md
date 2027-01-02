# AudioGo 交接记录（续）

## 2027-01-02（第七十四轮）— 4.14：根治停麦后偶发无声（系统音量静音 + A2DP 恢复 hold 泄漏）

- **用户反馈**：4.13 使用中“刚刚突然有一会儿没声了，我直接点了麦克风，说了几句话，再退出，麦克风就有声了”；要求按底层根因修，不补丁叠补丁、不引入历史新问题；已授权自行定方案。
- **取证**：PC `audiogo.log` 显示 20:10:37 最后一次麦克风会话握手仅 94 ms（走内置麦 fallback），20:10:43–20:57:01 推流持续约 200 包/秒、34 KB/s，正常；但该区间 PC 端没有任何 `/ws upgrade`、disconnect、WARN/ERROR（`VOLUME_CHANGED` 持续 + 心跳正常），说明是 Android 侧关闭 Rust 进程级输出门控后没有打开，同时路由重建被 hold 拦截。20:57:01 WebView WS 后两次手动麦结束恢复。
- **根因链**：
  - 旧 `MicrophoneMediaVolume`（与 `MediaVolumeRestorePolicy`）是独立于 `GemaCastService` 静态全局的 A2DP 恢复 hold；内置麦 fallback 仍调用 `muteForCapture()` 改系统 `STREAM_MUSIC=0`（HyperOS 分设备音量桶风险），停止依赖多阶段恢复线程。
  - `cancelPendingA2dpBounceForNewCapture()` 取消 20 s 安全释放 runnable 却没释放 `a2dpMediaRestoreHeld`；内置麦 fallback 不安排新释放，hold 永久 true；后续任何 A2DP 路由回调执行 `if (mediaRestoreHeld) muteMediaForA2dpRebuild(...)` → 关闭原生门控且无剩余定时器打开，直到下一次蓝牙麦开始/结束。
  - 同源漏洞：profile verify 连续失败无兜底（等 20 s 超时）；中途断麦/路由释放获取 hold 未统一计时；hold 期间 defer 的路由重建释放后不补发；门控提交与 `onDestroy` 竞态；OPEN 失败仍清标志。
- **修复**（提交 `48e70e0`，squash 合并 `fe94bf6b`）：
  - 删除 `MicrophoneMediaVolume.kt`、`MediaVolumeRestorePolicy.kt` 及旧 `MediaVolumeRestorePolicyTest.kt`；`MicrophoneCapture.kt` 每个采集 attempt 统一 `onMicOutputGateClose()`，内置麦/无蓝牙路线结束 `onMicOutputGateAbortOpen()`；蓝牙路线继续 A2DP 恢复后开门；`MicrophoneCuePlayer.kt` 删旧回调参数。
  - 新增 `A2dpRecoveryHold.kt`（generation 隔离 hold/release/isHeld，generation=null 显式无条件释放）与 `A2dpRecoveryHoldTest.kt`（3 个单测）；`GemaCastService.kt` 旧静态 hold 全部替换并按 generation 查询/释放。
  - 统一 `acquireA2dpRecoveryHold()`：关门控 + 首次设置 `a2dpHoldStartedAt` + 安排 20 s 安全释放；cleanup starting、route released、profile reconnect、route bounce 全部复用。
  - `scheduleA2dpProfileVerify` 最终失败、legacy verify 最终失败、等待超时均重建路由并 1.2 s 释放；新增 `outputRouteDeferredByHold`/`flushDeferredOutputRouteCheckAfterHold()` 在 hold 释放后补发 defer 的路由重建。
  - 门控加锁/`@Volatile` 串行 submit 与 `onDestroy`；OPEN 失败保留标志；`onCreate` 补发一次 `OUTPUT_UNMUTE_AFTER_MIC` 清旧进程残留；新增主线程看门狗（关闭只允许属于进行中的 capture 或 ≤25 s 当前 hold，超时强制释放并开门）；`onMicOutputGateAbortOpen` 显式释放当前代 hold。
  - 版本升至内部 4.14.0 / 对外 4.14 / Android versionName 4.14 / versionCode 4014000（`Cargo.lock` 同步）。
- **全量回归**：`run-full-regression.ps1 -StrictClean` **PASS**（HEAD `48e70e0`，clean）：Prettier、ESLint 0 error/1 既有 warning、tsc、bun 364/808 expects、Vite build、rustfmt、clippy `-D warnings`、cargo **710 passed/0 failed/3 ignored**、Android aarch64 cargo check、Gradle JVM **81/0**。
- **Windows 4.14.0**：`AudioGo-4.14-Setup.exe /S` exit=0；安装 exe 8,935,424 B SHA256 `A937E89CE2DC8851305A214662BD4A990DA4173DD2FDC6088E96EF2FEE24B880`，FileVersion/ProductVersion `4.14.0`；静默启动后 5 秒内手机 4.13 自动重连，`[AudioSend] Window` 198–202 packets/s、33.7–34.2 KB/s、`expired_recv_frames=0`、`max_queue_depth=1`。
- **Android 4.14**：APK 已构建并归档（`AudioGo-4.14-android-arm64.apk` 19,670,996 B `664FCDE8D39B310AB6BA3F1EF4D7EEC2E6C633DA9A142E5F1DAD2828C0002BEF`，`versionName=4.14`/`versionCode=4014000`，签名证书 `CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`），但本轮 `adb devices` 为空，尚未覆盖安装/真机复测；**待办：USB 可用后安装 4.14 并验证停麦、内置麦 fallback、A2DP 恢复链路不再无声**。
- **发布**：PR #83（聚合 `CI` success；Android arm64 test APK / Windows desktop test build 非必需检查当时仍 in_progress）squash 合并 main `fe94bf6bcf976bf5762ca9e5563101c9658333df`；annotated tag `v4.14`（tag object `4168bc90305042e85f6b38dcb37d448c5b6f65f7`）；Release id `507671434` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.14`（draft=false，prerelease=false，latest；三资产 API digest 与本地一致）；docs PR 另提。
- **归档**：`Downloads\doubao\AudioGo\4.14\`——Setup 3,577,309 B `31FED6F4C679CE8974639B32BE781CBAB92AEB8BDF6A729974F3A37881BBEE7C`；portable 8,935,424 B `A937E89CE2DC8851305A214662BD4A990DA4173DD2FDC6088E96EF2FEE24B880`；APK 19,670,996 B `664FCDE8D39B310AB6BA3F1EF4D7EEC2E6C633DA9A142E5F1DAD2828C0002BEF`。

## 2027-01-02（第七十三轮）— 4.13：收口 4.12 兜底、熄屏不再自动暂停、IPC 重放统一并提速

- **用户授权**：4.12 审计后用户表示“不用问我这些，你自己看，觉得怎么样好就怎么弄”；验收标准是① 不复发历史问题、不引入新问题；② 延迟越来越低、加载速度越来越快。
- **修复**：
  - `AudioGoLifecyclePolicy.shouldPauseOnMediaSessionStop(isRunning,isPlaying,screenInteractive)`：仅在亮屏且正在播放时暂停；熄屏 `onStop` 视为夜间/系统清理，忽略并补回通知，保持播放与 PID；亮屏 `onStop` 仍只暂停、不断开不退出。
  - `evaluatePausedYield` 的 5 秒兜底重查新增 `pausedYieldRestoreCandidateAt` 二次确认（`PAUSED_YIELD_CONFIRM_MS=700ms` + `scheduleMediaButtonReclaim` 内再次检查），其他媒体短暂暂停/切歌不提前恢复卡片；各状态重置点同步清候选时间。
  - `AudioGoTileService` overlay 门控改为 `requiresOverlayForTileBehindLaunch(sdkInt) = sdkInt >= 35`；Android 14 不再误要求 `SYSTEM_ALERT_WINDOW`。
  - 新增 `LocalIpc.kt` 统一磁贴热启动（2.5s）、通知点击（8s）、磁贴冷启动（10s）三份 UDP `TILE_START` 重放，轮询间隔 350/400/500ms → 120ms，daemon 线程；删除重复循环。
  - 新增进程级 `@Volatile playingNow`，`isPlayingState` setter 同步更新，`GemaCastService.isPlayingNowGlobal()` 供 `MainActivity.replayNotificationOpenResumeViaIpc` 使用；修复通知点击时服务绑定未就绪导致重放空转满 8 秒（之前实测 sent=67/8001ms，修复后 sent=2/244ms done=true）。
  - 更新 `AudioGoProcessExit.kt` 过时注释（只有亮屏主动划掉播放器卡片才安排退出）。
  - `AudioGoLifecyclePolicyTest` 更新为 5 个单测（含 API 34/35 overlay 门控、熄屏 onStop 不暂停）；版本升至 4.13.0 / 4.13 / 4013000，`Cargo.lock` 同步。
- **全量回归**：`run-full-regression.ps1 -StrictClean` **PASS**（HEAD `c487650`，clean）：Prettier、ESLint 0 error/1 既有 warning、tsc、bun 364/808 expects、Vite build、rustfmt、clippy `-D warnings`、cargo **710 passed/0 failed/3 ignored**（507+111+92）、Android aarch64 cargo check、Gradle JVM **83/0**。
- **真机（Xiaomi 13 Ultra `b53cde2a`，HyperOS 4/Android 17 SDK 37，`versionName=4.13`/`versionCode=4013000`）**：
  - 冷启动磁贴：`cold start: send behind without collapsing shade sdk=37 overlayRequired=true` → `MainActivity onCreate tileStart=true background=true`，清理旧任务 `ids=[29245] kept=29247`，`AudioGoTileReplay local IPC finished sent=14 elapsedMs=1771 done=true`，单任务 PLAYING。
  - 磁贴停止：`onClick running=true`，重复回调 `duplicate ignored deltaMs=3/25`，`disconnect_from_streamer` 无自动重连；热启动 `AudioGoTileWarm local IPC finished sent=3 elapsedMs=366 done=true`，不开界面恢复 PLAYING。
  - 熄屏 `cmd media_session dispatch stop`：`callback onStop ignored running=true playing=true screenInteractive=false`，PID `29210` 不变，PLAYING 持续；亮屏 stop：`callback onStop -> pause (never disconnect/exit)` → `STOP_STREAM` → PAUSED。
  - 通知点击恢复：暂停态 `ACTION_OPEN_PLAYER` 重放 `sent=2 elapsedMs=244 done=true` 恢复 PLAYING；真实点击 QS 播放器卡片后任务 `#29247` 置前，截图确认首页正常非白屏（显示已连接 5 GHz、`~43 ms 路径估算`、`30ms/3帧`）；暂停态截图为 AudioGo 系统媒体播放器卡片（无其他媒体时不消失）。
  - 未覆盖：Android 8–11 `singleInstancePerTask` 未真机验证；Android 14 overlay 门控未单独真机复测；真实抖音暂停/切歌瞬间的卡片恢复未做自动化连续截图。
- **Windows 4.13.0**：`AudioGo-4.13-Setup.exe /S` exit=0；安装 exe 8,935,424 B SHA256 `FAB13B627DE0CBA8530B58F325FB20FE73683301904AD0557485DA97661F6D43`，FileVersion/ProductVersion `4.13.0`；静默启动 PID 10528 `AboveNormal`；日志 `Auto makeup gain 24.1 dB`、`Low-level lift 16.0 dB`，`[AudioSend] Window` 198–202/s、33.5–34.6 KB/s、`expired_recv_frames=0`、`max_queue_depth=1`；手机端 200–202 datagrams/s、`missing=0`、`loss 0.0%`、`effective_target=3`、`skips=0`、`conceal_run=0`。
- **发布**：PR #80（聚合 `CI` success；Android arm64/Windows desktop 非必需检查当时仍 in_progress）squash 合并 main `ce420f3a7ac8f932e9f236d842bd43bb90062b33`；annotated tag `v4.13`（tag object `51a63e41d132d391baf17a4afc0e556a2de40449`）；Release id `507414166` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.13`（latest，draft=false，prerelease=false，三资产 API digest 与本地一致）；docs PR 另提。
- **归档**：`Downloads\doubao\AudioGo\4.13\`——Setup 3,577,687 B `37ECFC435A10757280354EB866E39A038C5E4938752EF9D0BE7A29760E192BC8`；portable 8,935,424 B `FAB13B627DE0CBA8530B58F325FB20FE73683301904AD0557485DA97661F6D43`；APK 19,671,084 B `4EEF71C05E83F6BA76E9BF5BB30EA7D16142D31EAD538D5C39360E4F76FF718E`（`CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`）。

## 2027-01-02（第七十二轮）— 4.12：修复通知栏播放器卡片、夜间自动退出、点通知白屏、快捷开关收栏与两个 GO

- **用户反馈（4.11 安装后）**：① 通知栏仍不是播放器卡片；② 晚上 App 好像自动关了；③ 刚开 App 再点通知白屏；④ 点通知按钮先收通知栏再启动；⑤ 眼镜两层声音（用户补充可能是自己开了抖音），同时最近任务里确实有 2 个 GO。
- **定位（logcat + 截图 + 编译期反编译系统逻辑）**：① 在播/暂停无其他媒体时已是系统媒体播放器卡片；13:22:59 暂停 AudioGo、13:23:01 日志 `yield panel to other media reason=paused paused=true usages=[1]`（对应抖音 USAGE_MEDIA），是 4.4 既定的暂停让出规则；② 01:55:05 `disconnect_from_streamer` → 1.5s 后 SIGKILL，`AudioGoProcessExit.schedule()` 唯一路径是 `MediaSession.Callback.onStop()`（或熄屏 USER_DISMISS/磁贴停止）；③ 13:23:06 点通知在 Launcher 任务 `#29067` 新建第二个 `MainActivity`（`NEW_DOCUMENT`，`tileStart=false`），与 `#29231` 两套 Tauri WebView 冲突，13:25:51 窗口重建后白屏；④ 实际是点 QS 磁贴冷启动，Android 15+ `BAL_BLOCK` 拦 `pending.send()` 后 1.2s 回退 `startActivityAndCollapse` 收栏弹界面；⑤ `singleTop` + `NEW_DOCUMENT` 产生 `#29067` 与 `#29231` 两个任务。
- **修复**：`GemaCastService.onStop` 播放中只 `pauseFromNativeControl()`（`STOP_STREAM`），暂停态忽略，不再 DISCONNECT/杀进程；熄屏 `USER_DISMISS` 忽略并补回通知，亮屏划卡片仍断开退出；磁贴停止不再杀进程；`evaluatePausedYield` 在 `yieldedToOtherMedia` 时每 5s `scheduleMediaButtonReclaim("yielded_recheck", 0)` 兜底恢复 MediaStyle；`AndroidManifest.xml` 改 `singleInstancePerTask`，`MainActivity` 用 `activeInstances` 集合 + `uiFocused`，`onCreate/onNewIntent` 调 `removeOtherAppTasks()` 清同包旧任务；`AudioGoTileService` 加 `TILE_CLICK_COALESCE_MS=800` 去重（HyperOS 一次点击回调约 3 次），overlay 已授权则 `pending.send()` 后台启动（超时 2s），未授权直接 `startActivityAndCollapse`；App 内一次性弹窗引导开「显示在其他应用上层」；新增 `AudioGoLifecyclePolicy.kt` + 4 个 JVM 单测。
- **全量回归**：`run-full-regression.ps1 -StrictClean` **PASS**（HEAD `56fd209`，clean）：Prettier、ESLint 0 error/1 既有 warning、tsc、bun 364/808 expects、Vite build、rustfmt、clippy `-D warnings`、cargo **710 passed/0 failed/3 ignored**、Android aarch64 cargo check、Gradle JVM **82/0**。报告 `_tools\full_regression_report.log`。
- **真机（Xiaomi 13 Ultra `b53cde2a`，HyperOS 4/Android 17，`versionName=4.12`/`versionCode=4012000`）**：开启 overlay 后冷启动磁贴 `cold start: overlay allowed; send behind without collapsing shade` → `MainActivity onCreate tileStart=true background=true` 55ms，QS 仍展开、top 为 Launcher、仅 1 任务且 PLAYING；停止去重日志 `duplicate ignored deltaMs=2/11`，`disconnect_from_streamer` 后 PID 不变、12s 无重连，再点磁贴 `warm start: sending TILE_START over IPC` 不开界面恢复 PLAYING；点播放器卡片（播放/暂停）均 `onNewIntent` 复用同任务，截图界面正常不白屏，暂停点卡片恢复 PLAYING；桌面图标 `onNewIntent` 同任务；`cmd media_session dispatch stop` 播放中只暂停（`callback onStop -> pause`、`STOP_STREAM`，无 DISCONNECT/杀进程、PID 不变、PAUSED、通知仍 MediaStyle），暂停态忽略；暂停无其他媒体时截图确认 AudioGo 播放器卡片；PC 重启后自动恢复 PLAYING，`AudioReceive` 200–202/s、loss 0.0%。
- **Windows 4.12 验证**：`AudioGo-4.12-Setup.exe /S` exit=0；安装 exe 8,935,424 B SHA256 `E5870851…659CCF`、FileVersion/ProductVersion `4.12.0`；PID 17804 AboveNormal；日志 `Auto makeup gain 24.1 dB`、`Low-level lift 7.7 dB`；`[AudioSend] Window` 199–200/s、约 34 KB/s、`expired_recv_frames=0`；PC 重启后手机自动重连 PLAYING。
- **发布**：PR #78（聚合 `CI` success；Android arm64/Windows desktop 非必需检查当时仍 in_progress）squash 合并 main `167dce91aad0cd5f00389cebff771b275bee16ba`；annotated tag `v4.12`（tag object `931795d0f510851f20706bd84cf083b0e24de05f`）；Release id `507323719` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.12`（latest，draft=false，prerelease=false，三资产 API digest 与本地一致）；docs PR 另提。
- **归档**：`Downloads\doubao\AudioGo\4.12\`——Setup 3,577,163 B `F304783D7DB4F3DFD1DB4AF6B643627FA7442213D1D19D9DDD5E0ADFC6D9FA21`；portable 8,935,424 B `E587085179A27DFBD63AA6A8A3EDE3BF9DF3534A54AD6CE0FC0DC45E0F659CCF`；APK 19,671,084 B `B94957E20EB4E98D6B40315BE57C90DD68F221653C99E724C38D4C4F57F6DEFE`（`CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`）。旧 4.11 归档和构建/临时文件清理见收尾记录。
## 2027-01-01（第七十一轮）— 4.11：只给低电平背景补 +16 dB，保持 4.10 整体人声增益

- **用户反馈**：4.10 下“还是有，还是没增益到”；主播把背景音调得比较小，电脑音响能听到但眼镜听不到；要求按实际最低 dB 调整“低频/低电平”的增益，明确不要调整体增益。此前第一版 4.11 曾把发送端 `TARGET_RMS 0.18→0.36`、`MAX_GAIN 16→32`（整体 +6 dB，等价于把 4.9 去掉的手机端 PC 匹配增益搬回发送端），本机安装后用户立即反馈“增益比之前大了，很明显大了，把它调回去”，随即恢复 4.10 安装并删除该方案分支；最终版本完全保留 4.10 的整体人声增益。
- **现场测量（20 秒 WASAPI 回环，电脑静音、滑块 26.7%）**：100 ms RMS p5 −68.2、p10 −67.9、p25 −66.4、p50 −64.1、p90 −39.9、p95 −37.6、p100 −35.2 dBFS（最低单帧 −71.1 dBFS）；说话段约 −35…−42 dBFS，不说话的游戏/背景段 −64…−71 dBFS（中位 −68，比人声低 25–30 dB）。安静背景频段：160–300 Hz −82.1 dBFS、20–160 Hz −83…−84 dBFS、300–4800 Hz 约 −85…−90 dBFS，呈偏低频的宽带低电平床；人声同样集中在 80–300 Hz（−52…−54 dBFS），所以抬低频会把人声一起抬闷，应按电平只补安静段。
- **修复**（`gemacast-core/src/stream/streamer/makeup_gain.rs`）：保持 `TARGET_RMS=0.18`、`MAX_GAIN=16`（+24 dB）不变；在既有慢速 AGC 与峰值保护后增加短时功率包络（10 ms 帧，起音 `LOW_LIFT_ATTACK_ALPHA=0.50`、释放 `LOW_LIFT_RELEASE_ALPHA=0.06` τ≈160 ms），对经 makeup 后的帧电平判定：RMS ≤ −38 dBFS 补满 `LOW_LIFT_MAX_DB=16.0` dB，−38…−24 dBFS 线性衰减到 0（≥−24 dBFS 不补）。现场约 −43 dBFS 的安静背景补到约 −27 dBFS；说话帧约 −14…−17 dBFS 额外增益 0 dB。Lift 仍按 `PEAK_CEILING=0.98` 的剩余峰值余量逐帧封顶。`capture_instance.rs` 新增 `[Capture] Low-level lift X.X dB` 日志（变化 ≥3 dB 且 ≥10 s 限频）。
- **单测/回归**：新增 `low_level_lift_restores_quiet_background_without_touching_speech`、`low_level_lift_never_crosses_peak_ceiling`，更新 `boost_never_exceeds_the_ceiling` 覆盖 makeup × lift；makeup 模块 14/14 通过。`run-full-regression.ps1 -StrictClean` **PASS**（HEAD `78f37c0`，clean；Prettier、ESLint 0 error/1 既有 warning、tsc、bun 364/808 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test **710 passed/0 failed/3 ignored**（507+111+92）、Android aarch64 cargo check、Gradle JVM **78/0**）。
- **发布**：PR #76（CI 聚合 `CI` success，Android arm64/Windows desktop 非必需检查当时仍 in_progress）squash 合并 main `85ed3a7ab9c782187362fd366efb17ba41714ce5`；annotated tag `v4.11`（tag object `31bae00fd50ce2f260eb304360bdcd0d37b23de8`）；Release id `506512486` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.11`（draft=false，prerelease=false，三资产 API digest 与本地一致）；docs PR 另提。
- **Windows 4.11 验证**：`AudioGo-4.11-Setup.exe /S` 退出码 0；安装 `C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.11.0`、SHA256 `C4267964…4396B` 与 portable 一致；启动 PID 21268 `AboveNormal`。现场日志 `[Capture] Auto makeup gain 24.1 dB`（与 4.10 相同）；`[Capture] Low-level lift` 安静段 15.5–16.0 dB、说话段 0.0–0.4 dB，过渡时见 3.0–14.4 dB 渐入；`[AudioSend] Window` 200 packets/s、34,000 B/s、`expired_recv_frames=0`。
- **Android 4.11 真机（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r` Success，`versionCode=4011000` / `versionName=4.11`，PID 22010 自动连接；`AudioReceive` 200–202 datagrams/s、约 34 KB/s、missing=0、loss 0.0%、queue_drops=0、最大交付间隔约 12–13.5 ms；`JitterMgr` 安静段 `avg_rms` 0.036–0.074（`max_rms` 0.076–0.245），说话段 `avg_rms` 0.146（`max_rms` 0.339），`conceal_run=0`、`floor_frames=0`。
- **归档**：`Downloads\doubao\AudioGo\4.11\`——Setup 3,577,083 B `83C0E9068859C7E078A2BAF5D820D7AA529B12F4EDFC98EAF2390118A9D2B268`；portable 8,935,424 B `C42679641CD0116FEA15C680C3B43B73BD71374297D747A7C92F3B0ECA64396B`；APK 19,671,088 B `5CA46FBE803E103708E998AB154BE4A59BD0FD563B9E51D87A6A5FEF864E47AD`（`CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`）。
- **教训**：用户说“没增益/降噪”不等于要整体变响；先按现场录音确认响度差在“电平段”而非整体，任何整体增益改动必须先避免动到人声基线（本次整体 +6 dB 被用户当场否定并撤回）。

## 2027-01-01（第七十轮）— 4.10：修复自动麦克风静默失效（长时间待机/热重连后）

- **用户反馈**：“麦克风有问题了，音频没问题！！！！”——4.9 升级后电脑应用使用虚拟麦克风时手机不自动开麦，播放正常。
- **现场定位**：电脑日志两次 `[AutoMic] CABLE Output in_use=true`（约 5–6 秒）但无任何 `[ReverseMic]` 连接；手机 4.9 PID 9297 仍在 `[AudioReceive] Window` 200 包/秒且 0 丢包，UDP `*:17879` 仍由 AudioGo 绑定、`GemaCast-AutoMi` 线程存活，但整套需求窗口零 `GemaCastMic` 日志。手工 UDP 17880 测试证明 PC→手机链路正常；手工向 17879 发正确 `PC_467fd...` beacon 也无反应；`am force-stop` + 重启后立即恢复，PC `[ReverseMic] Authenticated microphone client` → `Android microphone connected`。结论：并非权限/硬件/音频链路，而是自动麦监听器/状态机静默卡死且没有自愈和日志。
- **修复**：新增 `AutoMicHealthPolicy.kt`：已武装且 `isRunning && isPlayingState && !reconnecting` 时，连续 15 秒无有效心跳则重绑 UDP 17879（5 秒健康检查、至少 15 秒间隔）；`armFromServiceIfNeeded()` 在已武装时也调用 `listener.ensureRunning()`；监听线程死亡由健康检查重建。`AutoMicTransitions.arm` 在无活跃需求时清残留 `suppressed`，`armFromService` 重置 `pcDemand/autoStarted/suppressed`。`AutoMicDemandListener` 支持已配置 host IP 且 `PC_...` 身份时的 pcId 过期自愈（其他来源仍严格拒绝），并加绑定/重建、心跳变化、目标不匹配（限频）、需求收到/被抑制日志与 `lastAcceptedBeaconAtMs`。新增 8 项 JVM 单测（健康策略 4、监听器重启与 host 身份 2、状态转换 2），Gradle JVM 78/0。
- **依赖审计**：4.9 后新公告 `RUSTSEC-2026-0752`（zbus 5.19.2 D-Bus 死锁，修复 5.19.3）；`Cargo.lock` 仅将 zbus/zbus_macros 5.19.2→5.19.3，`cargo metadata --locked` 通过，PR #74 的 `Rust Dependency Audit` 与 `CI` 聚合均 success。
- **回归/发布**：`run-full-regression.ps1 -StrictClean` **PASS**（HEAD `6aaa3bf`，clean；Prettier、ESLint 0 error/1 既有 warning、tsc、bun 364/808 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test 708 passed/3 ignored、Android aarch64 cargo check、Gradle JVM 78/0）。PR #74 squash 合并 main `f6d8f714cf6a144535661cd2571e88bcc117b711`；annotated tag `v4.10`（tag object `6267974d79cede66d5ef139052fea91af0f22e8f`）；Release id `506191943` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.10`，三资产 API digest 与本地一致。
- **双端 4.10 验证**：Windows Setup `/S` 退出码 0，安装 `C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.10.0`、SHA256 与 portable 一致 `12B0FFC2…C0DEA`，PID 7516 AboveNormal，自动重连 `[AudioSend]` 200/s、≈34,000 B/s、`expired_recv_frames=0`。Android USB `b53cde2a` `adb install -r` Success，`versionCode=4010000`/`versionName=4.10`；启动 PID 10386，`Auto microphone armed ... pcId=PC_467...`，收到空闲心跳 `in_use=false ... epoch=1798780888144 seq=856`，16 秒无看门狗误重启；PC 占用 CABLE Output → 手机 `Mic demand beacon in_use=true ... seq=861` → `PC microphone demand received ... suppressed=false captureRunning=false` → `auto capture started` → `Bluetooth communication device selected Xiaomi AI Glasses 84D0` → `Microphone link authenticated before recorder start`；PC `Authenticated microphone client: 192.168.0.26:39438` → `Android microphone connected`，释放后手机 `auto capture stopped`。升级 PC 4.10 后双端再测：`[ReverseMic] Authenticated microphone client: 192.168.0.26:43370` → connected → disconnected early eof。
- **归档**：`Downloads\doubao\AudioGo\4.10\` Setup 3,576,726 B `49054B85…A0279`、portable 8,933,376 B `12B0FFC2…C0DEA`、APK 19,671,000 B `884C72AA…D6A5`（`CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`）。

## 2027-01-01（第六十九轮）— 4.9：修复大音量爆音/发噪、暂停播放器卡片丢失

- **用户反馈**：① 暂停后只显示普通通知“已暂停电脑音频 · 麦克风已开启”，要求保留带播放键的系统播放器卡片、点播放键直接恢复，不跳主界面；② “声音大了爆音”；③ 给出 B 站视频 `BV1284y1M7np`（“今天天气不错，先不死”｜tired-vietra cover）称“噪音很大，不知道是眼镜还是你的问题；之前用 share 常听没发现”。
- **视频/现场取证**：源音轨（B站 30280 AAC 135 kbps → 48 kHz f32）RMS 约 −16 dBFS、峰值 −3.5 dBFS、无削波，1% 最安静 10 ms 帧约 −63 dBFS；播放时 PC 系统静音、WASAPI 回环 6 秒 RMS −35.5 dBFS / 峰值 −19.7 dBFS，日志 `Auto makeup gain 18.8~22.6 dB`（最高 24.1 dB）把节目归一化回热电平。旧版手机 `VolumeMix` 再按 `pc_level 0.295 / REFERENCE_PC_LEVEL 0.13215 = 2.23×`（+7 dB）二次放大，峰值 0.98×2.23≈2.2 被 `soft_limit` 压入非线性/削波区；同一实测信号 1.0× 时 RMS 0.18、无硬限幅样本。叠加 4.8 去掉噪声门后安静段底噪不再被丢弃，与 audio-share（无 makeup gain，同等 PC 滑块下整体约 −19 dB 更轻）听感差异明显。
- **音频修复**：`gemacast-mobile/src-tauri/src/services/audio/volume.rs` 的 `MAX_PC_MATCH_MULTIPLIER` 3.0 → 1.0（PC 滑块低于参考值仍按比例减小，高于参考值不再二次放大，需更响用手机/眼镜音量键）；更新 7 项单测（含 `matching_multiplier_is_capped` 断言 1.0）。`gemacast-core/src/stream/streamer/makeup_gain.rs` 的逐帧峰值保护新增 `peak_scale` + `PEAK_RELEASE_ALPHA=0.18`（10 ms 帧，tau≈50 ms）：瞬态立即压到 `PEAK_CEILING=0.98`，之后平滑指数释放，不再每帧硬压又弹回；慢速增益状态不变。新增 `peak_guard_releases_smoothly_and_never_exceeds_the_ceiling` 单测。
- **暂停卡片修复**：`NotificationUpdatePolicy.shouldRestorePausedMediaStyle(isPlaying, yieldedToOtherMedia, otherMediaPlaying)`；`GemaCastService.scheduleMediaButtonReclaim` 在其他媒体停止后清除 `yieldedToOtherMedia`/`pausedYieldCandidateAt` 并 `buildAndShowNotification()` 重建带 MediaStyle 的暂停通知（不重新发布暂停 MediaSession；reclaim 恢复媒体键路由并刷新通知）；新增策略单测。
- **版本/回归**：内部 `4.9.0` / 对外 `4.9`（version.txt、Cargo workspace/lock、manifest、package.json、tauri.conf.json、NSIS `DisplayVersion=4.9`、CHANGELOG）；开发分支 `fix/4.9-audio-headroom-and-paused-card` 提交 `b207b08`；`run-full-regression.ps1 -StrictClean` **PASS**（working tree clean）：Prettier、ESLint 0 error/1 既有 warning、tsc、bun 364 pass/808 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test **708 passed/0 failed/3 ignored**（505+111+92）、Android aarch64 cargo check、Gradle JVM **70 tests/0 failed**。首次回归前端 4 项因依赖目录已按收尾规则清理报 `bun: command not found`，`bun install --frozen-lockfile` 后重跑通过。
- **发布**：PR #71 squash 合并 main `0fdc05f1a1b2d27b19c603a0316e6da2b1bd2f4d`（与构建提交 `b207b08` 树差异为空）；annotated tag `v4.9`（tag object `3a471d57c91949a727baa12f88572ef26da64aec`）；公开 Release id `505625669` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.9`（draft=false，prerelease=false，三资产 API digest 与本地一致）。
- **构建/归档**：`Downloads\doubao\AudioGo\4.9\`——Setup 3,576,583 B `ACB3C4617966E22696CE8BF4C49D43F945DD513CEDD4780242C0A6029B419041`；portable 8,933,376 B `044CAF85BD6AF9D2C14E43DC8CF9A990FC88E7B7C7DCC87E56AA7BD3C85838A2`；APK 19,670,972 B `82E451D355FA5B506878C1B0871E29301B9547EA322010F91F83268F26851743`（`versionCode=4009000/versionName=4.9`，签名 `CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`，含 UI/两个 `.so`）。
- **Windows 安装与运行**：Setup `/S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.9.0`，SHA256 与 portable 一致；安装器未自动拉起，手动启动后 PID 24940 `AboveNormal`，自动重连 `[AudioSend]` 200 packets/s、`bytes≈34,000/s`、`expired_recv_frames=0`。
- **Android 真机验证（已完成）**：USB `b53cde2a` `adb install -r` Success，`versionCode=4009000` / `versionName=4.9`，PID 9297 自动重连，`[AudioReceive]` 200 datagrams/s、≈34,000 B/s、missing=0、loss 0.0%、queue_drops=0、max_delivery_gap≈12.6 ms。暂停后通知保持 `actions=2` + `android.template=Notification$MediaStyle`（文本“已暂停（点播放或双击眼镜继续）”）；通知栏系统播放器卡片显示 AudioGo 实时音频与播放键，`input tap 720 1489` 点播放键 → `AudioGoMediaKey: callback onPlay -> RESUME` → `backend RESUME FORWARDED (seq=7)` → `SYNC_PLAYING` → `PLAYING(3)`，`topResumedActivity=Launcher` 未打开 MainActivity。BiliPai 播放时暂停的 AudioGo 日志 `yield panel to other media reason=playback_changed paused=true usages=[1]` 且 AudioGo 通知失去 MediaStyle；暂停 BiliPai 后日志 `paused card restored reason=other_media_stopped` + `reclaim ok reason=other_media_stopped`，MediaStyle 暂停卡片与系统播放器卡片恢复，再点播放键 `RESUME FORWARDED (seq=11)` → `SYNC_PLAYING`，前台留在 BiliPai 未打开 AudioGo。该机 `input tap` 有注入指针残留，测试每次点击前需 `input motionevent CANCEL 500 500`（非 App 问题）。

## 2026-12-31（第六十八轮）— 4.8：修复低电脑音量下安静节目被当静音丢弃（噪声门）

- **用户反馈**：“只要我的音量开得够小，就会有自动降噪的效果，低于一定 dB 的声音不播；主播打游戏不说话时游戏音一断一断”；电脑保持静音（眼镜/手机出声），系统音量滑块约 10%→5.6%。
- **根因（现场日志 + 代码三处阈值叠加）**：① `AutoMakeupGain::process` 原在帧 RMS < `SILENCE_RMS=0.0005`（−66 dBFS）时提前 `return self.gain`，既不更新包络也不把当前 +21.6~24.1 dB 增益乘回安静帧；② `AudioFrameEncoder` 在 RMS < `0.0001`（−80 dBFS）时整帧替换成 1 字节 `FORMAT_SILENCE`（整包 9 B 纯零），连续 5 秒触发 `SourceIdleDetector`；③ `jitter::consts::SILENCE_RMS=0.005`（−46 dBFS），抖动缓冲把仍可听的安静背景用于静音快进丢包、补零和 VAD 相关性旁路。4.7 现场 16:03:13Z `[AudioSend] Window packets=200 bytes=1800`，重启前 1200 个 1 秒窗口有 705 个 `bytes<=2500`，末尾样本 `1800/1800/1800/1800/1782/1818`。
- **修复**：`makeup_gain.rs` 将 `SILENCE_RMS` 改名 `ENVELOPE_HOLD_RMS=0.0005`，只冻结包络测量，当前增益仍乘到每一帧；新增 `INIT_FLOOR_RMS=1.0e-6`（≈−120 dBFS）仅跳过数字零；新增 `quiet_background_receives_the_active_gain_without_moving_the_envelope`、`digital_silence_is_not_amplified_or_measured`、端到端 `low_volume_quiet_background_is_transmitted_instead_of_marked_silent` 单测。`encode.rs` 改 `SILENCE_MARKER_MAX_RMS=0.0`、`is_silence = rms <= 0.0`，仅精确数字零发 `FORMAT_SILENCE`，新增 `a_single_nonzero_sample_breaks_the_silence_marker`。`jitter/consts.rs` 将 `SILENCE_RMS` 降至 `0.00005`（−86 dBFS），同步更新 `manager.rs`/`timescale.rs`/`decoder.rs` 注释并新增 `quiet_program_should_keep_the_correlation_gate`。协议不变，4.8 与 4.7 兼容。
- **版本/全量回归**：内部 `4.8.0` / 对外 `4.8`（`version.txt`、Cargo workspace/lock、`.release-please-manifest.json`、`gemacast-mobile/package.json`、`tauri.conf.json`、NSIS `DisplayVersion=4.8`、CHANGELOG）。开发分支 `fix/low-volume-silence-gate` 提交 `4788483`；`_tools\run-full-regression.ps1 -StrictClean` **11/11 PASS**：Prettier；ESLint 0 error/1 既有 warning；tsc；bun **364 pass / 808 expects**；Vite build；rustfmt；clippy `-D warnings`；cargo test **707 passed / 0 failed / 3 ignored**（504+111+92）；Android aarch64 cargo check；Gradle JVM **69 tests / 0 failed**。
- **发布**：PR #69 `https://github.com/Dreamboat-Q/AudioGo/pull/69` squash 合并 main `1b2f58e82e5180d8ede36beb17be5058ef0ce609`；annotated tag `v4.8`（tag object `0ebf7f13783c0376bdf9d0b89b08b16988a55892`）；公开 Release id `504229574` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.8`（draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）。
- **构建/归档**：`Downloads\doubao\AudioGo\4.8\` 三资产——Setup 3,576,348 B `88E997449DF45247594BC071AD75E1EAB15821C369C9153F4BD2824A6503B9AF`；portable 8,933,376 B `E78EE581E70436A95B656CAB7E82FECBE04C8DC5C47F65E8AF91123CAEE46E8D`；APK 19,670,904 B `5521F24F00E5D04AE8EA1310971F613D643B0D0EE37D452D76654C1061AF5C0C`（`versionCode=4008000` / `versionName=4.8`，release 签名 `CN=AudioGo`，含 UI/两个 `.so`）。
- **Windows 4.8 安装与现场验证**：Setup `/S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.8.0`，SHA256 与 portable 一致；`HKCU Run` 自启保留，启动后 PID 17852 `AboveNormal`。现场系统静音、滑块 10.078%→5.6%，`Auto makeup gain 24.1 dB`；重启后 1 秒 `[AudioSend] Window` **0 个全静音标记窗口**（`bytes == packets×9`），最低 `bytes=2400`（200×12 B，Opus 3 字节静音帧，非 9 字节 `FORMAT_SILENCE` 标记），播放期间在 5.6% 滑块下仍有完整 34,000 B/秒窗口，`expired_recv_frames=0`；2:24Z 现场窗口 `2400→16782→34000→18038→2400`，不再出现 4.7 的整秒 1800 B 纯零标记。
- **Android 4.8 真机安装与验证**：用户插 USB 后 `adb devices` 识别 `b53cde2a`，`adb install -r` 成功（versionCode → `4008000`，versionName `4.8`）。启动自动重连，MediaSession `PLAYING`（`来自电脑的实时音频`）；HOME 后 `GemaCastService` 前台 `isForeground=true types=0x00000082`、通知保留两个动作。4.8 手机日志 `[AudioReceive] Window` 收到 34,000 B/秒完整窗口，`observed_sequence_missing=0`、`loss=0.0%`、`window_queue_drops=0`、最大交付间隔 16.7 ms；PC 4.8 与手机 4.8 同版运行，当前正常。
- **收尾**：4.8 源码、发布、Windows 静默安装、Android 真机安装验证全部完成；`go.md`/`todo.md`/`done.md` 已回写；旧 `4.7\` 归档、构建产物、依赖目录、回归/临时日志与旧发布脚本已清理（保留 `4.8\` 三资产、源码、脚本、项目记忆）。

## 2026-12-30（第六十七轮）— 4.7：暂停保留播放器卡片/通知自动恢复、两位版本号、自动麦后 SCO 路线守卫

- **用户反馈**：① 暂停不应退化成普通小通知，应像 audio-share 一样保留播放器卡片，点卡片即可恢复；此前点通知只进主界面且不能自动连；又出现三位数版本号 4.6.2。② 现场反馈“眼镜里主播人声清晰、游戏背景音一卡一卡，怀疑开了降噪”，同时开着音响/耳机/眼镜。
- **暂停卡片根因**：`GemaCastService.evaluatePausedYield()` 用 `activePlaybackConfigurations.any { USAGE_MEDIA }`，把自身暂停/静音回收轨在 HyperOS 上约 450 ms 的配置抖动误判成其他媒体；`yieldedToOtherMedia=true` 后暂停期间一直撤掉 MediaStyle 不恢复；`contentIntent` 只开 Activity 不带恢复动作；`MainActivity.reconnectOnAppOpen()` 不处理 Paused；`adoptActiveSession()` 把后端暂停会话映射成 Connected 导致 `TILE_START` 被忽略。
- **暂停卡片修复**：`PAUSED_YIELD_SETTLE_MS=1000`、`PAUSED_YIELD_CONFIRM_MS=700`、`SELF_PLAYBACK_SUPPRESS_MS=2000`；其他 `USAGE_MEDIA` 配置必须连续存活 700 ms 才让出 MediaStyle；`isPlayingState` 改 `@Volatile` + `isPlayingNow()`；`playerOpenIntent()` 给通知/MediaSession 统一设 `MainActivity.ACTION_OPEN_PLAYER`（`SINGLE_TOP`）；`MainActivity` 冷/热启动消费一次性 action 后后台最多 20×400 ms 经 `.ipc_port` 重放 `TILE_START` 直到原生 `isPlayingNow()`；`PlaybackController.start()` 合并并发恢复请求；`adoptActiveSession()` 把后端暂停会话映射为 `Paused`。
- **两位版本号**：内部 `4.7.0`；PC `display_version()` 改为始终截取 `major.minor`（`4.6.2`→`4.6`、`4.7.0`→`4.7`）；新增安卓 `src/core/display-version.ts` 并在设置页使用；NSIS `DisplayVersion=4.7`；Android `versionName=4.7/versionCode=4007000`；Release/tag/资产名 `4.7`/`v4.7`。
- **背景音一卡一卡调查**：PC 采集线性无降噪/噪声门；当前 makeup gain +20.7~+22.6 dB 下 10 ms 帧峰值保护 500 帧触发 0 次（排除限幅泵动）；Opus 128k LowDelay/Music 无 DTX；PC `AudioSend` 200 packets/s、`expired_recv_frames=0`、`expired_frames=0`、`max_queue_depth<=1`；本地时间 20:00–20:01 自动麦反向采集约 40 s，正好覆盖反馈时段；怀疑停麦后 HyperOS 残留 HFP/SCO，而旧闸门只看 `MODE_NORMAL + A2DP listed`。已加 `A2dpRoutePolicy`（5 项 JVM 单测），A2DP 等待/提前开闸/profile 校验/旧版重连校验/输出设备重建均要求 `scoOn=false`；检测到残留 SCO 主动 `stopBluetoothSco()` + `clearCommunicationDevice()`（API<31 另设 `isBluetoothScoOn=false`），`mediaRestoreHeld` 时 SCO 未退则延后 `OUTPUT_ROUTE_CHANGED` 并 220 ms 重查；日志加 `scoOn=`。真机 logcat 证据待插 USB 安装 4.7 后补测。
- **全量回归**：`run-full-regression.ps1` **11/11 PASS** —— Prettier；ESLint 0 error/1 既有 warning；tsc；bun **364 pass / 808 expects / 38 files**；Vite build；rustfmt；clippy `-D warnings`；cargo test **703 passed / 0 failed / 3 ignored**（500+111+92）；Android aarch64 cargo check；Gradle JVM **69 tests / 0 failed**（含 `A2dpRoutePolicyTest` 5 项）。期间补齐本地被清理的 Tauri 生成物 `gen/android/app/src/main/java/com/apir/gemacast/generated/`（gitignored，从 `tauri android build` 重新生成后复制）。
- **构建/安装**：Windows `build-nsis.ps1` 成功（`Audio-Go.exe` FileVersion/ProductVersion `4.7.0` 8,933,376 B SHA256 `04906564…FED8DD`；Setup 3,576,431 B SHA256 `313D104E…326C9D`）；Setup `/S` 退出码 0，`Program Files\Audio-Go\Audio-Go.exe` SHA256 与便携版一致、卸载项 `DisplayVersion=4.7`、HKCU Run 保留，启动 PID 10196 `PriorityClass=AboveNormal`，手机自动重连 `AudioSend` 200 packets/s / `expired_recv_frames=0`。Android `build-android.ps1` 成功，APK 19,670,824 B SHA256 `D31FF795…09BFEA`，`versionCode=4007000/versionName=4.7`，release 签名 `CN=AudioGo`，含 UI/两个 `.so` 且与 release `.so` 字节一致。三资产已归档 `Downloads\doubao\AudioGo\4.7\`。
- **待办/发布（已收尾）**：PR #66 squash 合并 main `a4ec5d931d526751eee161f02d5a897624806869`；annotated tag `v4.7`（tag object `47b6bdcd45bde29ae557b00672ff98bb69b818ca`）；公开 Release id `503954917` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.7`（latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）；全量回归 `-StrictClean` **11/11 PASS**（working tree clean，HEAD `e284987`，对应合并后 `a4ec5d9`）。首次 StrictClean 因 `target` 中 Tauri 临时构建残留导致 rustc rmeta ICE (`no entry found for key`)，`cargo clean -p gemacast-mobile` 与 `--target aarch64-linux-android` 清缓存后重跑通过；非代码/版本问题。旧 `4.6.2\` 归档已删，构建缓存/日志/临时文件已清。
- **Android 真机补装与实测（22:21–22:25）**：用户插 USB 后 `adb devices` 识别 `b53cde2a`，`adb install -r` 成功（versionCode 4006002 → 4007000、versionName `4.7`）。启动后 MediaSession `PAUSED`，通知 `actions=2` + `android.template=Notification$MediaStyle`，锁屏截图看到 AudioGo 媒体播放器卡片和播放键；`cmd media_session dispatch play` → `PLAYING`；`pause` 后等 2.5 s → `PAUSED` 且通知仍为 `MediaStyle`/`actions=2`（没有退化成小通知）。`PAUSED` 时发送与通知 `contentIntent` 同款的 `com.apir.gemacast.action.OPEN_PLAYER`（`-f 0x20000000`）→ `MainActivity onNewIntent tileStart=false` → `[Cmd] start_audio_playback` → MediaSession `PLAYING`（点卡片/通知自动恢复重连）。
- **自动麦后 SCO 路线真机实测**：用 Python `sounddevice` 占用 Windows `CABLE Output` 5 秒触发 `[AutoMic] Virtual microphone demand changed in_use=true` → 手机 `PC microphone demand -> auto capture started`、`AudioGo output gate CLOSED before Bluetooth SCO handshake`、`setCommunicationDevice bt_sco_hs`、`Mic cue ready/stopped`；停止采集后 `in_use=false` → `stopBluetoothSco` → `A2DP profile disconnect/connect` → `A2DP route ready ... rebuilding output` → `A2DP early gate open ok=true ... a2dp=true mode=0` → `A2DP profile verify ok=true ... a2dp=true mode=0 scoOn=false` → `A2DP media restore hold released`；最终 `dumpsys audio` 显示 `Bluetooth SCO on, requested:false, applied:false`、`mMode=0`、`bt_a2dp` 设备在位，PC `[AudioSend] Window` 恢复 200 packets/s、`expired_recv_frames=0`。测试中眼镜 AVRCP 发 `Play push received` 时按既有“眼镜按键切换”逻辑暂停 AudioGo；测试后已再发 `OPEN_PLAYER` 恢复 `PLAYING`。手机锁屏未解锁，设置页版本号未做目视截图；已装 APK `versionName=4.7`，`displayVersion` 单测覆盖 `4.7.0`→`4.7`。
- **收尾**：4.7 源码、发布、Windows 安装、Android 真机验证全部完成；`docs PR #67` 合并 main `d28322f85606ac33859323ee20c2e61c7d813a43`；todo 4.7 项已搬 done；无待改源码/待发版。

## 2026-12-30（第六十六轮）— 4.6.2：电脑重启/退出不再导致手机自动暂停（仅断 Wi-Fi 才休眠）

- **用户反馈**：“之前不是说‘不暂停’吗？不要自动暂停；音频全天开着，只有断 WiFi 才关。刚刚我把电脑重启了，它就自动暂停了。”
- **根因**：电脑重启时播放链路断开 → JS `linkLost()` 无条件 `kill_playback()` → Rust `teardown_for_link_loss(PlaybackState::Paused)` → Android `applyPausedState()` 释放唤醒/组播/Wi-Fi 锁并把 MediaSession 置 PAUSED；虽保留 `last_route`/`play_intent`/`auto_resume_pending`，但锁释放后锁屏下 CPU 休眠会延迟/阻止 Presence 自动恢复。另 30 秒 Presence 心跳超时 `streamerTimedOut` 在 Connected/Playing 时直接 `killPlayback()` 并弹超时错误。
- **修复**：新增 `PlaybackState::Reconnecting` + Tauri `enter_pc_reconnect`；Rust `teardown_for_link_loss(reconnect_state)` 拆失效流但保留 `last_route`/`play_intent`/`auto_resume_pending`；Android `SYNC_RECONNECTING` → `applyReconnectingState()` 保持 FGS、wake/multicast/Wi-Fi 锁和 MediaSession PLAYING，通知显示“正在自动重连…”，暂不持有音频焦点，电脑回来后 Rust Presence 自动恢复并切回 `Playing`。仅 `NetworkController` 在 `wifiAvailable=false` 调 `linkLost('wifi')` → `kill_playback()` → PAUSED/dormant；PC 链路断开（默认 `pc`）与 Connected/Playing 的 Presence 心跳超时都走 `linkLost('pc')` 热重连（不调用 `kill_playback`、不弹错）。热重连中显式暂停由 `stop_audio_playback` 在无会话但 `auto_resume_pending=true` 时清除意图并同步 PAUSED。
- **测试**：Rust 新增 `pc_link_loss_keeps_hot_reconnecting_state_and_auto_resumes`、`explicit_pause_during_hot_reconnect_cancels_auto_resume`；Kotlin `PlaybackStateReducerTest` 覆盖 `SYNC_RECONNECTING`；TS 更新/新增 connection-controller 的 PC/Wi-Fi link-loss、streamer-timeout 热重连与 network-controller 热重连保持/断 Wi-Fi 关闭用例。
- **版本/构建**：内部 `4.6.2`，Android `versionCode=4006002/versionName=4.6`；Windows Setup 3,576,170 B `CEADA07B…FB0B15`、portable 8,933,376 B `3E4C245F…A42976`、APK 19,670,792 B `65ADA4F1…FA4F6B3`，已归档 `Downloads\doubao\AudioGo\4.6.2\`。
- **验证（截至更新电脑）**：bun 359 pass / 0 fail；cargo workspace test 703 pass / 0 fail / 3 ignored（500+111+92）；Gradle JVM 64/0；Android aarch64 check、clippy、Prettier/ESLint/tsc/Vite build 通过；Windows Setup `/S` 退出码 0，`Program Files\Audio-Go\Audio-Go.exe` 4.6.2 SHA256 与便携版一致、PID 19412 `AboveNormal`，启动后手机自动重连、`AudioSend` 200 packets/s、`expired_recv_frames=0`。
- **Android 真机补装与实测**：用户重新插 USB 后 `adb devices` 识别 `b53cde2a`，`adb install -r` 成功（versionCode 4006001 → 4006002，versionName 4.6）。实测 PC 端退出再启动（Wi-Fi 在线）：17:51:52 手机日志 `PC link lost — hot reconnect (resume_on_return=true, state=Reconnecting)`、`SYNC_RECONNECTING`，`GemaCastService` `isForeground=true`、MediaSession `PLAYING`、日志 `abandonAudioFocus`（不暂停）；17:52:01 锁屏 `mWakefulness=Dozing`，17:52:03 重启 PC AudioGo，17:52:07 `Auto-resume: rebuilding session...`、17:52:08 `Auto-resumed playback from remembered route`、`SYNC_PLAYING`，PC `[AudioSend] Session started target=192.168.0.26`、200 packets/s、`expired_recv_frames=0`；全程屏幕保持 `Dozing`，锁屏自动恢复成功。测试后已唤醒手机（`mWakefulness=Awake`），PC 4.6.2 PID 19092 `AboveNormal`，双端 4.6.2 正常串流。
- **发布**：PR #63 squash 合并 main `c065902f21c7e83a8aed26d80e639544891ffb92`；annotated tag `v4.6.2`（tag object `ac8c1e48a906b53a931c66b8e86e755ff9f6f42f`）；公开 Release id `503681913` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6.2`（latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）；全量回归 `-StrictClean` **11/11 PASS**（bun 359/795 expects、cargo test 703 passed/3 ignored、Gradle 64/0）。

## 2026-12-30（第六十五轮）— 4.6.1 热修复：自动麦 UDP 监听 `port` 遮蔽导致无采集/无提示音

- **用户反馈**：4.6 刚更新后“麦克风没声，提示音也没有，音频正常”。排查 PC 日志 `[AutoMic] Virtual microphone demand changed` 正常广播，但手机无自动麦记录；Android logcat 发现 4.6 启动即 `Auto microphone armed` → `Auto microphone listener stopped: IllegalArgumentException: port out of range:-1`（`AutoMicDemandListener` 线程），之后无 `listening on UDP 17879`。
- **根因**：Phase 1 新拆 `AutoMicDemandListener.ensureRunning()` 里 `DatagramSocket(null).apply { bind(InetSocketAddress(..., port)) }` 的 `port` 被 `DatagramSocket.getPort()` 遮蔽，未绑定 socket 返回 `-1`，监听线程启动即退出；手机收不到 `micDemand` 信标 → 不启动自动麦、起止提示音不响；与播放链路无关。为 4.6 重构引入的回归，不是用户环境问题。
- **修复**：`apply` 外捕获 `val listenPort = port` 并用其绑定与打印监听日志；审计其余新拆文件无同类遮蔽；新增真实 UDP 绑定/收包单测 `listenerActuallyBindsAndDeliversDemandBeacon`；`build.gradle.kts` 加 `testOptions { unitTests.isReturnDefaultValues = true }` + `testImplementation("org.json:json:20240303")` 让 JVM 单测真正执行 `Log`/`JSONObject`；Gradle JVM **64 tests / 0 failed**。
- **真机实测（Xiaomi 13 Ultra `b53cde2a`，小米 AI 眼镜 84D0，Android 4.6.1 `versionCode=4006001/versionName=4.6`）**：启动 `Auto microphone listening on UDP 17879`；`mic_demand_winmm.ps1 -Seconds 3` 真实占用 CABLE Output 触发需求：手机 `PC microphone demand -> auto capture started (192.168.0.45:17878)` → `Microphone link authenticated before recorder start` → **`Mic cue ready usage=voice cue=13 bluetoothCall=true ok=true ms=820 peakDb=-37.9`** → 结束 `Mic cue stopped ... ok=true ms=220 peakDb=-40.9`、A2DP 自动恢复；PC 日志 `[AutoMic] ... in_use=true` → `[ReverseMic] Authenticated microphone client: 192.168.0.26:46104` → `Android microphone output connected to VB-Audio Virtual Cable` → `in_use=false` 后正常断开。
- **全量回归**：`run-full-regression.ps1 -StrictClean` **11/11 PASS** —— Prettier、ESLint 0 error/1 既有 warning、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test 701 passed/3 ignored、Android aarch64 check、Gradle JVM 64/0。
- **发布**：`fix/4.6.1-automic-port` 提交 `a87421e`；PR #61 squash 合并 main `7858a23434e797eee4547b981ebc5a38cd2fdfb4`；annotated tag `v4.6.1`（tag object `e8753a9d9e920485ac069c8bf238eb179e2827dd`）；Release id `503576236` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6.1`（latest，draft=false，prerelease=false，3 资产 API digest 与本地 SHA256 一致）。Release 说明 `PROJECT_MEMORY/RELEASE_NOTES_4.6.1.md`。
- **Windows/Android 更新**：Windows Setup `/S` 退出码 0，`C:\Program Files\Audio-Go\Audio-Go.exe` `4.6.1` 8,933,376 B SHA256 `5F8E06917E26EFB8B80FAD3310DCF386F8BA88087748CB5868227D5E0A662EA5`；应用启动后 PID 24476、`AboveNormal`、手机自动重连，`AudioSend` 200 packets/s、`expired_recv_frames=0`。Android 4.6.1（`versionCode=4006001`，`CN=AudioGo`）`adb install -r` 成功并 HOME 后台保持；归档 `Downloads\doubao\AudioGo\4.6.1\`（Setup 3,576,692 B `37EEC960…486AEA`；portable 8,933,376 B `5F8E0691…62EA5`；APK 19,657,188 B `C615915A…79B74B`），旧 `4.6\` 删除。
- **收尾清理**：删除 `audiogo-git\target`、`node_modules`、`dist`、仓库根 `AudioGo-Setup.exe`、`wix\nsis\staging`、Android `app\build`/`.gradle`/`build`/`buildSrc` 产物、`app\tauri.properties`、`_build`、`_tools\out`、`_tools\full-regression`、`_tools\full_regression_report.log`、`_tools\build-4.6.1-*.log`、`_tools\regression-4.6.1.log`、旧 `release-4.6.ps1`；保留 `4.6.1\` 三资产、源码、脚本与项目记忆。

## 2026-12-30（第六十四轮）— 发布 AudioGo 4.6 基础重构版并更新双端

- **用户确认**：完成基础重构后用户问“是要更新新版了吗？如果是的话，你就更，如果你就是你都弄好了，那就更呗”，据此按 4.6 发版并覆盖安装电脑/手机。
- **版本与构建**：内部 `4.6.0` / 对外 `4.6`（`Cargo.toml`/`Cargo.lock`、`version.txt`、`.release-please-manifest.json`、`gemacast-mobile/package.json`、`gemacast-mobile/src-tauri/tauri.conf.json`、NSIS `DisplayVersion=4.6`、README、CHANGELOG、`RELEASE_NOTES_4.6.md`）。PC `build-nsis.ps1` 成功，`Audio-Go.exe` 4.6.0 8,933,376 B；Android `build-android.ps1` 成功，`versionName=4.6/versionCode=4006000`、`CN=AudioGo` 签名、含 `assets/index.html` + 两个 `.so`。
- **全量回归**：`run-full-regression.ps1 -StrictClean` **11/11 PASS** —— Prettier、ESLint 0 error/1 既有 warning、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test 701 passed/3 ignored、Android aarch64 check、Gradle JVM 63/0。
- **4.6 归档** `Downloads\doubao\AudioGo\4.6\`：Setup 3,576,623 B `B330E0A7A3D93340C3BEA0B2D99D669E83017ED58484435D4FC93701C65E399A`；portable 8,933,376 B `C9354FFBD685BA58BB58C99DACD35505E9F4B34063BFC0CCB638787BBC1FBA82`；APK 19,657,192 B `883CBB22D6671CB1A48E419AED65BF019F154027961B52CB55153FEAADC4095C`。
- **Windows 安装验证**：Setup `/S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.6.0`，SHA256 与 portable 一致；启动 PID 3376、自动 `PriorityClass=AboveNormal`；日志 `[AudioSend] Window` 200 packets/s、`expired_recv_frames=0`、`max_queue_depth=0`。
- **Android 安装验证**：`adb install -r` 成功（Xiaomi 13 Ultra `b53cde2a`）；启动后 `GemaCastService` 前台（`types=0x00000082`）、`GemaCastSession` `PLAYING`、`[AudioReceive]` 200–202 datagrams/s、`observed_sequence_missing=0`、`loss=0%`、`window_queue_drops=0`；媒体键 127 暂停→恢复一轮状态正确；HOME 后服务与连接保持，无 `FATAL EXCEPTION`/`UnsatisfiedLinkError`。
- **GitHub**：分支 `refactor/foundation` 推送并创建 PR #59；CI Validation 全部 success 后 squash 合并 main `c6f756e21d6e428309f6eb8e708522a7be7953bc`；annotated tag `v4.6`（tag object `fc499af475115bdd337943722e9eac8e797e579a`）；公开 Release id `503503217` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6`（latest，draft=false，prerelease=false，三资产上传且 API digest 与本地 SHA256 一致）。
- **边界**：本轮未做 24 小时浸泡（用户要求确认完成后立即更新）；全量回归、双端真机/静默安装、媒体键暂停恢复、收发链路与 PC 优先级验证均通过。

## 2026-12-30（第六十三轮）— 4.6 基础重构本轮收口（本地分支 `refactor/foundation`，未推送/未发版）

- **背景**：4.5 发布后用户要求把“别在旧地基按症状打补丁、丢了这个捡了那个”的原则永久写进跨会话记忆，并把 `GemaCastService`/`MicrophoneCapture` 基础重砌一遍；当前正常使用的 4.5 安装版不许动，只在本地分支做，全部验证完再统一回复。
- **Phase 1（`d338fc8`）**：从 `MicrophoneCapture` 拆出 `MicrophoneCuePlayer.kt`（提示音 PCM/播放/每会话门控）、`MicrophoneMediaVolume.kt`（媒体静音所有权/generation/A2DP hold/SCO 强静音，删除死代码 `ensureMediaAudibleForCue`）、`AutoMicDemandListener.kt`（UDP 监听 socket/线程/过滤）；`MicrophoneCapture` 2,281→1,637 行，`GemaCastService` 3,538→3,471 行；新增 `MicrophoneCuePlayerTest` 3 项、`AutoMicDemandListenerTest` 2 项。
- **Phase 2a（`988ab07`）**：新增 `AutoMicState.kt`（不可变快照 + 纯转换）与 `AutoMicCoordinator.kt`（自动麦唯一状态所有者：enabled/armed/pcDemand/autoStarted/suppressed、UDP listener、demand 超时、启动重试、手动停止抑制、服务销毁）；`MainActivity` 改读 `microphoneAutoState` 快照派生；`GemaCastService` 3,471→3,310 行（相对原始 3,538 共 -228）；新增 `AutoMicStateTest` 5 项。
- **范围决策**：不为了拆而拆把 1,000+ 行 A2DP 路由恢复/通知媒体卡/音频焦点硬搬出服务；4.5 已通过真机/高负载验证且当前正常，无新竞态证据，留待有真实 bug 时按“先复现测试、再单独拆控制器”增量处理；详见 `REFACTOR_FOUNDATION.md`。
- **验证**：Gradle JVM 单测 **63 tests / 0 failed / 0 skipped**；全量回归 `run-full-regression.ps1` **11/11 PASS**（Prettier、ESLint 0 error/1 既有 warning、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy -D warnings、cargo test 701 passed/3 ignored、Android aarch64 check、Gradle 63/0）。
- **边界/清理**：本地提交 `d338fc8`、`988ab07`、`e954c0b`（及本交接文档提交），**未 push、未打 tag、未发 Release**；Windows 4.5 PID 10940 AboveNormal 与手机 versionName 4.5 未动；已清理 target/node_modules/dist/Android build/.gradle/buildSrc/build/tauri.properties/full-regression/日志，AudioGo 目录 808.7 MB，git 干净。发版前门禁（PC 8 核满载 30 秒 + 手机真机真实链路 + 24 小时浸泡）保留到未来真正发版时执行。

## 2026-12-30（第六十二轮）— 4.5：修复电脑端高负载下串流一卡一卡，并彻查反复发版出问题的根因

- **用户反馈/现场**：4.4 串流仍“一卡一卡”。PC 日志 `[AudioSend] Window` 出现 `max_recv_age_us=85–105ms`、`expired_recv_frames=5`、`max_queue_depth=9–10`，手机 `JitterMgr` `effective_target` 3→13–14，伴随 `skips=1–2`、`conceal_run=5–20`、`pitch_conceals`、`floor_frames=7`；高负载来自用户电脑同时运行 8 个满载进程、本机解析大日志等。Windows 输出保持静音但 WASAPI loopback 仍采集到非静音 SAPI 流，静音不是故障原因。
- **根因**：PC WASAPI loopback 采集线程未注册 MMCSS，且文件日志同步写盘阻塞音频发送线程；进程默认优先级在 CPU 满载时易被抢占，造成采集/发送过期帧，手机抖动缓冲被动拉长/补帧，听感一卡一卡。
- **修复**：① `wasapi_loopback.rs` 新增 `CaptureThreadBoost` RAII，采集线程入口注册 `AvSetMmThreadCharacteristicsW("Audio")` + `AVRT_PRIORITY_HIGH`，失败回退 `THREAD_PRIORITY_TIME_CRITICAL`，退出还原；② `logging.rs` 改为 1024 条有界 channel + 后台异步写线程 `audiogo-log-writer`，`try_send` 队列满直接丢日志不阻塞音频线程，新增单测；③ `background.rs` 启动时 `SetPriorityClass(..., ABOVE_NORMAL_PRIORITY_CLASS)`；④ `gemacast-pc/Cargo.toml` 加 `Win32_System_Threading`；⑤ 版本 `4.4.0`→`4.5.0`、对外 `4.5`。
- **全量回归 11/11 PASS**：Prettier、ESLint 0 error/1 既有 warning、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test **701 passed/0 failed/3 ignored**、Android aarch64 check、Gradle JVM **53 passed/0 failed**。
- **高负载复测**：4.5 安装后 8 个 CPU 满载进程 + 2 路 `adb logcat -d` 解析 26 秒：PC `expired_frames=0`、`expired_recv_frames=0`、`max_queue_depth=1`、`max_frame_age_us` 最大 13,532、`max_recv_age_us<1ms`；手机 `effective_target=3`、`occupied=4`、`skips=0`、`conceal_run=0`、`AudioReceive` 200–202/s、`observed_sequence_missing=0`、loss 0%、`window_queue_drops=0`、最大 `max_delivery_gap_us` 约 15.4ms。修复前 4.4 为 95–105ms 接收延迟、5 个过期帧、队列深度 9–10。
- **Windows 4.5 构建/安装**：`Audio-Go.exe` FileVersion/ProductVersion `4.5.0`、8,934,912 B；`AudioGo-4.5-Setup.exe` 3,576,450 B；`Setup.exe /S` 退出码 0，`Program Files\Audio-Go\Audio-Go.exe` SHA256 与 portable 一致 `4662A4A4...EC60B`，`DisplayVersion=4.5`，启动后进程自动 `PriorityClass=AboveNormal`，旧约 19.7MB 日志按 >5MB 规则删除重建，手机自动重连 `AudioSend` 200 packets/s。
- **Android 4.5 构建/安装**：APK 19,657,188 B（SHA256 `1C618E1C...89B31`，`versionName=4.5/versionCode=4005000`，release 签名 `CN=AudioGo`）已构建归档；Android 代码无改动仅版本提升。收尾时手机恢复连接（Xiaomi 13 Ultra `b53cde2a`），`adb install -r` 成功，`dumpsys package` 确认 `versionName=4.5/versionCode=4005000`；拉起后 PID 7001，按 HOME 回到后台，`dumpsys media_session` 显示 `GemaCastSession/347`，PC `AudioSend` 恢复 200 packets/s、`expired_recv_frames=0`、`max_recv_age_us` 9–22µs、`max_queue_depth=0`。
- **4.5 归档** `Downloads\doubao\AudioGo\4.5\`：Setup 3,576,450 B `48EC49E9E8E6A943E2F32E028EEABD4CD56B43C189F20C9A5CAEA1A7059F96C4`；portable 8,934,912 B `4662A4A4E591A03359EF7E18E166306FABADAB34AFCAD21BC93E81BCBF4EC60B`；APK 19,657,188 B `1C618E1C50C9336D9D05F6BEEBA624DD2F9D4350E3BF0D76AD153866F4898B31`。
- **GitHub 4.5**：PR #57（首个提交 `d7952250`；依赖审计修复提交 `352bebbe` 更新 zbus 5.19.2/zvariant 5.15.2）在必需 `CI` 聚合门禁等 10 项 success 后 squash 合并 main `2c967ded61f6a5e8d029b777bcebc505d155e389`；合并时 `Android arm64 test APK` 仍 in_progress（非必需检查，本机已通过 Android release APK 构建与 Gradle 53 项单测）。annotated tag `v4.5` 指向该 commit；公开 Release id `503394440` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.5`，三资产 API digest 与本地 SHA256 一致。
- **反复出问题的审计**：3.7.1→4.5 七天内 16 个版本，12/15–29 共 109 commits；3.11 已做“查漏补缺”但同日又连发 4.0/4.1/4.2，次日 4.3/4.4、再下一日 4.5。代码体量约 7.5 万行；Android `GemaCastService.kt` 3,538 行 + `MicrophoneCapture.kt` 2,281 行 = Kotlin 64%，含 50 个 `@Volatile`、158 个 `catch`、20 处线程/Handler/Executor 构造；`service.rs` 3,077 行、`wasapi_loopback.rs` 1,337 行、`connection-controller.ts` 921 行；12 月改动最频繁为 `GemaCastService.kt` 24 次、`MainActivity.kt` 16 次、`service.rs` 12 次等。CI/单测虽多但 Android emulator 只做安装/启动/卸载，未覆盖 HyperOS 通知/媒体卡、蓝牙 SCO/A2DP/眼镜、真实 WASAPI 负载，故 4.4 回归全绿仍挡不住真实场景 bug。结论：主因是助手症状驱动打补丁 + 发现即发版、缺少冻结浸泡与真实链路门禁，不是用户问题；代码复杂度集中在共享状态机与跨系统边界是放大因素。改进方向：停止一修一版（按批次修复、发版前全量回归+PC 负重冲击+真机脚本+浸泡观察）；拆分 `GemaCastService`/`MicrophoneCapture` 为显式状态机/串行命令队列；PC 音频线程边界固化；每个修复配复现回归用例并做相邻路径影响分析。
- **收尾清理**：4.5 发布后永久删除旧 `4.4\` 三资产、`audiogo-git\target`、`node_modules`、`dist`、仓库根 `AudioGo-Setup.exe`、`wix\nsis\staging`、Android 生成 `app\build`/`.gradle`/`build`/`buildSrc` 产物、`app\tauri.properties`、`_build`、`_tools\out`、`_tools\full-regression`、`_tools\full_regression_report.log`、`_tools\full-regression-4.5.log`、`_tools\build-4.5.log`、`_tools\build-android-4.5.log`、`_tools\release-4.4.ps1` 与临时测试音频/日志；保留最新 `4.5\` 三资产、源码、脚本与项目记忆。

## 2026-12-29（第六十一轮）— 4.4：暂停让卡、划掉即退出、通知栏按钮不收起

- **用户反馈**：4.3 实测仍有三个问题：① 点通知栏媒体卡按钮时通知栏会收缩、需再拉开才见状态；② 暂停时划掉播放器卡片 AudioGo 没有真正关闭，且要求 AudioGo 占卡时划掉就退出，音乐 App 占卡时划掉只关音乐、不影响 AudioGo；③ 暂停音乐时播放器卡片被 AudioGo 抢走（audio-share 不会），音乐暂停后媒体键/眼镜双击应回到 AudioGo。
- **根因**：4.3 暂停时仍保留带 `MediaStyle` 的前台通知，HyperOS 点 MediaStyle 动作仍收起面板；暂停时 AudioGo 占着暂停卡，音乐 App 暂停后 `MediaSessionStack` 回落到 AudioGo；`scheduleMediaButtonReclaim()` 开头 `if (isRunning || ...)` 在暂停态（`isRunning=true`）直接 return，reclaim 从未执行；回调时查 `audioManager.isMusicActive` 会因暂停后短暂残留 true 而跳过，且回调瞬间的 `otherMediaPlaying` 判断有竞态。
- **修复**：① 新增 `NotificationUpdatePolicy.shouldAttachMediaStyle` / `shouldYieldPausedCard` 与 2 个单测（`mediaStyleIsDroppedOnlyWhenPausedAndYielded`、`pausedCardYieldsOnlyOnceToRealOtherMediaPlayback`，Gradle 51→53）。② `GemaCastService` 注册 `AudioManager.registerAudioPlaybackCallback`，暂停/待命检测到其他 `USAGE_MEDIA` 活跃即 `yieldedToOtherMedia=true`，通知去掉 `MediaStyle` 改普通前台通知（保留标题、两个动作、MediaSession、连接和眼镜双击），恢复播放收回；`updatePlaybackState(false)`/`enterDormant()` 延迟 450ms 评估 yield，永久焦点恢复遇其他媒体则 `abortPermanentFocusRecovery`。③ `scheduleMediaButtonReclaim()` 仅判断 `isPlayingState || mediaSession == null`（不再看 `isRunning`），回调内无条件 600ms 后查 `activePlaybackConfigurations.any { usage == USAGE_MEDIA }`，仍有其他音乐则 `reclaim skipped ... other_audio=true`，音乐一停 `reclaim ok`；新增 `@Volatile mediaButtonReclaimTrackActive` 保护静音 AudioTrack 播放窗口，期间回调改 900ms 后重新评估；`stopStreaming()`/`onDestroy()` 清状态与回调。④ 保留 4.3 的 `setOngoing(false)`、`deleteIntent USER_DISMISS`、1.5s `Process.killProcess`、`MediaSession onStop -> USER_DISMISS`、同类型 `notify()`。
- **全量回归**：`_tools\run-full-regression.ps1` **11/11 PASS** —— Prettier；ESLint 0 error/1 既有 `use-pull-to-refresh.ts:181` warning；tsc；bun **355 tests/777 expects**；Vite build；rustfmt；clippy `-D warnings`；cargo test **700 passed/0 failed/3 ignored**；Android aarch64 check；Gradle JVM **53 passed/0 failed**。
- **版本/构建/安装**：内部 `4.4.0` / 对外 `4.4`；首次 clean Android 构建在 `Remove-Item _build` 删不干净失败后改用 `cmd /c rd /s /q` 清掉并成功产出 release 签名 APK（`CN=AudioGo`、versionName `4.4` / versionCode `4004000`）；Windows `build-nsis.ps1` 成功，`Setup /S` 退出码 0，`Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.4.0`、SHA256 与 portable 一致、WOW6432Node `DisplayVersion=4.4`，手动最小化拉起 PID 20780（14:31:25），手机重开自动重连 `AudioSend` 200 packets/s。
- **4.4 归档** `Downloads\doubao\AudioGo\4.4\`：Setup 3,561,731 B `04D9080CDF02D1B74DB8F55740F1CE81DFE5BB005A5E5F45792D1E3D1EF32531`；portable 8,899,584 B `4B67B6822E6D906A25643039ECBB3FF0C4846BBBA070DD32691369D193D6D191`；APK 19,657,180 B `06BC18DADC311C75F06F80B0D6AF550CA6A14747F47E8B5819C273452CD36455`。
- **真机交互验证（Xiaomi 13 Ultra `b53cde2a`）**：① 展开 QS（按钮 716,2314）与半展开（716,1480）点播放/暂停，截图确认面板保持展开，`mCurrentFocus` 仍 `NotificationShade`，图标即时切换，logcat `callback onPause -> STOP_STREAM`。② AudioGo 暂停独自占卡左滑：`USER_DISMISS -> stopStreaming`，PC `WS Event sent {"type":"DISCONNECT"}`，1.5s 后 PID 3529 退出；系统 2s 后为 `AudioGoTileService` 重拉空进程（无 `GemaCastService`/通知/连接，属系统磁贴 bind）；重开自动重连 200 packets/s。③ BiliPai 播放占卡左滑+点 X（约 1280,1460）：仅 BiliPai 通知消失、状态 PAUSED、播放服务停止，AudioGo PID/服务/通知/连接保留，媒体按钮会话回 AudioGo。④ BiliPai 播放时 AudioGo 日志 `yield panel to other media reason=playback_changed paused=true usages=[1]`，通知栏只有 BiliPai 卡片+AudioGo 普通通知“已暂停（点播放或双击眼镜继续）”；BiliPai 暂停后无 AudioGo 暂停卡回落，`AudioGoMediaKey: reclaim ok reason=other_media_stopped`，约 0.6s `Media button session` 回 `GemaCastSession/172`；`cmd media_session dispatch play` 恢复 AudioGo PLAYING、PC 200/s，BiliPai 保持 PAUSED；BiliPai 仍在播期间记录 `reclaim skipped ... other_audio=true` 正确跳过。最终手机 HOME，AudioGo session PLAYING。
- **边界**：BiliPai 暂停会取消自身前台通知（`am force-stop` 基线同样卡片直接消失），验证的是“不回落 AudioGo 且媒体键归 AudioGo”，其他保留自身通知的音乐 App 会留在自己卡片；暂停时 `MediaSession` 仍 `active=true` 供眼镜双击唤醒；静音 AudioTrack 媒体键路由保留。
- **GitHub**：分支 `fix/4.4-media-player-ownership` 提交 `956a798b1c79ac36ac8226ad2f4a9de977f91033`，PR #55 CI Validation + Test Builds 共 **13 项**全 success（含 Windows desktop test build、Android arm64 test APK、Android API 31/36 x86_64 emulator install/launch/uninstall），squash 合入 main `0f6f22c8a707fd142ad3f3d7971b25ea291fbaf5`，annotated tag `v4.4`；公开 Release id `502001350` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.4`（latest，draft=false，prerelease=false），三资产 API digest 与本地 SHA256 一致。
- **收尾清理**：已永久删除旧 `4.3\` 三资产、`_build`、`audiogo-git\target`、`AudioGo-Setup.exe`、`wix\nsis\staging`、`gemacast-mobile\node_modules`、`dist`、Android 生成 `app\build`/`.gradle`/`build`/`buildSrc` 产物、`app\tauri.properties`、`_tools\out`、`_tools\full-regression`、`_tools\full_regression_report.log`；清理 `_tools` 下旧版 `release-*.ps1`（保留 `release-4.4.ps1`）、历史构建日志/截图/logcat 转储/旧 APK/测试音频共 324 个文件（约 21.7 MB），保留脚本与参考资料目录；AudioGo 目录约 807.8 MB；`4.4\` 三资产 SHA256 复核一致。

## 2026-12-29（第六十轮）— 4.3：修复通知栏收起、划掉不关闭、暂停抢音乐播放器卡片

- **用户反馈/现场**：① 点通知/媒体卡按钮后通知栏自动缩一下再拉开才见状态切换；② 暂停时划掉播放器卡片，卡片消失但 AudioGo 没关闭，且若卡片属于音乐 App 划掉应只关音乐 App；③ 暂停音乐时播放器卡片被 AudioGo 抢走（audio-share 不会）。抓 4.2 logcat：`AudioGoMediaKey` 每 15 秒 `panel reclaim reason=watchdog playing=false running=false`，另有 `reclaim ok reason=user_present/headset_reconnected`；4.2 通知 `setOngoing(true)` 无 deleteIntent；对照 `_tools\audit-share` Media3 `DefaultMediaNotificationProvider`（`setOngoing(false)` + `deleteIntent COMMAND_STOP`，播放才 `startForeground`）。
- **修复**：① 新增 `NotificationUpdatePolicy.kt`（`shouldCallStartForeground`：首次或 FGS types 变化才 `startForeground`，同类型走 `NotificationManager.notify`；`shouldReclaimMediaPanel`：仅 running && playing && !sourceIdle 才 reclaim）与 5 单测。② 新增 `AudioGoProcessExit.kt`：1.5 秒后 `Process.killProcess` + cancel，`AudioGoTileService` 复用。③ `GemaCastService.kt`：`startForegroundWithTypes` 同 types 改 notify；通知 `setOngoing(false)`、`setDeleteIntent`（requestCode 7 `USER_DISMISS`）、`setOnlyAlertOnce(true)`、playPause `FLAG_IMMUTABLE`；删除 15 秒面板看门狗与 `SCREEN_OFF`/`USER_PRESENT` 面板 reclaim；`reclaimMediaPanel()` 加 `shouldReclaimMediaPanel` 保护；`onStop()` 与 `USER_DISMISS` 走 `DISCONNECT` + `stopStreaming()` + `AudioGoProcessExit.schedule(...)`；`PlaybackStateReducer` 增加 `USER_DISMISS -> STOPPED/DISCONNECT/cleanup` 及单测断言。保留 `scheduleMediaButtonReclaim` 静音 AudioTrack 按键路由与眼镜双击唤醒。④ 内部 `4.3.0` / 对外 `4.3`，README 中英文、CHANGELOG、`RELEASE_NOTES_4.3.md` 已写。
- **全量回归**：`_tools\run-full-regression.ps1` **11/11 PASS**（Prettier；ESLint 0 error/1 既有 warning；tsc；bun 355 tests/777 expects；Vite build；rustfmt；clippy `-D warnings`；cargo test **700 passed/0 failed/3 ignored**；Android aarch64 check；Gradle JVM **51 passed/0 failed**，原 46 + `NotificationUpdatePolicyTest` 5）。
- **Windows 构建/安装**：Setup 3,561,356 B `9F32EDBE896B1F62DF09D20589A993A1EFC40116D4CA596470F40E405821BAB0`；portable 8,899,584 B `ECDC28FD9C188E82DA3C4849D03BACECC39EEE5B863438E053873C4EBA149950`；APK 19,657,200 B `AA032DC3F0DF1154A5A842D3914655EDCFA7B79A37222755F96DDE61FDDD24DE`；归档 `Downloads\doubao\AudioGo\4.3\`。`Setup /S` 退出码 0，`Program Files\Audio-Go\Audio-Go.exe` ProductVersion `4.3.0`、SHA256 与 portable 一致，`DisplayVersion=4.3`（卸载键 `HKLM\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go`）；开始菜单 `AudioGo.lnk` 保留，Shell verb 仍含“从‘开始’屏幕取消固定(&P)”；启动 PID 20912（12:26:52），手机 4.3 装好后自动重连 `AudioSend` 200 packets/s、0 错误。
- **Android 真机**：Xiaomi 13 Ultra `b53cde2a`，`adb install -r` 成功，`versionName=4.3 / versionCode=4003000`（release 签名 `CN=AudioGo`），PID 23234、24470，`GemaCastService` 前台 `types=0x82`，方向锁 `0/0/lock 0`。通知 flags `ONLY_ALERT_ONCE|NO_CLEAR|FOREGROUND_SERVICE|SILENT`（无 `ONGOING_EVENT`/`NO_DISMISS`），`deleteIntent` 存在，2 个动作，`vis=PUBLIC`。
- **真机交互验证**：用 `cmd media_session dispatch` 走系统媒体键而非手指点按：① 播放中 `pause` → 4 秒内 `PAUSED`、PID/服务存活；18 秒后 `PlaybackState.updated=346322093` 未变，4.3 进程无 `panel reclaim watchdog`（旧 4.2 PID 32065 的 15s 日志在覆盖安装前可见，安装后消失）；`play` → `backend RESUME FORWARDED (seq=4)`、`AudioReceive` 200–202/s、loss=0、queue_drops=0。② 播放中 `stop` → `callback onStop -> DISMISS`，1.5 秒后 `AudioGoExit(23234): media_session_stop settled: exiting background process`，PID 与服务消失；PC `HTTP POST /disconnect`、`ControlCommand::Disconnect`、`[Engine] Unsubscribe` 并停止 AudioSend；重开 App PID 24470 自动重连恢复 200 packets/s。`deleteIntent` 与 `onStop` 共用同一 `USER_DISMISS` 收尾，单测覆盖 reducer。未用自动化点通知栏/手划卡片（不抢前台/不模拟点击），观感留用户日常确认。
- **已知边界**：暂停时 MediaSession 仍 active=true 供眼镜双击唤醒；自己刚暂停仍显示自己的暂停卡片，其他音乐 App 播放/暂停后会排到最前；通知仍有系统加的无 `NO_DISMISS` 但 `NO_CLEAR` 标志；划掉后 1.5 秒硬退出，期间重开 App 会取消退出。
- **GitHub**：分支 `fix/4.3-notification-player` 提交 `b87554a8fcff5e26191e11d50fbba2a9a07edde6`，PR #53 的 CI Validation + Test Builds 共 **13 项**检查全 success（含 Windows desktop test build、Android arm64 test APK、Android API 31/36 x86_64 emulator install/launch/uninstall），squash 合入 main `8f63dec54e9e630f72c713b1ef11a80188943000`，annotated tag `v4.3` 指向该 commit，公开 Release id `501893315` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.3`（latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）。
- **收尾清理**：已永久删除 `audiogo-git\target`、`AudioGo-Setup.exe`、`wix\nsis\staging`、`gemacast-mobile\node_modules`、`dist`、Android 生成 `app\build`、`.gradle`、`build`、`buildSrc\.gradle`、`buildSrc\build`、`app\tauri.properties`、`_build`、`_tools\out`、`_tools\full-regression`、`_tools\full_regression_report.log`、旧 `4.2\` 三资产与 `_tools\release-4.2.ps1`、本次 `%TEMP%\audiogo-*43*` 日志与 `axcore` 临时目录；AudioGo 目录约 13,020 MB → 829.2 MB，`4.3\` 三资产 SHA256 复核一致，git 工作树仅剩本轮发布说明回填（随后并入 docs 回填 PR）。

## 2026-12-28（第五十九轮）— 4.2：修复语音结束后幻影开麦与无声

- **用户反馈/现场**：4.1 实测“刚刚语音完，然后就没声了”。21:20:56 与 21:32:04 两次现场日志锁定：PC 每个 `micDemand` 同时发单播+广播副本，停止时广播副本迟到数秒；PC 13:32:04.606 已发 `in_use=false`，手机 21:32:05/07/08 仍收到旧 `in_use=true` 并三次幻影 `auto capture started`，每次 `cancelPendingA2dpBounceForNewCapture` 取消 A2DP profile reconnect/route bounce 并提前 `gate OPEN`，随后因 `Mic busy before start` 1 ms 内 `demand ended`，旧清理又因 `newer capture started` 跳过路由释放/音量恢复，眼镜留在 A2DP 但无声。同时 SCO 切换期间 2.4 GHz Wi-Fi 心跳/Probe 中断 >15 s，PC `device_watchdog` 把手机误踢下线吊销会话，手机重连连续 `401 Unauthorized`，直到重新 probe/connect 才恢复。
- **修复**：① `gemacast-pc/src/tasks/mic_demand_beacon.rs` 的 `MicDemandPacket` 新增 `epoch`（启动 UNIX ms，至少 1）+ `seq`（每次发送含停止 3 连发均自增），已知手机时只发单播、仅无已知目标时广播兜底；新增单测 `beacon_serializes_epoch_and_sequence`。② 新增 `AutoMicBeaconFilter.kt`（同 epoch `seq<=last` 丢弃；epoch 变化/旧 PC 0/0 兼容放行）+ `AutoMicBeaconFilterTest.kt` 5 用例；`GemaCastService` 监听线程在 `handleAutoMicDemand` 前过滤。③ `GemaCastService` 新增 `AUTO_MIC_CLEANUP_GRACE_MS=900`、`AUTO_MIC_START_RETRY_MS=120`、`lastMicrophoneReleaseAt`、`autoMicStartRetry`；距释放 <900 ms 且 `audioMode()!=MODE_NORMAL` 时延迟重试而不取消旧恢复；重试显式保存 host+port，demand=false/stop/disarm/arm 失败/onDestroy 清理。④ 新增 `MediaVolumeRestorePolicy.kt`（恢复开始后 4 s 内接受 `before==30` 或 `before==maxVolume/5` 且 `before in 1..<original` 时继续重设原音量）+ 5 个单测，`MicrophoneCapture.restoreMediaVolumeAfterCapture` 调用。⑤ `device_watchdog.rs` `STALE_TIMEOUT` 15s→30s。⑥ 内部 `4.2.0` / 对外 `4.2`，README 中英文、CHANGELOG、RELEASE_NOTES_4.2.md 更新。
- **全量回归**：`_tools\run-full-regression.ps1` **11/11 PASS**（Prettier；ESLint 0 error/1 既有 warning；tsc；bun 355 tests/777 expects；Vite build；rustfmt；clippy `-D warnings`；cargo test **700 passed/0 failed/3 ignored**；Android aarch64 check；Gradle JVM **46 passed/0 failed**）。
- **Windows 构建/安装**：Setup 3,560,902 B `A508B4B4696630749AE3AEFE162926178383EC704E27FA6824CACDD7655D5D17`；portable 8,899,584 B `F9BC3799CF91BB5F59A5066E8A617D94AA22DCA9143F3DA64A979B75E33B6207`；APK 19,657,280 B `020271BA341B75FA4D642417D7DFB657826360CE0343D0F0E6AC17698A915012`；归档 `Downloads\doubao\AudioGo\4.2\`，已删旧 `4.1\`。`Setup /S` 退出码 0，`Program Files\Audio-Go\Audio-Go.exe` ProductVersion `4.2.0`、SHA256 与 portable 一致，`DisplayVersion=4.2`；开始菜单 `AudioGo.lnk` 保留，Shell verb 仍含“从‘开始’屏幕取消固定(&P)”；新进程 PID 29192，22:04:52 启动，`AudioSend` 200 packets/s、`send_errors=0`、`expired_recv_frames=0`。
- **Android 真机**：Xiaomi 13 Ultra `b53cde2a`，`adb install -r` 成功，`versionName=4.2 / versionCode=4002000`，PID 3001，`GemaCastService` 前台 `types=0x82`，方向锁 `0/0/lock 0`，无 FATAL/ANR；PC 4.2 与手机 4.1 混连也自动重连成功。
- **真机停麦验证**：① 模拟 `mic_demand_winmm.ps1 -Seconds 10`（22:14:50.805–22:15:01.614）：PC 14:14:51.628 true → 14:15:01.656 false；手机 22:15:01.492 清理 → 01.569 `demand ended`，无幻影重启/`Mic busy`/`newer microphone capture started`；A2DP 01.848 connect 请求 → 02.455 connected → 03.885 route ready → 04.198 `gate OPEN` → 05.499 hold release；新 AudioTrack 04.521 start，`AudioReceive` 0 loss/0 queue drops。② 期间用户真实语音两次自动开麦（22:15:08–20、22:15:25–54）均正常：第二次 54.269 `demand ended` → 55.069 A2DP connected → 56.574 route ready → 56.961 `gate OPEN` → 58.262 hold released；AudioTrack session 18625 持续 fine、`AudioReceive` 0 timeouts/0 loss/0 queue drops；PC 无 `Evicting stale device`、手机无 401，结束后无后续幻影采集。③ 约 50% duplicate datagram 仍存在但 `observed_sequence_span==unique`、missing=0、loss=0%，不影响播放，未改统计口径。④ 媒体音量策略真机只覆盖原音量 30 不触发场景，30/20% 档由 5 个单测覆盖。
- **GitHub**：分支 `fix/4.2-mic-stop-silence` 提交 `7d9cd1e6c281d545ef2a2264a5ff79ff75eb7b0d`，PR #51 CI Validation + Test Builds 11 项全 success，squash 合入 main `d65a81ad8fab343aeffea178dba81d0841f3b868`，annotated tag `v4.2`，公开 Release id `501006150` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.2`（latest，三资产 API digest 与本地一致）。
- **收尾清理**：已永久删除 `audiogo-git\target`、`node_modules`、`dist`、`wix\nsis\staging`、仓库根 `AudioGo-Setup.exe`、Android 生成 build/.gradle、`_build`、`_tools\out`、`_tools\full-regression`、`_tools\full_regression_report.log`、旧 `4.1\` 三资产与 `_tools\release-4.1.ps1`、本次 `%TEMP%\audiogo-4x-*.log`；AudioGo 目录 12,998.6 MB → 830.2 MB，`4.2\` 三资产 SHA256 复核一致，git 工作树干净（除本文档回填）。

## 2026-12-28（第五十八轮）— 4.1：开麦鉴权前置与公开版本显示收口

- **用户授权/目标**：在 4.0 后继续查漏补缺，能优化直接做、直接发，对外版本号只用两位；电脑端有新版直接静默更新并恢复连接。
- **手机麦克风预检**：`MicrophoneCapture.kt` 抽出 `openAuthenticatedSocket(connectTimeoutMs, ackTimeoutMs)`，在 `AudioRecord.startRecording()` 前做一次 400 ms 连接+令牌握手（失败只记日志、不阻塞开麦），`captureFrames()` 复用该方法并保留 3 s 重连超时；成功/失败日志分别为 `Microphone link authenticated before recorder start` / `Microphone preflight failed (...); retrying after recorder start`。曾试验首次读取后非阻塞 drain 预缓冲（`READ_NON_BLOCKING`）但实测无效，已完全撤回，最终版无此代码。
- **版本显示/元数据**：`gemacast-pc/src/crash_log.rs` 改用 `crate::tray::display_version(env!("CARGO_PKG_VERSION"))` 写两位 `4.1`；托盘注释 `AudioGo 3.x`→`AudioGo 4.x`，单测同步。内部 `4.1.0`（`version.txt`、`.release-please-manifest.json`、Cargo 三包、`package.json`、`tauri.conf.json`），对外 `4.1`（NSIS DisplayVersion、Android versionName、README、CHANGELOG、RELEASE_NOTES、tag/资产名）。
- **兼容性**：麦克风握手/协议未变，4.0 与 4.1 可混连。
- **全量回归**：本机 `_tools\run-full-regression.ps1` **11/11 PASS**（Prettier；ESLint 0 error/1 既有 warning；tsc；bun **355 tests / 778 expects**；Vite build；rustfmt；clippy `-D warnings`；cargo test **699 passed / 0 failed / 3 ignored**；Android aarch64 check；Gradle JVM **36 passed / 0 failed**）。GitHub PR #49 的 CI Validation + Test Builds 全部 success（含 Windows desktop test build、Android arm64 test APK、Android API 31/36 x86_64 emulator install/launch/uninstall）。
- **Windows 构建/安装**：`AudioGo-4.1-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` ProductVersion `4.1.0`（内部 semver），8,899,072 B，SHA256 与 portable 一致；WOW6432Node `DisplayVersion=4.1`；开始菜单 `AudioGo.lnk` 升级前已有、升级后 Shell verb 仍为“从“开始”屏幕取消固定(&P)”（固定保留）；PID 30592 启动后 `AudioSend` 200 packets/s、`send_errors=0`、`expired_recv_frames=0`。
- **Android 构建/安装/真机**：`build-android.ps1` 产出 APK 19,657,184 B（versionCode=4001000 / versionName=4.1，release 签名 `CN=AudioGo`），`adb -s b53cde2a install -r` 成功，PID 11444，方向锁 `0/0/lock 0`，`GemaCastService` isForeground=true types=0x82，`AudioReceive` 200 datagrams/s、queue drops=0，无 FATAL/ANR。
- **开麦真机验证**：最终 APK 日志 `Microphone link authenticated before recorder start`（20:14:43.327）早于 `AudioRecord: start`（20:14:43.328）约 1 ms；PC 日志 `[ReverseMic] Authenticated microphone client` → `Android microphone connected`，释放后 `early eof; virtual microphone stays open with silence`。伪造 64 位 `a` token 被拒 `invalid or expired session token`，同时 `AudioSend` 200 packets/s / errors=0。
- **已知边界（未消除）**：每次开麦会话 PC 日志仍有 1 次 `Virtual microphone queue full or unavailable; dropping newest frame dropped_frames=1`（鉴权后约 0.5–1.8 s），预检与已撤回的 drain 实验均无效，确认与握手时序无关；为不增加稳态延迟未改 60 ms 环形队列“丢最新帧”策略，4.1 不宣称修复。手机麦克风通道仍是控制会话令牌鉴权，非端到端加密。
- **GitHub 发布**：PR #49（head `2b0d56d910cb895637f577f330da54efb12c9b87`）12 项检查全 success 后 squash 合入 main `dc6a0a9c34991a1cfc6d139ee3b04e8f88fb99d8`；annotated tag `v4.1` 指向该 commit；公开 Release id `500860050` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.1`（latest，draft=false，prerelease=false），三资产 uploaded，API digest 与本地 SHA256 完全一致。注意 origin 为 gh-proxy，合并后 fetch main 有缓存滞后，本轮 fetch/push 直接走 `https://github.com/Dreamboat-Q/AudioGo.git` 成功。
- **4.1 归档** `Downloads\doubao\AudioGo\4.1\`：Setup 3,561,348 B `674ADE801B022A531AB07F612C9E1191F0D87FA9589475950A124B98D3C2D5CD`；portable 8,899,072 B `F09314C1261ED4C5D2A3E49911D0FADECC6B1375C7FE4910A037EBEA326B7F3F`；APK 19,657,184 B `D1AE450ABC2C27CE31F69745FB35F5FBC783DCFE2B29E9EB6AFA709F9DDB5F95`。
- **收尾清理**：已永久删除 `audiogo-git\target`（12.8 GB）、`node_modules`、`dist`、`wix\nsis\staging`、仓库根 `AudioGo-Setup.exe`、Android 生成 build/.gradle、`_tools\out`、`_tools\full-regression`、旧 `4.0\` 三资产与 `_tools\release-4.0.ps1`、本次 `%TEMP%\audiogo-41-*.log`；AudioGo 目录 13,952.4 MB → 829.9 MB，`4.1\` 三资产 SHA256 复核一致，git 工作树仅剩本交接文档回填改动。

## 2026-12-28（第五十七轮）— 4.0：双端查漏补缺、手机麦克风会话令牌鉴权与两位版本发布

- **用户授权**：能改善体验/延迟的改动直接做、直接发，大版本可上 4.0，对外版本号只两位（禁止 `4.0.0`/`v4.0.0`）；以后电脑端有更新直接静默更新并恢复连接，不再询问是否正在使用。
- **PC 死代码清理**：删除托盘更新菜单、`CheckForUpdates` 命令和事件、`gemacast-pc/src/updater.rs`、`gemacast-core/src/updater/{checker,downloader,manifest,retry}.rs` 及不再使用的 `reqwest`/`semver`/`futures-util`/`open` 依赖；保留启动清理 `%TEMP%\gemacast-update` 的 `cleanup_stale_update_files()`。`tray.rs` 的 `tray_menu` 改名 `_tray_menu` 消除 warning 并新增 `display_version` 单测；托盘关于项显示两位 `4.0`；release exe 从约 11.9 MB 降到 8,898,048 B。
- **Android BootReceiver 清理**：删除 `hasInstance && portFile.exists()` 的旧 UDP 温启动分支及无用 import，只保留冷启动恢复和原有去重/延迟逻辑。
- **reverse_mic 17878 会话令牌鉴权（协议升级，双端需同版 4.0）**：PC `gemacast-pc/src/tasks/reverse_mic_server.rs` 监听后独立并发握手，3 秒超时读取 `AGOMIC1\n` + 64 位小写 hex token + `\n` 共 73 字节，调用 `SessionAuthorizer::authenticate_token`，通过回 `AGOOK1\n` 后经 mpsc 队列进入 active client 管理，才允许 `ensure_output()` 打开虚拟麦克风；畸形/错误/过期 token 直接关闭并 warn，不替换在线手机、不打开虚拟麦克风。新增 `parse_auth_frame`、`authenticate_client` 与 4 个单测；`background.rs` 传入 `self.authorizer.clone()`。Android 新增 `MicrophoneHandshake.kt`（校验 64 位小写 hex、构造握手帧、ACK=`AGOOK1\n`）与 `MicrophoneHandshakeTest.kt`；`MicrophoneAutoStore.kt` 增加 `session_token` 持久化，`PlatformBridge.kt`/`NativeBridge.kt`/`MainActivity.kt` 增加 `saveMicrophoneToken(payload)`；`MicrophoneCapture.kt` 连接后先写握手并读 7 字节 ACK，不匹配抛 `IOException("microphone authentication rejected")`，成功才置 `output` 并回调连接状态；`GemaCastService.kt` 传入 `{ MicrophoneAutoStore.sessionToken(applicationContext) }`。Rust `PlatformService::set_microphone_session_token` 默认空实现，Android 调 `saveMicrophoneToken(payload)`；`services/audio/service.rs` 在 `connect_to_streamer_locked` 成功并 `set_streaming_flag(true)` 后写入会话令牌。
- **安装器快捷方式与固定**：`wix/nsis/AudioGo.nsi` 安装/卸载 Section 明确 `SetShellVarContext current`；诊断日志记录实际 `SMPROGRAMS` 路径；CreateShortcut 显式目标/图标索引/工作目录；升级时若 `$SMPROGRAMS\AudioGo\AudioGo.lnk` 已存在则保留不重写，避免破坏 Windows 开始屏幕固定身份；`DisplayVersion=4.0`；新增日志 `Start menu shortcut ready`。
- **发版流程与模拟器脚本**：`prepare-release.yml`、`publish-release-tag.yml` 改为仅 `workflow_dispatch`，禁用 main 自动三位 SemVer tag / release PR；`.github/scripts/test-android-emulator.sh` 改为 `SYNC_STOPPED` 后检查进入 `dormant` 且释放多播锁，不再错误要求 FGS 退出；`GemaCastService.enterDormant()` DEBUG 补 `SERVICE phase=STOPPED held=false` 日志。
- **版本与文档**：内部统一 `4.0.0`（`version.txt`、`.release-please-manifest.json`、`Cargo.toml`、`Cargo.lock`、`package.json`、`tauri.conf.json`），对外统一两位 `4.0`（NSIS DisplayVersion、APK versionName、tag/资产名/tray）；README 中英文、CHANGELOG、`RELEASE_NOTES_4.0.md` 已更新。
- **全量回归 11/11 PASS**：Prettier、ESLint（0 error / 1 个既有 `use-pull-to-refresh.ts:181` warning）、tsc、bun 355 tests/777 expects、Vite build、cargo fmt、clippy `-D warnings`、cargo test **699 passed / 3 ignored**（500+109+90；旧 updater 单测删除并新增鉴权/版本单测）、Android aarch64 cargo check、Gradle JVM **36 passed / 0 failed**（含 `MicrophoneHandshakeTest`）。
- **Windows 构建与安装验证**：`build-nsis.ps1` 成功；release exe 8,898,048 B、Setup 3,560,751 B；`AudioGo-4.0-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.0.0` 且与 portable SHA256 一致；注册表 `DisplayVersion=4.0`；安装前后 `%APPDATA%\Microsoft\Windows\Start Menu\Programs\AudioGo\AudioGo.lnk` 均存在，安装后 Shell verb 仍含“从开始屏幕取消固定(&P)”（开始屏幕固定保留）；PC 日志仅 1 条 keepalive、`[ReverseMic] Listening on 0.0.0.0:17878 (session-token authenticated)`、`AudioSend` 200 packets/s / `expired_recv_frames=0` / `send_errors=0`；当前 PID 26288（17:38:46 启动）。
- **Android 构建与安装**：`build-android.ps1` 成功，APK 19,653,224 B，release 签名 `CN=AudioGo`，内嵌 UI、release `.so`、`libc++_shared.so` 校验通过；`adb -s b53cde2a install -r` 成功，`versionName=4.0 / versionCode=4000000`；方向锁 `accelerometer_rotation=0 / user_rotation=0 / cmd window user-rotation lock 0`；启动后自动重连 PC，HOME 后 `isForeground=true types=0x82`，音频正常。
- **麦克风鉴权真机验证**：手机仍在 3.11 时触发 CABLE Output 占用，旧客户端被 PC 4.0 以 `malformed authentication frame` 拒绝，已在线音频不受影响；手机升 4.0 并重连后触发 `mic_demand_winmm.ps1 -Seconds 3/4` → PC `Authenticated microphone client: 192.168.0.46:49484` → `Android microphone connected`，约 3 秒后随需求结束断开；重启 PC 进程轮转令牌后手机自动重连，再次触发 `Authenticated microphone client: 192.168.0.46:42170` → `connected`，证明新令牌自动保存并成功握手；用 Python 发 64 个 `a` 被拒 `invalid or expired session token`，同时 `AudioSend` 200 pps 不掉线、17878 无残留 established 连接。
- **GitHub 同步完成**：PR #47（分支 `release/4.0`，提交 `7c60a4bb5c62c1d5b806a1adbf70db0303753fb9`）必需 CI 检查全部 success 后 squash 合入 `main` `0ee204b8a99550eedc5dd8fff48294afa78e99e8`；annotated tag `v4.0` 指向合并 commit 并推送，合并分支已删；公开 Release id `500650926` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.0`（latest，draft=false，prerelease=false），三资产 uploaded，API digest 与本地 SHA256 完全一致；发布脚本 `_tools\release-4.0.ps1`。
- **4.0 归档** `C:\Users\Administrator\Downloads\doubao\AudioGo\4.0\`：`AudioGo-4.0-Setup.exe` 3,560,751 B `83F1B657B95FC62080A99804DFC7759DAC1DD6702AC1D84A15E73A801188EC7D`；`AudioGo-4.0-portable.exe` 8,898,048 B `1BA2C35EDCFBD2B9FD015ADC2E5F74A9254CAB1B376642E27C88ABFEE5A62B38`；`AudioGo-4.0-android-arm64.apk` 19,653,224 B `5F5C8CC8993838FA169B1D561C41CF717AC58EC8806F148F2C57E68CA83EE054`。
- **收尾清理**：已永久删除 `_build`、`target`、`node_modules`、`dist`、`_tools\out`、仓库根 `AudioGo-Setup.exe`、旧 `3.11` 归档、Android 生成 `app\build`/`.gradle`/`build` 与本次 `%TEMP%\audiogo-40-*.log`；AudioGo 目录约 838 MB，git 工作树干净，仅保留最新 `4.0\` 三资产、源码、脚本与项目记忆。
- **已知边界**：手机麦克风通道是“控制会话令牌鉴权”，不是独立密钥或端到端加密（同一局域网拿到有效令牌仍可连），符合当前可信局域网模型；4.0 与 3.11 在手机麦克风通道不兼容，音频播放与其他控制协议不受影响；Android emulator 脚本已改但本机未跑 emulator，由 GitHub Actions `Release Resume Safety` 验证通过。

## 2026-12-28（第五十六轮）— 3.11：PC 主端长期停在 1.4.8 的升级善后 + 双端全栈查漏补缺

- **用户背景**：用户发现 Windows 桌面端一直停在 1.4.8、没有跟着 1.4 之后的手机端更新，授权“电脑客户端有更新直接静默更新并重启，不用管是不是在用”；在双端统一到 3.10 后要求把两边代码与内容全面查漏补缺，能优化就优化、优化不了检查清楚。
- **PC 重复 keepalive 修复**：`gemacast-pc/src/main.rs` 已持有进程级 `SessionKeepalive`，`background.rs` 的 `EngineReady::spawn_tasks_and_run()` 又启动 `_audio_session_keepalive`，导致 Windows 混音器出现重复 AudioGo 会话。删除 `background.rs` 重复启动块并保留说明注释。3.11 安装启动后日志自 `2026-12-28T07:08:24` 起 262 行仅 1 条 `Started inaudible Audio-Go render-session keepalive`（3.10 日志同毫秒两条：04:06:57.541/.544、05:22:15.447/.449、06:20:41.478/.490）；`AudioSend target=192.168.0.26:23556 packets=200 expired_recv_frames=0 send_errors=0`。
- **Android 自动麦监听竞态 + 配对校验**：`GemaCastService.ensureAutoMicrophoneListener()` 旧线程 `finally` 会关闭共享 `autoMicUdpSocket`，快速 disarm/re-arm 可误关新 socket；改为每线程只关闭自己的 `boundSocket`、仅当共享字段仍指向自身才清空，重绑前清理已死线程残留引用，循环中校验自身 socket 与 `microphoneAutoArmed`。`pcId` 从“双方非空才比较”改为已保存 `settings.pcId` 时 `packetPcId != settings.pcId` 直接拒绝，空白 `device_id` 无法绕过。
- **Android 空 host 保留自动待命端点**：`MicrophoneAutoStore.saveFromJson()` 原先 payload `host=""` 会清空并 disarm；现 host 为空时保留已有 host/port/pcId，仅按 `payload.enabled && host.isNotBlank()` 决定启用。`MainActivity.configureAutoMicrophone()` 解析一次 JSON，请求启用但无可用端点时返回 `NO_HOST`，让前端已有 `NO_HOST` 提示可达；`PhoneMicrophone.tsx` 未改，native 保留端点后自动待命。
- **Android 服务销毁后的异步回调保护**：新增 `@Volatile serviceDestroyed` 与 `submitOutputGate()` 捕获 `RejectedExecutionException`；`muteMediaForA2dpRebuild`、`silenceOutputForBluetoothMic`、`restoreMediaAfterA2dpRebuild`、`onBluetoothCleanupStarting`、`onBluetoothRouteReleased`、`restoreA2dpAfterBuiltinFallback`、`scheduleA2dpRestoreWatchdog`、`bounceBluetoothA2dpRouteAfterMic`、`startA2dpProfileReconnect`、`refreshForegroundNotification`、`stopMicrophoneForegroundIfIdle`、`handleAutoMicDemand` 等加销毁检查；`onDestroy()` 先置 `serviceDestroyed=true`、取消早开闸、`releaseMediaRestoreHoldNow("service destroyed", allowAfterDestroy = true)`，清 `outputRouteHandler` 回调后再 shutdown 执行器。
- **清理 Android 无入口旧 updater + 安装权限**：删除 `UpdateBanner.tsx`、`update-controller.ts`、`update-store.ts`、`src-tauri/src/services/updater/{commands,install,mod}.rs`；`lib.rs` 移除 4 个 updater 命令，`services/mod.rs`、`platform/{mod,android,windows}.rs` 移除 updater/install_apk，`tauri-bridge.ts` 移除 `checkForUpdate/downloadUpdate/installApk/cleanupStaleUpdates`，`controllers/index.ts` 移除 `useUpdateController`；`MainActivity.kt` 移除 `installApk()` 与 `FileProvider` import（`java.io.File` 仍被使用），`AndroidManifest.xml` 移除 `REQUEST_INSTALL_PACKAGES`。`FileProvider` provider 保留（Tauri 生成代码仍用）。安装后 `dumpsys package` 确认不再请求该权限。
- **未修改项（范围/风险评估）**：PC 历史 updater 死代码（`updater.rs`、托盘 update 字段/事件、`app.rs`/`command_handler.rs` 的 `handle_check_for_updates`、`background.rs` 的 `cleanup_stale_update_files`）保留；`reverse_mic_server` 仍监听 `0.0.0.0:17878` 且无连接鉴权（局域网可信模型限制，协议升级风险大未改）；`NetworkController`/`connectionController` 连续 `kill_playback` 的 TODO 未改；`BootReceiver` 不可达 warm-restore 分支未改。
- **版本与文档**：统一 `3.11.0`（`version.txt`、`.release-please-manifest.json`、`Cargo.toml`、`Cargo.lock`、`gemacast-mobile/package.json`、`tauri.conf.json`、`wix/nsis/AudioGo.nsi` `DisplayVersion 3.11`）；README 中英文改为 `v3.11`/`AudioGo-3.11-*` 并追加 3.11 摘要；CHANGELOG 增 3.11 段；新建 `RELEASE_NOTES_3.11.md`。
- **构建与安装**：Windows portable `11,915,776 B` SHA256 `8D1D89BCBF65F944FE794E94A04A60941B49482C93DA0E2C1C842A9FEDF89AE8`，Setup `4,800,382 B` `325A2695BC6F4ADF49D737C0CF157B5C39621DD4940748ADB2309F68DFE94A3E`；已 `/S` 静默覆盖安装到 `C:\Program Files\Audio-Go\Audio-Go.exe`（FileVersion 3.11.0、SHA256 与 portable 一致、WOW6432Node `DisplayVersion=3.11`、PID 24428），自动重连并持续 200 packets/s。Android APK `19,658,940 B` SHA256 `3BA73E02F09C091203EEB201260502613F482F788F65F24828D433A17AFB611F`（versionName 3.11 / versionCode 3011000，release 签名 `CN=AudioGo`，内嵌 hashed bundle、release `.so` 15,129,600 B 与 `libc++_shared.so` 1,794,776 B 均与构建产物核对一致）；已 `adb install -r` 到 Xiaomi 13 Ultra `b53cde2a`，启动后自动重连，HOME 后台后前台服务 `isForeground=true types=0x82`、`AudioReceive` 200–202 datagrams/s、missing=0、loss=0.0、queue drops=0、最大间隔 12.5–16.1 ms，无 FATAL；方向锁 `accelerometer_rotation=0 / user_rotation=0 / cmd window user-rotation lock 0`。三资产归档 `Downloads\doubao\AudioGo\3.11\`。
- **全量回归**：`_tools\run-full-regression.ps1` 最终 **11/11 PASS**（Prettier、ESLint 0 error/1 warning `use-pull-to-refresh.ts:181`、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy -D warnings、cargo test 705 passed/3 ignored、Android aarch64 check、Gradle JVM 33 tests/0 failures）。首次运行因 `bun install` 未做前端依赖缺失，执行 `bun install --frozen-lockfile` 后手工复跑前端四项通过，再完整重跑 11/11。
- **验证边界**：空 host 保留、销毁保护等自动麦并发路径仅到编译 + JVM/全量回归验证，未在真机单独制造并发场景触发自动麦；真机确认了安装、后台前台服务、自动重连与持续串流；PC 历史 updater 死代码与 17878 无鉴权保留并记录为已知限制/待办。
- **GitHub 同步完成**：PR #45（CI Validation 11 项全绿；Test Builds 的 emulator 旧断言失败/运行不计入必需检查，属 1.4.0 起历史遗留待办）squash 合并 `main` `9dad9d50dd2d9776130928732f47fe25868fad62`；annotated tag `v3.11` 指向 `9dad9d5`；自动流程误建的 `v3.11.0` tag 与 Release run 52248529217 已删除/取消；公开 Release `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.11` id `500505020`（latest，draft=false，三资产 uploaded），API 回读 digest（sha256）与本地完全一致。
- **收尾**：旧 `3.10` 归档、`audiogo-git\target`（14.8 GB）、`node_modules`、`AudioGo\_build`、Android 生成 build/.gradle、`_tools\out`、3.11 临时构建/回归日志已删除；3.11 三资产保留在 `Downloads\doubao\AudioGo\3.11\`，AudioGo 目录约 824 MB，git 工作树干净；`go.md`/`todo.md`/`done.md` 已回写。

## 2026-12-28（第五十五轮）— 3.10：修复自动麦采集蓝牙眼镜时播放被系统改路由到通话 SCO 导致断续/像过度降噪

- **用户反馈**：夜间和中午自动麦/去厨房时声音断断续续，像“过度降噪把很多声音掩盖”；以前用 audio-share 时开晚安模式后也遇到过。
- **根因（现场日志交叉证实）**：PC 打开 AudioGo 虚拟麦克风触发 AutoMic 后，AudioGo 设 `MODE_IN_COMMUNICATION` 并握手 SCO；系统把正在播放的 AudioTrack 从 A2DP 改到 `EARPIECE` 再到 `BLUETOOTH_SCO_HEADSET`，而不是暂停。3.9 只在停麦 cleanup 才关原生硬闸，整个采集期播放轨仍走 SCO 窄带通话路径，听感即断续+强降噪；停麦 A2DP 重建再有约 2–3.5 秒静音。网络 `AudioReceive` 全程约 200 datagrams/s、0 丢包/0 队列丢弃；PC `AudioSend` 0 错误；无噪声门；Windows `UserDuckingPreference=3`。
- **修复**：`MicrophoneCapture.kt` 在 `activateBluetoothRoute()` 前回调 `onBluetoothCaptureStarting`，新增 `bluetoothGateRequested` 与 outer finally `onBluetoothCaptureAborted`（握手失败/中止时开闸）；`GemaCastService.kt` 新增 `silenceOutputForBluetoothMic()`，在采集线程用 `CountDownLatch` 等待 `OUTPUT_SILENCE_FOR_MIC` 经单线程 `outputGateExecutor` 真正发出（最多 80 ms），确认硬闸先于 `setMode(MODE_IN_COMMUNICATION)`。
- **真机验证（3.10，Xiaomi 13 Ultra b53cde2a）**：`13:30:21.888` auto capture started → `21.890` gate CLOSED before Bluetooth SCO handshake + 原生 IPC `21.890368` → `21.894` setMode(mode=3) → `22.454` AudioTrack EARPIECE → `22.835` SCO_HEADSET；`24.887` cleanup → `26.792` 新轨 A2DP → `27.072` Restart session → `27.230` gate OPEN → `27.607` First audio packet → `28.524` A2DP verify ok。期间 `AudioReceive` 200–202 datagrams/s、missing=0、loss=0.0、queue drops=0，最大间隔 11.98–13.96 ms。方向锁 `0/0/lock 0`。12:52 真实音频在场（AudioSend 200 packets/≈34 KB）时也确认 gate 先于 EARPIECE/SCO 改路由。
- **回归与产物**：全量回归 11/11 PASS（bun 355 tests/777 expects；cargo test 705 passed/3 ignored；Gradle JVM 33 passed/0 failed）。3.10 三资产归档 `Downloads\doubao\AudioGo\3.10\`：APK 19,857,200 B SHA256 `F31E7617B6A9376C4C79A1AC76664903493CACB51CDF1E61A7F5F5F9CF4017FE`（versionName 3.10/versionCode 3010000，已安装手机）；Setup 4,800,325 B `D5670D99D7C5B5D97EEFC4170F16AF98D9B279A6FB2A250B755A969E9B218B1B`；portable 11,917,824 B `11FB565E6D06B2F1709C2F1EE5DEB20B8BDA7B3C2EE196286E50FDBB98F19A1F`（FileVersion/ProductVersion 3.10.0）。
- **GitHub 同步完成**：PR #43（CI Validation 11 项全绿，含 Rust Dependency Audit；忽略仅 Linux 桌面目标经 tauri-plugin-opener 引入的 zbus 公告 RUSTSEC-2026-0724，Windows/Android 不编译不发布该 crate）squash 合并到 main `e22c95c`；自动流程误建的 `v3.10.0` tag 与 Release 运行已取消并删除，本地 annotated tag `v3.10` 指向 `e22c95c` 并推送；GitHub Release `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.10` id `500429299` 三资产 uploaded，API 回读 digest 与本地 SHA256 完全一致。
- **收尾**：三资产已归档 `Downloads\doubao\AudioGo\3.10\`；`go.md`/`todo.md`/`done.md` 回写；清理 target、node_modules、`_build`、诊断日志和旧 3.9 归档（保留最新 3.10、源码、脚本、项目记忆与 `_tools\out` 最新 APK）。

## 2026-12-25（第五十四轮）— 3.7.6：补回 3.7.5 漏打的 libc++_shared.so（启动即崩），磁贴冷启动改用 send 不收面板

- **用户反馈（3.7.5 实机）**：安装 3.7.5 后“什么都没有，音频麦克风都没有”；点通知栏磁贴时面板会闪出/收起才见播放器，要求对照 audio-share（mkckr0）的磁贴行为，并同步 GitHub。
- **3.7.5 崩溃根因**：`logcat` 21:05:11/18/25 三次 `TILE_START` 冷启动均 `java.lang.UnsatisfiedLinkError: dlopen failed: library "libc++_shared.so" not found: needed by .../libgemacast_mobile_lib.so`，栈为 `Rust.<clinit>` ← `WryActivity.onCreate` ← `MainActivity.onCreate`。3.7.5 新写的 `build-375-android.ps1` 只复制主 `.so`，漏了旧 `build-android.ps1` 明确复制并校验的 NDK `libc++_shared.so`（1,794,776 B，SHA256 `46B51D66...`，3.7.4 APK 内有同字节文件）；进程只剩 TileService 绑定，`GemaCastService` 未起，故无界面/无音频/无麦克风。
- **修复**：`_tools\build-376-android.ps1` 复制 `libc++_shared.so` 并强校验 APK 同时含 `assets/index.html` + `libgemacast_mobile_lib.so`（大小与 release `.so` 一致）+ `libc++_shared.so`（大小与 NDK 源一致）；`FULL_REGRESSION_CHECKLIST.md` 增加解包校验 + 真机冷启动检查。3.7.5 发布说明加更正提示。
- **磁贴对照 audio-share**：`QsTileService.onClick()` 正常路径只用 `MediaController.play()` 启动 `PlaybackService`（Media3 `MediaSessionService`），不启动 Activity 也不调用 `startActivityAndCollapse`，所以通知栏保持展开、系统媒体播放器卡片直接出现；仅 `canStartForegroundService()` 失败才 `startActivityAndCollapse`。AudioGo 冷启动必须让 `MainActivity` 在后台初始化 Tauri/WebView：3.7.6 `AudioGoTileService.startInBackground()` 保留 `makeTaskLaunchBehind` + `NEW_DOCUMENT` + creator-side BAL opt-in，将 `startActivityAndCollapse(pending)` 改为 `pending.send()`；1.2 秒内 `MainActivity.hasInstance` 仍为 false 则自动回退 `startActivityAndCollapse` 防死按钮。热进程仍走 `.ipc_port` `TILE_START`。
- **产物**：版本号统一 `3.7.6`（Cargo.toml/Cargo.lock/package.json/tauri.conf.json/version.txt/.release-please-manifest.json/AudioGo.nsi DisplayVersion）；APK `AudioGo-3.7.6-android-arm64.apk` 20,148,932 B / SHA256 `20F4544BD9A423977F7AC383CB84BAB96E6A13BEE2F15C2301756E7D8928648A`，`versionCode=3007006 / versionName=3.7`，解包确认 `libgemacast_mobile_lib.so` 15,635,072 B + `libc++_shared.so` 1,794,776 B + `assets/index.html`，签名 `CN=AudioGo`，已 `adb install -r` 到 Xiaomi 13 Ultra；Windows Setup 4,800,362 B / SHA256 `640A74E1...`，portable 11,914,752 B / SHA256 `3E2C3D3D...`（PE FileVersion/ProductVersion 3.7.6）。
- **验证状态**：全量回归代码/测试项全部 PASS（提交后 -StrictClean 11/11 复核）；安装后用户一直在用拼多多，未抢前台做 `MainActivity`/磁贴点击实测，只完成安装成功 + 解包校验；待用户打开 App 或点磁贴后确认日志 `AudioGoTile cold start: send behind without collapsing shade` 且无 `falling back`，以及 App 界面/音频/麦克风恢复。
- **GitHub 同步**：PR #39 squash 合入 `main`（`853bda03b57be371718f8087c815016e9dee7bd6`），annotated tag `v3.7.6` 指向该 commit；公开 Release `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.6`（id 497360072，draft=false，三资产已上传并通过 digest 核对，`make_latest=true`）。

## 2026-12-25（第五十三轮）— 3.7.5：通知铃声/永久音频焦点丢失后自动暂停并恢复，不再断连

- **用户反馈**：手机来一条通知铃声后 AudioGo 音频直接断连，必须打开 App 点“连接”才恢复；要求查明原因、修好、每版全量回归并把版本发到 GitHub（不通过聊天发文件）。
- **现场与根因**：`adb logcat` + `dumpsys audio` 抓到 19:44:35.191 `com.android.thememanager` 以 `USAGE_NOTIFICATION_RINGTONE / AUDIOFOCUS_GAIN(req=1)` 申请焦点；19:44:35.192 Android 向 AudioGo 派发 `onAudioFocusChange(-1)`（永久 `AUDIOFOCUS_LOSS`）；19:44:37.356 铃声释放（约 2.164 秒）。3.7.4 及以前把永久 LOSS 一律当作“其他音乐播放器抢焦点”，立即 `DISCONNECT` 并 300 ms 后 `stopStreaming()`，会话被拆掉；19:44:56 用户打开 App、19:44:57 日志 `Kill playback (forced teardown, resume_on_return=false)`、`SYNC_STOPPED`，随后手动点连接才恢复。3.7.4 的 `AudioFocusGuard` 只处理 `LOSS_TRANSIENT`，未覆盖这种短铃声却申请永久焦点的 LOSS。
- **修复**：`AudioFocusGuard.kt` 暂停原因细分为 `NONE/TRANSIENT/PERMANENT`，新增 `onPermanentLoss(isRunning,isPlaying)`（支持瞬断升级为永久恢复）、`recoveringFromPermanentLoss`、`onPermanentRecoveryTimeout()`；任何手动暂停/停止/确认播放/GAIN 清状态。`GemaCastService.kt` 的 `AUDIOFOCUS_LOSS` 不再 `DISCONNECT`/`stopStreaming()`：正在播放时只发 `STOP_STREAM` 暂停并保留会话/MediaSession/通知/播放锁，启动 250 ms 轮询（最小稳定 400 ms、总超时 12 s）；`hasOtherActivePlayback()` 用通话模式 + `isMusicActive` + `activePlaybackConfigurations` 中非 `USAGE_MEDIA/USAGE_UNKNOWN` 的活跃播放等待铃声结束（真机日志 `usages=[6]`）；其他声音结束后重新 `requestAudioFocus()`，`GRANTED` 自动 `RESUME`，`DELAYED` 等剩余超时，12 s 仍被持续占用则放弃恢复、释放焦点与锁并保持暂停；`requestAudioFocus()` 改为返回结果码，恢复/播放/暂停/休眠/源空闲/断开/销毁各路径清理恢复定时器，`SYNC_PAUSED` 在恢复窗口内不提前释放播放锁。`AudioFocusGuardTest` 扩到 8 项。
- **真机验证（Xiaomi 13 Ultra `b53cde2a`，Android 16/HyperOS 4）**：为避免抢用户前台，用带临时探针的测试包（已有临时 hook 已全部移除，最终 APK 内确认无探针字符串）置 `PLAYING` + 静音 `USAGE_NOTIFICATION_RINGTONE` 焦点请求：
  - 2 秒铃声：`20:21:26.157` 探针申请永久焦点 → `26.209` 主监听收到 `-1` → `26.217` `audio focus LOSS -> pause/recover playing=true` + `STOP_STREAM`（无 DISCONNECT）→ `26.725` `recovery waiting ... usages=[6]` → `28.211` 铃声释放 → `28.236 other audio ended after 2014ms` → `28.238 recovery granted after 2014ms` → `28.238 audio focus recovered -> RESUME`（失焦到重新恢复约 2.02 秒）。
  - 15 秒持续抢占：`20:21:46.275` LOSS/STOP_STREAM → `46.780 waiting usages=[6]` → `20:21:58.356 aborted: timeout after 12076ms` → 15 s 抢占释放后未再抢回焦点，保持暂停。
  - 探针未建立真实 PC 会话，`RESUME` 后端回执未在探针中覆盖（与 3.7.4 媒体键恢复同链路）；最终 release APK 已 `install -r` 手机（`versionCode=3007005 / versionName=3.7`，签名 `CN=AudioGo`），测试服务已 `force-stop`，未改前台页面；收尾 `accelerometer_rotation=0 / user_rotation=0`。
- **全量回归**：`_tools\run-full-regression.ps1 -StrictClean` 11/11 PASS：Prettier、ESLint 0 error、tsc、bun 355 tests/777 expects、Vite build、cargo fmt、clippy -D warnings、cargo test 704 pass/0 fail/3 ignored（core 509 + mobile 108 + Audio-Go 87）、Android aarch64 cargo check 0 warning、Gradle JVM 33/33（含 AudioFocusGuardTest 8）。
- **产物与版本**：版本号 `Cargo.toml`/`Cargo.lock`/`gemacast-mobile/package.json`/`src-tauri/tauri.conf.json`/`version.txt`/`.release-please-manifest.json` 统一 `3.7.5`，`wix\nsis\AudioGo.nsi` `DisplayVersion=3.7.5`；APK 归档 `Downloads\doubao\AudioGo\3.7.5\AudioGo-3.7.5-android-arm64.apk` 18,346,452 B / `339FB06D4D7AAB792F1B199D7F206B3C009EA7A3519FC97872171BC0DE2BFDA3`；Setup 4,800,150 B / `0BF702EC6661F7B58E6B5993658AB571D604AAE55F8B49F9F2B72CEFA11A2280`；portable 11,914,752 B / `EC93ADC420843EC3ABBC45CEEE29931402F332383409C37F9C628EF24716D338`（PE FileVersion/ProductVersion `3.7.5`）。
- **GitHub 同步**：分支 `fix/3.7.5-focus-loss-recovery`（含 3.7.4 文档回填 `3b4657a` + 修复 `f01294e` + 文档）经 PR #38 合入 `main` 后打 annotated tag `v3.7.5`、创建 GitHub Release 并上传三资产、核对远端大小与 SHA256；旧 PR #37 已关闭，由 PR #38 取代。
- **待用户实机确认**：手机真实播放中接收系统通知铃声/预览铃声时不中断、响完自动继续；正常播放中手动暂停仍不会被迟到焦点事件唤醒；若仍有异常抓 `AudioGoMediaKey` 日志。发布脚本 `_tools\release-3.7.4.ps1` 复制为 `release-3.7.5.ps1` 使用（需 `pwsh` 运行）。

## 2026-12-25（第五十二轮）— 3.7.4：全量自检修复 + 无 WebView 后台平台桥 + 全量回归门禁

- **用户反馈**：质询 3.7.2/3.7.3 为何反复“修一个出另一个（丢芝麻捡西瓜）”，要求自检原因、以后每版完成后全量重跑回归，并重新通读全项目找隐藏 bug/可优化项。
- **本轮定位并修复 5 类缺陷**（详见 `RELEASE_NOTES_3.7.4.md`）：① 音频焦点状态机（新增 `AudioFocusGuard`，手动暂停释放焦点、瞬断只恢复自己暂停的流、永久丢失带令牌延迟清理）；② Kotlin/Rust 媒体命令乱序（单线程 FIFO + 单 worker）；③ 恢复失败仍虚假 PLAYING（`RESUME #epoch`/`RESUME_RESULT`、ACCEPTED 回执、20s 超时/350ms 旧后端回退、前端 `sync_native_playback_paused` 回写 `SYNC_PAUSED`）；④ 空服务驻留/线程泄漏（迟到 `SYNC_PAUSED`/`SYNC_SOURCE_IDLE` 无 session 直接 `stopSelf`，`onDestroy` 关执行器/释放焦点）；⑤ 真机全量回归时新发现的无 WebView 断网重连缺陷。
- **第 5 类缺陷（本轮真机抓到的“之前没发现”问题）**：移除 MainActivity 后关/开 Wi-Fi，每秒钟刷 `Background streamer rebind failed: platform bridge failed: Failed to find main webview window`。根因是 Rust 设备密钥/受信电脑指纹/传输类型/服务同步仍只走 `main` WebView JNI，WebView 销毁后自动重连认证失败；同时 `on_peer_presence` 触发 gap 重连时未刷新 `last_peer_presence`，失败后每秒 Presence 都重复触发。修复：新增 Kotlin `NativeBridge`/`PlatformBridge` + Rust `Java_com_apir_gemacast_NativeBridge_registerVm` JNI 后台桥（注册应用 Context，无 WebView 时用应用 Context 完成平台读取和服务同步；首次配对确认仍要求开 App）；`MainActivity` 原方法委托 `PlatformBridge` 共用一份实现；`on_peer_presence` 无论重连成败都消费当帧时间戳；补 `failed_presence_gap_rebind_is_not_retried_on_every_1hz_frame` 单测；R8 keep 两个新类。顺带删除 `call_native_transport_check` 重复 JNI 块。
- **回归流程**：新增 `PROJECT_MEMORY/FULL_REGRESSION_CHECKLIST.md` 与 `_tools/run-full-regression.ps1`；发布前 `-StrictClean` 实跑 11/11 PASS（Prettier、ESLint 0 error/1 warning、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy -D warnings、cargo test 704 pass/0 fail/3 ignored（core 509 + mobile 108 + 87）、Android aarch64 cargo check 0 warning、Gradle JVM 29/29）。
- **真机（Xiaomi 13 Ultra / b53cde2a，最终 APK PID 15302）**：安装 `versionCode=3007004 / versionName=3.7`，release 签名 `CN=AudioGo`；`AudioGoNativeBridge` 注册成功；无 WebView 两轮 STOP→RESUME、快速连按 3 次、前台暂停/恢复、暂停释放焦点/恢复申请焦点均通过；移除 MainActivity 后关 Wi-Fi 14 秒再开，只出现一次 `Presence returned → Rebinding session → Connect`，AudioTrack 重建，无 `Failed to find main webview window` 且不再每秒重试，恢复后无 WebView 暂停→恢复通过；PAUSED 时 `GemaCastSession/7` 带 `launchIntent`，通知文案正常。**未真机触发项**：断 Wi-Fi 按恢复时后端仍成功启动本地等待流并回 OK，未走到 `RESUME FAIL` rollback（已在发布说明如实标注）；麦克风采集/叠字链路本轮未改，只确认前台服务类型 `0x82`（mediaPlayback+microphone）；卡片点击进 App 未自动点击，只验证 `launchIntent`。
- **最终产物**：APK `AudioGo\3.7.4\AudioGo-3.7.4-android-arm64.apk` 19,830,728 B / SHA256 `98000AC3ABD02D48C7A21A56B71634C89D00BD260A157B13802BD967131DE081`（符号 `Java_com_apir_gemacast_NativeBridge_registerVm` 已确认在 `.so`，R8 后 `NativeBridge` 方法名保留）；Windows Setup 4,800,209 B `88F8AA8F...`、portable 11,914,240 B `DB1F6FA8...`（PE ProductVersion 3.7.4）。
- **GitHub 同步**：PR #36 全部 CI（12 项，含 Android arm64 test APK / Windows desktop test build）success 后 squash 合入 `main`（`13098f6c322afb31a82a2674b29634a2ff1ec1b2`）；annotated tag `v3.7.4` 指向该 commit；GitHub Release `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.4` 已发布，三资产大小与 SHA256 与本地归档一致（release id 497116115）。发布脚本需用 `pwsh` 运行，Windows PowerShell 5.1 会因 UTF-8 中文解析失败。
- **收尾状态**：`accelerometer_rotation=0 / user_rotation=0`、`cmd window user-rotation lock 0`；`/sdcard/ag374_ui.xml` 已清；Wi-Fi 恢复；手机已切回用户原来的小红书前台，AudioGo 后台会话 `GemaCastSession/7` 为 PAUSED（16:28:17 外部媒体键 127 触发 `toggle -> STOP_STREAM`，非本会话注入）；未杀/重启 PC `Audio-Go.exe` PID 13604（旧 1.4.8 保持运行），未动妙想桌面/镜像服务。发布后已另提文档回填 PR 记录本节。

## 2026-12-25（第五十一轮）— 3.7.3：修复无 WebView 时媒体键/通知暂停后无法恢复

- **用户反馈（3.7.2）**：① 音频和麦克风都没有；② 点系统播放器卡片进不去 App；③ 眼镜双击无效；质问“真的修好了吗、为什么修一个出另一个”。
- **根因**：
  - 3.7.2 媒体键/通知命令仍等 Rust 通过 WebView 回写 `SYNC_*`；界面被系统回收后回写报 `Failed to find main webview window during playback-state query`。Rust 已执行 `STOP_STREAM` 暂停 AAudio，Kotlin `isPlayingState` 却停在 `true`，后续每次双击继续发 `STOP_STREAM`、永不发 `RESUME`，音频永久停住；MediaSession 仍显示 `PLAYING`。现场 `dumpsys audio` AAudio `state:paused` 与 `dumpsys media_session` `PLAYING(3)` 矛盾即此因。
  - “麦克风没有”：3.7.2 现场 13:29 自动麦仍采集 4.6 s / 6.4 s / 5.6 s（`rec start ... not silenced`，无 `App op 27 missing` / FGS rejected / yield）；3.7.3 真机又抓到内置麦与眼镜麦真实人声电平，停采后 A2DP 重连、开闸、预缓冲、收包恢复。直接原因是音频流被上述状态卡死停住，不是麦克风链路坏。
  - “点播放器卡片进不去”：3.7.2 系统日志 13:22:48.918 / 13:22:56.470 / 13:23:01.157 三次 `START ... com.apir.gemacast/.MainActivity with LAUNCH_SINGLE_TOP from uid 10363 ... realCallingUid=1000`（系统媒体面板 PendingIntent），每次都被拉起；同期其他会话 adb 自动化（`test_generic.py 淘宝` PID 7920 + uiautomator）在 13:22:53/59、13:23:03/05/09 连续把淘宝/HOME 拉到前台覆盖，造成“进不去”；13:30 后又在操作小红书/装 APK。本版未改卡片点击逻辑，`setSessionActivity` 保留。
- **3.7.3 改动**：
  - `GemaCastService.kt`：新增 `resumeFromNativeControl(source)` / `pauseFromNativeControl(source)`（本地 `sendUdpCommand` + 立即更新锁/MediaSession/待机计时）；`applyPlayingState()` 置 `sourceIdle=false, isRunning=true, disconnectRequested=false`，必要时加载自动麦配置，确保 MediaSession active、WakeLock、音频焦点并发布 PLAYING；`applyPausedState()` 置 `sourceIdle=false`、释放播放锁、必要时保留 multicast lock、发布 PAUSED。`onPlay/onPause/onStop/onMediaButtonEvent` 与 `onStartCommand` 的 `transition.command`（USER_PAUSE/USER_RESUME/USER_DISCONNECT）均改为本地立即执行，不再等 Rust SYNC；WebView 存活时 `SYNC_*` 仍覆盖乐观状态；`transition.cleanup` 条件改为 `if (disconnectRequested || finalStop || mediaSession == null) stopStreaming() else enterDormant()`，避免本地断开后迟到的 `SYNC_STOPPED` 复活暂停面板。
  - `Output route check` 日志追加 `devices=[id:type,...]`；`PlaybackStateReducer.kt` 仅注释更新。版本号统一 3.7.3（`.release-please-manifest.json` / `Cargo.toml` / `Cargo.lock` / `package.json` / `tauri.conf.json` / `version.txt`）。
- **验证**：`bun test` 355 pass；Android JVM 单测 25 tests / 0 failures；APK versionCode `3007003` / versionName `3.7`，19,822,728 B，SHA256 `D9D10463224C6D8B2E5145F61E5A4E014DFADB0F9B7C476C694777621706846D`；Windows Setup 4,800,367 B / SHA256 `CA349B755BCB4DB3C61A76D3D0FE8F38F90E33E5741C6AB64D727C563C93B3CF`；portable 11,914,752 B / SHA256 `63C39CA6CD6E8E63A77F5B136FD4647B6B51112E6CA0E633632EA7750FBE1DC6`（ProductVersion 3.7.3）；归档 `Downloads\doubao\AudioGo\3.7.3\`。
- **真机（Xiaomi 13 Ultra / b53cde2a，13:51:00 安装 3.7.3，PID 4132）**：
  - 用 `am stack remove` 销毁 `MainActivity` 但保留服务与 Rust（日志持续 `Failed to find main webview window` / `Activity exit requested while playback service is active`），复现无 WebView 场景；`activity_lines=0`，媒体会话 `GemaCastSession/4` 仍可控制。
  - 13:53:02 key 127 `playing=true`→`STOP_STREAM`（Rust `no WebView` 执行），本地 `playing=false`、session `PAUSED(2)`；13:53:27 再按 `playing=false`→`RESUME executed in backend (no WebView)`、`Starting output stream`、Oboe 48000Hz 重开、首包到达，`playing=true`、session `PLAYING(3)`。13:55:27/37 复测一轮同样 STOP→RESUME 成功，AAudio `piid:1247 state:started`。
  - 实时自动麦（用户真实 PC 语音输入触发）：13:51:29–44 内置麦 `inPeakDb=-25.76/-25.21/-29.46`，停采音量恢复 0→42 稳定；13:53:05 起眼镜麦 `Xiaomi AI Glasses 84D0`，`Bluetooth route ready 1157 ms`，`inPeakDb≈-9.0`；13:55:13 停采后 `A2DP early gate open ok=true`、`output gate OPEN ... rebuilt stream on A2DP`、`Prebuffer complete`、`A2DP profile verify ok=true`、`Media volume restore stable at 30`，AAudio 恢复。
  - 方向锁收尾 `lock 0 / accelerometer_rotation=0 / user_rotation=0`；期间发现被某方改成 `free/1/0`（非本会话命令；疑似其他自动化），已恢复，收尾需再复查。
- **已知限制 / 未验证**：无 WebView 时用户主动媒体键/通知操作本地生效，但 Rust 内部源空闲等自动状态仍无法回写 MediaSession；未在无其他自动化干扰下手动点播放器卡片；未做真人过夜复测；3.7.2 现场 13:32–13:33 `Output route check changed=true a2dp=true` 原因仍未确认，本版仅加 `devices=` 日志。
- **GitHub 同步**：PR #34 必需 CI（Frontend / Backend Android+Windows / Website / Audit 等）全部通过后 squash 合入 `main`（`60800035d73f1b252e5e7ad6ad9949f28193e21f`）；annotated tag `v3.7.3` 指向该 commit；GitHub Release `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.3` 已发布，三资产大小与 SHA256 已与本地归档核对一致（APK 19,822,728 B D9D10463…、Setup 4,800,367 B CA349B75…、portable 11,914,752 B 63C39CA6…）。收尾复查方向锁 `lock 0 / accelerometer_rotation=0 / user_rotation=0`。

## 2026-12-25（第五十轮）— 3.7.2：修复后台麦克风没声、过夜播放器消失、眼镜 HFP 抖动导致的叠字

- **用户反馈（3.7.1）**：① 电脑语音输入时手机没声；② 过夜起床系统播放器里没有 AudioGo（参考 audio-share）；③ 早上电脑看视频疑似叠字。
- **根因**：① Android 17/HyperOS 后台拒绝给 FGS 新增 `microphone` 类型（`Microphone FGS type rejected in background; kept foreground types=2`），audioserver `App op 27 missing, silencing record`，自检 `isClientSilenced` 误判本地应用占用而 yield，PC 看到 `ReverseMic ... early eof`。② AudioGo session 一直在栈里，但夜里 piliplus（03:33–10:21）和系统语音朗读（10:42）多次发布状态被 `MediaSessionStack` 推到栈顶，AudioGo 长时间不发布；12:10:48 进程又被 HyperOS `killBackgroundUserProcessesWithAudioRecordPermission` 杀。③ 眼镜 HFP/SCO 每 2–3 秒通断而 A2DP 一直在线，`outputDeviceDescriptors()` 把 SCO sink 出现/消失当成路由变化，11:59–12:04 触发 14+ 次 `Output route check changed=true` → `OUTPUT_ROUTE_CHANGED` → Rust `Restart session` / Oboe 重开，听感叠字；另有 11:32 解锁时一次 0.7s Wi-Fi 交付缺口（次要）。
- **3.7.2 改动**：
  - `GemaCastService.kt`：新增 `microphoneFgsTypeHeld`，`foregroundServiceTypes()` 在 App 窗口有焦点（`MainActivity.isUiVisible`）或刚点磁贴（5 s 内）时允许请求 `MEDIA_PLAYBACK|MICROPHONE`；`startForegroundWithTypes()` 记录/回退 held；`promoteMicrophoneFgsType()` 由 Activity 焦点/服务连接触发；`showMicrophoneOnlyNotification()` 保留已持有 mic 类型；`stopStreaming()` 回到自动麦待命时不再 `stopForeground(REMOVE)` 丢类型。
  - `MainActivity.kt`：`isUiVisible` 仅在 `onWindowFocusChanged(true)` 置真、失焦/onPause/onDestroy 置假；焦点/服务连接调用 promote 与 reclaim。
  - `AudioGoTileService.kt`：`lastUserInteractionAt` 记录磁贴点击，供服务尝试拿 mic 类型。
  - 媒体卡片：`ensureMediaSession()` `setSessionActivity(PendingIntent ... MainActivity)`；`publishPlaybackState()` 每次带递增 `audiogo_state_sequence` + 时间戳 extras，确保 `MediaSessionStack` 触发 `onPlaybackStateChanged` 推栈顶；`ACTION_USER_PRESENT`（350 ms）与 `ACTION_SCREEN_OFF`（600 ms）触发 reclaim；锁屏/焦点/服务连接/待机或源空闲 15 秒看门狗 reclaim；`RECLAIM_MEDIA_PANEL` 调试 action；`enterDormant()` 复用 `publishPlaybackState`。
  - `OutputDeviceChangeTracker.kt`：新增 `filterTrackedOutputDevices(devices, modeNormal, hasA2dp)` / `isA2dpOutputType()`：正常媒体模式且 A2DP 存在时过滤 `TYPE_BLUETOOTH_SCO`；A2DP 上下线、通话模式 SCO 仍跟踪；`GemaCastService.trackedOutputDeviceDescriptors()` 统一 seed 与轮询；新增 2 个回归单测。
  - 版本号 3.7.2（`tauri.conf.json` / `package.json` / `Cargo.toml` / `version.txt` / `.release-please-manifest.json`），补 `RELEASE_NOTES_3.7.2.md`、CHANGELOG、README。
- **验证**：`bun test` 355 pass；Android JVM 单测 25 tests / 0 failures（含 `OutputDeviceChangeTrackerTest` 6 项）；APK versionCode `3007002` / versionName `3.7`，签名 `CN=AudioGo`，19,807,080 B，SHA256 `932A96AAD44C24FD7353FEDE12FB7CF9348DC88CDEEBB41D81429B9CEA2E9C47`；Windows Setup 4,800,415 B / SHA256 `E6FB2D1F8EDD42AF1F266B5928B37A5B726BF8D174E12C3018DF37577CCB068E`；portable 11,914,240 B / SHA256 `639E6E3849F3C5E088DF7C412B17303EDB405A6E5A0C4D38D79FB6C19FF73A76`；归档 `Downloads\doubao\AudioGo\3.7.2\`。
- **真机（Xiaomi 13 Ultra / b53cde2a，12:43:20 安装 3.7.2）**：前台打开 12:44:06 日志 `Microphone FGS type held (types=130)`；按 HOME 后发 UDP `micDemand`：`PC microphone demand -> auto capture started`，眼镜麦 1110 ms 就绪，PC `[ReverseMic] Android microphone connected`，只在信标结束后断开；期间无 `App op 27 missing` / 无 FGS rejected / 无 `Mic yielded to local app`。`dumpsys media_session` 显示 GemaCastSession 在 Sessions Stack 首位且 `launchIntent=PendingIntent...startActivity`；返回前台 `AudioGoMediaKey: panel reclaim reason=window_focus playing=true running=true`，PlaybackState `updated` 从 1441087 变 1498765；`USER_PRESENT` receiver 已注册。SCO 激活/释放周期内未再出现 `Output route check changed=true force=false`。方向锁收尾需复查 `lock 0 / accelerometer_rotation=0 / user_rotation=0`，未动妙想桌面。
- **已知限制**：全新开机/进程被杀后，Android 14+ 不允许后台服务新增 `microphone` 类型，需至少让 AudioGo 界面前台一次（或点通知/磁贴）才能拿到并保持；HyperOS 低内存仍可能按 `killBackgroundUserProcessesWithAudioRecordPermission` 杀进程。
- **GitHub 同步**：PR #32 全部必需 CI 通过后 squash 合入 `main`（`533cc928851ebca9f982d4afafe006a1d9d3db4b`）；annotated tag `v3.7.2` 指向该 commit；GitHub Release `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.2` 已发布，三资产大小与 SHA256 已与本地归档核对一致（Setup 4,800,415 B E6FB2D1F…、portable 11,914,240 B 639E6E38…、APK 19,807,080 B 932A96AA…）。收尾复查方向锁 `lock 0 / accelerometer_rotation=0 / user_rotation=0`。

## 2026-12-25（第四十九轮）— 3.7.1 完成并同步 GitHub（1.4.7 → 3.7.1）

- **当前状态**：Android 3.7.1 已装在 Xiaomi 13 Ultra（b53cde2a，versionName 3.7 / versionCode 3007001，release 签名，APK SHA256 `559B5F9A46887CF49BD740EF420E57C3FDC2DE80A8487D5F4EC3C6A56703C923`）；停麦硬闸 + 3.7.1 提前开闸已真机日志验证（停麦 21:18:13.030 → A2DP 路由就绪 15.875 → Output route check 15.949 → Restart 16.106 → Oboe Stream opened 16.140 → early gate OPEN 16.252 → Prebuffer complete 16.403），等待用户实听确认恢复时长与无外放。
- **本轮改动摘要**：3.3–3.5 系统音量/ADJUST_MUTE 方案在 HyperOS 4 不可靠已废弃；3.6 在 Rust/Oboe 播放回调加进程级 `OUTPUT_FORCED_SILENCED` 硬闸，停麦即关、A2DP 校验通过才开，不再改系统媒体音量；3.7/3.7.1 在路由就绪并请求重建后 300 ms 提前开闸，verify 仍保留且 A2DP 移除时立即回关，轮询 80→40 ms，合并 `getDevices`，修复启动瞬间取消 A2DP 重连导致 20 秒超时。实测 3.7 探针 2.86/3.61/2.90 s，3.7.1 真实周期 3.37 s（遇 HyperOS A2DP 二次掉线），路由就绪→Prebuffer 0.53 s（3.6 同段 1.63 s），无外放漏声。
- **Windows 3.7.1**：workspace 版本/version.txt/manifest/NSIS DisplayVersion 统一 3.7.1，重新构建安装包与便携版（ProductVersion=3.7.1），归档到 `Downloads\doubao\AudioGo\3.7.1\`：`AudioGo-3.7.1-Setup.exe`（4,800,148 B，SHA256 `DB67A68CF620EB7FE435D6625B4CCEB863DB69AD1F3A0BC818311C5C6E6CFCBD`）、`AudioGo-3.7.1-portable.exe`（11,914,752 B，SHA256 `7C369DB3343F7C608404FEC5B06C7805F4270FE4CBB38708C39EE9860B3AB477`）；同时包含 `gemacast-pc/src/tasks/reverse_mic_server.rs` 对 CABLE Input 流失效自动重开的修复。
- **GitHub 同步**：此前只有 1.4.7 在远端（`a03354e`），2.1–2.4 本地 commit 未推送，2.5–3.7.1 未提交；本轮补写 `RELEASE_NOTES_3.7.1.md`、根 CHANGELOG、README，提交全部改动，经 PR #30（squash）合入 `main`（`7fb3272`），annotated tag `v3.7.1` 指向该 commit，创建 GitHub Release `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.1` 并上传 Setup / portable / Android APK 三个资产（大小与 SHA256 已与本地归档核对一致）。以后每个版本发布当步同步提交、推送、打 tag 和 Release。
- **清理/注意**：`AudioGo\_build`、旧版本包此前已清理；回退包 `2.9`、`3.6` 保留；后续如用户要求删除旧回退包再清理。不要动妙想桌面/`MiScreenShare.exe`，手机竖屏锁保持 `lock 0 / accelerometer_rotation=0 / user_rotation=0`。

## 2026-12-24（第四十八轮）— 3.2 正式实装：修复自动麦让麦时开始提示音循环重播

- **当前手机状态**：`b53cde2a` 装着 **3.2**（`versionName=3.2 / versionCode=3002000`，release 签名，`lastUpdateTime=2026-12-24 19:05:05`，APK SHA256 `E19C2A709F74602C416967694480366B153242DB19C06E797D097340A074D645`）；装后已启动并恢复传输，`GemaCastSession/37` PLAYING，PC `AudioSend` 34 KB/s 正常；测试后手机已切回微博前台。方向锁收尾 `cmd window user-rotation` = `lock 0`、`accelerometer_rotation=0 / user_rotation=0`（竖屏锁定保持），未动妙想桌面。
- **用户反馈与根因**：“一直在播开始的提示音，音频倒是没问题”。现场 PC 日志（10:41:41–47、10:53:46–56 UTC）CABLE Output 占用时 reverse mic 5 次新连接每次都 11–81ms `early eof`；手机 18:41:54–56.169 四次 `Mic cue ready ... cue=13 ... ms=820`，每次间隔 300–400ms，最后一次还在停采后。原因是微信输入法/本地录音抢占后 AudioGo yield 释放 AudioRecord，但 HyperOS/Android 17 的 `activeRecordingConfigurations` 在释放瞬间变空，`captureLoop` 误以为空闲立即重开：先做 SCO/蓝牙握手并在 140ms 后播开始音，紧接着 `startRecording()` 又被系统静音回调 yield → 0.6–0.8 秒一轮重播提示音 + 重建 TCP。
- **3.2 修复（`MicrophoneCapture.kt`）**：① 新增 `readyCueConsumed`，每个 capture 会话最多一次开始提示音；`launchReadyCue` 延迟后与 `playCue` 监控循环都检查 `running/yieldRequested/suppressed/waitingForResume/supersededByNewerCapture`，让麦/停采后不再补响。② 让麦重试指数退避 `800→1600→3200→4000 ms` 封顶，重开前还须连续空闲 600ms；单次采集 ≥2 秒重置退避；`resumeFromYield()` 手动恢复立即清退避。让麦期间不再重播开始音，也不会每 0.7 秒重拉 SCO/TCP。
- **验证**：① PC 开 CABLE Output 20s + 第 3s 起 `app_process` 录音 8s：只响 1 次开始音（19:05:48.083）→ 19:05:49.192 yield（800ms）→ 19:05:58.085 恢复且日志 `Mic cue ready skipped: already cued in this capture session`，PC 只重连一次（11:05:58.548–11:06:06.966），只响一次 220ms 停止音；② 3 次 2s 抢占抖动：只响 1 次开始音，四次 yield 退避 800/1600/3200/4000ms，全程无额外开始音，停采后 A2DP/34KB/s 自动恢复。音频播放、停麦恢复未受影响。日志 `_tools\audit-glasses\demand32-android.log`、`demand32b-android.log`、`demand32*.out`。
- **产物与清理**：`C:\Users\Administrator\Downloads\doubao\AudioGo\3.2\AudioGo-3.2-android-arm64.apk`（19,804,728 B / 18.89 MB）；`3.1` 旧包目录已永久删除，`2.9` 回退包保留；构建日志 `build32-fix1.log`（完整构建；Kotlin lambda `return@Thread` 修正前失败）、`build32-fix2.log`（`-Resume -SkipCargo` 成功）。`_build`（约 2+ GB）、`_tools\micjam`、`/data/local/tmp/micjam.dex`、`demand32*.wav`、`_tools\out` 临时 APK 均已清。源码改动仍在 `audiogo-git` 工作区**未 commit / 未 push**。
- **尚未确认**：真实微信输入法长时间连续语音输入时的听感/恢复（脚本抢占已验证）；自动麦恢复时按新逻辑不会再补响开始提示音，是否接受需用户实听反馈。

## 2026-12-24（第四十七轮）— 3.1 正式完成：停麦恢复约 2.4–2.8 秒、磁贴冷启动修复、干净正式包

- **当前手机状态**：`b53cde2a` 装着干净正式 **3.1**（`versionName=3.1 / versionCode=3001000`，release 签名，APK SHA256 `7E58D9DC69E14C75DA9157D9C1D18D106B9233A56844B60784FA9E438E90ACE6`）；`GemaCastSession/28 PLAYING(3)`，A2DP `Xiaomi AI Glasses 84D0 <- ACTIVE`、HFP ACTIVE；包内已无 `DebugA2dpTestReceiver`。最新实测周期：16:12:58.825 停麦 → 16:13:01.160 `Restart session` → 16:13:01.206 `Prebuffer complete`（2.38 秒）→ 16:13:02.565 `A2DP profile verify ok=true state=connected playing=true a2dp=true mode=0 mediaVol=30 muted=false attempt=1`。另一轮 cycle9：16:12:36.275 停麦 → 39.003 Restart → 39.068 Prebuffer（2.79 秒）。
- **3.1 改动（详见 CHANGELOG 第四十七轮）**：
  - `GemaCastService.kt`：Android 12+ 通过反射 `BluetoothA2dp.disconnect(device)/connect(device)` 真重连 A2DP profile（需 `BLUETOOTH_CONNECT`，Manifest 已有）；`MicrophoneCapture` 在播放 220 ms 停止提示音**之前**回调 `onBluetoothCleanupStarting()` 提前启动 A2DP 重连（提示音走 SCO，实测 cue 仍 `usage=voice bluetoothCall=true ms=220`）；`waitForA2dpRouteThenRebuild` 保持 80 ms 轮询 + `sawAbsent` 门控，消除 fast5 的双重启；`scheduleOutputDeviceCheck` 在重连等待期间忽略非强制回调，并用 `outputDeviceCheckForcePending` 防止排队中的强制重建被 AudioDeviceCallback 的 550 ms 检查替换（cycle8 抓到的真 bug，修复后 cycle9/10 均正常重启）；`cancelPendingA2dpBounceForNewCapture`/`onDestroy` 清理。
  - `MicrophoneCapture.kt`：停止提示音缩短（150 ms 音 + 70 ms 尾静音=220 ms，原 450 ms）；finally 先 `onBluetoothRouteReleased()` 后 `restoreMediaVolumeAfterCapture()`；新增 `onBluetoothCleanupStarting` 回调与 `postCaptureCleanupNotified` 防止重复触发。
  - `AudioGoTileService.kt`：磁贴冷启动 800 ms 合并三次并发回调 + `PendingIntent.FLAG_UPDATE_CURRENT`。
  - 调试清理：删除 `DebugA2dpTestReceiver.kt`、Manifest `DEBUG_A2DP_RECONNECT` receiver、`GemaCastService.debugInstance/debugTriggerA2dpReconnect`。
- **对照与结论**：立即重连（fast5）3.4–3.7 秒且可能双重重启；等 SCO state 10 再重连（fast6）4.2 秒，慢了（握手没和 SCO 拆链重叠）；最终提前到停止音前启动 + 强制重建保护后稳定在 **2.38–2.79 秒**、单次 `Restart session`。剩余约 1.7–1.9 秒属于系统/蓝牙 A2DP 重新可用（`handleBluetoothActiveDeviceChanged`/sink available）的固有时间，App 层未发现可再安全压缩的步骤。
- **产物与清理**：正式 APK 归档 `C:\Users\Administrator\Downloads\doubao\AudioGo\3.1\AudioGo-3.1-android-arm64.apk`（19,804,720 B / 18.89 MB）；3.0 旧包目录已永久删除；回退包 `2.9\AudioGo-2.9-android-arm64.apk` 保留；`_build`（约 2.29 GB）与 `_tools\out\AudioGo-android-arm64.apk` 已清；关键日志在 `_tools\audit-glasses\build31-final2.log`、`opt-cycle9.log`、`opt-cycle10.log`（早期对照：`build31-fast5.log`/`opt-cycle2.log`、`build31-fast6.log`/`opt-cycle3.log`、`build31-fast8b.log`/`opt-cycle5.log`、`opt-cycle8.log`）。**源码改动仍在 `audiogo-git` 工作区未 commit / 未 push**（分支 `release/1.3.0`）。
- **未完成/待用户确认**：
  1. **耳朵听感确认未做**：用户之前说“需要测的话喊我，我随时都在”。最后只做了自动麦克风周期日志验证（`Restart`/`Prebuffer`/`verify ok`），没有让用户实际听“停麦后几秒出声”和结束提示音音量。如用户要复测：让他开一次微信语音输入停麦，或直接喊他听一次。
  2. **双路（音响+眼镜）延迟听感**（#68）仍挂着，本轮未测。
  3. 微信输入法念稿识别验收（#64）本轮未做（3.1 只改提示音/A2DP 恢复/磁贴，不改识别前端）。
  4. 3.0 的暂停过夜/媒体键 reclaim 修复在 3.1 中保留，但本轮未重新逐项验收（代码未回退：`ACTION_SCREEN_OFF` + reclaim 逻辑仍在 `GemaCastService.kt`）。
- **方向锁**：16:12 左右收尾检查 `cmd window user-rotation` = `free`、`accelerometer_rotation=1`、`user_rotation=0`，无需处理；未动妙想桌面。
- **构建提示**：`_build` 已删除，下次改代码需完整构建（不能用 `-Resume` 镜像）；`audiogo-git` 是源码真本，改动未同步到任何临时镜像。

## 2026-12-24（第四十六轮）— 3.0 实装 + 音频延迟核查（未发现播放链路变慢）

- **3.0 已真机安装**：用户 14:27 左右确认“已经是明天了，需要装就装”，`adb install -r` 成功；`com.apir.gemacast` versionName 3.0 / versionCode 3000000，PID 31404，`GemaCastSession PLAYING(3)`，A2DP 眼镜在线；装后 PC `AudioSend` 33–34 KB/s、`expired_recv_frames=0`、手机 `AudioReceive` 0 丢包。安装后用户正在用眼镜麦，3.0 日志正常出现 `Mic level ... limiter=1.0 levelDb=...`（单级慢电平），未打断。完整念稿识别/停麦 bounce 验收仍需后续（#64 保持进行中）。
- **音频延迟核查（#67）**：PC `[AudioSend] Window` 日汇总：12-22 平均 `max_recv_age_us` 2.25ms、max 150ms、过期帧 404；12-23 1.48ms / 180ms / 1257；12-24 1.08ms / 94.4ms / 43；`max_frame_age_us` 三天均约 10ms（10ms 帧周期）。手机端 `[Oboe] Output buffer` 19/19 次全为 burst 192 帧(4ms)、granted 384 帧(~8ms)、latency_estimate=8ms；`[JitterMgr] Depth` 2.9 期 93% 窗口 target≤4 帧（约 30–40ms），偶发网络交付停顿会短时升到 10–23 帧（约 200ms）再回落；3.0 装后实测 target 3–4 帧、0 丢包。代码最近改动集中在麦克风/提示音/A2DP 恢复，未改采集、jitter、Oboe 播放路径。
- **结论**：稳态播放链路延迟没有变大（网络+抖动+Oboe 约 40–50ms，不含蓝牙 A2DP 硬件约 270–320ms）；变长的是“用完麦克风后重新出声”的等待（2.8 起停麦强制 A2DP bounce + 重建，约 2 秒；3.0 路由未就绪时最多额外等 2.5 秒），这是防眼镜哑的代价。方向锁收尾：查得再次被锁 `lock 0 / accelerometer_rotation=0`，已按用户要求 `cmd window user-rotation free`，复查 `free / 1 / 0`；未修其他抢占。

## 2026-12-24（第四十五轮）— 停麦后眼镜无声彻查：推翻端点静音误判 + A2DP bounce 延迟就绪加固（3.0 候选重打）

- **用户反馈**：又没声音了，“麦克风好好的，是麦克风跟这个音频冲突还是怎么着”，要求彻查并看同类双向项目有无此问题、能否根治。**手机仍装 2.9**，本轮只读排查 + 改代码重打包，未安装/强停/派发媒体键，未关妙想桌面。
- **本次现场（推翻上一轮“Windows 端点静音致无声”误判）**：`audiogo.log` 的默认输出 `1 - Mi TV` 在 11:29:21–12:40:33 为 `muted=true`，但 PC 1.4.8 `wasapi_loopback.rs` 台式机走 classic endpoint loopback，不读 `GetMute`，只应用音量标量；静音期间 11:42–12:13、12:29–12:36 仍持续采到 `bytes=34xxx` 真音频，逐分钟均有 loud 窗 → **端点静音不是无声原因**。`dumpsys audio` 对齐：12:36:51.8–12:37:21.9 麦克风会话，停麦后 12:37:23.4 新 AAudio 4167 started，PC 12:37:24–12:37:33 发真音频约 10 秒，随后 12:37:34–12:40:33 `AudioSend` 仅 `bytes=1800`（PC 源侧无音频/静默，`Desktop counters silent_buffers` 未增）；12:38:18–12:38:53 再次麦测，12:38:55.0 新 AAudio 4199 在 A2DP `deviceIds:[979]` started、未静音、`STREAM_MUSIC` 恢复 `bt_a2dp idx:30`，但该段 PC 无真音频，所以手机没声至少部分是源无音频。12:40:33 端点变 `muted=false`（非本助手操作），12:40:34 起 PC 回到 22–34 KB/s，12:44–12:47 手机 `GemaCastSession PLAYING`、`AudioTrack maxAmplitude` 非零，当前声源是 `msedgewebview2.exe PID 5636`（peak 0.2566；`Audio-Go.exe` keepalive、`MiScreenShare.exe` vol=0 muted=1 peak=0）。
- **历史确定复现的根因（2.6 复盘）**：PC 持续 34 KB/s 真音频、手机新播放器在 A2DP started/unmuted、系统媒体音量 30，但眼镜听不到 → SCO→A2DP 后眼镜端偶发无声（HAL 有信号）。2.8 的 bounce 有漏洞：停麦回调时若 `getDevices(outputs)` 尚未列出 `TYPE_BLUETOOTH_A2DP` 或 `audioManager.mode != MODE_NORMAL`，旧代码只 `scheduleOutputDeviceCheck(900ms)` 就 return，**直接跳过 A2DP off/on bounce**；12:38:53 停麦→12:38:55 新播放器约 1.06 s，符合跳过路径。
- **3.0 加固（`GemaCastService.kt`）**：
  - `bounceBluetoothA2dpRouteAfterMic(gen, resetAttempts)`：代际不符→skip；支持 `a2dpBounceAttempts`（最多 2 次）；A2DP/`MODE_NORMAL` 未就绪不再跳过，打 `A2DP route not ready after SCO release (a2dp=... mode=...); waiting before bounce` 后进入 `scheduleA2dpReadyBounce` 每 150 ms 轮询，最多 2.5 s；就绪打 `A2DP route ready after X ms; starting post-mic bounce`。
  - `startA2dpRouteBounce`：`setBluetoothA2dpOn(false)` → 450 ms → `true` → `scheduleOutputDeviceCheck(600ms, force)`；若 polling 超时则 `restoreA2dpAfterDeferredTimeout` 恢复 A2DP 并 300 ms 重建输出。
  - `scheduleA2dpBounceVerify`：约 1.6 s 后打 `A2DP post-mic verify ok=... attempt=... a2dp=... mode=... mediaVol=... muted=...`；不满足且尝试 <2 次则再 bounce 一次。
  - `cancelPendingA2dpBounceForNewCapture` 同时清理 restore/ready/verify 三类 Runnable 与尝试次数；进入 bounce 时若上次被取消留下 `a2dpRouteSuspendedByBounce` 先恢复 A2DP；`onDestroy` 同步移除新回调并恢复路由。
- **同类/资料结论**：Bluetooth Classic 的 A2DP（单向高音质媒体）与 HFP/SCO（窄带双工麦）硬件协议不能并行，开麦时系统必切 HFP、媒体被暂停/静音；AudioRelay、audio-share、Android 普通应用都绕不过，成熟做法是开麦静音/停媒体、停麦恢复并强制重建 A2DP 路由（或改用虚拟声卡/手机内置麦）。参考 AudioRelay FAQ（https://audiorelay.net/docs/help/faq ）、wfhlounge 对 A2DP/HFP 的说明（https://www.wfhlounge.com/blog/bluetooth-audio-drops-when-mic-turns-on ）、Android SCO 音频管理（https://source.android.com/docs/core/audio/sco-audio-mgmt?hl=zh-cn ）及社区通话后延迟 500–1500 ms 等路由稳定、校验 `AudioTrack.getRoutedDevice()` 否则重建的做法。**结论：协议层“开麦时媒体不响”无法消除；App 能做的是保证停麦后 A2DP 真正重启并校验，不能保证眼镜硬件/系统层绝不再哑。**
- **验证与产物**：Android 构建成功（`_tools\audit-glasses\build30-a2dp.log`，BUILD SUCCESSFUL 1m51s，release 签名）；JVM 单测 **23 tests / 0 failures**（`unit30-a2dp.log`，含 MicrophoneDspTest 5 项）。**最新 3.0 候选覆盖旧包**：`Downloads\doubao\AudioGo\3.0\AudioGo-3.0-android-arm64.apk`，**19,804,664 B**，versionName=3.0 / versionCode=3000000，SHA256 `8787AD9B01C041A4A8BCF8AFE8B7586ADFE97937F4ACBF1D6D07E28F17385BFD`（第四十四轮 `51ADB99F...` 作废）；`_build` 与 `_tools\out` 临时产物已清，2.9 回退包保留。**未真机验证，不称已根治。**
- **方向锁收尾**：查得 `lock 0`、`accelerometer_rotation=0 / user_rotation=0`，按用户要求执行 `cmd window user-rotation free`，复查 `free / 1 / 0`；未修其他抢占、未动妙想桌面。
- **明天装 3.0 验收（并入 #64）**：除暂停/媒体键与念稿外，重点做“眼镜麦开→关”多轮并看 logcat：`A2DP route not ready` / `A2DP route ready after ... starting post-mic bounce` / `SCO released -> cycling...attempt=1` / `A2DP media route restored ... attempt=1` / `A2DP post-mic verify ok=true`；同时确认停麦后 PC `AudioSend` 有真音频时眼镜出声。当前现场不确定项：12:37:34–12:40:33 PC 无真音频是源程序静默/用户暂停还是别的原因无法从日志确认；12:40:33 谁解除端点静音未知（非本助手）。

## 2026-12-24（第四十四轮）— 暂停过夜后播放器消失/眼镜双击无响应根因 + 3.0 候选更新

- **用户反馈**：昨晚暂停 AudioGo，今早播放器又没了，多次双击眼镜 GO 纹丝不动。**手机仍装 2.9**；用户 11:20 通过磁贴自行恢复播放，未安装/强停/派发媒体键，当前手机状态 `GemaCastSession PLAYING(3)`、通知前台、PC 日志持续 AudioSend（11:39 仍活）。
- **根因（证据链）**：
  1. 眼镜 **02:00:31 断开、11:14:53 才重连**（`dumpsys bluetooth_manager`，缺口 9h14m）。此前双击到不了手机。
  2. 重连后 11:15:12、11:16:49、11:16:51 的三次双击被系统路由给 `com.example.piliplus`（SmartPower 日志 `piliplus press media key`），AudioGo 无 `AudioGoMediaKey`、PC 无 RESUME。原因：Android `AudioPlayerStateMonitor` 把媒体键给“最后播放过音频的 App”；11:03:45 `MediaSessionStack` 把 piliplus 推上栈顶，其 session 有视频 metadata；AudioGo 自 03:26 起 PAUSED 未再出声。AudioGo 自己的通知仍在（mHidden=false），但系统播放器卡片/媒体键被 piliplus 接管。
  3. 用户 09:35–10:51 多次点磁贴没反应。`AudioGoTileService` 热路径发 `TILE_START` → `reconnectFromTile()` 把 `Status.Paused` 当已连接直接 return，命令被吞（真 bug）。
  4. 11:20:54 磁贴冷启动成功（MainActivity 新建）→ PC 03:20:54Z `/connect` → 11:20:59 音频真正开始后 `Media button session changed to GemaCast`，恢复播放。
- **3.0 修复（已重新构建候选）**：
  - `connection-controller.ts`：`reconnectFromTile()` 对 `Status.Paused` 清 `userStopped/isSuspended` 后调 `playbackController.start()`；新增单测。
  - `GemaCastService.kt`：注册 `ACTION_SCREEN_OFF` 广播（onDestroy 注销），休眠暂停时在 **眼镜蓝牙输出重连** 或 **锁屏** 且 `isMusicActive==false` 时播放约 120 ms 全零静音 `AudioTrack`（USAGE_MEDIA/MUSIC），重新成为“最后播放音频的 App”，夺回媒体键和系统播放器卡片；有其他 App 正在出声则跳过；日志 `AudioGoMediaKey reclaim ok/skipped/failed reason=...`。不请求音频焦点、不改提示音/延迟路径。
- **验证**：前端 typecheck 通过，bun test **355 pass/0 fail**；Android JVM 单测 **23/23**（`_tools\audit-glasses\unit30-fix.log`）；APK 构建成功（`build30-fix.log`，1m53s，AudioGo Release 签名）。
- **最新 3.0 候选（覆盖旧候选）**：`Downloads\doubao\AudioGo\3.0\AudioGo-3.0-android-arm64.apk`，**19,804,664 B**，versionName=3.0 / versionCode=3000000，SHA256 `51ADB99FC1A45B8CB74EDFDCDD940BA84FAABD91DB77E088065F574026675014`；旧 3.0 候选 SHA256 `A4C67BF4...` 作废。2.9 回退包仍在 `AudioGo\2.9\`。
- **明天装 3.0 时一并验收（#64）**：① 装后先 `cmd window user-rotation free` 复查方向锁（本轮已查 `lock 0` 并设为 `free`，`accelerometer_rotation=1 / user_rotation=0`）；② 暂停 AudioGo（磁贴/眼镜）→ 确认通知与系统播放器卡片仍在；③ 打开其他视频/音频 App 播一下再停 → 锁屏或重连眼镜，logcat 看 `AudioGoMediaKey reclaim ok`，再双击眼镜应能恢复 AudioGo；若另一 App 正在播放则预期跳过 reclaim；④ 保持 WebView 存活时点磁贴，确认 `reconnectFromTile` 暂停态可恢复；⑤ 再执行原 3.0 麦克风微信输入法念稿验收（见下条第四十三轮步骤）。**未真机验证，不称已修复到真机。**
- 方向锁规则按用户要求：每次收尾检查并 `cmd window user-rotation free`，被其他应用抢不管不修。未动妙想桌面。

## 2026-12-24（第四十三轮）— 3.0 候选：识别导向前端改单级慢电平控制（已构建，待明天推手机）

- **当前手机仍装 2.9**（versionCode 2009000，`AudioGo\2.9\`）；**3.0 最新候选 APK** 已被第四十四轮覆盖为 `AudioGo\3.0\AudioGo-3.0-android-arm64.apk`，19,804,664 B，SHA256 `51ADB99FC1A45B8CB74EDFDCDD940BA84FAABD91DB77E088065F574026675014`，versionName 3.0 / versionCode 3000000，已用 release key 签名，**未安装**（用户说没有手机，明天再推）。未 commit/tag。
- **2.9 人声实测**：`audit-glasses\read-2901.wav`（89.98 s）主段 13.5–46.0 s；`voice_analyze` 显示 Speech RMS -19.72、peak -0.13 dBFS、8 削波样点（13.798 s 与 27.42/27.46/27.66 s）、>4 kHz 仅 0.3%（HFP 窄带）。SAPI 4.3% 不可用；`faster-whisper small` 主段字准率 **69.1%**，TTS 上限 89.4%；首句“骑马马慢妈妈骂马”和轻声“很轻很轻”错得多，数字基本对。详见 `read-2901.voice.json`、`read-2901-whisper-small.json`、`read-2901-whisper-base.json`。
- **2.9 临时算法问题**：持久化旧 speechDb≈-33 → 开麦 preGain≈+9 dB，叠加快速 AGC；日志首句 prePeak +7.0 dB、limiter 0.459，轻声后 preGain 漂到 +12.6 dB，下一响亮句来不及降；speech/noise 估计漂移，句间输出差二十多 dB。调研成熟方案（Google STT best practices、IBM VoiceTIMES、AOSP CDD、Azure Speech DSP）均建议给 ASR 的前端不要强 AGC/降噪、避免削波；眼镜 HFP 仅 8/16 kHz 硬限制；微信输入法自带轻声/嘈杂优化，AudioGo 只负责干净稳定电平。
- **3.0 实现**：
  - `MicrophoneAdaptive.kt` 大瘦身：固定 tuning（BT presence 3.5 dB/shelf 2.0 dB；内置 2.5/1.4），不持久化、不动态算 preGain/gate；构造 `AdaptiveMicSession(bluetooth, routeLabel)`，init 打 `Mic tuning ... leveler=single target=-22dBFS gate=-55dBFS maxBoost=18dB`。
  - `MicrophoneDsp.kt` 改为单级 per-utterance 慢电平：目标 -22 dBFS，gain -6..+18 dB，≤ -55 dBFS 停顿冻结；新句首帧立即下调/0.12/frame 缓升；句内突响 > env+6 dB 立即下调；env attack .20/release .04；gain down .35/frame、up .06/frame；限幅 ceiling -3 dBFS（0.70794578），逐样本 hard clamp。固定 90 Hz HP、2.4 kHz presence、4 kHz shelf 保留。
  - `MicrophoneCapture.kt` 适配构造和日志：`Mic level ... limiter=<gain> levelDb=<dB> presence=<dB> shelf=<dB>`；采集/路由/提示音/A2DP 逻辑未动。`package.json`=3.0、`tauri.conf.json`=3.0.0。
- **离线模拟**（`audit-glasses\sim-results.json`；7 句 TTS 8k 带限、按 2.9 日志设不同 raw 电平，Whisper small）：raw 74.5%（限幅 0/削波 0）；2.9 临时算法 69.1%（限幅 40 帧/2.16%、削波 7）；3.0 74.5%（限幅 0/削波 0/峰值 -4.67 dBFS），各句输出 -23.3~-24.5 dBFS，轻声句从 -49.7 拉到 -34.2 dBFS（+15.5 dB）。这是模拟，不等于微信输入法真机识别，明天以真机为准。
- **测试/构建**：新增 `MicrophoneDspTest.kt` 5 用例；Android JVM 单测 23/23，`unit30.log`；构建成功，`build30.log`。清理 `_build` 和 `_tools\out` 重复 APK；`_tools\models` 下 faster-whisper base/small 暂留供明天 3.0 录音对比，验收后删。2.5/2.6/2.9/3.0 目录按现状保留（2.9 作回退）。
- **明天步骤**：① 手机接上先补查方向锁（`cmd window user-rotation free`，复查 `accelerometer_rotation=1 / user_rotation=0 / free`；被抢不修）。② `adb install -r` 3.0，核对 versionName=3.0/versionCode=3000000。③ 戴眼镜用微信输入法实测：正常念稿、很轻句、突然响亮句、正常微信语音输入；另录 `read-3001.wav` 跑 `voice_analyze.py` + Whisper small 对比 2.9，并抓 `Mic level` 看 `levelDb`、`limiter`、`prePeakDb`（应 ≤ -3 dBFS 且大多 limiter=1.0）。④ 复测开始/停麦响应与提示音（结束 450/330 ms）无回归；确认后删 2.9 包。⑤ 如识别仍不稳，优先怀疑平台 `VOICE_COMMUNICATION` 内部 AGC/NS 或 HFP 麦克风硬件，不继续叠加软件 DSP。

## 2026-12-24（第四十二轮）— 2.9：结束音减半 + 快速重开麦取消/跳过旧 A2DP 恢复（已装，自动回归通过；待用户念稿测语音）

- 当前手机已装 **2.9**（versionName 2.9 / versionCode 2009000，`AudioGo\2.9\AudioGo-2.9-android-arm64.apk`，19,804,600 B，SHA256 `9D9F8494ABCF358AA5D3EE371186638FD11DA47A8EB64EAEACBEF07F112AF272`）；2.9 未 commit/tag。2.8 旧目录、`_build`、`_tools\out\AudioGo-android-arm64.apk` 重复临时 APK 已删。
- 结束提示音缩短（`MicrophoneCapture.kt`）：蓝牙结束音 cue 12 由 240+220+420=880 ms 改为 110+120+220=450 ms；内置结束音 80+220+160=460 ms 改为 50+120+160=330 ms；峰值 master 不变（蓝牙 -40.9 dBFS），开始音 cue 13 820 ms 不变。真机：`Mic cue stopped usage=voice cue=12 bluetoothCall=true ok=true ms=450 peakDb=-40.9`；内置回落：`usage=notification bluetoothCall=false ... ms=330 peakDb=-34.9`。
- 快速重开麦（`GemaCastService.kt`）：新增 `@Volatile microphoneCaptureGeneration`；`startMicrophoneCapture` 每次新采集递增代际并 `cancelPendingA2dpBounceForNewCapture()`；`bounceBluetoothA2dpRouteAfterMic(releasedGeneration)` 在 `getDevices()/mode` 检查前后及 450 ms restore Runnable 内都核对代际，旧采集的 bounce/restore 不作用于新采集；日志 `A2DP route bounce cancelled: newer microphone capture started` / `A2DP route bounce skipped: newer microphone capture active`。保留内置回落 `restoreA2dpAfterBuiltinFallback()`、1800 ms 空闲 watchdog 与 `onDestroy` 兜底恢复。
- **真机回归（01:25–01:36，眼镜 A2DP 在线）**：①正常单次最终包：PC AutoMic true→手机采集 0.18–0.23 s→蓝牙路由就绪 0.78–0.88 s→PC ReverseMic connected 1.14–1.34 s（2.8 为 1.26–1.35 s）；AutoMic false→停采 0.27–0.32 s，结束音 `ms=450`，false→`Output route check` 1.87–2.35 s（2.8 约 2.13–2.50 s，随 MIUI 路由释放阻塞波动）。②快速重开：初版 2.9 仍复现一次慢握手（bounce 的 getDevices 阻塞 0.3–0.5 s，restore 在新采集启动后才调度），加代际检查后：gap 1.0 s 一轮记录 `bounce skipped`，新采集握手 593 ms、AutoMic true→PC 连接 1.69 s；gap 0.85 s 一轮记录 `bounce cancelled`，握手 644 ms、PC 连接 1.91 s（2.8 抢路时握手 1923 ms、PC 连接 2.43 s）。仍比全新开麦慢 0.4–0.7 s，来自旧 SCO 释放/A2DP 重连与 MIUI 通信设备枚举阻塞，450 ms restore 已不再抢路；未改系统层。③01:32:38 观察一次 PC 停麦后手机 4 ms 内收到迟到 true 包导致瞬时 start/stop（PC 日志无 true，疑广播副本乱序），该轮握手 1486 ms、PC 连接 2.15 s；AutoMic 信标协议未改，列为后续候选。④快速重开各出现一次 PC `ReverseMic` `dropped_frames=1`（单帧），其余无；媒体 `AudioSend` 持续 ~34 KB/s、`expired_recv_frames=0`，测试后 A2DP [368] + AAudio 播放器 started、top 恢复 launcher；未关妙想桌面。
- 测试环境注意：adb 用 `TILE_START + START_IN_BACKGROUND` 冷启动后台进程时，Android 会 `Microphone FGS type rejected in background; kept foreground types=2`，自动麦会回退内置麦且无音频；本轮与 2.8 一样短暂 `am start -n .MainActivity` 前台完成测试后按 HOME 还原。单测 `testArm64ReleaseUnitTest` BUILD SUCCESSFUL 35 s；构建 1m23s；日志存 `_tools\audit-glasses\miclog-2901.txt`、`pc-2901.txt`。后台冷启动自动麦的 FGS 麦克风权限是独立风险，后续需查。
- **待办（#60，尚未开始）**：用户念稿语音准确率/音质实测，稿子：`妈妈骑马，马慢，妈妈骂马。四是四，十是十，十四是十四，四十是四十。这是很轻很轻的话。现在声音响亮，清清楚楚！你今天真的听清楚了吗？长沙的秋天不冷不热，我们去橘子洲走一走。好，一二三四五六七八九十，三百二十一，一千零二十四。` 录法：`glasses_probe_record.ps1 -Seconds 75 -Out <wav>`（需用户戴眼镜念），再用 `voice_analyze.py` + `asr_reading.ps1` 分析；SAPI zh-CN 字准率只是代理指标，不等同微信输入法真机。
- 方向锁：按用户新规则每次收尾检查并开启；本轮收尾 `cmd window user-rotation free`，复查 `accelerometer_rotation=1 / user_rotation=0 / free`。被其他应用抢不管、不修。

## 2026-12-23（第四十一轮）— 2.8：停麦后 A2DP 媒体路由 bounce，已装并真机验收通过

- 当前手机已装 **2.8**（versionCode 2008000，`AudioGo\2.8\AudioGo-2.8-android-arm64.apk`，SHA256 `57BE2DEE8936F1A01853E10EE436C9D593772737A5DEA09E3EE9826D06DC1700`，19,804,600 B）；2.8 改动未 commit/tag。
- 2.7 显式恢复内置听筒通信设备无效（`mode=NORMAL` 后 active communication device 仍为 `bt_a2dp`），已回退；2.8 改为 `GemaCastService.bounceBluetoothA2dpRouteAfterMic()`：停麦释放蓝牙路由后 `setBluetoothA2dpOn(false)` → 450 ms → `true` → 600 ms 强制重建输出，`onDestroy` 兜底恢复 `true`。JVM 单测通过。
- **真机验收通过（2026-12-24 00:52–00:59，眼镜在线）**：自建探针 + 4 次真实自动麦/语音输入循环均观察到 `Bluetooth route released` → `SCO released -> cycling A2DP media route before rebuild` → `A2DP media route restored -> output rebuild scheduled in 600 ms` → `Output route check ... a2dp=true mode=0 mediaVol=30 muted=false lastPositive=30`；`BTA_AV_START_EVT`/`BTA_AV_OFFLOAD_START_RSP_EVT` 真实重启 A2DP，新 AudioGo 播放器在 A2DP device [368] started，停麦后 PC 真实音频 ~34 KB/s 持续送达，`expired_recv_frames=0`、`send_errors=0`、手机丢包 0.0%、AAudio `Underruns=0`，停麦没声未再出现。停麦到输出重建约 2.44–2.50 s（结束音 0.88 s + bounce 0.45/0.6 s）；正常开始到 PC 反向麦连接 1.26–1.35 s（需求→手机采集 0.20–0.22 s，SCO 就绪 0.64–0.89 s）。
- **待优化（2.9 候选）**：快速连按麦时，上一轮 pending bounce 的 450 ms 后 `setBluetoothA2dpOn(true)` 会与新一轮 SCO 抢路；实测 00:53:55 一轮蓝牙就绪拖到 1.92 s、PC `ReverseMic connected` 2.43 s（正常 1.26–1.35 s），并出现 A2DP START/SUSPEND 抖动。修复方向：启动新蓝牙采集时取消/跳过 pending bounce（用 `microphoneInputBluetooth` 判断，避免误伤内置麦回退）。另有 <1 s 短会话提示音阶段 PC `dropped_frames=1` 2 次（单帧 10 ms），长会话未出现。
- 指标/限制：A2DP HAL 输出延迟 271–320 ms，JitterMgr 30–40 ms，PC 发送 `max_recv_age_us` ≤~10 ms；手机长会话 SNR 15–30 dB、AGC 0.5–2.0 无削波；提示音探针未漏进虚拟麦（静音段 -80~-96 dBFS，仅 2.398 s 一个单采样 -35.7 dBFS 点）。未做带人声的 ASR 字准率（探针静音、未录用户真实说话）；测试全程未关妙想桌面/未改方向锁/未中断正在进行的语音输入。`audit-glasses` 旧的大文件 Settings.apk 等已清。

## 2026-12-23（第四十轮）— 2.6：结束音再降 3 dB；两处没声复盘 + 路由音量兜底/日志

- 提示音：开始 13 上滑保持 0.0255（-37.9 dBFS）；结束 12 下滑单独降到 0.0180（-40.9 dBFS）。真机验证通过，APK `2.6\AudioGo-2.6-android-arm64.apk` SHA256 `95B44D5FFA5B2212D641ECE8F746446ACA1C11EDCD695E515570252488F10D6E`，versionCode 2006000，已安装；旧 2.5 删除。
- `GemaCastService`：`onCreate` 读 `gemacast_volume/last_media_volume`；`scheduleOutputDeviceCheck` 在路由变化时记 `Output route check changed/force a2dp mode mediaVol muted lastPositive`，并在正常模式+A2DP+媒体音量为 0 时恢复到上次正音量。
- 两次没声（19:37 停麦后、19:45:48 微信通话后）证据：PC 持续 34 KB/s 真实音频；新 AudioGo 播放器在 A2DP 1149 started、unmuted；系统 STREAM_MUSIC/AVRCP 30；19:45 HAL 信号有内容；仍听不到 → 重点是 SCO→A2DP 后眼镜端不播，不是断流/零音量。未找到 App 可检测眼镜端静默的手段，暂加日志+零音量兜底，**不声称已根治**；下次现场立刻抓 `dumpsys bluetooth_manager`、`dumpsys media.audio_flinger`、logcat `GemaCastMic/Output route check`。

## 2026-12-23（第三十九轮）— 2.5 试装：开始 13 上滑 / 结束 12 下滑，音量再降 3 dB

- 提示音改版：按用户纠正，开始=13（330→523 Hz 上滑），结束=12（523→330 Hz 下滑）；`MicrophoneCapture.kt` `buildCuePcm` 新增 `addGlideTone`，前段保持起始音高、最后 220 ms 滑音；蓝牙开始 400+420=820 ms，结束 460+420=880 ms；master 0.0255/0.0212，蓝牙峰值 -37.9 dBFS（比 2.4 低 3 dB）。
- 验证：单测 18/18；APK 2.5（versionCode 2005000）SHA256 `2167D38A8F36F1A718D1B50C6BAE7DA028350065C4781FA66338A76F272DC03D`，已装真机；实测日志 `cue=13 ms=820 peakDb=-37.9` 开始、`cue=12 ms=880 peakDb=-37.9` 结束，均为 voice/Bluetooth；停麦后 A2DP 播放器 4823 started、PC 34 KB/s。
- 候选保留 `2.5-candidates` 下 03、12、13；旧 `2.4` 目录已删。未 commit/tag，等用户试听反馈。
- 未决：WeChat 视频通话（19:40:46–19:45:48）结束后 A2DP 19:45:49 已重启、AudioGo 播放器 4487 已挂 1149 且 unmuted，但用户称没声；19:48 后经麦克风启停与 A2DP 再次重启，19:50 起 PC/手机均显示有内容，根因未定论，未改播放逻辑。

## 2026-12-23（第三十六轮）— 2.4：眼镜提示音忽大忽小与识别链路排查

- 用户连上眼镜后反馈提示音仍忽大忽小、识别率上不去。只读检查 + 真机 3 轮自动麦 + 1 轮 6 秒探针录制：全部走 `Xiaomi AI Glasses 84D0`，每轮 PC 仅一次反向麦连接，无内置麦回退；`Mic cue` 与 `rec update/stop` 正常；录到的 PC 虚拟麦输出最大仅 -68.1 dB，证明提示音没漏进麦克风；原始输入说话段约 -25~-32 dBFS RMS、峰值 -6 dBFS，不说话时眼镜麦克风数字静音 -96 dB。
- **提示音忽大忽小根因**：2.1–2.3 蓝牙短音只有 320/260 ms 平坦段，SCO 起来时前 100–200 ms 会被吞，吞多吞少导致实际听到的持续时间/响度变化；开始/结束峰值又相差 1.6 dB（0.036/0.030）。`dumpsys audio` 显示 `STREAM_VOICE_CALL` 索引恒为 3、6 条 cue 全绑定 1154（bt_sco）且无静音事件，不是音量档位乱跳。
- **2.4 改动**：蓝牙提示音平坦段延长到 460/400 ms，尾静音 560→420 ms（总长仍 880/820 ms，不增加停麦释放延迟）；开始/结束统一峰值 0.036×0.5（`peakDb=-34.9`）。AGC 从 ±12 dB / 起音 0.40 / 释放 0.06 改为 ±6 dB / 0.15 / 0.025，减少逐词抽吸；蓝牙路由跳过额外 `NoiseSuppressor`（日志确认 `ns=false`），保留平台通话处理；自动清晰度 presence 3.8→4.5 dB、shelf 约 2.5 dB。
- **验证**：Android JVM 单测 18 tests/0 failures；2.4 构建成功（versionName 2.4 / versionCode 2004000）；真机 3 轮×2 条提示音全部 `peakDb=-34.9`、`ms=880/820`、设备 1154、索引 3；6 秒探针确认无提示音泄漏；测试后播放保持 PLAYING、`types=0x2`、妙想桌面 PID 11124 未动；无 FATAL/FGS 超时。探针为静音，未录用户实际说话，识别效果需要用户下一次实测；若仍差，下一步是让用户选择手机内置麦或接受眼镜 HFP 上限。APK：`Downloads\doubao\AudioGo\2.4\AudioGo-2.4-android-arm64.apk`，19,804,604 bytes，SHA256 `5953D3B3490A2DC6A38FE1CE6D2C096C6BB1C54DA3753BB245E1091DF118F4DA`；旧 2.3 目录已清理。

## 2026-12-23（第三十五轮）— 2.3：全量回归与查漏补缺，修复自动待命 FGS 超时隐患

- 用户要求把代码、应用层、自动测试和真机回归全部重跑，避免修一个冒一个；并明确要求保留妙想桌面继续使用，本轮没有关闭/停止 `com.xiaomi.mirror` 或 `MiScreenShare.exe`，也没有改旋转设置（方向锁仍由妙想桌面触发为 lock 0）。
- 审计发现 2.2 回归：`ARM_AUTO_MIC` 使用 `startForegroundService`，但 `showMicrophoneOnlyNotification()` 在未采集时直接返回；没有播放会话时服务未及时 `startForeground`，5 秒后会触发 FGS 超时崩溃。2.3 改为：自动待命且启用时先用 `MEDIA_PLAYBACK` 类型进入前台，显示“自动待命：电脑开始语音时会自动开启”；采集时用 `MEDIA_PLAYBACK | MICROPHONE` 保留保活类型并申请麦克风；两者都不满足时 `stopMicrophoneForegroundIfIdle()`；`START_MICROPHONE` 非法 host/port 补 `stopSelf()`。
- 修复版本号 semver：`tauri.conf.json` `2.2`→`2.3.0`，解决 `cargo test --workspace` 被 `tauri-build` 报 `version must be a semver string` 打断；`package.json` 保持两位 `2.3`；`_tools/build-android.ps1` 用 major/minor 生成 `versionName=2.3`、`versionCode=2003000`。
- 自动测试：前端 354 pass/0 fail/773 expect、typecheck 通过、lint 0 error 1 历史 warning、build 通过；Rust workspace 700 passed/0 failed/3 ignored；`cargo clippy --workspace --all-targets` 无 error 仅历史 warning；Android JVM 单测在 2.3 最终源码上重跑 18 tests/0 failures。历史格式红项（Prettier 19 文件、rustfmt 31 文件）未做全仓格式化。
- 2.3 构建安装：`BUILD SUCCESSFUL in 1m 23s`，APK 19,804,600 bytes，SHA256 `F40C1F37FA6A5B70FB6B70924C16076974092E30DC4B6BCB0890D17B4C94425D`，归档 `Downloads\doubao\AudioGo\2.3\AudioGo-2.3-android-arm64.apk`；真机 `versionName=2.3`/`versionCode=2003000`。
- 真机回归（前台 + 微信在前台的后台场景）：每次仅一次采集启动、一次开始提示音、一次停止、一次结束提示音，无循环“嘟嘟嘟”；FGS 2→130→2 正常；媒体音量 80→0→80 正确恢复；停麦后手机/PC 持续传输约 34 KB/窗，`expired_frames=0`、`observed_sequence_loss_percent=0.0`，媒体会话 PLAYING，通知存在；启动 ARM_AUTO_MIC 无 FGS 超时/FATAL。
- 未复测：眼镜当前蓝牙断连，2.3 走手机内置麦，未重测眼镜麦（2.2 已验证蓝牙循环修复）；启动后 0.3 s 即 `SYNC_PLAYING`，armed-idle 无播放单独撑过 5 秒未隔离实测，但待命路径已确保调用 `startForeground`。旧 `2.2\` 目录待验收后清理。

## 2026-12-23（第三十四轮）— 2.2：修复麦克风循环重启/“嘟嘟嘟”、后台 FGS 与方向锁

- 2.1 真机复现：自动开麦后每 200~500 ms 重复 `Bluetooth SCO settled`、`Mic cue ready`，PC 反复反连后 `early eof`，表现为一直“嘟嘟嘟”、说话不捕捉。根因是 `MicrophoneCapture.handleAudioDevicesChanged()` 比较“蓝牙通信设备 ID”和 `AudioRecord` 实际路由输入 ID，HyperOS 上同一眼镜这两个 ID 不同；创建 SCO/AudioTrack 又触发设备回调，形成采集重启自激。2.2 新增 `sameBluetoothDevice()`（id→address→name）并重写路由比较，蓝牙输入按同一设备处理；保留“只有蓝牙输出但无对应输入时重探”和普通设备按 id 比较。
- FGS 修复：`GemaCastService.foregroundServiceTypes()` 仅在真实采集中添加 `MICROPHONE`，`microphoneAutoArmed` 不再申请；`showMicrophoneOnlyNotification()` 未采集直接返回；`startForegroundWithTypes()` 捕获 `SecurityException` 后去掉 MICROPHONE 类型回退重试并记警告。2.1 后台 `SYNC_PLAYING` 启动 FGS 的 SecurityException 不再出现。
- 2.2 构建安装成功（`versionName=2.2`/`versionCode=2002000`，18.89 MB，SHA256 `D738C770...B021C1BB3`），归档 `Downloads\doubao\AudioGo\2.2\`；旧 `2.1\` 目录已删除。
- 真机验证：自动开麦仅一次启动/一次开始音/一次 PC 反连；停麦仅一次结束音；17:35:23.667 需求 → 17:35:24.545 蓝牙就绪（886 ms）→ 17:35:25.091 开始音轨起播（总计约 1.42 s），无循环重启。后台（JD 登录页前台）采集 `inPeakDb=-47.6/inRmsDb=-58.0` 正常；PC `CABLE Output` 收到信号。此前两次后台测试出现 -96 dB 数字静音，第三次复测恢复正常，未再复现（当时可能眼镜未佩戴/未拾音，未定论）。前台 `inPeakDb=-58.9` 正常。PC 测试音 → 手机 `AudioReceive bytes=34020`、`JitterMgr max_rms=0.0931`；停麦后约 1 s AAudio 重建到 A2DP dev 584，媒体会话 PLAYING、通知存在。
- 方向锁：确认 `com.xiaomi.mirror` 两个服务与虚拟屏 `screen-mirror-ScreenRecorder` 存活时，仅杀 `MiScreenShare.exe` 会被 `XiaomiPcManager.exe` 重启。已 `am force-stop com.xiaomi.mirror`、杀 `MiScreenShare.exe`、`cmd window user-rotation free`；连续复查 `accelerometer_rotation=1 / free`、虚拟屏 0、无 MiScreenShare。若再次打开小米跨屏协作仍可能复现，需要时先关电脑端跨屏/手机镜像服务再 free。

## 2026-12-23（第三十三轮）— 2.1：自启动补齐自动麦、提示音/延迟、停麦无声、方向锁与后台跨屏

- 用户要求把自启动等历史问题全部收口，且只以降低开始延迟/提高响应速度为目标。2.0 已有 BootReceiver；1.9 及以前没有接收器，所以系统“自启动”开着也不会恢复。
- 2.1 `GemaCastService` 在 PLAYING 时用 `MicrophoneAutoStore` 自行 arm 自动麦；`PhoneMicrophone.tsx` 轮询 500→200 ms。
- 2.1 开始提示音在 `startRecording()` 期间延迟 140 ms 起播；03 水滴音改平台包络（18 ms 起音+保持+100/110 ms 收尾），峰值 0.036/0.030（masterScale 0.5）；结束提示音在录音器与 SCO 仍存活时播放，播完才释放。
- 2.1 蓝牙路由释放后延迟 900 ms 强制通知重建（普通设备变化 550 ms），新蓝牙采集进行中跳过重建，避免绑定失效 SCO/拖慢下一轮；真机日志停麦释放后约 1.2 s 重建。
- 方向锁根因：后台最小化的小米跨屏协作 `MiScreenShare.exe` 持续镜像，系统会把自动旋转锁回竖屏并带来 Wi-Fi 抖动（Starvation）。已关闭进程；`accelerometer_rotation=1` / `user-rotation free` 稳定，日志恢复 target=3。以后禁止执行 `user-rotation lock`。
- Windows 播放端点：可用仅 `CABLE Input`（虚拟麦克风写入必需）与 `1 - Mi TV`（电视音响/回环采集必需）；`CABLE In 16 Ch` 为 `CM_PROB_PHANTOM`，当前不存在。
- 验证：ADB 模拟 `CABLE Output` 占用两轮，自动麦均触发；需求→提示音轨约 1.23 s（蓝牙握手 741 ms）；结束音在释放前起播；2.1 APK `versionCode=2001000`，归档 `Downloads\doubao\AudioGo\2.1\`。

## 2026-12-22（第三十二轮）— 眼镜麦默认/全自动麦克风/停麦恢复，发布 1.4.7

- 用户反馈：1.4.6 的“优先蓝牙眼镜麦”没勾选仍会静音；手机不在身边，内置麦识别差；要求默认静音、去掉一堆麦克风选项、恢复眼镜麦优先（摘眼镜自动内置）；并要求主动排查冲突/延迟/自动档位。Mi TV 静音状态与方向锁未动。
- 代码：`MicrophoneAutoStore` 固定 `FIXED_CONFIG`（preferBluetoothMic=true）只存 host/port/pcId，忽略旧偏好；`PhoneMicrophone.tsx` 精简为全自动卡片；`GemaCastService`/`MainActivity` 固定方案、超时 450 ms；`MicrophoneCapture` 保存 A2DP 音量→采集静音→停麦清路由后恢复（+150/400 ms 复查）、眼镜中途断开也发 `onBluetoothRouteReleased`、预热改 `AudioSource.MIC` 默认内置麦；`mic_demand_beacon.rs` 停止信标重复 3 次。
- 验证：前端 354 pass/typecheck；PC cargo test 87 pass；PC 1.4.7 已装并跑，`in_use=true`→反连 125 ms、`in_use=false`→断开 8 ms（对端手机当时仍是 1.4.6）；截图/日志确认 `AudioSend expired_frames=0`。手机 ADB 断开，1.4.7 APK 已生成但未装真机，需插 USB 后 `adb install -r` 并重点验证眼镜麦默认、停麦恢复声音、预热电平。
- 归档 `Downloads\doubao\AudioGo\1.4.7\` 三资产，SHA256 见 `RELEASE_NOTES_1.4.7.md`。

## 2026-12-22（第三十一轮）— 自动麦克风默认内置麦/不降质/停麦恢复，发布 1.4.6

- 起因：用户反馈 1.4.5 自动麦体感延迟约 2.5 秒、开麦时播放呈“收音机全损音质”、停麦后完全无声必须开关一次麦克风；用户明确说明 Mi TV 静音/解除静音是手动切眼镜/音响独播，不要改播放设备路由，也不要管妙想桌面。
- 结论：蓝牙眼镜 HFP/SCO 麦克风与 A2DP 高清播放无法并行（AudioRelay/audio-share 也是开麦静音媒体）。1.4.6 自动模式默认改用手机内置麦（不占通话通道）；手动切眼镜麦时开麦静音媒体、停麦恢复并重建播放流。
- 代码：默认 `preferBluetoothMic=false`（四端默认值 + `prefer_builtin_146`/`preferBuiltin146` 迁移）；`MicrophoneCapture.muteMediaVolumeOnSco()` 取代提音量；`captureLoop` finally 释放蓝牙路由后 `onBluetoothRouteReleased` → `GemaCastService` 发 `OUTPUT_ROUTE_CHANGED` → Rust 重建 AAudio；`mic_demand_beacon.rs` 轮询 100→50 ms。
- 实测自动内置麦：PC `in_use=true` 到手机采集/PC 反连约 80 ms；`preroll_test3.wav` t=0–1 s RMS -30.0 dBFS/峰值 -8.4 dBFS（不再吞首秒）；收音时 `Active communication device=bt_a2dp`、`STREAM_MUSIC Muted:false/Devices:bt_a2dp`，日志 `Mic level route=手机内置麦克风`；停麦立即断开。眼镜麦手动分支编译通过但未真机切换实测。
- 1.4.6 三资产归档 `Downloads\doubao\AudioGo\1.4.6\`；PC 已静默安装 1.4.6（FileVersion 1.4.6，SHA256 与 portable 一致）、手机已装（versionCode 1004006）。手机方向锁在本轮开始时读数为 `accelerometer_rotation=1 / user_rotation=0`（本轮未修改任何方向相关设置）。

## 2026-12-22（第三十轮）— 自动麦克风提速/开麦有声/清晰度增强，发布 1.4.5

- PC `mic_demand_beacon` 轮询 100 ms、状态变化立即发 start/stop；手机 `AUTO_MIC_DEMAND_TIMEOUT_MS=1500`；`startMicrophoneCapture` 先起采集线程再刷通知。
- `MicrophoneCapture` 增加内置麦预热：SCO 建立约 0.6–1.3 s 期间用内置麦顶上，眼镜麦就绪无缝切换；`ownSessionIds` 防止残留 SCO。实测 PC 端 `preroll_test3.wav` 0–1 s 内置麦、2–3 s 眼镜麦均有有效电平（peak -38.6 / -42.2 dBFS）。
- `activateBluetoothRoute` 保存 A2DP 媒体音量，SCO 选定后同步到 `STREAM_MUSIC` SCO 桶（避免 MIUI 默认 0 导致开麦无声），停止时恢复原 SCO 桶；停止后回 `bt_a2dp`、`Muted:false`。
- `MicrophoneDsp.applyVoiceClarity`：90 Hz 高通 + 2.4 kHz +3.5 dB + 4 kHz +2 dB 高架；修掉归一化后漏乘 32767 的输出缩放 bug。
- 延迟现象：后台 Rust 构建吃满 CPU 时 PC `expired_frames` 与手机 123 ms 断流使 jitter target 6→16 帧；构建停止后恢复到 3 帧（30 ms）。
- 1.4.5 三资产归档 `Downloads\doubao\AudioGo\1.4.5\`；PC 已静默安装、手机已装最终 APK（versionCode 1004005）。手机方向锁 `accelerometer_rotation=0`、`user_rotation=0`，以后不得改动。

## 2026-12-22（第二十九轮）— 眼镜麦克风实录、软件 AGC 与 1.4.4

- 154 秒眼镜 HFP/SCO 实录（旧设置：手动 -5 dB + 蓝牙固定 +12 dB，净 +7 dB）：语音段 RMS -15.55 dBFS、峰值 -0.04 dBFS、390 个削波样本；F0 中位 123 Hz（p10 103 / p90 206），转写 303 字/约 92 秒（含停顿约 3.3 字/秒），频谱 300–1000 Hz 占 71.8%、2 kHz 以上约 3%。
- 1.4.4 麦克风：`BLUETOOTH_GAIN_COMPENSATION_DB` 12 → 0；移除 Android 系统 AGC 效果，`MicrophoneDsp.kt` 新增软件语音 AGC（20 ms 帧，门限 -40 dBFS、目标约 -18 dBFS RMS、增益 -12..+12 dB、快压慢放，静音保持不放大底噪）；限幅上限 0.98 → 0.89；`PhoneMicrophone.tsx` 一次性把旧手动 -5 dB 重置为 0 dB（`gainCalibrated144` 标记）。离线回放实录：活跃语音 RMS -20.3 dBFS、峰值 -1.01 dBFS、削波 0。
- 无声排查：Windows 默认端点 `1 - Mi TV` 的端点静音被设为 muted=1，导致电脑外放与 AudioGo 采集同时静音；已解除端点静音，保留音量 19%，AudioSend 从 1800 字节/窗口恢复到约 33700–34200。教训：绝不能动 Mi TV 默认播放端点（用户用 Mi TV 静音切换眼镜独播/音响独播）。
- 妙想桌面：注册表 `ConsentStore\microphone\NonPackaged` 中 `MiScreenShare.exe`、`MiPCAudio.exe` 均为 Deny（系统级持久化）；当前 `MiScreenShare.exe` 音频会话 mute=1/volume=0，Mi TV 端点 muted=0/vol=0.1919，验证 15 秒以上端点保持有声。曾新增每 5 秒循环静音 `MiScreenShare.exe` 的计划任务 `AudioGo_MuteMiaoXiang`，实测即使会话读数为 muted=1 仍会在下个循环把 Mi TV 端点一起静音，已停止进程、删除脚本并注销计划任务；后续不要用这种 pycaw 会话轮询守护，若妙想桌面重启后恢复出声，只在系统音量合成器单独静音妙想桌面会话。
- 1.4.4 构建：Windows Setup/便携版 + Android APK 三资产已归档 `Downloads\doubao\AudioGo\1.4.4`；APK versionName=1.4.4/versionCode=1004004，发布签名与 16 KB 对齐校验通过。

## 2026-12-22（第二十八轮）— 默认播放设备切换修复，正式版 1.4.3

- 现象：1.4.2 安装后重启，电脑和手机均无声音。排查确认：登录时 Windows 默认输出短暂落到妙想桌面/远程工具创建的「远程音频」临时端点，AudioGo 启动时 WASAPI 桌面回环绑定了该端点；随后默认输出回到 Mi TV，但旧采集仍盯着已失效的「远程音频」，发送包每分钟只有 1800 字节（纯静音），而系统实际在 Mi TV 上出声。
- 修复：gemacast-core/src/adapters/capture/wasapi_loopback.rs 桌面采集按经历时间每 500 ms 检查默认输出端点指纹（端点 ID + 名称）；变化/消失即 StreamError::DeviceNotAvailable，由引擎自动重建采集，保留手机会话。新增启动日志真实端点名和 [WASAPI] Default output device changed; restarting desktop loopback capture 日志；wasapi_common.rs 导出端点指纹助手。
- 实测：安装 1.4.3 后用 nircmd 将默认输出从 Mi TV 切到 CABLE Input 再切回，日志两次出现默认设备变化并 Desktop capture recovered without reconnecting players restored_players=1；切回后 AudioSend 从 1800 bytes/s（静音）恢复为约 34000 bytes/s 的有效音频。单测 default_output_watcher_detects_switch_and_removal_but_ignores_unknown_initial 通过。
- 版本 1.4.3：Cargo/package/tauri.conf/version.txt/manifest/NSIS 同步；Android 版本号同步并重打 APK（功能与 1.4.2 相同，仅跟随版本）。

# AudioGo — Latest Handoff

## 2026-12-22（第二十七轮）— 自动麦克风/主界面滑动/眼镜麦增益/±20 dB，正式版 1.4.2

**改动**
- PC 端 `gemacast-core/src/adapters/virtual_mic_activity.rs` 枚举 Windows `CABLE Output` 音频会话，仅当真实应用 Active（排除系统空闲会话与自身 pid）判定虚拟麦克风被占用；`gemacast-pc/src/tasks/mic_demand_beacon.rs` 每 500 ms 轮询，经 UDP 17879 向已知手机 IP/广播发送 `{"type":"micDemand","device_id":...,"in_use":bool}`，状态变化立即发、空闲每 5 秒重发；`udp_listener.rs` 维护 `PhoneEndpointTracker`（Probe 来源 IP）。
- 手机端新增 `MicrophoneAutoStore.kt`（SharedPreferences `audiogo_mic_prefs`），`GemaCastService.kt` 支持 `ARM_AUTO_MIC`/`DISARM_AUTO_MIC`、UDP 17879 监听、自动待命前台服务（`microphoneAutoArmed` 计入 microphone FGS type）、收到需求自动 `startMicrophoneCapture`，`in_use=false` 或 3.5 秒超时自动停止；手动停止后本次需求期间抑制自动拉起。`MainActivity.configureAutoMicrophone` 落盘设置并 arm/disarm；`getMicrophoneCaptureState` 新增 autoEnabled/autoArmed/autoDemand/autoStarted/autoSuppressed；`isPlaybackServiceRunning` 计入 autoArmed。
- `PhoneMicrophone.tsx` 增加自动开启开关（默认 true）、状态提示、设置 localStorage `audiogo.mic.settings.v2` 持久化，并在 pcId/host/设置/权限变化时同步原生；`tauri-bridge.ts` 增 `configureAutoMicrophone` 与状态字段；`commands.rs`/`lib.rs` 增 `configure_auto_microphone`。
- 主界面滚动修复：`AppShell.tsx` 整页 `main` 作为唯一横向约束滚动容器（`overflow-y-auto hide-scrollbar`），`StreamerList.tsx` 移除嵌套 `overflow-y-auto`，`use-pull-to-refresh.ts` 支持传入 `containerRef`；单测改为断言无嵌套滚动容器。
- 眼镜麦克风：ADB 实测活跃录音输入确为 `AUDIO_DEVICE_IN_BLUETOOTH_SCO_HEADSET`（Xiaomi AI Glasses）；对蓝牙输入在 `MicrophoneCapture.kt` 自动 `+12 dB` 软件补偿（`BLUETOOTH_GAIN_COMPENSATION_DB`），限幅保护。麦克风自动增益（Android AGC）默认开启。
- 增益范围：播放增益 `persistence.ts` / `commands.rs` 改为 -20..+20 dB；麦克风增益 `MicrophoneDsp.kt` / `MicrophoneAutoStore.kt` / `commands.rs` 改为 -20..+20 dB；`GainSlider` 按钮 Reset 改“重置”，PhoneMicrophone 滑块加 -20/0/+20 刻度。
- Android 链接加 `-C link-arg=-Wl,-z,max-page-size=16384`（构建脚本 `_tools/build-android.ps1`），APK 内 libgemacast_mobile_lib.so 与 libc++_shared.so 全部 LOAD 段 0x4000 对齐；构建脚本自动从 `tauri.conf.json` 同步 `tauri.properties`（本轮曾因 tauri.properties 残留 1.4.1 返工重打）。
- 文档统一 AudioGo 中文优先，清理用户可见 `Audio-Go`/`Gemacast`；源码目录/包名保留以兼容升级。版本 1.4.2 全量更新（Cargo/package/tauri.conf/tauri.properties/manifest/version.txt/NSIS DisplayVersion）。

**验证**
- 前端 `bun run build` 通过、`bun test` 354 passed / 0 failed；Kotlin/Android `assembleArm64Release` 成功，APK versionName=1.4.2/versionCode=1004002，签名 CN=AudioGo；`zipalign -c -P 16` 通过。
- PC 1.4.2 静默安装到 `C:\Program Files\Audio-Go\`；日志确认 `mic_demand_beacon` 初始化 in_use=false；用 Python sounddevice 打开 `CABLE Output (VB-Audio Virtual Cable)` 录音 7 秒，PC 日志 `[AutoMic] ... in_use=true` → 7 秒后 `in_use=false` 精确跟随。
- 手机安装 1.4.2 并启动：`GemaCastMic: Auto microphone armed for 192.168.0.31:17878`，`ADB` 看到 GemaCastService isForeground=true types=0x82；PC 触发录音时手机 0.2 秒内 `PC microphone demand -> auto capture started (192.168.0.31:17878)`，PC 日志 `Android microphone connected: 192.168.0.11`；PC 释放后约 4 秒手机 `demand ended -> auto capture stopped`，PC 收到 early eof 且虚拟麦保持静音打开。截图确认首页显示「自动开启」勾选与「自动待命」状态。
- 尚未用真实微信/QQ 语音通话验证占用检测（用 sounddevice 占用同一 `CABLE Output` 端点等效验证）；妙想桌面鼠标滚动修复未在妙想桌面内复测（ADB input 被小米权限禁止注入），代码与单测已确保整页单一滚动容器。

**产物** `Downloads\doubao\AudioGo\1.4.2\`：
- `AudioGo-1.4.2-Setup.exe` 4,798,318 B `30207F34EE32A8E5DF13F03CBB151FD44C5D6893E63D92884C04D07E7A5FD91C`
- `AudioGo-1.4.2-portable.exe` 11,910,656 B `242A416D6A45B068A28AD70E20D712C73377C0FD20C676D04C031260FF4B030C`
- `AudioGo-1.4.2-android-arm64.apk` 19,793,536 B `A4DC7393E6C9A8DC81EEE5CFC6C1FDB856032EDA3460DCB9E46CF349BE3E6967`

## 2026-12-22（第二十六轮）— 手机麦克风需求补全：蓝牙眼镜路由 + 本机应用真优先 + 电脑虚拟麦克风常开（正式版 1.4.1）

**需求核对（ChatGPT 归档原文）**
- 「我要的效果是：cast里这个功能常开，随时语音输入就能到电脑……输入法的转文字、语音通话、打电话，都可以丝滑地切到这边」；「我在手机使用麦克风时，就必须要能用到，而不是被电脑占用……手机用麦克风的时候，不需要电脑也能用，然后用完之后它也能丝滑切回来」；架构要求「检测到自己的录音输入被系统静音或发生竞争后主动停止转发」「Windows 虚拟麦克风始终保持设备存在，不随手机临时让出而消失」。
- 审计 1.4.0 发现三处不符：无蓝牙/眼镜麦克风路由；只查自身 `isClientSilenced` 与通话模式（漏来电响铃、漏其他录音应用）；电脑端每个 TCP 连接各自打开 `ReverseMicOutput`，手机让出断线即关闭 `CABLE Input` 流。

**1.4.1 实现**
- `MicrophoneCapture.kt` 重写：API 31+ `availableCommunicationDevices` + `setCommunicationDevice()`，旧系统 SCO；蓝牙输入使用 `VOICE_COMMUNICATION` + `setPreferredDevice`，核对 `AudioRecord.routedDevice` 实际输入设备；`AudioDeviceCallback` 热切换；停止时恢复原 audio mode / communicationDevice / speakerphone / SCO 快照（通话接管时不覆盖）。新增 `preferBluetoothMic`（默认开）。`AndroidManifest.xml` 增 `MODIFY_AUDIO_SETTINGS`、`BLUETOOTH(maxSdk=30)`。
- 手机优先：`conflictReason` 查 `MODE_IN_CALL`/`MODE_RINGTONE`、外部 `MODE_IN_COMMUNICATION`、自身 `isClientSilenced`、以及任意 `clientAudioSessionId` 非 0 且不等于自己的活跃录音会话（不依赖 uid/包名权限）；`Builder.setPrivacySensitive(false)`；创建 `AudioRecord` 前先判断冲突，冲突期间不建录音器，350 ms 轮询恢复；`autoResume=false` 时显示原因并可「立即恢复」。
- `GemaCastService.kt` / `MainActivity.kt` / `commands.rs` / `tauri-bridge.ts` / `PhoneMicrophone.tsx` 接通 `preferBluetoothMic`、`inputDeviceName`、`inputBluetooth`；通知栏写当前输入设备，界面显示「当前输入设备」与开关。
- `gemacast-pc/src/tasks/reverse_mic_server.rs`：`SharedOutput = Arc<Mutex<Option<ReverseMicOutput>>>`，首个连接 accept 时 `ensure_output()` 打开一次并在服务生命周期内常驻；手机断开时 `handle_client` 结束但不清空共享输出，`CABLE Input` 持续写静音，新连接直接续写同一个流。
- 版本号全量升 1.4.1（Cargo/tauri/package/version.txt/nsis/README/manifest），新增 `RELEASE_NOTES_1.4.1.md`，更新 `CHANGELOG.md`、`docs/PHONE_MICROPHONE.md`。NSIS 安装包移除桌面快捷方式创建（遵守桌面不放任何东西）。

**验证**
- `cargo test -p gemacast-pc`：87 passed / 0 failed；`bun run build`（tsc+vite）通过；`gradle assembleArm64Release` 成功；`aapt2 dump badging` 确认 APK versionName=1.4.1 / versionCode=1004001 / native-code arm64-v8a / MODIFY_AUDIO_SETTINGS + BLUETOOTH(maxSdk=30)。
- 电脑端运行时实测（本机模拟 TCP 音频客户端，两次连接中间断开 2 秒）：日志只有一次 `Android microphone output connected to VB-Audio Virtual Cable`；第一次断开打印 `virtual microphone stays open with silence`；重连后无第二次打开输出日志，只有 `Android microphone connected`，随后再断开仍保持；证明 `CABLE Input` 流跨手机让出/重连未关闭。
- 安装：静默安装 1.4.1 到 `C:\Program Files\Audio-Go\`，版本 1.4.1；已后台启动并监听 0.0.0.0:17878；旧 1.4.0 留下的桌面快捷方式已删除。首次静默覆盖运行中的 1.4.0 时出现旧 exe 未被替换，已在 NSIS 的 taskkill 后加入 `Sleep 1000` + 第二次 taskkill 并实测运行中 1.4.1 覆盖安装成功（安装前 PID 20740，安装后进程退出、文件 SHA256 与便携版一致、重启后新 PID 15760 监听 17878）。
- 产物：`Downloads\doubao\AudioGo\1.4.1\` 下 `AudioGo-1.4.1-Setup.exe`（4,778,170 B，SHA256 `DAE01C1E747F5493153564AF40CC549A729E7AD35316FEBC9BA2258867273871`）、`Audio-Go-1.4.1-portable.exe`（11,850,240 B，`E8F2181410165AC36172C083C898BDFB37472EC7DC7F901386E59DE1587AD882`）、`AudioGo-1.4.1-android-arm64.apk`（19,786,844 B，`9A778169671A305D5E30806FDBD1F12888B78E3102E22A56954B3499506EA09D`）。首次发布的安装包被此加固版替换，Release 资产以本表 SHA256 为准。

**未完成 / 风险**
- 手机 ADB 断线（`adb devices` 空），1.4.1 APK 尚未安装真机，眼镜麦克风实际枚举/路由、输入法/微信/来电响铃让出与恢复未真机实测；需手机安装后看界面「当前输入设备」并实际收音。
- 眼镜若只允许厂商 SDK 取麦、不暴露标准 HFP/SCO 或 LE Audio 输入设备，Android 系统不会提供该输入，AudioGo 只能回退内置麦并在界面如实显示；这是系统边界。
- 电脑端监听 TCP 17878 仍无认证/加密（沿用 1.4.0 设计），仅可信局域网使用。

## 2026-12-21（第二十五轮）— 静音 60s 被 HyperOS 静音 AudioTrack 导致“又没声” → 静音抖动保活（测试包 1.3.0-fix6）

**现场根因（真实日志）**
- 用户 18:30:40 PC 停止播音后，手机 `AudioTrackImpl` 从 `[audioTrackData][fine]` 变为 `[zero]` 每秒累计；到 18:31:40.443（连续零 60s）系统打印 `isLongTimeZeroData out of time 60S 1mS` + `noteMuteAudioInNeed(0)`，随后 Oboe 回调停止（最后 `[JitterMgr] Depth` 18:31:39.813），SPSC ring buffer 从 18:31:50.994 起永久满并刷 `[WARN] SPSC ring buffer full ... Audio callback may be stalled.`，手机 MediaSession 仍 PLAYING、A2DP 眼镜 Connected，但已无声；PC 恢复音频也无法输出。
- 结论：这是 HyperOS 对连续 60s 全零 AudioTrack 数据的系统级静音（不是 source-idle，也不是网络/眼镜断联）；fix5 关闭 source-idle 后暴露。PAL 侧在静音开始约 5s 也有 `checkLongTimeZero`，但真正使回调停摆的是 60s 的 AudioTrack 系统静音。

**修复（1.3.0-fix6）**
- `gemacast-core/src/stream/player/stream.rs`：新增静态缓冲检测 `add_silence_dither()`；Oboe 渲染回调与 Android cpal 回退在 `fill_output` 后，若整块输出近似全零（峰值 `<1e-6`）则填入确定性 xorshift 均匀抖动，峰值 `3e-4`（≈-70.5 dBFS，RMS≈-75.5 dBFS，16-bit/20% 系统音量下仍非零），让 AudioTrack 不累计连续零；有真实音频时完全不改样本。PC 静音期间保持输出流热，不暂停/不 flush，避免恢复吞头。
- 新增两条单测：静音块抖动非零且不超峰值、含真实样本时原样不动。

**验证**
- core full `506 passed / 2 ignored`（原 504 + 新增 2），mobile lib `104 passed / 0 failed`；APK `C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0-fix6\AudioGo-1.3.0-fix6-android-arm64.apk`，19,743,188 B，SHA256 `C43EF9CEF5501521BBFDA1C67200A3374F1991A163B0672FD224810EBA39B6AE`。
- 真机 `adb install -r` 成功，19:11:29 起持续 PC 静音（`AudioReceive bytes=1800`）超过 2 分钟：`AudioTrackImpl` 全程 `[fine]`（`z:0`），`[zero]` 行 0 条、`isLongTimeZeroData out of time` 0 条、SPSC ring full 0 条；19:13:30 在 PC 用 1s 低音量测试音回归，`AudioReceive bytes=11621→24018`，无 starvation、无 ring full，随后继续静音仍保持 `[fine]`。当前 A2DP 眼镜自 18:38:55 断开，本轮验证走手机扬声器路由；AudioTrack 零数据检测在框架层，与输出路由无关大。
- 未发新 GitHub Release。

## 2026-12-21（第二十四轮）— 取消静音自动挂起（只有用户暂停才停）+ 无此功能耗电估算 + 音量现状核对（测试包 1.3.0-fix5）

**用户决定**
- 用户选择彻底取消“电脑静音自动停流”：只有用户显式暂停/断开/链路丢失（含既有 WiFi 休眠续播）才停；静音时输出链路保持热的，避免长停顿恢复吞开头。
- 用户追问的口径是“完全没有这个功能会多耗多少电”，不是 5→30s 差。

**无此功能多耗多少电（按此前 ADB 实测，不是新测）**
- 此前实测（3 分钟级）：播放中 App UID 41.6 mAh/h；暂停/收包基线 12.7 mAh/h。差 28.9 mAh/h≈0.55%/h（5500 mAh 口径）；计入系统蓝牙后约 +0.7–0.9%/h。
- 因此无静音挂起时：PC 静音期间每小时多耗约 0.7–0.9% 电量；按今天 10:56–15:22 日志的静音挂起时长约 2.6h，约多耗 1.8–2.4%/天（≈100–130 mAh）；连续静音 4h 约 3–4%，8h 约 6–8%（眼镜自身耗电另计）。实际无挂起值尚未单独做 3 分钟 ADB 对比（PC 后来在播音，未打断）。

**实现（commit `fa5d0d8 fix(android): disable silence-triggered source-idle suspend`）**
- `gemacast-core/src/stream/player/listener.rs`：`SOURCE_IDLE_SUSPEND_AFTER: Option<Duration> = None`，不再传 `cfg!(android).then_some(30s)`；静音检测器/MediaSession SourceIdle 管线保留但 Android 永不触发。静音时 MediaSession 保持 PLAYING，眼镜双击仍走显式暂停（STOP_STREAM），不再自动进入 PAUSED/source-idle。
- 注意 HyperOS 对连续 ~60s 零/小样本 AudioTrack 的静音风险：本轮按用户要求接受；需真机观察 >60s 静音后有声包回归是否仍正常出声（fix5 安装时 PC 正在播放，尚未覆盖长静音回归）。
- 测试：core 504 pass/2 ignored；mobile 104 pass/0 fail。APK：`C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0-fix5\AudioGo-1.3.0-fix5-android-arm64.apk`，19,743,404 B，SHA256 `2545330831105EC6E0A7118F2F1CCCFD42279A1549C22ECDF0BC95767ED6B15B`；`adb -s b53cde2a install -r` 成功，17:08:30 启动后 `apply_playback_settings: gain_db=0, linear=1.0000, match_pc_volume=true`，MediaSession PLAYING。
- 未发新 GitHub Release；`_build` 待清。

**音量/增益现状核对（17:00 日志）**
- 用户历史基准：audio-share 手机 3 格 + +22 dB、PC 30–35% 最接近电脑外放/眼镜/手机三者等响；AudioGo 已由 PC `AutoMakeupGain` 承担 +dB，手机 `gainDb=0` 是 v1.3.0 校准迁移后的基准值（不等于没开增益）。
- 当前：APP `gain_db=0 dB`、`match_pc_volume=true`（强制开）；PC 端点 scalar≈23.7%（linear=0.08136，低于 30–35% 锚点 33% 的 0.13215），手机侧 `VolumeMix` 乘 0.616≈-4.2 dB；PC `muted=true` 只记录不压手机。PC `Auto makeup gain` 今日 164 条：13.5–24.1 dB、中位数 20.5 dB，最近 19.4–21.4 dB，与用户 +22 dB 参考一致；暂不调目标/上限，若觉得整体偏小优先把 PC 滑块拉回 30–35% 或手机增益 +4 dB，不必抬自动补偿（已接近 24 dB 上限且会放大噪声/削波）。

## 2026-12-21（第二十三轮）— 日志量化 5s source-idle 的省电收益，改为 30s（测试包 1.3.0-fix4）

**用户反馈与日志分析**
- 用户反馈 5s 静音挂起后“隔几秒重新拉起，第一秒声音没了”。核对日志：`Prebuffer complete` 在 wake 后 `0.6–1.2 s` 才发生，占用 57–114 包，随即 `Rebuffer clamp`/`Flush` 丢弃初始音频；40/78 次 wake 属于这类慢恢复（`occupied` 57–114），其余 38 次 0.02–0.3 s（`occupied` 2–19）。根因是 `requestPause` 使 A2DP STOPPED，再 `requestStart` 的蓝牙链路拉起耗时，叠加首次 callback 前堆积的包被 clamp 丢弃。
- 当日 PC 完整日志 10:56–15:22（4.45 h）：`AudioSend` 真实音频 5935 个 1s 窗（44%），静音 7585 窗；≥5s 停顿 67 次，其中 **39 次（58%）只有 5–30s**（5–10s 21 次、10–20s 7 次、20–30s 11 次），另有 28 次 >30s（多为长离座：53.7min、27.3min、17.3min、7.9min）。5s 阈值下总 source-idle 158.1min；30s 阈值下 141.0min、停机 28 次（少 17.1min、少 39 次拉起/吞头）。
- 耗电估算（沿用 12-21 实测：播放 41.6 mAh/h vs 暂停/收包 12.7 mAh/h，App 差 28.9 mAh/h≈0.53%/h，含系统蓝牙约 0.7–0.9%/h）：5s 阈值当天 idle 2.64h 约省 1.3–2.4% 电量；改 30s 后仍省 1.2–2.1%，少省的 17.1min 仅约 **0.14–0.26% 电量（约 8–14 mAh）**。5–30s 的暂停占次数 58% 却只贡献很小一部分省电，不值得为此吞开头 1 秒。
- 保留挂起而非取消：HyperOS 对连续 60s 零/小样本 AudioTrack 可能静音，30s 提供 30s 余量；>30s 长停顿仍会挂起省电，恢复时仍可能损失开头约 0.6–1.2s（A2DP 重启固有延迟，后续如要彻底消除需让输出链路常热或做 wake 后免丢包追赶）。

**实现与验证（commit `1d98eb0 fix(android): raise source-idle suspend threshold to 30s`）**
- `gemacast-core/src/stream/player/listener.rs`：`SOURCE_IDLE_SUSPEND_AFTER` 5s → 30s，并补充现场数据注释。
- 测试：core 504 pass/2 ignored；mobile 104 pass/0 fail。
- 产物：`C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0-fix4\AudioGo-1.3.0-fix4-android-arm64.apk`，19,743,404 B，SHA256 `DE3E09D98E34BDBF15C091A9E7E670692EC31DFD72DD8770DC1C38B6AFF2C2DB`；`adb -s b53cde2a install -r` 成功。
- 真机验证：16:53:45.060 首次 `SYNC_PLAYING`（PC 持续发 `bytes=1800` 静音），16:54:15.157 `Remote source idle state changed idle=true` → `16:54:15.248 SYNC_SOURCE_IDLE`，即静音满 **30.10s** 才挂起，非 5s；MediaSession/通知沿用 fix3 的 PAUSED 镜像逻辑。未发新 GitHub Release；`_build` 待清。

## 2026-12-21（第二十二轮）— PC 静音触发 source-idle 时对齐 MediaSession，修复眼镜双击失效/无声误判（测试包 1.3.0-fix3）

**现场现象/取证**
- 用户反馈“又没声音，双击眼镜也没有”。12:35–12:49 PC 日志大量 `AudioSend bytes=1800`（纯静音包，`pcm_frames=0`），说明 PC 采集侧当时没有真实音频输出。
- 手机侧：12:38:49、12:39:41–12:41:13 确实在往 A2DP 输出（`AudioTrack maxAmplitude≈1.1e9`）；随后 5s 无有效音频触发 `SourceIdleDetector` → Oboe `requestPause` → A2DP STOPPED，但 MediaSession 仍报 `PLAYING`。12:41:38 之后未再收到 AVRCP media key（只有 HFP `+XIAOMI` 查询），判断眼镜在 MediaSession 仍 PLAYING 时双击被系统/眼镜当成语音助手/唤醒，未送达 App。
- 12:38:42/49 在显式 PAUSED 状态下，眼镜双击的 `AudioGoMediaKey keyCode=126` 曾正常送达（STOP_STREAM/RESUME），说明链路本身可达；问题聚焦在 source idle 与 MediaSession 状态不一致。

**实现（commit `a4643ca fix(android): mirror source-idle as paused MediaSession`，已 push `release/1.3.0`）**
- Rust `PlaybackControl` 增加 `source_idle: Arc<AtomicBool>` 与 `is_source_idle/set_source_idle`；`TokioSessionManager::is_source_idle()` 读取；`PlaybackState::SourceIdle` → Android action `SYNC_SOURCE_IDLE`。
- `services/audio/service.rs` 新增 `run_source_idle_sync_loop()`（200ms 轮询）：`playing && source_idle` 时仅向 Android `sync_service(SourceIdle)`，恢复非 idle 时回 `Playing`；`lib.rs` 启动时 spawn。`start_audio_playback` 在 source idle 状态启动时直接同步 `SourceIdle`。
- `GemaCastService.kt`：新增 `sourceIdle` 标志；`SYNC_SOURCE_IDLE` 在 `isRunning` 时设 `sourceIdle=true` 并只 `updatePlaybackState(false)`（**不释放 wake/WiFi/multicast locks、不 enterDormant、不结束 session**）；`PAUSED`/`PLAYING`/`enterDormant`/`stopStreaming` 重置；通知文案区分“电脑端无声音，出声后自动继续”。
- 效果：PC 静音 >5s 时 MediaSession 镜像为 PAUSED，通知变“电脑端无声音，出声后自动继续”，服务/锁/连接保持；眼镜双击会按 PAUSED 发 PLAY（RESUME），PC 出真实音频后 Rust 自动恢复输出并回 `SYNC_PLAYING`。

**测试与真机验证**
- `cargo test -p gemacast-mobile --lib`：104 passed / 0 failed；`cargo test -p gemacast-core --lib`：504 passed / 2 ignored。
- 测试包：`C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0-fix3\AudioGo-1.3.0-fix3-android-arm64.apk`，19,743,404 B，SHA256 `C958DD48F0AE6DC46B46D32429282D845D628E0A7F8E98BFF2C745284276B3CB`；`adb -s b53cde2a install -r` 成功（未用 `-g`，MIUI 拒绝 `INSTALL_GRANT_RUNTIME_PERMISSIONS`）。
- 13:01:14 启动后 PC 持续静音 → `SERVICE event=onStartCommand action=SYNC_SOURCE_IDLE` → `SERVICE event=source-idle running=true`；`dumpsys media_session` 为 `state=PAUSED(2)`，GemaCastService 仍 `isForeground=true`、`isActive=true`，`Media button session is AudioGo/GemaCastSession`。
- 13:02:52 source-idle/PAUSED 状态下 `cmd media_session dispatch play` → `AudioGoMediaKey ... playing=false` → `toggle -> RESUME`（不再被当成 PAUSE/STOP，也不再落到语音助手）；因 PC 仍静音，状态保持 PAUSED 且服务存活。随后 PC 有声包回归时日志已见 `SYNC_PLAYING` 正常切回。
- 未改 TS；未发新 GitHub Release（v1.3.0 保持原样）；`_build` 待清理。

## 2026-12-21（第二十一轮）— 离开 WiFi 自动休眠 + 回归 WiFi/Presence 自动续播（含耗电实测与真机回归）

**用户问题**：出门一直开着不暂停比暂停多耗多少电？现有自动暂停导致回家不能无缝，还得手点一下播放。

**实测（小米 13 Ultra，ADB `dumpsys battery unplug` 模拟拔电约 3 分钟，screen off/Dozing）**
- 播放中（蓝牙眼镜连着、AudioGo Playing、收 ~200 datagram/s）：App UID `u0a363` 消耗 `2.11 mAh / 3m02s ≈ 41.6 mAh/h`（按 5500mAh 约 0.76%/h；按 learned 4858mAh 约 0.86%/h；其中 audio 1.42mAh/2m52s、cpu 0.574mAh/23.96s、wakelock 0.121mAh/31s）。
- 暂停但会话/收包仍在：`0.696 mAh / 3m17s ≈ 12.7 mAh/h ≈ 0.23%/h`；真实自动暂停停服务后更低。
- 差值：App 侧约 **+29 mAh/h ≈ 0.5–0.6%/h**；加上系统蓝牙（本机 3 分钟 bluetooth 0.609mAh，其中 AudioGo app 0.467）约 **+0.7–0.9%/h**；4h 约 3–4%，8h 约 6–8%，眼镜自身电池另算。离开家 WiFi 本来就收不到流，持续开着只是空耗。

**实现（commit `ade92d8 fix(resume): auto-resume playback when returning to WiFi after link loss`，已 push `release/1.3.0`）**
- Rust `service.rs`：`AudioService` 新增 `play_intent` / `auto_resume_pending` / `auto_resume_failures` / `auto_resume_next_attempt`；`connect_to_streamer_locked` 成功后记录播放意图；`on_peer_presence` 匹配 `last_route.streamer_device_id` 且无 active route 时 `schedule_auto_resume()` 后台任务（`session_transition_lock`、2/4/8/16/32s→60s 退避、成功后 emit `AutoResumed{ip, streamerDeviceId}`）。`connect_to_streamer` 同设备同 IP 且 live playing 时幂等，防竞态双连接。
- `kill_playback`：若 `play_intent && last_route.is_some()` 保持服务 `Paused`（Android `enterDormant()`：不释放 MediaSession/通知、释放 StreamingWakeLock/WiFi lock/MulticastLock、`IDLE_RETENTION_MS=-1`），设 pending，等待 Presence 重建；否则 sync Stopped。`stop_audio_playback`、`notify_streaming_stopped`、`disconnect_from_streamer`、新 `user_disconnect()`（通知栏/眼镜 DISCONNECT）清播放意图，显式暂停/断开不会自动恢复。
- TS：`network-controller.refresh` 在 `!wifiAvailable && activeSession` 改为 `connection.linkLost()` 保留 last route；`handleNetworkChange` active 时保留连接只更新 IP/重启 discovery；`connection-controller.linkLost` 去掉 `notifyStreamingStopped`（避免把服务 sync Stopped），新增 `adoptAutoResumed()` 消费事件恢复 Connected/Playing 并取消 JS 重连定时器；`linkRecovered` 对 Playing/Paused 直接返回；`app-events-controller` 监听 `auto-resumed`（测试 `NATIVE_LISTENER_COUNT` 16→17）。
- 测试：`cargo test -p gemacast-mobile --lib` 104 pass / 0 fail；`bun test` 354 pass / 0 fail；`tsc --noEmit` exit 0。
- 测试包：`C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0-fix2\AudioGo-1.3.0-fix2-android-arm64.apk`，19,722,444 B，SHA256 `5740556B6B251F0F3A338A1030594AA43639C7A5A829C42B283519479F199E8E`，已 `adb -s b53cde2a install -r` 安装。

**真机验证**
- 12:31:52 启动 App 自动连回 `.31` 播放；12:32:06 `kill_playback`（`resume_on_return=true`）→ 12:32:06.562 `SYNC_PAUSED` → .595 `SERVICE event=dormant retention=unbounded` → .651 `Auto-resume: rebuilding session...` → .816 `Auto-resumed playback from remembered route` → .839 `First audio packet received`（自动重建约 270ms）。
- 12:33:49 `svc wifi disable` → 12:33:49.437 `Kill playback (forced teardown, resume_on_return=true)` → `SYNC_PAUSED` + `enterDormant`，`dumpsys media_session state=PAUSED(2)`，屏幕 Dozing 下无 StreamingWakeLock；12:34:02 `svc wifi enable` → 12:34:02.297 `Auto-resume: rebuilding session...` → .498 `Auto-resumed playback from remembered route` → .570 `First audio packet received`，`dumpsys media_session state=PLAYING(3)`。完整 WiFi 断开→回归自动续播闭环（锁屏 Dozing 状态）。
- `_build` 已清理；未发新 GitHub Release（v1.3.0 仍保持已发布原样）。

## 2026-12-21（第二十轮）— PC 重启/换 IP 后通知栏播放无声音：自启修复 + 后台 Presence 重绑 + 无会话重建（测试包装机，已实机验证）

**用户现场**：12-21 早上起床只在通知栏点播放、没开 APP，没有声音。要求 PC 重启后能自动可用，手机锁屏/后台/通知栏播放不依赖打开 APP 前台。

**现场根因**
- 09:58 PC 开机但 AudioGo 没有运行（无进程），`config.json` 的 `launch_on_startup=true`，但 `HKCU\...\Run\AudioGo` 启动项丢失；PC IP 从昨晚 `192.168.0.29` 变为 `192.168.0.31`。
- 10:33 通知栏 `onPlay` 恢复了旧会话，但会话仍指向 `.29`，WebSocket/HTTPS probe 5 秒一轮 `No route to host (113)`，UDP 无包；10 秒后 Network timeout，锁屏/后台时前端 JS 不一定处理 link-lost。
- 后续实机复现（JS 处理 `linkLost`）：`kill_playback` 清空 active_route 并 `start_link_recovery`；PC 重启后 `Link recovered` 已触发但 WebView 冻结，`connectionController` 的自动重连没有执行；此时通知栏 play 只调用 `start_audio_playback`，backend 无会话直接报 `No active session`（dumpsys 停在 PAUSED）。

**最终实现**
- **PC 启动项**：`wix/nsis/AudioGo.nsi` 改为安装时无条件写 `HKCU\...\Run\Audio-Go = "C:\Program Files\Audio-Go\Audio-Go.exe"` 并清理 legacy `Gemacast`；本机 Run 键已由 PC 端自动修复逻辑写回并确认。仅改源码，本机未重打 PC 安装包。
- **Rust 后台跟随**（`services/audio/service.rs`、`traits/types.rs`、`services/discovery/{dispatch,listener,commands}.rs`）：`ConnectParams` 带 `streamer_device_id/name`；`AudioService` 维护 `active_route` + 持久 `last_route` + `observed_peer`。`on_peer_presence` 始终把同一 PC 的最新 IP 写入 `last_route`（即使当前无会话）；活跃会话 IP 变化或 Presence 静默 ≥12s 后回归时后台自动重绑，保持用户暂停/播放意图；显式断开清空 `last_route`，`kill_playback` 保留 `last_route` 供通知栏重建。`update_jitter_config` / `change_audio_bitrate` 同步更新 route 参数。
- **通知栏无会话重建**：`start_audio_playback` 在无 live session 时用 `last_route`（IP 已由 Presence 更新）调用 `connect_to_streamer_locked(..., start_paused=false)` 重建会话；成功返回实际 IP（`Option<String>`）。TS `playback-controller.ts` 拿返回 IP 重新挂载 `lastConnectedStreamer`（`addr` 换新 IP、补进 discoveredStreamers、status=Connected），避免 UI 仍停在 Listening。
- **测试**：`cargo test -p gemacast-mobile --lib` 102 pass / 0 fail；`bun test` 354 pass / 0 fail；`tsc --noEmit` exit 0。
- **测试包**：`C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0-fix1\AudioGo-1.3.0-fix1-android-arm64.apk`，19,682,940 B，SHA256 `F8569E1AA6B82735393BCB9B631553E91C4C65B22D16D2E6D0440DDB0A15C2E0`；`adb -s b53cde2a install -r` 成功，versionName 1.3.0。`_build` 已由构建脚本清理。
- **真机验证（app 退到后台/launcher，GemaCastSession 停在 PAUSED）**：03:24:08 播放中（PC `.31`）→ kill 掉 PC 进程 → 03:24:52 WebSocket reset + Network timeout → `kill_playback` + `start_link_recovery` + `Link lost`；重启 PC（PID 14456）→ 03:25:03 `Link recovered ... registered=Some(false)`，6 秒内未自动 connect、媒体仍是 PAUSED；执行 `adb shell cmd media_session dispatch play`（模拟通知栏点播放）→ 03:25:15.266 `start_audio_playback ip=None` → `Resume without active session — rebuilding session ... at 192.168.0.31` → `Connect ... jitter_preset=min_20ms/cap_400ms, start_paused=false` → 03:25:15.541 `First audio packet received` → `GemaCastSession state=PLAYING`，PC 日志 `AudioSend Window ... packets=200/1s` 正常送流。同一 IP 路径已真机闭环；换 IP 路径由单测 `notification_resume_rebuilds_session_from_remembered_route_after_kill` + `presence_from_the_same_pc_at_a_new_dhcp_address_rebinds_session` 覆盖。
- **提交**：`6f4f561 fix(background): restore PC autostart and recover streaming after link loss`（release/1.3.0）；未发新 GitHub Release。
- **待自然验证**：下次 PC 真正重启后确认 `AudioGo.exe` 自启成功；若用户隔夜锁屏场景出现新的 DHCP 换 IP 路径，再查手机日志是否有 `Last route ... moved` 与通知栏重建日志。

## 2026-12-20（第十九轮）— Auto 延迟精度：Rust 1 帧靶向 + TS 选档瘦身 + 实际目标回传（测试包装机）

**用户要求**：Auto 要“越来越精准，刚好卡在快叠字但不会叠字的最低延迟上”；举例：抖动多在 20–40ms 浮动，大部分时间 20 左右就定在约 25ms，快 40 时预判切到 40；延迟第一、音质次之（最低 128K）、其他体验末。

**现场日志诊断（旧 Auto 的两层问题）**
- `_tools\logs\audiogo_phone_auto_check.log`（20:50–21:53）：1,612 条 Depth 中 1,500 条 `raw_target=3`、112 条 `raw_target=4`，但 `effective_target=2` 全程锁死。根因：Auto cap=400ms → 旧 `adaptive_quantum=cap/16=2 帧`、`adaptive_hysteresis=cap/8=3 帧`；raw3 量化成4 与 effective2 相差2≤3 被死区永久吞掉，只有 raw≥6 才可能升档；20ms 档仍有周期 starvation（13:16:50 / 13:32:54），饿死后因 `gap >= effective_target` 拒绝抬 probe_floor，raw 仍被死区挡住。
- 第一版只改 Rust 并装机后（14:12–14:17）：1 帧靶向立即生效，静止在 30ms（164 条 eff3/raw3），20ms 以上 gap 出现时自动 30↔40ms 往返（16 条 eff4/raw4），0 starvation/0 conceal；但日志暴露外层 `AutoPresetSelector` 仍按 TS EMA jitter 改 min_depth：14:12:56 一次 81ms 接收停顿后，14:12:59 把配置从 min20/cap400 跳到 min70/cap560，保持约 50s 直到 14:13:49 才降回 20ms；期间配置变更重置了 Rust 证据窗口并强制冲刷，远离“刚好卡边界”。

**最终实现（一次构建、两层一起修）**
- **Rust 精细控制（`gemacast-core`）**：
  - `JitterConfig.precise_target`（serde default=false，TS 可选 `preciseTarget`）仅 Auto 开启；开启时 `adaptive_quantum=1 帧(10ms)`、`adaptive_hysteresis=0`、probe 的 `probe_goal` 不低于当前 `quantized` 证据目标（不再每几百 ms 从 3 帧探回 2 帧饿死）；固定手动档保持原调参不变。
  - 现有 `raw_target = ceil(max(min_depth, histogram_p95, gap_floor))` 直接按 10ms 生效：gap 1.5–2.0 帧 → 30ms；>20ms gap → 40ms；8s max_gap 衰减 + 2s 向下 dwell 回落到 30/20；向上 dwell 仍 200ms、ramp 快；starvation floor 步长也变 1 帧。`manager_tests` 的 2.4GHz 5 分钟回归保持不变（precise=false）。
  - 新增 `PlaybackTelemetry.target_ms`：`TargetController` 每 callback 将 `effective_target × 10ms` 写入 `target_metric`，随 telemetry 事件 `audio-telemetry.targetMs` 发到前端。
- **TS Auto 瘦身（`gemacast-mobile/src/core/auto-preset.ts`）**：Auto 只按持久频段给安全底（5GHz/ethernet=20ms，2.4GHz/unknown/wifiUnknown=30ms；cap400ms、无 static、`preciseTarget:true`），不再把 jitter/loss 波动升级成粗档配置变更/re-buffer；抖动完全交给 Rust 1 帧控制器，证据在数秒内衰减，不再被 30–50s 冷却锁死在 70ms。`autoResolution` 徽标先显示底值，之后由 `audio-telemetry.targetMs` 实时刷新为实际目标（`30ms/3帧` 等），解决之前首页显示与实际 effective target 不一致。
- 测试：`cargo test -p gemacast-core --lib` 504 pass/0 fail（含新增 precise_auto_target 两测）；`cargo test -p gemacast-mobile --lib` 96 pass/0 fail；`bun test` 352 pass/0 fail；`tsc --noEmit` 0。
- 测试包：`_tools\out\AudioGo-android-arm64.apk` 19,622,540 B SHA256 `55C1B43846E8E8E4F114A99904AFAA9195E38A4B93F43D665CE8C17DD6F22839`；14:34:57 `adb -s b53cde2a install -r` 成功并自动连回 PC `192.168.0.29`；日志确认 `update_jitter_config min_depth=20ms, cap=400ms`，1s 内 eff2→eff3 (`raw=3`)，零 starvation、零 conceal、无额外配置变更；验证期间 PC 音频为 `fmt=sil`，5s 后 SourceIdle suspend 正常停止 Oboe 回调（AudioReceive 仍持续收 200 包/秒静音包），等用户放音后继续跑完整日日志。
- 未改 PC 端、未发 Release；v1.3.0 Release 保持原样；`_build` 清理见后续。

## 2026-12-20（第十八轮）— 恢复 PC↔手机音量联动：按 31.3% 锚点归一化（对齐 audio-share 22 dB 参考，测试包装机）

**用户最新要求**：纠正上一轮“解耦”方向——PC 系统音量和手机音量键/增益**必须相互影响（叠加）**，目标是 PC 外放、眼镜、手机外放三者听感接近；参考 audio-share「手机 3 格 + 增益 22 dB + 电脑 30–35%」。用户也说明 20:34 “没声音”是眼镜断联、声音从手机出，不是 1.3.0 代码问题。

**新音量语义（关键）**
- PC 端 AutoMakeupGain 仍负责把随 Windows 音量衰减的 loopback 拉到 0.18 RMS 目标；手机端不再用原始 `pc_level` 二次衰减，而是以 **PC 31.3% 滑块（linear 0.13215 ≈ -17.58 dB）** 为锚点归一化：
  `effective = user_gain × min(pc_level / 0.13215, 3.0)`（`match_pc=true` 时）。
- 在 PC 30–35% 区间倍率≈0.9–1.1（31.3% 正好 1.0），手机增益 0 dB + 自动补偿 ≈ audio-share「3 格 + 22 dB + PC 30–35%」响度；降低/升高 PC 滑块会按比例降低/升高手机与眼镜音量（与 audio-share 线性联动一致），上限 3×（≈60% 滑块）防爆音；手机媒体键与增益滑杆继续在顶部叠加。PC `muted` 仍故意忽略（手机可继续播放），`level=0` 会静音。
- `persistence.ts`：`DEFAULT_SETTINGS.matchPcVolume=true`，`sanitizeSettings` 强制 true；`gemacast_volume_calibration` 升到 v3，旧的 v2 测试包也一次性把 `gainDb` 重置 0（之后滑杆仍可手动调）。

**改动文件**
- `gemacast-mobile/src-tauri/src/services/audio/volume.rs`：新增 `REFERENCE_PC_LEVEL=0.13215`、`MAX_PC_MATCH_MULTIPLIER=3.0`；`effective()` 按参考归一化；单元测试更新（参考点=user_gain、线性缩放、封顶、mute 忽略、0 静音等）。
- `gemacast-mobile/src-tauri/src/services/audio/service.rs`：pc_volume_matching 单测预期同步为归一化公式。
- `gemacast-mobile/src/core/persistence.ts` / `persistence.test.ts`：matchPcVolume 硬强制 true、校准版本 3、测试更新。
- 未改 PC 端、未改 GemaCastService.kt 媒体键逻辑、未发 Release。

**测试与真机**
- `bun test` 367 pass / 0 fail；`tsc --noEmit` exit 0。
- `cargo test -p gemacast-mobile --lib` 96 passed / 0 failed（首次主机 target 编译后 0.36s 跑完）。
- 静默构建成功：`_tools\out\AudioGo-android-arm64.apk` 19,619,740 B，SHA256 `C889D702F9EE2267AE72EF055EE9D63E96534E18046F24360D8D06DB10B5B434`（18.71 MB，签名 CN=AudioGo，UI+hashed 资产+release .so 校验通过）。
- 20:50 左右 `adb -s b53cde2a install -r` 成功并 `monkey` 启动；手机日志 `[Cmd] apply_playback_settings: gain_db=0, linear=1.0000, match_pc_volume=true`；自动连回 `192.168.0.29`，Oboe LowLatency 8ms，`effective_target=2`。
- 真机验证现场：20:38 我曾用 Core Audio helper 把 PC 输出从 linear 0.0415 恢复到 0.13214（31.3%，保持 muted=true）；20:50:06 手机重连握手时 PC 推送 `VOLUME_CHANGED level=0.10543755 muted=true`（用户此时把滑块调到约 27.5%），新包手机端会按 `0.10544/0.13215=0.798`（≈-2 dB）联动，正好对应 PC 外放同步降低约 2 dB。
- 待用户听感确认：PC 30–35% + 手机 3 格 + 增益 0 dB 是否与 audio-share 参考一致、移动 PC 滑块时手机/眼镜音量是否跟随。
- `_build` 因 Gradle 锁可能残留，稍后删除。

## 2026-12-20（第十七轮）— 音量解耦：电脑音量只管外放，手机/眼镜独立音量 + 自动补偿对齐 audio-share 22 dB（测试包装机；已被第十八轮取代）

**用户澄清的目标**：电脑外放音量、眼镜听到的音量、手机本身音量差不多；两边音量都能各自调节而不互相拉低；参考 audio-share「手机 3 格 + 增益 22 dB + 电脑 30–35%」的响度。

**根因**：1.3.0 自动响度补偿已经在 PC 采集端把 loopback（随 Windows 音量滑块衰减）拉到固定目标，但手机端仍硬编码 `matchPcVolume=true` 再乘一次 `pc_level`，导致降低 PC 音量时手机/眼镜被二次衰减。19:16–19:27 Windows 输出从 linear 0.3025（滑块 50.4%）降到 0.1054（27.5%）并静音；PC 自动补偿从 10.4→22.6 dB 顶住采集端（手机日志解码后 `avg_rms` 仍 0.11–0.15），但手机端 ×0.1054 让听感突然掉约 9 dB。与媒体键修复无关。

**改动**
- `gemacast-mobile/src/core/persistence.ts`：`DEFAULT_SETTINGS.matchPcVolume=false`；`sanitizeSettings` 强制 `matchPcVolume=false`（旧的 stored true 一律忽略）；新增 `gemacast_volume_calibration` v2 一次性迁移：旧安装首次加载把 `gainDb` 重置为 0 dB（旧手动增益是按乘 PC 音量时代校准的，避免残留 +10/+24 dB 造成过响），之后滑杆仍可手动加。`saveSettings` 写入校准标记。
- `gemacast-mobile/src-tauri/src/services/audio/commands.rs`：`apply_playback_settings` 增加日志 `[Cmd] apply_playback_settings: gain_db=..., linear=..., match_pc_volume=...`。
- `gemacast-mobile/src/core/persistence.test.ts`：更新默认值/迁移/校准后保留手动增益测试；其余不变。
- Rust/PC 未改：`VolumeMix.match_pc=false` 时 `effective()=user_gain`，`apply_pc_state` 不再调用 `session.set_volume`；PC 端 `AutoMakeupGain` 继续负责把 loopback 拉到 0.18 RMS 目标（上限 +24 dB），PC 音量只影响 PC 外放。

**测试与真机**
- `bun test` 367 pass / 0 fail；`tsc --noEmit` exit 0。
- 静默构建成功：`_tools\out\AudioGo-android-arm64.apk` 19,619,648 B SHA256 `33AED63B8157EEDCB4035FCA4207A39F0CF6A5678A8BED5BC27A87C762C72219`；20:20 左右 `adb -s b53cde2a install -r` 成功，启动后自动连回 PC。
- 真机日志：`[Cmd] apply_playback_settings: gain_db=0, linear=1.0000, match_pc_volume=false`；18:56 的重装/播放链路正常，`GemaCastSession` PLAYING，手机输出路由已到 `bt_a2dp`（小米 AI 眼镜）。
- 测试期间 PC 音量被用户连续从 50%→33%→27.5%→23% 调整（PC 日志 `VOLUME_CHANGED` linear 0.3025→0.13215→0.10544→0.08136，仍 `muted=true`）；手机端有效增益不再跟随，PC 端自动补偿 17.9–22.6 dB 随采集抬升，手机日志 `avg_rms` 随内容动态波动（0.06–0.17）无台阶式下跌。当前 PC 约 23%、仍静音；自动补偿约 21 dB，接近 audio-share 22 dB 参考。
- 待用户用眼镜/手机实际听感确认（手机 3 格音量 + 增益 0 dB 下是否与 audio-share 参考一致；若太响/太轻可调 AutoMakeup 目标或手机增益滑杆）。
- 未发 Release、未改 v1.3.0 GitHub Release；代码已提交（后续 commit）。`_build` 需确认已清。

## 2026-12-20（第十六轮）— 眼镜双击无法暂停：媒体键 toggle 修复（测试包装机，待用户用眼镜复验）

**现象**：小米 AI 眼镜（`Xiaomi AI Glasses 84D0`）双击无法暂停 AudioGo；audio-share 从未出现。18:30:15 / 18:30:20 两次复现期间手机日志无任何 STOP_STREAM / pause，播放继续。

**根因（证据链）**
- logcat：`AvrcpTargetService: sendMediaKeyEvent: device=…:84:D0 key=68 pushed=true to null` → `PlayStatus: 0 musicActive: true` → `MediaSessionService: Sending KeyEvent { keyCode=KEYCODE_MEDIA_PLAY } to com.apir.gemacast/GemaCastSession/201`。MIUI 蓝牙 `MediaPlayerList.mActivePlayerId` 为 null（14:41 APK 覆盖更新移除旧 `/200` 后未再为 `/201` 设 active player），`PlayStatus` 默认 0=STOPPED，眼镜据此发 AVRCP 0x44=PLAY（keyCode 126）。
- 原 `GemaCastService.kt` 只重写 `onPlay()` 直接发 `RESUME`，播放中收到 `KEYCODE_MEDIA_PLAY` 相当于空操作，所以双击无效。18:31 的暂停是 systemui 走 `MediaController.pause` 触发的 `onPause()`，不是眼镜。

**修复（`GemaCastService.kt`，未改 Rust/前端）**
- `ensureMediaSession()` 重写 `MediaSessionCompat.Callback.onMediaButtonEvent`：解析 `Intent.EXTRA_KEY_EVENT`，对 `KEYCODE_MEDIA_PLAY` / `PAUSE` / `PLAY_PAUSE` / `HEADSETHOOK` 在 `ACTION_DOWN && repeatCount==0` 时按真实状态 toggle（`isRunning && isPlayingState` → `STOP_STREAM`，否则 `RESUME`），DOWN/UP 均返回 true 消费；其余键交 `super`。加 logcat tag `AudioGoMediaKey` 记录每次按键与 toggle 决策；`onPlay/onPause/onStop` 加回调日志。
- 背景：AndroidX 1.7.0 `MediaSessionCompat.Callback` 的 `onMediaButtonEvent` 返回 true 后不再走平台默认 `onPlay`；通知栏/MediaController 的 `onPlay/onPause` 语义不变。
- 附带观察：重装后启动 APP 时 MIUI `setActivePlayer()` 已自动从 `com.voice.broadcastassistant` 切回 `com.apir.gemacast`（18:56:43），后续眼镜会按正常 PLAYING 状态发 PAUSE；toggle 仍对两种键兜底，避免再次遇到缓存为 null 的情况。

**测试包与真机验证**
- 静默构建成功：`_tools\out\AudioGo-android-arm64.apk` 19,618,272 B SHA256 `ED2CD82C1205A986C7D6445ADA8D71C41D28BF4DF78F7D966800659458BE6448`（versionName=1.3.0 / versionCode=1003000，签名 CN=AudioGo，release .so 逐字节一致）。
- 18:56:29 `adb -s b53cde2a install -r` 成功；18:56:43 启动后自动连回 PC `192.168.0.29`，`GemaCastSession/204` PLAYING，`AudioReceive` 正常。
- `adb shell cmd media_session dispatch` 实测（每步均停 1.2–3s 核对 logcat/手机日志/dumpsys）：
  - 播放中 `dispatch play`（keyCode=126，复现眼镜原故障路径）：`AudioGoMediaKey ... playing=true running=true` → `toggle -> STOP_STREAM` → `[Cmd] stop_audio_playback` → `SYNC_PAUSED` → `GemaCastSession state=PAUSED(2)`，无重复 onPlay 回调。
  - 暂停中 `dispatch play`（126）：`playing=false` → `toggle -> RESUME` → `[Cmd] start_audio_playback` → `Resume playback` → `SYNC_PLAYING` → `state=PLAYING(3)`，恢复后 `AudioReceive` 200 包/秒、`Depth effective_target=2`。
  - 播放中 `dispatch pause`（127）：同样 toggle → 暂停，`SYNC_PAUSED`；暂停中 `dispatch play-pause`（85）：toggle → 恢复，`SYNC_PLAYING`。
- 当前手机上为修复包，已连接播放中。**待用户用眼镜实际双击确认**（App 侧媒体键链路已通过 adb 全路径验证）。
- 未提交/未推送/未发 Release；Release v1.3.0 保持原样。读文档时 `_build` 因 Gradle 锁未能自动清掉，可随后删除。

## 2026-12-20（第十五轮）— 1.3.0 真机日志验收 + Auto 两帧地板修复（测试包装机）

**日志来源**：`_tools\logs\audiogo_phone_130_1.log` / `audiogo_phone_130.log`（12-19 23:06 → 12-20 14:21，1.3.0 段 10:57:18–11:47:09、14:05:23–14:21:30）与 `audiogo_pc_130.log`（00:29–14:21，10:57 后 3,960 个 1s `[AudioSend] Window`）。分析脚本为一次性 PowerShell（未落盘）。

**1.3.0 验收结论（整体通过，叠字根因已压住）**
- PC 端（10:57 后）：`expired_frames=0`、`lagged_frames=0`、`send_errors=0`、`expired_recv_frames=0`、`pcm_frames=0`；`max_queue_depth` 最大 4、`backlog_expedites` 共 12（仅 14:11:49–50 一次 30ms 调度卡顿：q=4 → 10 次追帧，`max_frame_age_us=30285`，对应手机 14:11:54 87ms gap + 2 次 pitch conceal）。
- 手机端：昨日 fix10 的 `SPSC ring buffer full, dropped seq` 14,560 条在 1.3.0 为 0；全天 `too_late=0 / queue_drops=0 / reordered=0 / expired_pcm=0`；`pitch_conceals` 共 5 次（每次 1 帧=10ms，合计 50ms）：14:06:48（10ms 档）、14:08:55（切回 20ms 瞬间）、14:11:51（PC 30ms 卡顿）、14:18:26（USB 路由切换），上午自动档 50 分钟 0 次。
- 自动档实测：上午 10:57–11:47 `effective_target` p50=2、p95=2（1953/1982 个采样为 2 帧），11:18 网络 180ms 突发时 Rust 控制器自动升到 34 帧、约 30s 回落 2 帧；期间 **0 次** `update_jitter_config`（Rust 自适应自己扛，无 re-buffer）。
- 自动响度补偿：113 条日志（11:03–14:21），中位 19.3dB，P25 17.8 / P75 20.9，范围 12.1–22.6dB；首 200ms 一步初值生效（14:05 重连后 21→15.6→22.6dB）。无异常。

**发现的真问题（已修，commit `bba5040`）**
- 14:06:24 Auto 自己下发 `update_jitter_config: min_depth=10ms, cap=10ms, static=Some(10)`（`AutoPresetSelector` 在 60s 干净链路后选了 1 帧，`configForFrames(1)` 返回 Ultra 的 static 10ms），14:06:24–14:08:53 固定 10ms 期间 **starvation started=21、conceal 峰值 22%、pitch_conceals=1**；14:08:54 回到 `min_depth=20ms, cap=400ms, static=None` 后立即恢复。
- 修复：`gemacast-mobile/src/core/auto-preset.ts` 删除自动 1 帧/static 路径，Auto 永远不低于 `AUTO_FRAMES_SAFE=2` 帧（20ms），所有 Auto 配置都走自适应（`peakDecayHalflifeMs=0`、无 `staticTargetMs`）；手动「极低延迟」10ms 档保留。`auto-preset.test.ts` 更新。
- 回归：`bun test` 366 pass / 0 fail（删 2 个旧 1 帧测试、加新地板测试），`tsc --noEmit` exit 0。
- 测试包：`_tools\out\AudioGo-android-arm64.apk` 19,618,272 B SHA256 `376E702E…FCEEC09B`（签名 CN=AudioGo，release .so 逐字节一致），14:41:30 已 `adb install -r`（versionName=1.3.0 / versionCode=1003000；与正式 1.3.0 同版本号，仅手机端 JS 变化）。**PC 端不需要重装**（改动只在手机前端）。

**其他观察**
- 14:13:00–03 手机 Wi-Fi 侧突发 76–152ms（同期 PC frame age <10ms），自动档从 2→10→20→40 帧再回落，共 3 次 pitch_conceal；属真实 Wi-Fi 抖动。
- 14:17–14:21 4 次 `Playback route disconnected` + 21 次 `Restart session`，与用户插 USB/ADB 时间吻合；重建期间 Oboe 偶先开 `perf=None burst=960 (20ms) granted=1920 (40ms)` 慢路径，随后恢复 LowLatency burst=192 (4ms)/granted=384 (8ms)。
- 11:47:03 手机 WebSocket abort (os error 103) → 10s 无包 → 11:47:09 Kill playback；PC 侧全程在发包且 0 过期。11:48:39–41 日志有 `Activity exit`（app 退出），之后 2h18m 无重连，14:05 重开 app 后连回；不是 PC 掉线。
- 未做/待定：本次未动 PC 端、未发新版、未建新 tag/Release（v1.3.0 仍为最新公开版）；待用户装上测试包后正常用一天，再拉日志确认 Auto 不再掉进 10ms、观察 starvation 是否只剩偶发 Wi-Fi 抖动；5ms 帧方案仍在 `PLAN_1.4_5MS_FRAMES.md`，未启用。

## 2026-12-20（第十四轮）— v1.3.0 已发布（三资产上线 + PC 已装 1.3.0）

**状态：1.3.0 已公开可下载。** 分支 `release/1.3.0`，发布提交/tag `v1.3.0` → `bf44688b47031be49ae07a3b3ee19b084fe8d9e9`（**不要再移动 tag**）。
Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.3.0`，id `489247540`，draft=false，3 资产 uploaded（digest 与本地一致）：

| 资产 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-1.3.0-Setup.exe` | 4,743,248 B | `A7F35327…B6E1603` |
| `Audio-Go-1.3.0-portable.exe` | 11,727,872 B | `2C4F9146…C3074D` |
| `AudioGo-1.3.0-android-arm64.apk` | 19,618,448 B | `51D0DB93…8BCFCFA` |

- **版本号**：1.3.0（全仓 bump：Cargo workspace/lock、version.txt、release-please manifest、mobile package/tauri.conf、tauri.properties `1.3.0 / 1003000`、NSIS DisplayVersion）。APK `aapt2` 实测 versionName=1.3.0 versionCode=1003000。
- **回归**：core 502 pass / 0 fail / 2 ignored；mobile host check exit 0；Android-target check exit 0；bun test 368 pass；tsc exit 0。
- **本机**：PC 已 `/S` 覆盖安装，`C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 `2C4F9146…C3074D` == portable；进程 pid 22812（00:29:33 起），日志 `%APPDATA%\gemacast\audiogo.log` 正常。**手机** 2026-12-20 10:57 ADB 连上后已 `adb install -r 1.3.0\AudioGo-1.3.0-android-arm64.apk` 成功（versionName 1.3.0 / versionCode 1003000）；启动后自动连回 PC 192.168.0.29（5GHz→PC 以太网），Oboe burst=192 (4ms)/granted=384 (8ms)，自动档 20ms/2帧，锁屏后台播放正常。10:57–10:58 采样：手机 3611 包 0 丢失、max_delivery_gap 12–14 ms；PC `expired_frames=0 / max_queue_depth=0 / backlog_expedites=0`（当时源静音 fmt=sil）。
- **归档**：`C:\Users\Administrator\Downloads\doubao\AudioGo\1.3.0\`；上传脚本 `_tools\release-1.3.0.ps1`；`_build` 已清。
- **文档**：根 `CHANGELOG.md` 增 1.3.0 段；`PROJECT_MEMORY/RELEASE_NOTES_1.3.0.md`；`PLAN_1.3.md` 改名 `PLAN_1.4_5MS_FRAMES.md`（5 ms 帧方案顺延 1.4）。
- **未验**：手机端 1.3.0 有声长跑（已装入并连上，采样时源静音，只验了空载链路）；其余改动（叠字 timeBeginPeriod、pacer expedite、自动补偿初值跳变）基于 fix10 真机样本，1.3.0 与 fix10 代码一致仅版本号/文档不同。

## 2026-12-19（第十三轮）— fix10：发包队列积压 / 自动补偿重写 / Under-delivery 误报 / exclusive 被拒定案 / 闪窗记录器

**已装备（用户不用手动卸载重装）**：`1.2.0-fix10\`（APK 19,618,444 B SHA256 `5D79B421…F2A843BF`；Setup 4,743,796 B SHA256 `1C618C2A…26D3298`）。APK 已 `adb install -r` + `monkey` 启动，15:43:13 自动连上 192.168.0.29；PC Setup 23:47 重打并 `/S` 安装（installed exe SHA256 `77DDA318…59F539` == 构建产物），新进程已自动拉起。**23:47 之后手机被拔线（`adb devices` 为空），此后再无真机样本。**

**本轮五项改动**：
1. **PC 发包 pacer 队列积压**：`packet_pacer.rs` 新增 `expedite(now)`；`udp_audio_sender.rs` `BACKLOG_EVIDENCE=5ms`，`recv_age≥5ms` 时 `backlog_expedites+=1; pacer.expedite(received_at)`，report 多 `backlog_expedites=`。真机（15:43 版）：`max_queue_depth=0、backlog_expedites=0、max_recv_age_us 10–217µs、expired_frames=0`（修前 2–4 / 27–41 ms）。
2. **AutoMakeupGain 重写**（`makeup_gain.rs`）：功率包络 attack τ1s / release τ4s、死区 1.5 dB、slew 3 dB/s↑ 8 dB/s↓、首 200 ms（20 帧）一步初值、峰值守卫 ≤0.98、日志节流（|Δ|≥1.5 dB 且 ≥10 s）。真机旧版 25 s 只到 11.2 dB / 震荡 345 条；新版 25 s 语音仅 3 条日志（1.5→6.5→11.2 dB，那时还没加 200ms 初值跳变）。**首 200 ms 跳变只过了单测，未真机实测**。
3. **`[JitterMgr] Under-delivery` 误报**：`jitter/manager.rs::trigger_reset()` 重置 `log_window` 并折入 diagnostics / 清 arrival_count；新测试 `stream_reset_restarts_the_depth_log_window`。
4. **exclusive 被拒 = MIUI 按包名删 ULL/MMAP 路由**（`MiAudioPolicyManager: Remove AUDIO_OUTPUT_FLAG_RAW and AUDIO_OUTPUT_FLAG_MMAP_NOIRQ for app[com.apir.gemacast]`、`final mmap policy is 1`）；加 `AAUDIO_USAGE_GAME` 第二探针仍 `granted=false`；保留 Shared+LowLatency（4 ms burst / 8 ms granted）。
5. **闪窗监测**：审计未见现成周期源（NetWatch wscript→powershell hidden 经 25 ms 窗口轮询 6 s 无可见窗口）。新增 `Downloads\doubao\flashwatch\flashwatch.ps1` + `flashwatch_launch.vbs` + 登录任务 `FlashWatch_Recorder`（wscript //B），50 ms 轮询并记录任何新 cmd/powershell/pwsh/wscript/conhost/node/bun 的 pid/父进程/hwnd/命令行到 `flashwatch.log`。**下次闪窗看这个日志**。

**测试**：core 502 pass / 2 ignored；Android-target check exit 0；APK 编译通过。

**未验/待办**：手机拔线后未再实测；修 pacer 后的手机侧 starvation/conceal 计数未取新样本；1.2.0 未 commit/push（等用户说“1.2 可以了”）。

## 2026-12-19（第十二轮）— fix9：锁屏 adopt / 不增益音小 / 暂停恢复重建 / 自动档防抖 / 手机端日志文件 / 安装器覆盖旧 exe

**已装备（用户不用手动卸载重装）**：`1.2.0-fix9\` 归档（APK SHA256 `26AB6CCD…8487CB` 19,615,468 bytes；Setup SHA256 `6B6BCD54…A191B` 4,742,959 bytes）。手机已 `adb install -r` 启动（自动重连 192.168.0.29 成功）；PC Setup 已 /S 安装（22:32 那版，hash `6B6B…` 与产物一致）。

**六项改动**：
1. 锁屏/回前台掉“仅搜索到”：Rust `active_session_info()` + `get_active_session` 命令，TS `reconnectOnAppOpen()` 先问后端，活会话 `adoptActiveSession()`；`discovery.start()` 不再压活跃状态。真机只能 HOME→回 App 模拟（截图 `_tools\phone_after_home.png` 仍“正在播放 5GHz→20ms/2帧”）；WebView 被系统杀后重建的真锁屏路径只有单测（MIUI 拒 adb input，锁不了屏）。
2. 不增益音小：新增 `makeup_gain.rs` AutoMakeupGain（目标 RMS 0.18、只升不降、上限 +24 dB、峰值守卫 ≤0.98）；真机 avg_rms 0.005–0.009 → 0.024–0.067（+12–17 dB）。
3. 暂停→恢复掉 Oboe fast path：burst 192→960 时 `StreamRebuilder` 重建；真机这次恢复后直接 `burst=192 (4ms) … granted=384`、无 rebuild 日志（重建留兜底）。
4. `is_auto_sentinel` 精确匹配（只认 25/1000/0/0.25/None）→ 自动档 20ms/2帧 的 config 不再被覆盖成 30ms。
5. 自动档 10↔20ms 来回跳：`auto-preset.ts` 加 `AUTO_ULTRA_HOLD_JITTER_MS=4` + `ultraHoldEligible()`，已在 1 帧时 jitter≤4ms 且 loss<0.5% 保持 1 帧；bun test 368 pass。
6. 手机端滚动日志文件（新）：`gemacast-mobile/src-tauri/src/logging.rs` RollingFileWriter，`/storage/emulated/0/Android/data/com.apir.gemacast/files/logs/audiogo.log`，8MiB 轮转 `audiogo.1.log`。**Kotlin `MainActivity.onCreate`（super 前）`getExternalFilesDir(null)/logs mkdirs` 建目录 + Rust 侧惰性打开**（第一次会 `create_dir_all` 失败因为 app 不能自己 mkdir `Android/data/<pkg>`）。已真机验证文件生成可读。读法：`adb shell tail -n 200 /storage/emulated/0/Android/data/com.apir.gemacast/files/logs/audiogo.log` 或 `adb pull`。
7. NSIS Install 段 `taskkill /IM Audio-Go.exe /T /F` → 静默安装覆盖运行中旧 exe 的缺陷已修（hash 验证）。

**真机验证（fix9 23:06 起）**：`audiogo.log` 生成；自动重连 20ms/2帧；`update_jitter_config` 仅 1 次，>90s 无 `Config changed`；一次 starvation（max_gap 16.8 帧≈168ms；PC expired=0/max_queue_depth=3；当时手机锁屏）→ 自适应深度 2→22→…→4 自恢复，档位没切。**未验**：解锁态 WebView 自动档 hold band、真锁屏 adopt、图标外观。

**待用户**：确认图标；确认自动响度补偿默认开（无 UI 开关）；说“1.2 可以了”才 commit/push/release。`_build` 残留已清。

## 2026-12-19（第十一轮）— 叠字已定位并修复（PC 端 timeBeginPeriod(1)）

**叠字根因**：Windows 默认 15.6ms 定时粒度让发送循环的 `sleep_until(deadline)` 每次晚 7-15ms，
发包只有 ~82 帧/秒 < 采集 100 帧/秒，每秒 16-20 帧超 `MAX_SEND_AGE=40ms` 被丢，手机抖动缓冲饥饿 →
pitch conceal 重复上一帧。已在 `gemacast-pc/src/main.rs` 的 `main()` 开头调 `timeBeginPeriod(1)`（持有进程全程）。
修复后实测：PC `expired_frames=0 / max_frame_age_us≈4ms`，手机 `arrivals=100 played=100 skips=0
pitch_conceals=0 loss=0.0%`，自动档 UI 落到 `20ms/2帧`。只改 PC，手机端 fix7 APK 不用重装。
详见 CHANGELOG 第十一轮；临时 `[CaptureLoop]` 诊断已删。
 ## 2026-12-19（第十轮）— v1.2.0 已发布（本地构建 + REST 上传）

**状态：1.2.0 已公开，可下载。** 分支 `release/1.2.0` HEAD `388cbac`；tag `v1.2.0` 指向 `ceba05d`
（tag 之后只多了一个 CI 触发改动，不影响产物，**不要再移动 tag**：`ceba05d` 里的 `release.yml`
仍带 `push.tags` 触发，移动 tag 会再拉起一套 cargo-dist 发布）。

Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.2.0`，id `488785538`，三个资产：

| 资产 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-1.2.0-Setup.exe` | 5.08 MB | `5027D4A2…574E1F` |
| `Audio-Go-1.2.0-portable.exe` | 12.61 MB | `6BD3AC17…25D1AB` |
| `AudioGo-1.2.0-android-arm64.apk` | 21.40 MB | `5A9B15D5…31E058` |

三条必须记住的构建事实：
1. **Android 必须在纯 ASCII 路径编译**（NDK lld 不认中文路径，8.3 短名/junction 都不行）。
2. **前端 bundle 必须手动拷进 `gen/android/.../assets/`**，否则 APK 只有 .so 没有界面（本版踩过）。
3. **APK 用 `gradle assembleArm64Debug -x rustBuildArm64Debug`**：不跳 rust 任务它会用 debug profile
   覆盖我们编好的 release `.so`。

`main` 仍停在 `1961c24`（v1.1.0）：分支保护要求 PR + 2 个必需检查，直推被拒。要不要合并另说，
但别在文档里写"main 已快进"。真机验收仍未做（清单 `ACCEPTANCE_1.2.0.md`）。

## 2026-12-19（第八轮）— 延迟回归根因定案并修复，保活流改 dither，自动档可降到 10 ms

HEAD `af88610`（`release/1.2.0`，已推）。工作树干净。本轮**没有打包、没有往对话里发任何文件**。

### 1. 用户"gemacast 体感更低"的根因，代码级定案

`git show v1.1.0:gemacast-mobile/src/core/presets.ts` 与当前逐档对比：

| 档位 | v1.1.0 | 1.2.0（本轮之前） | 净差 |
| --- | --- | --- | --- |
| 低延迟 (`wired`) | 固定 10 ms（`minDepth 0`, `cap 10`, `staticTargetMs 10`） | 固定 20 ms（`9bea44a` 改的，理由"10 ms 只有 1 帧，任何迟到包就 PLC 吞字"） | **+10 ms** |
| 快速 (`fast`) | 固定 30 ms | 自适应 20–40 ms | 略低 |
| 均衡 (`balanced`) | 固定 60 ms | 自适应 25–70 ms | 略低 |
| 自动 (`auto`) | 窗口 25–1000 自适应 | 窗口 25–1000 + 前端主动改写为目标档 | 基本一致 |

也就是说 **1.2.0 唯一变慢的地方就是最低档从 1 帧变成 2 帧**；采集/发送/编码/pacer 与
v1.1.0 同构（`git diff v1.1.0..HEAD` 在 `capture_instance.rs` / `wasapi_loopback.rs` 只有
`floor_bps` 透传与"静音不联动"两处），`packet_pacer.rs` 在 v1.1.0 就存在且逻辑一致。
`auto` 不是原因：v1.1.0 的 auto 下限 25 ms，比 1.2.0 的 auto（≥20 ms）还高。
`bitratePreset` 两边默认都是 `'128'`（Opus 128k），也不是回归源。

用户记忆里"体感最低"的那代，就是手动选了那一档 10 ms。

**修复（`8f579a8`）**：新增 `ultra`「极低延迟」档 = 固定 10 ms（`minDepth 10`, `cap 10`,
`staticTargetMs 10`），排在 `wired` 之前，描述直说"最贴近线路的延迟，网络稍差就会吞字"。
`wired` 保持 20 ms 作为安全档。选择权交回用户，而不是替用户决定。

### 2. 自动模式也能降到 10 ms（`af88610`）

`AUTO_CANDIDATES` 增加 `ultra` 作为最低档，但加了硬门限 `ultraEligible()`：
显式 `wifi5Ghz` + **实测**抖动 1–2 ms（0 表示"还没样本"，不算合格）+ 丢包 < 0.5%。
需连续 3 次合格（约 45 s）并跨过 ultra 专属 60 s 冷却才降档；任一次不合格立即回 `wired`；
抖动回升走既有升档路径**立即**升到对应档。`requiredDepthMs` 的 20 ms 地板没动，
所以门限是纯附加条件——只会让 auto 更低，不会让任何其他档更高。
新增 3 条测试（门限边界 / 需持续达标 / 一变脏立刻退出）。前端 353 → 356 passed。

### 3. 音频保活：从"纯零"改成 ±1 LSB dither（`8f579a8`）

内置 `adapters/output_volume/session_keepalive.rs` 原来写**纯数字零**，只能维持 Windows
音量混合器里的 render session（让 AudioGo 出现在合成器里），**不等价**于用户那个
`AudioKeepAlive_v4.exe` 的"防端点休眠/防第一声被吞"。现在：

- `f32` 输出 ±1 LSB 伪随机（xorshift32 决定符号），幅度 2⁻²⁴ ≈ −144 dBFS；
- `i16` 输出 ±1 LSB；
- 其余格式（f64/i8/i24/i32/i64）仍写数字零，无符号格式仍写中点；
- 新增 2 条测试锁死"永不为零、不超 1 LSB、正负都有"。

**兼容性已验证**：采集侧 `SILENCE_RMS_THRESHOLD = 0.0001`（−80 dBFS），dither 的 RMS 是
5.96e-8，仍被判为静音 → 照旧发 9 字节 `FORMAT_SILENCE` 标记。所以这个改动**不增加带宽、
不破坏静音快进、不影响 SOURCE_IDLE 挂起链**，只把端点从静默低功耗态里拉出来。

**位置结论：放 PC 端是对的**，因为要防的是 Windows 音频端点休眠 + WASAPI loopback 停出流；
手机端没有对应问题（已有 PARTIAL_WAKE_LOCK + FULL_LOW_LATENCY Wi-Fi 锁）。
老的 `AudioKeepAlive_v4.exe` 启动项已在第六轮删除，不需要再加回来。

### 4. 全仓复核（本轮逐项读过，结论写在这里，避免下次重读）

已核验**没有问题、不需要改**的：

- **线程优先级**：`gemacast-pc/src/background.rs:49` 的 `on_thread_start` 已对每个 tokio worker
  设 `ThreadPriority::Max`（Windows 上即 TIME_CRITICAL）。不需要再加 `SetPriorityClass`。
- **Android 侧**：`GemaCastService.kt` 已持 `WIFI_MODE_FULL_LOW_LATENCY`（API≥34）、
  `FULL_HIGH_PERF`（<34）、`PARTIAL_WAKE_LOCK`、`MulticastLock`；Manifest 有
  `FOREGROUND_SERVICE_MEDIA_PLAYBACK` + `POST_NOTIFICATIONS` + `WAKE_LOCK`。
  Wi-Fi 省电导致的周期性抖动已经被盖住了。
- **采集**：WASAPI loopback `SHARED|LOOPBACK|EVENTCALLBACK` + 10 ms 请求缓冲；
  原生采样率/声道不符才挂 resampler。
- **发送**：`QOSAddSocketToFlow(QOSTrafficTypeVoice)` 打 DSCP EF；`PacketPacer` 有防追赶
  （`deadline = (deadline+period).max(now+period/2)`），不会停机后一次性爆发。
- **接收**：512 KB `SO_RCVBUF` + TOS `0xB8` + 100 ms 读超时；ring buffer 1024 帧（10.24 s）；
  非阻塞循环、无额外 sleep。
- **PCM 重组**：16 槽、100 ms 组装期限、按 generation 丢弃旧流、窗口外序号不驱逐新音频。
- **码率自适应**：CPU EWMA+趋势预测，绿/黄/红三档，降档立即、升档需连续健康 3 s。
- **断线重连**：`linkLost` → `startLinkRecovery`（后端留会话）→ 只接受新发现的地址重连，
  绝不用缓存的旧 IP；未配对设备永不自动连。
- **仓库卫生**：953 个跟踪文件，`size-pack 3.17 MiB`，最大文件 0.83 MB（演示 gif），无大二进制。
- **发布权限**：token scopes = `repo, user, workflow`，`GET /releases` 200，可写 Release。
- **构建脚本**：`_tools` 下 8 个 bat/ps1 的绝对路径已全部指到 `Downloads\doubao\AudioGo\`；
  `build-android.bat` 用的 rustup toolchain `1.97.1` 存在且装了 `aarch64-linux-android`。

**外部同类对照（本轮真读过源码/文档，不是凭印象）**

- `mkckr0/audio-share`（`server-core/src/win32/audio_manager_impl.cpp`）：WASAPI loopback 用
  1 秒 buffer 初始化，但按 `GetDevicePeriod` 的最小周期（约 10 ms）轮询 `GetBuffer`，拿到就
  `broadcast_audio_data` 立即发，**不攒帧**；传裸 PCM；接收端**无 jitter buffer**，收到直接写
  AudioTrack。它的"延迟低"来自"什么都不缓冲"，代价就是卡顿/吞字。用户也已明确它体感并不低。
  可借鉴的只有一点：**静音抑制**（SilenceThreshold 静音时不发），我们的 9 字节 silence
  marker 比它更省且能喂超时检测。
- `duncanthrax/scream`：虚拟声卡 + 未压缩 PCM 单播/多播，默认 `SilenceThreshold` 10 000
  静音停发。它的极致低延迟建立在"让用户把系统输出切到虚拟声卡"上，本地就听不到了；
  我们是 loopback，不打断用户本地播放，这一点上方案更合适。
- `sonosaurus/sonobus`：Opus（16–256 kbps）+ 全未压缩 PCM 可实时切换，接收端 jitter buffer
  有 Auto / Initial Auto / Manual 三档；官方文档自己承认 **auto 有"棘轮效应"**——被临时
  卡顿顶上去之后不容易回落，延迟会永久变高。这正是我们把"降档"设计成"连续 3 次达标 +
  冷却"而不是"一好就降"的反面案例；方向一致，无需改。
- `MengBad/lan-audio`：CPU EWMA + 三档压力降级已移植（`adaptive.rs`，MIT 署名在
  `THIRD_PARTY_NOTICES.md`）。
- 结论：**没有发现我们缺的、能在 1.2.0 里安全落地的新方案**。真正差的是"时间戳排程 + 冗余
  包 + 更细的 NetEQ 级统计"，属于 1.3 的事，不是这一版。

### 5. 迁移遗留坑：tauri 构建缓存带旧绝对路径

`cargo test -p gemacast-mobile` 在路径迁移后必然失败：
`failed to read plugin permissions: ... 'C:\Users\Administrator\Downloads\audiogo-git\target\debug\build\tauri\<hash>\out\permissions\...'`
——旧 clone 的绝对路径被烧进了 `target\debug\build\tauri*` 里。
处理：`Remove-Item -Recurse` 删掉 `target\debug\build\tauri*` 与对应 `.fingerprint\tauri-*`，
重编后恢复正常（94 passed）。**以后再挪仓库目录，这一步必须做。**

### 6. 复核后仍未做 / 明确不做的

- **PCM（未压缩）模式每帧 4 个 UDP 包，丢任意一个 = 整帧丢**：可用 XOR 冗余补，但默认是
  Opus 128k，PCM 是"带宽换极限"的备选，不在主线，暂不做。
- **`SOURCE_IDLE_SUSPEND_AFTER = 5 s`**：为解决 HyperOS "静音约 60 s 后静音 AudioTrack"而设。
  偏激进（片子里 5 s 静音就会挂起一次），但改大是拿已经验证过的修复去赌，暂不动；
  若真机出现"短静音后开头被吞"，第一个要调的就是这个值。
- **发送端时间戳排程（RTP 式）/ RED 冗余 / NetEQ 级 jitter 统计**：仍是后续项，不是 1.2.0 的必需项。

### 7. 用户没提到、但可能会遇到的

1. **独占模式播放器采不到声**：foobar2000 / JRiver 之类用 WASAPI 独占或 ASIO 输出时，声音绕过
   系统混音器，**loopback 采集不到**——手机端会是无声或只有别的应用的声音。这不是 bug，是
   loopback 的固有边界。绕过办法：用进程采集（`supportsProcessCapture`）指到那个播放器，
   或把播放器切回共享输出。真机验收时要单独试一次。
2. **DRM/受保护音频**：极少数带保护的流会输出静音，loopback 同样只拿到静音。
3. **音量合成器里会多出 AudioGo 一项**：保活流让它在合成器里常驻，这是设计使然；
   拉低它不会影响采集音量（采的是混音总线）。
4. **HyperOS 后台策略仍可能压延迟**：Wi-Fi 锁 + PARTIAL_WAKE_LOCK 都拿了，但系统级省电
   仍可能在极深后台时收紧调度；表现为偶发抖动上升而不是断流。
5. **两台设备同时在收**：每台手机一个独立 encoder + 独立 socket 优先级，CPU 压力按台数线性增长；
   压力档会把码率降到 96k/64k（可被"音质下限"挡住）。
6. **电脑切换默认输出设备**：采集与保活都会跟随并重建（`default_output_device_changed`），
   重建瞬间约几百毫秒静音属正常。
7. **Wi-Fi 5 GHz 边缘覆盖**：-66 dBm 以下丢包会明显上升，Auto 会自动升到更深的档；
   若手动锁在 ultra/wired，就会听到吞字——这是刻意的取舍。

### 8. 基线

core **485 passed**（2 ignored，+2 新增 dither 测试）/ mobile **94** / pc **82** /
前端 **356 passed**（+3 新增 auto-ultra 测试）/ `bun run typecheck` 0 error /
clippy core all-targets **0 warning**。

## 2026-12-19（第七轮）— 五分钟长跑仿真测试上线，clippy 全 target 归零

HEAD `db4440b`（`release/1.2.0`）。本轮**没有打包、没有交付任何安装包**（用户明确：发版前不再往对话里发文件，最后只发 GitHub Release）。工作树干净。

1. **新增两个五分钟长跑仿真测试**（`8ba6a75`，`gemacast-core/src/jitter/manager_tests.rs`
   末尾 `mod long_run_steady_state`）。这是仓库里第一个把整条 jitter 管线连续驱动 10 分钟
   （30,000 次回调）的测试，用 `set_test_clock` 让墙钟与新包到达沿同一条时间线推进。
   - 场景 A：2.4GHz / 1% 丢包 / 0–12ms 抖动 / 300s。
   - 场景 B：5GHz / 0.1% 丢包 / 0–4ms 抖动 / 300s（用户实际那条链路）。
   - 每个场景断言三件事：①**深度不漂移**（末段均值 ≤ 中段 + 2 帧）；②**播放头不越界也不落后**
     （`played ≤ sent + lost`，且 `played + comfort + 4 ≥ sent`，因为每丢一包会在时间轴上留一个
     必须跨过的空槽）；③**丢包不被放大**（dropped ≤ lost×3+20 @2.4G、×2+20 @5G；replayed ≤ lost×10+200 / ×4+200）。
   - 实测基线（改任何缓存/时标策略后必须重跑对比）：
     - 2.4GHz：`sent=29707 lost=293 played=29994 dropped=702 replayed=1`，depth 中段 3.3 → 末段 3.1，end 5 帧。
     - 5GHz：`sent=29971 lost=29 played=29998 dropped=34 replayed=1`，depth 中段 1.3 → 末段 1.3，end 1 帧。
   - 两个实现细节是踩过的坑：①累计量必须从 `log_window.tally` 逐回调取差分，**不能读
     `diagnostics::{dropped,replayed}_frames()`**——兄弟测试会 `reset()` 全局静态，读它会周周飘；
     差分在计数器回退时视为"刚 rotate 过"，取当前值即可。②测试载荷必须是**音调**不能是静音，
     静音会被静音快进路径吃掉，把洞处理整段掩盖（用静音跑时 `dropped` 会虚高到 1456，全是静音跳过）。
2. **clippy 全 target 归零**（`db4440b`）：
   - `manager.rs` 掩蔽淡入的 `for i in 0..fade_len { buf[i] *= g }` 改迭代器（`needless_range_loop`）。
   - `chunks_exact_to_as_chunks`（1.100 新 lint，8 处热路径）在 `lib.rs` crate 级 allow 并写明理由：
     音频管线借用的是外层 slice，`as_chunks` 要重排借用且无收益。
   - `Atomic::fetch_update` → `try_update`（`udp_audio_sender.rs`，语义与返回值不变）。
   - workspace `Cargo.toml` 删掉与 `repository` 完全相同的 `homepage`，连带三个成员删 `homepage.workspace`。
3. **全量基线**：core 483 passed（2 ignored）/ mobile 94 / pc 82 / 前端 352（本轮未动前端）；clippy core+pc all-targets 零警告。

## 2026-12-19（第六轮）— 丢包率进自动档与面板，PC/安装包按最新代码重出

HEAD `56e7ef0`（`release/1.2.0`）。

1. **丢包率打通**：`ReceiveDiagnostics::loss_percent()`（序列跨度的唯一计数缺口，会话累计）
   → `PlaybackTelemetry.loss_pct` → Tauri 事件 `audio-telemetry.lossPct` → 前端 `Metrics.lossPct`
   → ①「延迟构成」新增**丢包**一行；②`auto-preset` 的 `requiredDepthMs` 真正吃到了 `lossPct`
   （≥2% 抬到 60ms、≥5% 抬到 120ms），此前该参数有实现但调用方没传，等于没生效。
   `diagnostics` 在每条接收循环内 `new()`，所以跨连接不会继承上一条流的序列跨度。
2. **测试夹具补齐**：`ConnectionMetrics.test.tsx` 两处 `metrics` 字面量补 `lossPct: 0`。
   全绿基线刷新：前端 352 passed / typecheck 0；core 481 passed；mobile 94 passed。
3. **PC release exe 重编**（`cargo build -p gemacast-pc --release`，1m32s，13,225,984 B，
   日志 `_tools\pc-release.log`），并据此重打 NSIS：`AudioGo-Setup.exe` 5,331,384 B，
   `Total size 39.8%`，已复制到 `Downloads\doubao\AudioGo\AudioGo-1.2.0-Setup.exe` 与 `AudioGo-1.2.0-pc\`。
4. CHANGELOG 的延迟/自动档/可观测性三节按实现改写（原来还写着"120 秒复测链路"）。
5. **Android 唤醒链两个真缺陷修掉**（`2c2a689`）
   - `targetSdk 36` 却从未声明/申请 `POST_NOTIFICATIONS`：13+ 上媒体通知被静默丢弃，
     连带锁屏控件与眼镜双击一起消失。已声明 + 首启申请一次（API 33+，不阻塞）。
     已用 `aapt2 dump permissions` 在成品 APK 上确认该权限真的在包里。
   - 暂停态 30 分钟自动释放 `MediaSessionCompat` → 释放后无法恢复 = "双击突然失灵"。
     改为不按时间释放（`IDLE_RETENTION_MS = -1`），只在主动断开 / PC 停止 / `onTaskRemoved` 释放。
6. **产物全部按最新代码重出并实测**：PC release 13,224,960 B（1m07s）、
   NSIS `AudioGo-Setup.exe` 5,330,932 B（`Total size 39.8%`）、
   APK `AudioGo-1.2.0-android-arm64-test.apk` 22,366,844 B（内含 15,055,080 B 的 release `.so`）。
   安装包静默安装到临时目录：exit 0、三个文件齐、卸载 exit 0 且目录清空。
7. **重复的音频保活启动项已移除**：`%APPDATA%\...\Startup\AudioKeepAlive_v4.exe.lnk` 删除成功
   （360 恢复放行后一次成功）。音频闪烁由 PC 端内置 `SessionKeepalive` 负责，不再跑第二个 exe。
8. clippy（core+pc，all-targets）：仅剩 `gemacast-core` 两条 dead-code（`spawn_target_encoder`、
   `CapturePool::subscribe/change_source/change_bitrate`，实际链路走 `*_floored` 变体），
   已修掉 `gemacast-pc` 的 needless-borrow。

## 2026-12-19（第五轮）— 自动选档闭环、不连续计数可视化、NSIS 安装包实编通过

HEAD `628ba6f`（已推远端 `release/1.2.0`）。这轮所有验证都是真跑出来的，没有靠推断。

### 这轮做完的

1. **自动档"按实测选档 + 首页显示理由"闭环**（`8461d0c`）
   - 新增 `core/auto-preset.ts`：`requiredDepthMs = clamp(jitter*2+4, 20, 220)`，
     2.4G/未知链路下限 30ms，丢包 2%/5% 分别抬到 60/120ms；
     `presetForDepth` 按 cap 升序选**能覆盖需求的最低延迟档**。
   - 迟滞：升档（更安全）立即；降档（更低延迟）要连续 3 次达标 + 距上次切换 ≥5min。
   - `connection-controller` 连接成功即刻决策一次，之后每 15s 纯读 metrics 重评（不发探测包）。
   - `NetworkLinkBadge` 现在显示"→ 快速"并把 `reason`（抖动多少、需要多少缓冲）放进 title。
     `autoResolution` 已进 store/types；非 auto 档时自动清空，不与手动档抢配置。
2. **Android 输出缓冲几何打点**（`56ccdce`）
   - `PlaybackOutput::start` 现在打印 burst、请求/实际生效的 buffer 容量、frames_per_callback
     和估算输出延迟。之前 `set_buffer_size_in_frames(burst*2)` 的返回值被丢弃，
     无法知道 MMAP 流是否拒绝了该设置——现在能看出来。
3. **"音量闪烁/吞字叠字"变成可测量**（`628ba6f`）
   - 新增 `jitter/diagnostics.rs`：进程级两个计数——**丢帧**（stale_rejects + skipped_frames +
     flush_discards + shed）与**重复帧**（timescale inserted_frames）。每次 `JitterBufferManager::new`
     清零，所以数字属于当前连接。
   - 从 manager → `PlaybackTelemetry`（新结构体，取代匿名三元组）→ Tauri 事件
     `audio-telemetry{droppedFrames,replayedFrames}` → 前端"延迟构成"里的
     **播放不连续（本次连接）**：`0 次` 或 `丢 0.3s / 重 0.1s`。
   - 意义：验收线"30 分钟 0 吞字 0 叠字"不再靠耳朵，能直接看数。
4. **NSIS 安装包真编出来并实测安装/卸载**
   - NSIS 3.13 从 GitHub（tauri-apps/binary-releases）下到 `C:\Android\nsis`；
     SourceForge 全镜像只返回 HTML 中间页，不可用。
   - `makensis /NOCD /INPUTCHARSET UTF8 wix\nsis\AudioGo.nsi` → `AudioGo-Setup.exe` 5.08MB。
   - 静默安装到临时目录实测：exit 0、文件齐全、防火墙脚本与 23555 端口预留均 exit 0、
     `DisplayName=AudioGo` / `DisplayVersion=1.2.0`；卸载后目录、注册表、桌面快捷方式全部清干净。
   - 注册表落在 `WOW6432Node`（NSIS 32 位视图）。**故意没加 `SetRegView 64`**：
     加它会改变升级时读 `InstallDir` 的视图，反而可能装出双份目录，风险大于收益。
   - 用户此前看到的 "setup files are corrupted" 是旧的、下载不完整的包（CRC 自检失败），
     不是这套脚本产出的包。
5. **构建产物不入库**：`.gitignore` 加 `/AudioGo-Setup.exe`（staging 目录原本已忽略）。

### 这轮明确"不做"的两个决定（有依据，别再反复）

- **keepalive 不改成"按连接启用"**。`read_application_session_state` 用的是
  **进程会话音量 × 端点音量**；会话不存在时回退端点音量。若连接断开就关流，会话被回收，
  重连后 Windows 会把该会话重置成 100%，于是"用户拖过的 App 音量"消失——正是用户抱怨的
  "莫名变大/变小"的同一类问题。收益只是省一点 CPU，风险却是音量跳变，不做。
- **不把 Android 默认改成 Exclusive(MMAP)**。Exclusive 失败时 `packet_consumer` 已被失败的
  callback 吃掉，重试必须重建 ring buffer，而"成功但偶发 xrun"只能靠运行期计数发现；
  当前 Shared + 48k/f32/stereo 在小程序上通常也是 fast track（无需重采样）。
  用户明确"稳定不卡 > 极限延迟"，维持现状并由上面的缓冲日志给实测依据。

### 还差什么（按优先级）

1. 把 `AudioKeepAlive_v4.exe.lnk` 从启动文件夹移走——**沙箱/360 拒绝写 Startup 目录**
   （Move/Rename/Delete 全部 Access denied），快捷方式已备份到
   `Downloads\doubao\AudioGo\_tools\startup-backup\`。需要用户手动删一次，或我用 GUI 操作。
2. 自动档打分尚未纳入真实丢包率（`lossPct` 调用方还没提供，现在只用 jitter）。
3. PC release exe 需重编后再打最终安装包（当前 Setup 里的 exe 是上一版构建；PC 侧本轮无逻辑改动）。
4. Android APK 需按 recipe 重打（含新 telemetry 与 Oboe 日志）。
5. 云真机/模拟器冒烟未做；1.2.0 未发版（等用户说"可以了"）。

### 本轮验证记录

- `cargo test -p gemacast-core --lib` → 481 passed
- `cargo test -p gemacast-mobile --lib` → 94 passed
- `bun test`（gemacast-mobile）→ 352 passed；`bun run typecheck` → 0 error
- `cargo build -p gemacast-mobile --lib --release --target aarch64-linux-android` → EXIT=0

## 2026-12-18（第二轮）— 本地 Android 构建链路打通，APK 已能出包

分支 `release/1.2.0`，HEAD `b06a6d5`（远端已同步）。`main` 仍 v1.1.0。

### 本轮唯一目标：让"Kotlin/Android 从未编译过"这件事消失
结果是**成了**：本机可以完整编出 arm64 APK，`Kotlin`（QS 磁贴 `AudioGoTileService`、`GemaCastService` 媒体会话常驻）与 Rust 库都进了包。产物示例：
`gemacast-mobile/src-tauri/gen/android/app/build/outputs/apk/arm64/debug/app-arm64-debug.apk`
（含 `lib/arm64-v8a/libgemacast_mobile_lib.so`，versionName 1.2.0 / versionCode 1002000）。

### 本机工具链（全部已装、已进用户环境变量）
`JAVA_HOME=C:\Android\jdk-17.0.2`、`ANDROID_HOME=C:\Android\sdk`（platform-36 / build-tools 36.0.0 / ndk 27.0.12077973 / cmdline-tools latest）、`C:\Android\gradle-8.14.3`、`%USERPROFILE%\.rustup\toolchains\1.97.1-x86_64-pc-windows-msvc\bin`（注意 `.cargo\bin` 里只有 rustup.exe，**没有** cargo shim，PATH 必须指到 toolchain 的 bin）、`C:\Android\shims\bun.bat`（gradle 的 Exec 只会找 `bun.bat`，`.bun\bin` 里只有 `bun.exe`）。

### 三个关键坑（都已修在仓库里）
1. **NDK ABI 冲突**：`vendor/audiopus_sys/build.rs` 原先只调 `cmake::build()`，Android 目标下 NDK toolchain 默认回落到 `armeabi-v7a` 生成 `-march=armv7-a`，与 rustc 注入的 `--target=aarch64-linux-android26` 打架 → `unsupported argument 'armv7-a'`。现在显式 `define(ANDROID_ABI / CMAKE_ANDROID_ARCH_ABI / CMAKE_TOOLCHAIN_FILE / ANDROID_PLATFORM=android-26 / CMAKE_ANDROID_NDK)`。
2. **本机无法创建符号链接**（管理员令牌里 `SeCreateSymbolicLinkPrivilege` 是 Disabled，`mklink` 直接 `The handle is invalid`，注册表 Developer Mode 也不生效）。`tauri android build` 会给 `.so` 建符号链接所以必失败。绕过办法：先把 `target/aarch64-linux-android/debug/libgemacast_mobile_lib.so` 复制到 `gen/android/app/src/main/jniLibs/arm64-v8a/`，在 `~/.gradle/init.gradle` 里把 `:app` 的 `rustBuild*` 任务 `enabled = false`，然后直接跑 gradle `assembleArm64Debug`（脚本 `C:\Users\Administrator\Downloads\doubao\AudioGo\_tools\build-gradle.bat`，日志 `gradle-build.log`）。
3. **gradle 解析插件挂死**：`gen/android/settings.gradle` 里 `maven-central.storage-download.googleapis.com` 本机不可达，会把构建卡在 TCP 超时上十几分钟不出任何输出。已删掉并前置阿里云镜像（commit `b06a6d5`）。

### 本轮其它修复
- `lib.rs`：`AppState { audio: audio_service }` 之后再 `.clone()` 导致 E0382（只在 aarch64 目标暴露），改 `audio_service.clone()`。
- 关闭自动更新后留下的 `handle_check_for_updates` 等死代码仍在，未清。

### 仍未完成（按优先级）
1. **#6 音质下限 / 延迟上限双约束**：已确认必须走协议字段。链路是 `ChangeBitrateReq`（`control/types.rs`）→ `ControlCommand::ChangeBitrate`（`control/commands.rs:33`）→ `handle_change_bitrate`（`control/handlers.rs:284`）→ `StreamerControl::change_bitrate` → `AudioStreamCommand::ChangeBitrate`（`stream/streamer/command.rs:33`）→ `capture_pool::change_bitrate`（`capture_pool.rs:110`）→ `CaptureInstance::spawn_target_encoder`（`capture_instance.rs:82`）→ `UdpAudioSender::run`（`udp_audio_sender.rs:153`）→ `AdaptiveEncoderProfile::for_tier`（`adaptive.rs:51`，Yellow 封 96k / Red 封 64k）。做法：给该链路加 `min_bitrate: Option<i32>`，在 `for_tier` 里 `requested.min(cap).max(floor).min(requested)`。手机端同步改 `traits/streamer_control.rs`、`adapters/streamer_control.rs`、`services/audio/{commands,service}.rs`、前端 `BitrateSelect` + `resolveBitrate`。
2. **#9/#12 吞字/叠字**：`gemacast-core/src/jitter/` 是 NetEQ 式重实现（`manager.rs` 118KB、`timescale.rs` 112KB、`stats.rs` 71KB，`JitterStats` 已很完整但只进日志）。可行第一步是把 `JitterStats`（`ema_jitter`、`iat_histogram`、burst/gap、`declined_cooldown` vs splices）暴露到手机端设置页，让用户复现时直接读数值定位"加速丢音 vs 扩张重复"。
3. 真机验证（本地 APK 可 adb install；无真机时先用云真机）、1.2.0 Release（等用户"可以了"）。

---

## 2026-12-18 — v1.2.0 工作分支交接（未发布，等用户拍板）

分支 `release/1.2.0`（本地 `C:\Users\Administrator\Downloads\doubao\AudioGo\audiogo-git`，HEAD `e1cff20`）。`main` 仍是 v1.1.0 状态，未合并、未打 tag、无 Release。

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

## 2026-12-18（第三轮）— 音质下限 + 低延迟档锁 20ms，APK 已含新代码

分支 `release/1.2.0`，HEAD `9bea44a`（远端已同步）。`main` 仍 v1.1.0。

### 本轮完成
- `b0427ca` **#15 音质下限**：`ChangeBitrateReq.minBitrate` → 控制链一路透传到编码策略，
  `AdaptiveEncoderProfile::for_tier_with_floor` 保证降档不跌破下限且不超过用户选的码率上限；
  手机端 `settings.minBitrateKbps`（0=不限）+ 连接后自动补发；设置页新增下拉。
- `9bea44a` **#9/#12 吞字与叠字**：低延迟档由 `12–25ms` 自适应改为**固定 20ms（两帧）**，
  快速档下限 18→20。理由：10–12ms 只够一帧，晚一包就 PLC 丢音（吞字）；窗口浮动时
  WSOLA 反复加速/扩张（叠字）。窗口固定 = 探针失效 = 时间伸缩器空闲。
  仍未做：把 `JitterStats` 暴露到设置页（诊断真机长跑数据），以及真机长跑验收。
- `CHANGELOG.md` 顶部补了 1.2.0 完整草稿（含 16 条需求的落地说明与"已知未完成"）。

### 本机打包 recipe（第三轮实测有效）
`tauri android build` 仍然只会死在给 `.so` 建符号链接那一步（360 安全卫士拦），
但它**已经把 crate 编出来了**，所以：
1. `cmd /c _tools\build-android.bat`（等它打到 symlink 失败，`EXIT=1` 属预期）
2. 删掉 `gen/android/app/src/main/jniLibs/arm64-v8a/libgemacast_mobile_lib.so`
   这条**悬空符号链接**（否则 `Copy-Item` 会报 "Cannot overwrite the item ... with itself"）
3. `Copy-Item target\aarch64-linux-android\debug\libgemacast_mobile_lib.so` 到位
4. `cmd /c _tools\build-gradle.bat` → `gradle assembleArm64Debug` → APK
5. 想要"小体积 + 正式性能"的测试包：`_tools\build-android-release-so.bat` 先编
   release `.so`（`target\aarch64-linux-android\release\`），再重复 2–4 步。
   debug 内核的 `.so` 有 311MB，release 只有十几 MB，务必走这条路给真机装。

### 第四轮（同日晚）— 音量抖读修复，以及下一轮的直接入口

- `dc11261`：PC 音量单次抖读不再直接下发（`volume_watcher::limit_downward_step`），
  单次下调最多一半，真实下调 ~300ms 收敛；静音与上调直通。12 个测试通过。
  → 用户说的"声音莫名降低"这一半已处理；"滞后"那一半靠 100ms 轮询。

- 下一轮要做的 `JitterStats` 暴露，链路已勘察清楚，直接从这里接：
  1. `gemacast-core/src/jitter/manager.rs:1221` —— 已有 `ema_jitter` 写进
     `jitter_metric`（`AtomicU32`）。同样的写法再加两个 atomic：
     `declined_cooldown`（拒绝伸缩的次数）与 `splices`（已做伸缩的次数），
     数据源在 `stats.rs` 的 `JitterStats`（字段齐全，只是没出口）。
  2. `gemacast-core/src/stream/player/packet_receiver.rs:199` —— 现在是
     `tx.try_send((buffer_delay_ms, rms, jitter_ms))` 三元组，扩成带 counters 的
     结构体，别继续加元组位。
  3. 手机端事件：`gemacast-mobile/src/controllers/app-events-controller.ts:26`
     把 payload 映射进 `metrics`；`core/types.ts:59` 的 `jitterMs` 旁边加同名字段。
  4. UI：`components/latency/ConnectionMetrics.tsx` 的"抖动"那行下面加一行
     "伸缩 加速 N / 补偿 M"，用来判断吞字（加速多）还是叠字（补偿多）。

- 未做：NSIS 安装包实编（本机无 makensis，winget 拉 NSIS 超时）；真机验收。

## 明天开工清单（2026-12-19 起，用户说"开始"后执行）

用户 12-18 关机前补的四条要求，**优先级从上到下**，别跑偏：

### 1. 所有设置必须实时生效（不是重连才生效）
已核查，现状：
- 增益 dB：`settings-controller.ts:64` → `setAudioGain`，已实时
- 码率 / 自定义 / 音质下限：`settings-controller.ts:52` → `changeAudioBitrate`，已实时
- 延迟档：已实时（`update_jitter_config` 走 `reload_config_if_changed`，≤1s 生效）
- 输出声道/采样等播放参数：`connection-controller.ts:293` `applyPlaybackSettings`
  —— **这条只在连接成功后调用，改设置不会立即重发**，是唯一缺口，明天补。
- 遗留字段 `settings.matchPcVolume`：UI 已删，字段还在下发，清掉。

### 2. 自动模式"找最优"必须按这个定义做（用户原话：不要"给个低延迟，卡了切中延迟，过一会又切回"）
设计（还没实现，明天写）：
- 打分选档，不做"卡了再切"：每个候选档用近期实测（丢包率、jitter p95、RTT 方差、
  链路类型 Ethernet/5G/2.4G）算『预计卡顿概率』，再叠『延迟成本』，
  选 **满足 卡顿概率 < 阈值 的最低延迟档**。
- 迟滞 + 冷却：往更低延迟晋级要连续 N 次采样达标且距上次切换 ≥ 5 分钟；
  往高延迟降级立即生效（宁可慢一点也不要断音）。
- 复测时机（关键，用户点名"闲时/每日/每周"）：连接建立时一次、每 5 分钟轻量采样、
  音频静默 30s 时一次完整探测、每日首次连接一次完整探测。
- 首页必须显示：自动选中的档位 + 依据（链路类型 + 判据数值），
  即 `NetworkLinkBadge` 里已有的 `autoPreset` 展示位，补上"为什么"。

### 3. 传输方案/延迟再压（用户要求"看看有没有更好的"）
已确认的事实：编码器已是 `Application::LowDelay`（CELT-only），算法延迟已到底；
现在延迟构成 = 20ms 抖动缓冲 + 输出端 AudioTrack 缓冲 + UDP 单跳。候选方向（按性价比）：
1. **输出端缓冲**：Android `AudioTrack` 的 buffer size / performance mode 现在是默认值，
   改成 `PERFORMANCE_MODE_LOW_LATENCY` + 显式小 buffer，可能直接省 20–40ms（最大头）。
2. **帧长 10ms → 5ms**：抖动粒度减半，PLC 最坏只丢 5ms，代价是包率翻倍、头开销上升。
3. 发送端 pacing / 批量发送，减少 Wi-Fi 聚合与 DTIM 等待造成的成簇到达（这是"叠字"的物理源头）。
4. 参考对象：audio-share 用 Opus + 极小缓冲；AudioRelay 主打 30ms 级。目标稳态 < 40ms。

### 4. NSIS 安装包（用户问要不要他帮忙）
本机 winget 拉 NSIS 超时。明天的备选顺序：
1. 直接用 `Steamcommunity_302` 已修好的 hosts 直连 github，下 NSIS 官方 zip（`nsis-3.11.zip`），
   解压到 `C:\Android\nsis`，用其 `makensis.exe` 编 `wix/nsis/AudioGo.nsi`。
2. 不行走 `choco install nsis -y`。
3. 再不行才让用户帮忙（他愿意帮，但先自己试完这两条）。
编出来必须验证：中文界面不乱码、`DisplayName` 是 AudioGo、升级覆盖旧 `Audio-Go` 目录不产生双份。

### 3b. 对标同类后的技术结论（12-18 夜，查证过，明天照这个方向走）

**已查证，别再重复试**：
- libopus 的延迟三档：默认(VoIP/Audio) lookahead 26.5ms；CELT-only 时 2.5ms；
  但 **CELT 路径在编码器里额外带 4ms，只有 `OPUS_APPLICATION_RESTRICTED_LOWDELAY` 才去掉**。
  我们用的 `opus::Application::LowDelay` 就是这个宏 → 编码器侧已经没有空间了。
  依据：Opus 官方 CTL 文档 + arXiv《High-Quality, Low-Delay Music Coding in the Opus Codec》。
- 帧长可选 2.5/5/10/20ms；现在是 10ms（480）。改 5ms 只影响**包化粒度**与 PLC 最坏长度，
  不影响算法延迟 —— 所以它不是首选。

**真正的三个抓手（按收益排序）**：
1. **Android 输出端缓冲**（最大头，可能 20–40ms）：`AudioTrack` 现在没设
   `PERFORMANCE_MODE_LOW_LATENCY`、buffer 用默认值。改成低延迟模式 + 显式小 buffer
   （按 2×最小缓冲估算），并把 `outputBufferMs` 如实显示到延迟读数里。
2. **发送端带捕获时间戳 + 接收端按时间戳排程播放**（RTP 式）：现在缓冲要同时覆盖
   『网络抖动』和『两端时钟漂移』，所以只能稳在 20ms 以上。加了时间戳排程后，
   目标深度只需覆盖真实网络抖动（同网段 5GHz 一般 3–8ms），低延迟档才有资格往 10–12ms 走，
   而且不会像 share 那样一抖就爆。这是"同等稳定下比 share 更低、同等延迟下比 share 更稳"的关键。
3. **帧长 10ms → 5ms 作为可选档**（"极低延迟"档），配 2 帧 = 10ms 缓冲。

**验收线（用户原话：不能跟 share 差不多或更差）**：
- 稳态延迟读数 < 40ms（5GHz，静止），比 share 现值更低；
- 连续播放 30 分钟 0 次吞字、0 次叠字（share 会叠字，这就是差异点）；
- 暂停 10 分钟后眼镜双击必唤醒（share 可以，我们已对齐）；
- 电脑音量调整 ≤150ms 内手机跟随，且不再出现莫名变小（已修）。
达不到这三条不算做完，不许发版。

### 3c. "音频闪烁"排查结论（12-18 夜）

用户说的"音频闪烁"，本质是 **Windows 音频会话/端点被挂起**：进程没有活跃渲染流时，
音量混合器里的会话会消失，端点可能进空闲，串流恢复时表现为断一下、音量跳一下。

已核查现状：
- AudioGo PC 端**已内置** `gemacast-core/src/adapters/output_volume/session_keepalive.rs`
  的 `SessionKeepalive`：CPAL 常驻渲染流只写"格式正确的数字静音"，
  目的是占住一个真实渲染会话（这样进程能在音量混合器里出现、可按进程观测音量），
  且明确"绝不引入可听保活音"（`gemacast-pc/src/main.rs:83`）。
  → 不是 pilot tone 方案，不会污染采集。这点比老的 AudioKeepAlive 更干净。
- 用户启动项里的 `C:\dist\AudioKeepAlive_v4.exe`（14MB，2026-07-19）经查是
  **PyInstaller 打包的 Python 程序**（命中 `_MEIPASS`/`PyInstaller`/`python3`），
  即之前 GPT 写的通用补丁，功能与上面内置机制重叠。

结论与明天要做的：
1. 保活**只能放 PC 端**：要保的是 WASAPI 端点/渲染会话；APP 端播静音保不了 PC 端点。
   APP 端对应的问题是 AudioTrack 通道被回收，那由前台服务 + 常驻媒体会话负责（已做）。
2. 老 `AudioKeepAlive_v4.exe` 对 AudioGo 是冗余的，但它对其他软件仍生效；
   明天先"停用不删"（移出启动文件夹、备份到 `Downloads\doubao\AudioGo\_tools\`），并对比开关它是否影响延迟/音量。
3. 现在的内置实现不够最优：它是**常驻**的，没有连接时也一直开流（每 10ms 一次回调）。
   明天改成"有设备连接时才启用、无连接 N 秒后暂停"，并在延迟诊断页显示 keepalive 是否在跑。
