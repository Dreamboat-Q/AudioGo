# Changelog

> Historical upstream release notes are retained for provenance. They describe past versions and may mention retired connection paths; the current supported scope is Windows + Android over Wi-Fi/LAN only, as documented in [README.md](README.md).

## 4.14 (2027-01-02)

> 根治停麦后偶发无声：移除系统媒体音量静音/恢复，A2DP 恢复 hold 按采集代隔离并统一管理，修复门控死锁与路由重建丢失

### 修复

- **停麦后偶发永久无声**：4.13 蓝牙麦切内置麦 fallback 时，旧 `MicrophoneMediaVolume` 的 A2DP 恢复 hold 会在新一次 capture 启动时被取消安全释放定时器却没有释放标志，导致 hold 永久卡住；后续 A2DP 路由回调再次关闭 Rust 进程级输出门控且没有定时器重开，只能等下一次蓝牙麦开始/结束才恢复。现在 hold 收敛为 `A2dpRecoveryHold` 单例并按 capture generation 隔离，新采集启动、无蓝牙路线结束、service 销毁/重建都会显式释放或复位。
- **不再改系统媒体音量**：删除 `MicrophoneMediaVolume` 及多阶段 `STREAM_MUSIC` 静音/恢复线程；所有麦克风路线统一只用原生输出门控静音 AudioGo 自己的输出样本，避免 HyperOS 按输出设备分桶的音量被留在 0。
- **统一 hold 获取与兜底**：所有恢复入口复用 `acquireA2dpRecoveryHold()`（关门控、记开始时间、安排 20 s 安全释放）；A2DP profile verify 连续失败、legacy verify 连续失败、等待超时都会重建当前路由并释放 hold，不再死等到 20 s 或永久卡住；hold 期间被延迟的路由重建会在释放后自动补发。
- **门控生命周期与看门狗**：门控 CLOSE/OPEN 提交与 `onDestroy` 串行，OPEN 提交失败保留状态等待重试；service 重建时向 Rust 补发一次 `OUTPUT_UNMUTE_AFTER_MIC`；主线程看门狗强制门控关闭只能属于正在进行的采集或 25 s 上限内的当前 hold，超时自动释放并开门。
- **测试**：新增 `A2dpRecoveryHoldTest` 3 个 JVM 单测；全量回归 `run-full-regression.ps1 -StrictClean` PASS（cargo 710/0/3 ignored，bun 364 tests，Gradle JVM 81/0）。
- 内部版本 `4.14.0`，对外版本号 `4.14`；Android `versionCode=4014000` / `versionName=4.14`；协议与 4.13 兼容。Android 4.14 APK 已构建归档，真机覆盖安装复测待 USB 连接后补做。

## 4.13 (2027-01-02)

> 收口 4.12 仍然像补丁的几处逻辑：熄屏媒体会话停止不再自动暂停，让出恢复加二次确认，overlay 门控回到 Android 15+，磁贴/通知本地 IPC 重放统一并缩短等待

### 修复

- **夜间熄屏不自动暂停**：4.12 已让 `MediaSession.Callback.onStop()` 只暂停、不再断开杀进程，但夜里系统清理若发的是 `onStop` 而不是熄屏 `USER_DISMISS`，仍会静默停播。现在仅在亮屏且正在播放时执行暂停；熄屏 `onStop` 直接忽略并补回通知，播放状态与进程保持不变。亮屏主动停止仍只暂停，不断开、不退出。
- **让出后的卡片恢复不再单点误判**：4.12 每 5 秒单次检查其他媒体是否结束，切歌/缓冲/广告瞬间的播放列表空窗可能让 AudioGo 暂停卡片提前闪回。现在需跨 700 ms 确认窗口且重查仍无其他媒体才恢复；检测到其他媒体重新活跃会重置候选。
- **Android 14 不再误要悬浮窗权限**：overlay 权限只从 Android 15（API 35）起用于磁贴后台启动的 `PendingIntent.send()`；Android 14 走 creator-side BAL opt-in，不需要「显示在其他应用上层」。
- **磁贴/通知恢复更快且不空转**：`AudioGoTileService` 与 `MainActivity` 里三份重复的本地 UDP 重放循环合并为 `LocalIpc`，轮询间隔从 350/400/500 ms 缩短到 120 ms，保留原超时；通知点击恢复改用进程级 `playingNow`，修复服务绑定未就绪时 worker 读不到状态、恢复后仍连发 67 次 IPC 满 8 秒的问题。
- **测试**：`AudioGoLifecyclePolicyTest` 更新为 5 个 JVM 单测（83/0）；全量回归 `run-full-regression.ps1 -StrictClean` PASS（cargo 710/0/3 ignored，bun 364 tests）。
- 内部版本 `4.13.0`，对外版本号 `4.13`；Android `versionCode=4013000` / `versionName=4.13`；协议与 4.12 兼容。

## 4.12 (2027-01-02)

> 修复 Android 通知栏播放器卡片、夜间自动退出、点通知白屏与两个 AudioGo 任务；快捷开关在后台连接时不再收起通知栏

### 修复

- **夜间自动退出/断开**：`GemaCastService` 的 `MediaSession.Callback.onStop()` 以前会发送 `DISCONNECT` 并调用 `AudioGoProcessExit` 在 1.5 秒后杀进程，系统夜间清理媒体会话就会把整个 App 关掉。现在 `onStop` 仅在正在播放时转为暂停，暂停/待命时直接忽略，不断开也不杀进程；屏幕熄灭时收到的 `USER_DISMISS`（系统清理通知）忽略并补回通知，只有亮屏时用户主动划掉播放器卡片才保留原有的断开并退出行为。
- **点通知白屏 / 两个 GO**：`MainActivity` 改为 `singleInstancePerTask`，从桌面、通知、快捷开关进入都复用同一任务；启动时清理同包其他残留 `AppTask`，并用活动实例集合代替单个布尔值，旧实例销毁不会误清当前实例。真机验证原先的 `TILE_START` + `LAUNCHER` 两个任务合并为一个，点通知卡片复用现有 `MainActivity`（`onNewIntent`），不再创建第二个 WebView 导致白屏。
- **快捷开关收起通知栏**：HyperOS 一次点击会向多个磁贴实例回调约 3 次，新增 800 ms 顶层点击去重，避免“第一次停止、下一次立刻重新启动”。停止不再杀进程，下一次点击走本地 IPC 热启动；冷启动在已授予「显示在其他应用上层」时调用 `PendingIntent.send()` 后台启动（实测约 55 ms，通知栏保持展开、前台仍是桌面），未授权时直接回退到 `startActivityAndCollapse`。App 内增加一次性引导说明该权限只用于后台启动，选择“暂不”不再提示。
- **通知栏播放器卡片兜底恢复**：保持既有规则（播放中或暂停且没有其他媒体在播时都是 AudioGo 播放器卡片；暂停且其他 App 的 `USAGE_MEDIA` 真在播时临时让出）。在被让出期间每 5 秒补查一次其他媒体状态，避免系统漏发回调时卡片一直回不来；其他媒体停止后自动恢复 MediaStyle 暂停卡片。
- 新增 `AudioGoLifecyclePolicy` 纯策略与 4 个 JVM 单测，覆盖媒体会话停止只暂停、熄屏 dismiss 忽略、磁贴后台启动权限门控与重复任务判定。Android JVM 单测 82/0。
- 内部版本 `4.12.0`，对外版本号 `4.12`；Android `versionCode=4012000` / `versionName=4.12`；协议与 4.11 兼容。

## 4.11 (2027-01-01)

> 修复低音量下背景音听不到：只给低电平段补 +16 dB，整体人声增益保持 4.10 不变

### 修复

- **根因：安静背景比人声低 25–30 dB，统一放大救不了**。现场 20 秒回环录音（电脑静音、系统滑块 26.7%）实测：主播说话段 100 ms RMS 约 −35…−42 dBFS，不说话时的游戏/背景段低到 −64…−71 dBFS（中位 −68 dBFS）。4.10 的 `AutoMakeupGain` 最多把人声拉到约 −15 dBFS，此时背景只剩约 −40…−47 dBFS，眼镜常用音量下几乎听不到；把整体目标电平调高 6 dB 又会让人声明显变响，所以本版恢复 4.10 的整体增益，只在低电平段补差。
- **新增低电平段增益（quiet-background lift）**（`gemacast-core/src/stream/streamer/makeup_gain.rs`）：在原有慢速 `AutoMakeupGain` 和峰值保护之后增加一条短时功率包络——处理后 RMS 低于 −38 dBFS 时最多补 +16 dB，到 −24 dBFS 线性衰减到 0 dB；起音立即、释放约 160 ms。实测约 −43 dBFS 的安静背景提升到约 −27 dBFS，而人声帧的额外增益为 0 dB，整体人声响度与 4.10 一致。
- **峰值保护不破线**：低电平增益仍受同一 `PEAK_CEILING=0.98` 约束，逐帧按剩余峰值余量封顶；安静段里突然出现的瞬态也不会越过满幅，手机端不进入 `soft_limit` 非线性区。新增单测覆盖“安静背景 +16 dB 且人声不变”“说话一开口低电平增益立即退出”“峰值不越界”三项，并更新总增益上限测试。
- **诊断日志**：`capture_instance.rs` 新增 `[Capture] Low-level lift X.X dB`（变化 ≥3 dB 且至少间隔 10 s 才打印），现场可直接确认低电平段是否补到位。
- 内部版本 `4.11.0`，对外版本号 `4.11`；协议与 4.10 兼容。

## 4.10 (2027-01-01)

> 修复自动麦克风在长时间待机/热重连后静默失效：无人唤醒、需重启 App 才恢复

### 修复

- **自动麦 UDP 监听健康看门狗**：PC 在运行时会每 5 秒发送空闲 `in_use=false` 心跳；手机在已武装且正在播放电脑音频时连续 15 秒收不到任何有效心跳，判定 UDP 监听 socket 卡死，自动重新绑定端口并恢复，不再等待手动重启 App。
- **播放/重连路径重新确认监听线程**：`armFromServiceIfNeeded()` 在已武装时也检查并补起已退出的 UDP 监听线程；`AutoMicCoordinator` 增加每 5 秒健康检查，监听线程不存活时立即重建。
- **过期麦克风抑制状态清理**：`AutoMicTransitions.arm` 在没有活跃 PC 需求时清除残留的 `suppressed`；服务重建武装时重置 `pcDemand/autoStarted/suppressed`，避免一次人工停麦后长期忽略后续电脑需求。
- **同一已配置电脑 IP 的身份自愈**：监听器在已配对 `pcId` 过期但包源地址等于已配置电脑 IP 且携带 `PC_...` 身份时接受需求并记录；其他来源仍严格拒绝。
- **诊断日志**：新增 UDP 监听器绑定/重建、握手心跳变化、目标不匹配丢弃（限频）、需求收到/被抑制以及监听线程死亡重建日志，后续若再异常可直接定位。
- 内部版本 `4.10.0`，对外版本号 `4.10`；协议与 4.9 兼容。

## 4.9 (2027-01-01)

> 修复大音量/大动态下爆音与噪声、暂停后系统播放器卡片丢失

### 修复

- **大音量爆音：手机端不再按电脑音量二次放大**。电脑回环采集后 `AutoMakeupGain` 已把节目电平归一化到热电平，手机端 `VolumeMix` 却还会按 `PC滑块 / REFERENCE_PC_LEVEL` 再乘最多 3 倍；PC 滑块在 25%–30% 时相当于再放大 2 倍以上，叠加手机 `soft_limit` 把峰值推入非线性限幅区，表现为“声音一大就爆/发噪”。`MAX_PC_MATCH_MULTIPLIER` 从 3.0 降为 1.0：PC 滑块低于参考值时仍按比例减小，高于参考值不再二次放大，需要更大音量交给手机/眼镜音量键。
- **峰值保护平滑释放**：`AutoMakeupGain` 的逐帧峰值保护从“每 10 ms 帧独立硬压、下一帧立刻弹回”改为瞬态立即压下、约 50 ms 指数释放；大动态音乐里连续触发保护时不再在帧边界来回跳增益，减少抽吸和毛刺感，慢速增益状态保持不变。
- **其他媒体停播后恢复暂停播放器卡片**：`NotificationUpdatePolicy` 新增 `shouldRestorePausedMediaStyle`；因其他 App 播放而让出卡片后，一旦其他媒体停止，清除 `yieldedToOtherMedia` 并重建带 MediaStyle 的暂停通知（不重新发布暂停的 MediaSession），让 AudioGo 暂停时仍保留带播放键的系统播放器卡片。
- 内部版本 `4.9.0`，对外版本号 `4.9`；协议与 4.8 兼容。

## 4.8 (2026-12-31)

> 修复电脑音量开小后安静游戏背景音“一断一断 / 低于某 dB 就不播”的噪声门效应

### 修复

- **根因：发送端三处静音阈值把“小声”当成“没声”**。电脑保持静音但音量滑块在 10% 附近时，经典 WASAPI 回环采集按滑块缩放（−20 dB）；`AutoMakeupGain` 对低于 −66 dBFS 的帧直接提前返回，既不抬增益也不乘当前增益，安静游戏床因此比人声少 21.6 dB 的补偿，随后又跨过编码器 −80 dBFS 的静音标记阈值被替换成纯零；播放端抖动缓冲还以 −46 dBFS 作为静音快进/补零线，安静残响也会被整包丢弃或插入零帧。
- **增益与包络解耦**：`AutoMakeupGain` 的 `SILENCE_RMS` 改为 `ENVELOPE_HOLD_RMS`，只冻结电平包络（防泵动），当前增益仍乘到每一帧；新增 `INIT_FLOOR_RMS`（−120 dBFS）仅排除数字零，安静开场也能建立初始增益。
- **编码器只在数字零时发静音标记**：`AudioFrameEncoder` 改为仅在帧 RMS 恰为 0 时发 `FORMAT_SILENCE`，任何非零样本都走 Opus/未压缩正常编码，不再按 dBFS 阈值丢声音，也不再误触发播放端 5 秒 source-idle 挂起。
- **抖动缓冲静音线降到真静音**：`jitter::consts::SILENCE_RMS` 从 0.005（−46 dBFS）降到 0.00005（−86 dBFS），安静但可听的节目不再走静音快进丢包或补零生长，VAD 相关性旁路也只对真静音生效。
- 新增“低音量安静背景仍被放大并编码为 Opus”的发送端端到端单测、安静节目保留 NCC 相关性门的单测；协议不变，与 4.7 兼容。

## 4.7 (2026-12-30)

> 修复暂停后播放器卡片变成普通小通知、点通知进主界面不自动连；对外版本号统一两位

### 修复

- **暂停保留播放器卡片**：暂停接管增加 1 秒稳定期（忽略自身输出停止/静音回收轨带来的配置抖动），并要求“其他 App 正在播”的 `USAGE_MEDIA` 配置连续存活 700 ms 才让出 MediaStyle；AudioGo 单独暂停/待命时保留系统播放器暂停卡片与播放按钮，不再退化成普通小通知。
- **点通知/卡片自动恢复重连**：通知与 MediaSession 的打开 Intent 改为专用 `OPEN_PLAYER` 动作；`MainActivity` 在冷/热启动时通过 IPC 重放 `TILE_START`（冷启动重试，原生确认 PLAYING 即停），`reconnectFromTile()` 处理 Paused→恢复、Idle/Listening→重连；后端暂停会话被接管时状态显示为 Paused（而非 Connected）；`PlaybackController.start()` 合并并发恢复请求，避免通知点击与可见性恢复重复触发。
- **两位公开版本号**：PC 托盘/崩溃日志的 `display_version()` 始终截取 `major.minor`（`4.7.0` / `4.6.2` → `4.7` / `4.6`），安卓设置页使用同一规则；内部 semver `4.7.0`，Android `versionName=4.7`、`versionCode=4007000`，NSIS 卸载项 `DisplayVersion=4.7`，Release/tag/资产文件名统一 `4.7` / `v4.7`。
- **自动麦结束后不再停在蓝牙通话窄带**：抽出纯策略 `A2dpRoutePolicy`，A2DP 路由等待、提前开闸、profile 校验与旧版重连校验都要求蓝牙 SCO 已真正退出（`isBluetoothScoOn=false`），而不只看 `MODE_NORMAL` 和 A2DP 出现在设备列表；检测到停麦后残留 SCO 时主动 `stopBluetoothSco`/清除通信设备等待其释放，且在 SCO 未退出前不重建输出，避免声音被绑回 HFP 窄带后“人声清楚、背景音一卡一卡像降噪”。新增 5 项 JVM 单测锁定各道闸门。
- 新增前端 `displayVersion` / 并发 start 合并 / 暂停会话接管测试，更新 Rust `display_version` 测试；协议与 4.6.x 兼容。

## 4.6.2 (2026-12-30)

> 修复电脑重启或电脑端 AudioGo 重启后手机自动暂停：只有断开 Wi-Fi 才降为暂停/休眠

### 修复

- 新增 `PlaybackState::Reconnecting` 与 `enter_pc_reconnect` 命令：电脑暂时不可达（重启/退出）但 Wi-Fi 仍在线时，拆掉已失效的音频流但保留播放意图、上次路由与 `auto_resume_pending`，Android 前台服务、唤醒锁、组播锁和 Wi-Fi 锁不释放，MediaSession 保持 PLAYING，通知显示“正在自动重连…”，电脑回来后 Presence 触发自动恢复（锁屏也生效）。
- 仅 `NetworkController` 检测到 `wifiAvailable=false` 时走 `linkLost('wifi')` → `kill_playback()` → 暂停/休眠；播放链路断开、以及 30 秒 Presence 心跳超时（`streamerTimedOut`）在 Playing/Connected 状态均改走 `linkLost('pc')` 热重连，不调用 `kill_playback()`、不弹超时错误。
- 热重连期间用户手动暂停/断开：Rust `stop_audio_playback` 允许无活动会话时清除 `auto_resume_pending` 并同步 PAUSED，不会因 “No active session” 失败或在电脑回来时复活。
- 新增 Rust 热重连与显式暂停测试、Kotlin `SYNC_RECONNECTING` 归约测试、TS link-loss/streamer-timeout/网络控制器回归测试；协议与 4.5/4.6/4.6.1 兼容。

## 4.6.1 (2026-12-30)

> 紧急修复 4.6 自动麦克风监听启动即退出，导致电脑端需要麦克风时手机不采集、提示音也不响（音频播放正常）

### 修复

- `AutoMicDemandListener.ensureRunning()` 中 `DatagramSocket(null).apply { bind(... port) }` 的 `port` 被接收者 `DatagramSocket.getPort()` 遮蔽，未绑定前返回 `-1`，`InetSocketAddress` 抛 `IllegalArgumentException: port out of range:-1`，监听线程启动即退出。改为在 `apply` 外捕获 `val listenPort = port`，并用它绑定和打日志。
- 补回归测试 `listenerActuallyBindsAndDeliversDemandBeacon`：真实创建 UDP socket、绑定临时端口、发送 `micDemand` 信标并断言收到；Gradle JVM 单测 64 项全过（另为 JVM 单测补 `org.json` 测试依赖与 `unitTests.isReturnDefaultValues = true`，让 `org.json`/`Log` 在本地单测可运行）。
- 4.6 其余重构（提示音、媒体静音、自动麦状态机）行为不变；仅 Android 端修复，PC 端保持 4.5/4.6 的音频线程与异步日志修复。

## 4.6 (2026-12-30)

> 安卓端基础重构版：不改协议、不改交互，把反复出问题的共享状态从两个巨类里拆出来，收口到职责单一、可单测的协作类；自动麦状态改成单一所有权 + 不可变快照。PC 端沿用 4.5 的音频线程与异步日志修复，保持不倒退。

### 重构

- **提示音独立（`MicrophoneCuePlayer`）**：提示音 PCM 合成、AudioTrack 生命周期与“每会话只响一次”门控从 `MicrophoneCapture` 拆出，注入采集就绪/已被取代/内置扬声器/蓝牙提示已播四个事实。
- **媒体静音单一所有者（`MicrophoneMediaVolume`）**：进程级媒体音量静音/恢复、代次保护、A2DP 恢复 hold、SCO 强制静音收口到一个类；删除无人调用的 `ensureMediaAudibleForCue()`。
- **自动麦克风状态机（`AutoMicCoordinator` + `AutoMicState`）**：自动麦的 `enabled/armed/pcDemand/autoStarted/suppressed`、UDP 监听、450 ms demand 超时、启动重试、手动停止抑制和服务销毁全部由协调器单点管理；对外只发布不可变 `AutoMicState` 快照，`MainActivity` 只读快照。
- **发现监听独立（`AutoMicDemandListener`）**：UDP socket/线程/过滤/关闭所有权收口，避免旧线程误关新 socket。
- **体量与测试**：`GemaCastService.kt` 3,538 → 3,310 行，`MicrophoneCapture.kt` 2,281 → 1,637 行；新增 10 项 JVM 单测（Gradle JVM 合计 63 项）。内部 `4.6.0`，对外两位 `4.6`；协议与 4.5 兼容。

## 4.5 (2026-12-30)

> 修复电脑端在重负载下偶发“声音一卡一卡”：收紧 PC 音频采集与发包线程的调度优先级，并把同步文件日志改成有界队列异步落盘，避免日志读写或桌面繁忙时拖住实时音频路径。协议无变化，兼容 4.4/4.3/4.2/4.1。

### 修复

- **PC 采集线程提升优先级（电脑）**：WASAPI loopback 采集线程启动时注册 MMCSS `Audio` 并设为高优先级，失败则退回 `TIME_CRITICAL`；避免解码、重采样、COM 音量查询或系统繁忙时采集回调被延迟，导致 WASAPI 一次性吐出积压缓冲、旧帧因超过 40 ms 被丢弃。
- **日志异步落盘（电脑）**：`audiogo.log` 由每行同步加锁写文件改为 1024 条有界队列 + 专用写线程；磁盘或杀毒软件卡顿时丢日志行，不再阻塞 Tokio 的收发任务和音频任务。
- **进程优先级（电脑）**：后台引擎启动时把 AudioGo 进程设为 `ABOVE_NORMAL_PRIORITY_CLASS` 并保持到退出，避免桌面编译、抓日志或游戏负载把音频进程挤到正常优先级以下。
- **版本与兼容性**：内部 `4.5.0`，对外两位 `4.5`；仅 PC 端改动，信令/音频协议无变化，可与 4.4/4.3/4.2/4.1 混连。

### 验证

- 见 [PROJECT_MEMORY/RELEASE_NOTES_4.5.md](PROJECT_MEMORY/RELEASE_NOTES_4.5.md)（全量回归、重负载对比、真机与三资产 SHA256）。

## 4.4 (2026-12-29)

> 修复 4.3 真机实测遗留的通知栏与系统媒体播放器交互问题：展开通知栏点按钮不再缩放；被音乐 App 占卡时划掉卡片只结束音乐 App、不影响 AudioGo；AudioGo 暂停遇到其他音乐播放时主动让出媒体卡片，音乐暂停后不再回落成 AudioGo 的暂停卡，并把媒体键/眼镜双击重新路由回 AudioGo。协议无变化，可与 4.3/4.2/4.1 兼容混连。

### 修复

- **通知按钮不再缩放通知栏（手机）**：前台服务同类型更新统一走 `NotificationManager.notify` 原地刷新；真机展开通知栏分别点暂停与播放，面板保持完全展开，播放/暂停图标即时切换。
- **媒体卡片归谁就划掉谁（手机）**：暂停/待命时 AudioGo 若检测到其他 App 正在播放 `USAGE_MEDIA`，主动把通知降为普通前台通知（去掉 `MediaStyle`，保留标题、按钮、MediaSession、连接和眼镜双击），系统媒体卡只显示音乐 App；划掉音乐 App 卡片只暂停该 App，AudioGo 进程、服务、通知与连接都保留。AudioGo 自己占卡且暂停时划掉卡片仍走 `USER_DISMISS` 完整断开并退出。
- **音乐暂停后不再被 AudioGo 接管（手机）**：音乐 App 暂停/停止且没有其他媒体播放后，AudioGo 执行短静音轨道 reclaim，把系统 `Media button session` 切回 AudioGo（真机约 0.6 秒），眼镜双击/媒体键恢复的是 AudioGo；修复 4.3 reclaim 在暂停态被 `isRunning` 条件跳过、以及 `isMusicActive` 残留导致误判的问题，改用 `activePlaybackConfigurations` 判断真实媒体播放。暂停的音乐 App 若自己撤销通知（如 BiliPai），系统卡片直接消失，不再回落到 AudioGo。
- **版本**：内部 `4.4.0`，对外两位 `4.4`；协议无变化。

### 验证

- 见 [PROJECT_MEMORY/RELEASE_NOTES_4.4.md](PROJECT_MEMORY/RELEASE_NOTES_4.4.md)（全量回归、真机与三资产 SHA256）。
## 4.3 (2026-12-29)

> 修复 4.2 实测的三个通知栏/媒体播放器交互问题：点通知按钮导致通知栏收起、暂停时划掉播放器卡片 AudioGo 没关闭、暂停的音乐播放器卡片被 AudioGo 抢走。

### 修复

- **通知按钮不再收起通知栏（手机）**：前台服务已以相同 FGS 类型运行时，播放/暂停等更新改用 `NotificationManager.notify` 原地刷新，不再反复 `startForeground()` 重建 MediaStyle 通知；通知加 `setOnlyAlertOnce(true)`，并移除暂停/待命状态每 15 秒轮询重发通知及亮屏重发播放状态。通知按钮 PendingIntent 改为 `FLAG_IMMUTABLE`。
- **划掉播放器卡片即关闭 AudioGo（手机）**：媒体通知改为 `setOngoing(false)` 并增加 `setDeleteIntent`（`USER_DISMISS`），同时 `MediaSession` 的 `onStop` 也走同一收尾路径；收到划掉/停止后发送 `DISCONNECT`、停止串流并延迟 1.5 秒退出进程，防止残留 WebView 走空闲自动重连。该通知只属于 AudioGo；当系统播放器卡片属于其他音乐 App 时，划掉它不会触发 AudioGo。
- **暂停音乐不再被抢走播放器卡片（手机）**：删除暂停/待命的 15 秒媒体面板看门狗与亮屏/解锁自动重发；`reclaimMediaPanel` 仅在 AudioGo 真正播放时执行，暂停或电脑静音待命时不再向 `MediaSessionStack` 发布新状态。AudioGo 主动开播仍正常接管，暂停后把面板留给之后播放/暂停的音乐 App（对照 audio-share 行为）。
- **版本**：内部 `4.3.0`，对外两位 `4.3`；协议无变化，可与 4.2/4.1 兼容混连。

### 验证

- 见 [PROJECT_MEMORY/RELEASE_NOTES_4.3.md](PROJECT_MEMORY/RELEASE_NOTES_4.3.md)（全量回归、真机与三资产 SHA256）。

## 4.2 (2026-12-28)

> 修复 4.1 实测“语音说完后没声了”：根治自动麦克风停止后的幻影重启、蓝牙清理被打断与会话被误踢，手机与电脑升级后兼容旧版。

### 修复

- **自动麦克风幻影重启（双端）**：PC `micDemand` 信标新增 `epoch`（启动标识）与 `seq`（单调序号），已知手机时只发单播、不再同时广播兜底；手机新增 `AutoMicBeaconFilter`，丢弃同 epoch 内重复、乱序或迟到的旧 `in_use=true` 包（旧版 PC 不带序号时兼容放行）。不再出现 PC 已停止、手机却反复进入蓝牙 SCO 采集并在 1 ms 内被 `Mic busy` 打断的情况。
- **蓝牙清理期间延迟新采集（手机）**：`GemaCastService` 记录上次释放麦克风的时间；上一轮蓝牙清理尚未退出通信模式前，新需求最多顺延 900 ms、每 120 ms 重试，不再一上来就取消 A2DP profile 重连/路由 bounce 并提前打开输出硬闸。真实连续开麦只在清理完成后多等几十到几百毫秒。
- **媒体音量恢复抗语音退出重置（手机）**：新增 `MediaVolumeRestorePolicy`，在恢复开始后 4 秒窗口内识别 HyperOS `Voice activity change (inactive)` 把 `STREAM_MUSIC` 重置到 30（或 20% 档）的行为并再次恢复用户原音量，不再误判为用户手动改音量而退出。
- **设备看门狗超时放宽（PC）**：`device_watchdog` 的离线判定从 15 秒放宽到 30 秒，避免自动开麦切换蓝牙 SCO 时 2.4 GHz Wi-Fi 与心跳短暂中断把手机误踢下线、吊销会话令牌，导致重连连续 401 和约 20 秒无声。
- **版本与兼容性**：内部 `4.2.0`，对外两位 `4.2`；信标新增字段对旧手机透明，旧 PC 无序号仍可被新手机接受；信标/控制协议向后兼容。

### 验证

- 见 [PROJECT_MEMORY/RELEASE_NOTES_4.2.md](PROJECT_MEMORY/RELEASE_NOTES_4.2.md)（全量回归、真机与三资产 SHA256）。

## 4.1 (2026-12-28)

> 开麦鉴权时序优化与公开版本显示收口；与 4.0 麦克风协议兼容，可互连。

### 优化与修复

- **手机麦克风启动路径**：`MicrophoneCapture` 在 `AudioRecord.startRecording()` 之前先完成 TCP 连接与会话令牌握手（400 ms 预检，失败不阻塞开麦，`captureFrames` 仍按完整 3 s 超时重试），鉴权握手不再占用开麦首帧的启动时序；预检失败时走原有 3 s 重连路径。
- **崩溃日志版本号**：PC crash log 使用两位公开版本（如 `4.1`），不再写内部 `4.1.0`；托盘关于项注释与显示保持一致。
- **兼容性**：麦克风握手协议未变，4.0 与 4.1 可互连。

### 验证

- 见 [PROJECT_MEMORY/RELEASE_NOTES_4.1.md](PROJECT_MEMORY/RELEASE_NOTES_4.1.md)（全量回归、真机与三资产 SHA256）。

## 4.0 (2026-12-28)

> 大版本：手机→电脑麦克风通道加入会话令牌鉴权，清理双端历史死代码，修复安装器与自动发版流程，对外版本号统一为两位 `4.0`。

### 安全与协议

- **手机麦克风通道鉴权**：PC `reverse_mic_server`（TCP `17878`）不再接受任意局域网连接。手机先用控制通道下发的当前会话令牌发送 `AGOMIC1\n<64位hex令牌>\n`，PC 校验通过并回 `AGOOK1\n` 后才接收 PCM 或打开虚拟麦克风；无令牌、畸形帧、过期令牌直接关闭，不会顶掉已在线手机。PC 重启/重连后令牌轮转，手机控制链路成功后自动保存新令牌，麦克风 800 ms 重试会自动接回。
- **双端同版要求**：这是协议升级，手机和电脑都需升级到 4.0 才能使用手机麦克风；旧版手机连 4.0 电脑会被拒绝。

### 清理与优化

- **PC 旧 updater 死代码**：删除 `gemacast-pc/src/updater.rs`、`gemacast-core/src/updater/{checker,downloader,manifest,retry}.rs`、托盘更新菜单/事件、`CheckForUpdates` 命令及相关依赖；保留启动时清理 `%TEMP%\gemacast-update` 旧文件的 `cleanup_stale_update_files()`。托盘标题版本去掉内部 patch，显示 `4.0`。
- **Android 不可达温启动分支**：删除 `BootReceiver` 的 `hasInstance && portFile.exists()` 旧 UDP 温启动分支及无用 import，只保留冷启动恢复。
- **安装器快捷方式**：NSIS 明确 `SetShellVarContext current`，把 `AudioGo.lnk` 建到当前用户开始菜单并写日志确认路径，目标/图标/工作目录显式指定，避免覆盖安装后开始屏幕固定图标丢失。
- **Android 模拟器验收脚本**：`SYNC_STOPPED` 后按 1.4.0+ 的常驻媒体会话语义检查进入 dormant 且释放多播锁，不再错误要求前台服务退出。
- **发版流程**：禁用会在 main 上自动创建三位 SemVer tag 的 release-please / 自动 tag 工作流，公众版本固定两位（如 `v4.0`），由本地发布脚本生成 tag 与 GitHub Release。

### 验证

- 见 [PROJECT_MEMORY/RELEASE_NOTES_4.0.md](PROJECT_MEMORY/RELEASE_NOTES_4.0.md)（构建后回填全量回归、真机与三资产 SHA256）。

## 3.11 (2026-12-28)

> 双端统一到 3.10 后的查漏补缺：修复 Windows 重复音频会话保活、Android 自动麦克风监听竞态与空主机名清空配置、服务销毁后异步回调可能崩溃的问题，并移除无入口的旧 APK 自更新代码与安装权限。

### 修复

- **Windows 混音器重复 AudioGo 会话**：`gemacast-pc/src/background.rs` 不再重复启动第二条 `SessionKeepalive`，统一由 `main.rs` 的进程级保活持有。
- **自动麦 UDP 监听重绑竞态**：`GemaCastService.ensureAutoMicrophoneListener()` 的线程只关闭自己的 socket，不再在旧线程 `finally` 中误关新线程刚绑定的 socket；已配对 `pcId` 后，缺少/空白 `device_id` 的 `micDemand` 信标也不能绕过校验。
- **空主机名清空自动待命配置**：`MicrophoneAutoStore.saveFromJson()` 在 payload 的 `host` 为空时保留已保存的 host/port/pcId，只根据 `enabled` 开关待命；`configureAutoMicrophone()` 在无可用端点且请求启用时返回 `NO_HOST`。
- **服务销毁后的异步回调**：`GemaCastService.onDestroy()` 先标记 `serviceDestroyed`、取消待执行回调，异步麦克风/A2DP 回调与输出硬闸提交均做删除保护和 `RejectedExecutionException` 兜底，避免销毁后崩溃或重新关闸。

### 清理

- 删除 Android 端无界面入口的旧 APK 自更新代码（`UpdateBanner`、update controller/store、Rust `services/updater` 及 4 个命令、`MainActivity.installApk`），并移除 `REQUEST_INSTALL_PACKAGES` 权限。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.11.md](PROJECT_MEMORY/RELEASE_NOTES_3.11.md)。

## 3.10 (2026-12-28)

> 修复自动麦克风采集蓝牙眼镜时，Android 把正在播放的 AudioGo 声音改路由到通话窄带 SCO，导致整段麦克风使用期间声音断断续续、像被过度降噪掩盖的问题。

### 修复

- **开麦期间播放被改走通话通道**：2026-12-28 夜间和中午现场日志显示，PC 打开 AudioGo 虚拟麦克风触发手机自动麦后，AudioGo 立刻设 `MODE_IN_COMMUNICATION` 并握手 SCO；系统把已有的播放 AudioTrack 从 A2DP 改路由到 `EARPIECE`，再到 `BLUETOOTH_SCO_HEADSET`，而不是暂停它。3.9 只在停麦清理阶段才关闭原生输出硬闸，采集期间没有静音，于是用户听到 SCO 通话路径的窄带、强降噪、断续声音；停麦清理重建 A2DP 又额外静音约 2–3.5 秒。
- **蓝牙握手前先关输出硬闸**：`MicrophoneCapture.kt` 在 `activateBluetoothRoute()` / `setMode(MODE_IN_COMMUNICATION)` 之前新增 `onBluetoothCaptureStarting` 回调；`GemaCastService.kt` 新增 `silenceOutputForBluetoothMic()`，在采集线程上等待 `OUTPUT_SILENCE_FOR_MIC` 真正发出（最多 80 ms）后才继续进入通信模式，保证硬闸先于任何 A2DP→EARPIECE→SCO 改路由关闭。
- **失败/中止路径补齐开闸**：`MicrophoneCapture.kt` 记录 `bluetoothGateRequested`；蓝牙握手失败、握手期间停止或回退内置麦且未真正激活蓝牙路由时，由 `onBluetoothCaptureAborted` 通知服务调用 `restoreMediaAfterA2dpRebuild()` 开闸，避免硬闸永久关闭；真实蓝牙采集结束仍走原有 A2DP 重连与 verify 后开闸。
- **排除网络与“降噪”**：夜间和中午 `AudioReceive` 均约 200 datagrams/s、`observed_sequence_loss_percent=0.0`、missing/reordered/queue drops 全 0，最大交付间隔 11–14 ms；PC `AudioSend` 零发送错误。`makeup_gain.rs` 只是 boost-only 增益，没有噪声门；Windows 通信自动闪避也已关闭（`UserDuckingPreference=3`）。
- **真机时序（3.10，Xiaomi 13 Ultra）**：`13:30:21.888` 自动麦启动 → `21.890` 原生输出硬闸 `OUTPUT_SILENCE_FOR_MIC` 发出 → `21.894` `setMode(mode=3)` → `22.454` AudioTrack 改到 `EARPIECE` → `22.835` 改到 `SCO_HEADSET`；`24.887` 停麦清理 → `27.072` `Restart session` → `27.230` 开闸 → `27.607` 新流收到首包 → `28.524` A2DP verify ok。采集 3 秒期间 `AudioReceive` 200–202 datagrams/s、0 丢包、0 队列丢弃。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.10.md](PROJECT_MEMORY/RELEASE_NOTES_3.10.md)。

## 3.9 (2026-12-27)

> 修复停麦清理/输出路由重启时新音频轨抢在旧轨异步 `stopOutput` 之前启动，导致 A2DP 输出补丁不重建、PCM 正常但蓝牙眼镜无声的问题；把 App 拉到前台会触发旧轨彻底关闭并重建补丁，所以听起来像“拉前台就有声”。

### 修复

- **旧输出未释放就开新轨**：`TokioSessionManager::start_session()` 替换旧会话时，旧 AAudio/AudioTrack 关闭后 AudioFlinger 向 AudioPolicy 上报 `stopOutput` 是异步的（Xiaomi 13 Ultra 实测晚 316–328 ms）。3.8 及之前立即打开新轨，输出从未进入 inactive，AudioPolicy 不执行 `setOutputDevices` / `createAudioPatch`，A2DP 补丁停留在旧连接，新轨持续写非零 PCM 但眼镜端没有声音。
- **等待旧输出释放**：新增 `REPLACED_OUTPUT_RELEASE_GRACE = 450 ms`，只有确实存在旧会话被替换时才在 `stop_session()` 后等待旧轨释放完成，再打开新轨；首次连接和旧会话已断开的自动恢复不等待。
- **真机时序**：3.8 合成 `OUTPUT_ROUTE_CHANGED` 复现“新轨先 open、旧轨 96 ms 后才 stopOutput”；3.9 实测 `stopOutput portId 3102`（13.589）→ 新轨创建（13.725）→ `startOutput portId 3103`（13.738）→ `setOutputDevices ... changing device to A2DP`（13.739）→ `createAudioPatch returned 0 patchHandle 10788`（13.774），补丁正常重建。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.9.md](PROJECT_MEMORY/RELEASE_NOTES_3.9.md)。

## 3.8 (2026-12-25)

> 修复 3.7.6 安装后点开只显示 `Failed to request http://localhost:1420/` 白屏（WebView 走了 devUrl），以及点开图标后界面闪一下就被 `BootReceiver` 恢复逻辑切回桌面/上一个 App 的启动问题，恢复真正的离线内置界面；此后对外版本号只保留两位 `x.y`。

### 修复

- **3.7.6 白屏根因**：3.7.6 的自定义构建脚本漏了 `--features custom-protocol`，且 Gradle 没有 `-x rustBuildArm64Release`，`rustBuildArm64Release` 用默认特性重编了主 `.so`；Tauri 判定为 dev 模式，WebView 去加载不存在的开发服务器 `http://localhost:1420/`，所以 App 点开只有白屏错误，没有图标、音频和麦克风。3.8 改回使用仓库已知可用的 `_tools\build-android.ps1`：`cargo build ... --features custom-protocol`、Gradle 跳过 Rust 任务、`RUSTFLAGS` 16 KB 对齐、复制并校验 `libc++_shared.so`。
- **版本号规则**：对外版本号只用两位 `x.y`：3.8；Android `versionName=3.8` / `versionCode=3008000`，GitHub tag `v3.8`、Release 标题和资产文件名均用 `3.8`。内部 `Cargo.toml` / `tauri.conf.json` 为满足 semver 工具链保留 `3.8.0`。
- **保留 3.7.6 修复**：`libc++_shared.so` 打包校验与磁贴冷启动 `pending.send()` 不收起通知栏的改动继续保留。
- **点开立刻退回桌面**：`BootReceiver` 原来同时监听 `BOOT_COMPLETED` 与 `MY_PACKAGE_REPLACED`，收到广播后立刻以 `EXTRA_BOOT_RESTORE` 启动后台 `MainActivity`，其 `onResume` 调用 `moveTaskToBack(true)`。覆盖安装后的 `MY_PACKAGE_REPLACED`、或重启后处于 stopped 状态的包第一次被点开时才补发的 `BOOT_COMPLETED`，会正好把用户刚打开的界面切回后台。3.8 起移除 `MY_PACKAGE_REPLACED`，`BOOT_COMPLETED` 先等 1.5 秒再检查 `MainActivity.hasInstance/isUiVisible`，用户已打开就跳过恢复；图标/桌面启动还会取消尚未执行的 `moveTaskToBack`。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.8.md](PROJECT_MEMORY/RELEASE_NOTES_3.8.md)。

## 3.7.6 (2026-12-25)

> ⚠️ 此版本 Android 包存在白屏缺陷（WebView 加载 `http://localhost:1420/`），请勿安装，直接使用 3.8。以下为当时修复记录。

> 修复 3.7.5 Android 包漏打 `libc++_shared.so` 导致安装后启动即崩（无界面/无音频/无麦克风），并调整通知栏磁贴冷启动不再先收起面板。

### 修复

- **Android 启动崩溃（3.7.5 回归）**：3.7.5 的自定义构建脚本只复制了 `libgemacast_mobile_lib.so`，漏掉 NDK 的 `libc++_shared.so`，`MainActivity.onCreate` 在 `Rust.<clinit>` 即抛 `UnsatisfiedLinkError: dlopen failed: library "libc++_shared.so" not found`，所以 App 根本起不来，音频和麦克风自然全无。3.7.6 `build-376-android.ps1` 补回 `libc++_shared.so`，并在构建第 5 步强制校验 APK 同时包含 UI、主 `.so` 和 `libc++_shared.so`；全量回归清单新增 APK native 库解包校验与真机启动检查。
- **通知栏磁贴冷启动**：对照 audio-share 的 `QsTileService`（正常路径直接启动 `MediaSessionService`，不调用 `startActivityAndCollapse`，所以通知栏保持展开、媒体播放器卡片直接出现），3.7.6 冷启动改为用 `PendingIntent.send()` 发送 launch-behind 的 `MainActivity` 启动意图，不再主动收起通知栏；若 1.2 秒内 Activity 仍未创建（ROM 拦截后台启动），自动回退 `startActivityAndCollapse`，磁贴不会失效。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.7.6.md](PROJECT_MEMORY/RELEASE_NOTES_3.7.6.md)。

## 3.7.5 (2026-12-25)

> 修复手机响一声通知铃声后音频直接断连、必须打开 App 手动重连的问题。

### 修复

- **通知铃声/短系统声音不再断开会话**：MIUI 主题/铃声管理器预览或通知铃声会以 `USAGE_NOTIFICATION_RINGTONE` + `AUDIOFOCUS_GAIN` 申请焦点，Android 向 AudioGo 下发永久 `AUDIOFOCUS_LOSS`。旧逻辑误判为“另一音乐播放器抢焦点”，直接 `DISCONNECT` 并 `stopStreaming()`。现在改为只发 `STOP_STREAM` 暂停输出，保留会话、MediaSession、通知与短时播放锁，**不再断开连接**。
- **自动等待并恢复**：`AudioFocusGuard` 增加 `PERMANENT` 暂停状态与瞬断升级；服务每 250 ms 轮询，通过 `activePlaybackConfigurations`（检测到通知铃声 `usages=[6]`）/`isMusicActive`/通话模式等待其他声音真正结束，至少 400 ms 稳定后重新申请焦点并自动发 `RESUME`。真机 2 秒铃声实测失焦到重新恢复约 2.02 秒。
- **持续抢占不互抢**：真正的音乐/视频 App 持续占用焦点超过 12 秒时，恢复定时器放弃等待、释放焦点与播放锁并保持暂停，不会反复抢回焦点；手动暂停/停止/确认真实播放都会清除恢复状态，迟到的 `GAIN` 不会误唤醒。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.7.5.md](PROJECT_MEMORY/RELEASE_NOTES_3.7.5.md)。

## 3.7.4 (2026-12-25)

> 3.7.3 发布后的全量自检修复：音频焦点与媒体键状态机残留缺陷、媒体命令乱序、恢复失败时的虚假“正在播放”状态。

### 修复

- **音频焦点**：播放中真正暂停时释放 `AudioFocusRequest`，不再在暂停/待机状态占着焦点；其他 App 开始播放时不会触发 `AUDIOFOCUS_LOSS` 把 AudioGo 的待机面板整条断开。`AUDIOFOCUS_LOSS_TRANSIENT` 会先在本地暂停并记住“这是被打断造成的暂停”，只有匹配的 `AUDIOFOCUS_GAIN` 才会自动恢复；手动暂停后收到迟到的 GAIN 不会被误唤醒。源空闲/休眠/停止也同步释放焦点。
- **命令顺序**：Android 服务所有媒体命令改由单线程 FIFO 执行器发送，Rust 后端命令改由单消费 worker 顺序执行，快速连按暂停/恢复不会后发先至。
- **恢复失败回滚**：`RESUME` 带 epoch 发送，Rust 在后端恢复失败（断网、没有可恢复路由等）时通过同一 UDP 通道回 `RESUME_RESULT #epoch FAIL`，Android 服务回滚为暂停并刷新通知/面板；有 WebView 时前端 `start_audio_playback` 失败会调用新增的 `sync_native_playback_paused` 命令回写 `SYNC_PAUSED`。
- **服务生命周期**：没有会话时收到迟到的 `SYNC_PAUSED`/`SYNC_SOURCE_IDLE` 直接 `stopSelf()`，不再留下空转的前台服务；`onDestroy` 关闭 `outputGateExecutor`。
- **回归流程**：新增 `PROJECT_MEMORY/FULL_REGRESSION_CHECKLIST.md` 与本地一键全量门禁脚本 `_tools/run-full-regression.ps1`（前端、Rust fmt/clippy/test、Android 交叉 check、Gradle JVM 单测），以后每版必跑。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.7.4.md](PROJECT_MEMORY/RELEASE_NOTES_3.7.4.md)。

## 3.7.3 (2026-12-25)

> 修复无 WebView（界面被系统回收）时媒体键/通知暂停后无法恢复、音频永久停住的问题；核实播放器卡片点击与麦克风采集链路。

### 修复

- **无 WebView 媒体键卡死**：3.7.2 媒体键/通知命令发出后等 Rust 经 WebView 回写 `SYNC_*`，界面被回收后回写报 `Failed to find main webview window`；Kotlin 侧 `isPlayingState` 停在 `true`，第一次双击 `STOP_STREAM` 暂停 AAudio 后，后续双击仍发 `STOP_STREAM` 永不 `RESUME`。现在 `onPlay` / `onPause` / `onStop` / `onMediaButtonEvent` 与 `USER_PAUSE` / `USER_RESUME` / `USER_DISCONNECT` 立即本地更新播放状态、播放锁、MediaSession 与待机计时；WebView 存活时仍由 `SYNC_*` 覆盖；本地断开后迟到的 `SYNC_STOPPED` 不再复活暂停面板。
- **播放器卡片启动**：系统日志证明 3.7.2 现场卡片点击已通过 `PendingIntent` 三次拉起 `MainActivity`，但被同期另一套 adb 自动化打开淘宝/HOME 在 2–4 秒内覆盖；保留 `setSessionActivity`，本版未改卡片点击逻辑。
- **音频与麦克风**：3.7.2 现场与 3.7.3 真机日志确认麦克风采集链路正常（内置麦/蓝牙眼镜麦均有真实人声电平，停采后 A2DP 重连、输出硬闸打开、预缓冲完成并恢复播放）；“都没有”的直接原因是媒体键状态卡死导致 AAudio 流永久暂停。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.7.3.md](PROJECT_MEMORY/RELEASE_NOTES_3.7.3.md)。

## 3.7.2 (2026-12-25)

> 修复后台自动麦克风没声、过夜后系统播放器卡片里 AudioGo 消失、以及眼镜 HFP 通断导致的音频反复重启（听感叠字/断续）。

### 修复

- **后台麦克风没声**：Android 17/HyperOS 拒绝后台服务新增 `microphone` 前台服务类型，导致 `AudioRecord` 被 audioserver 以 App op 27 missing 静音并被自检误判为本地应用占用而停采。现在 App 窗口获得焦点（或刚点过快捷磁贴）时立即以 `mediaPlayback|microphone` 重新发布前台通知并记录 `microphoneFgsTypeHeld`，之后停止播放回到自动麦待命时保留该类型；后台 `micDemand` 直接沿用，不再临时申请被拒。
- **过夜播放器消失**：为 `MediaSessionCompat` 增加 `setSessionActivity`（点击卡片可打开 App）；每次发布播放状态带递增序号，保证 `MediaSessionStack` 收到 `onPlaybackStateChanged` 并推回栈顶；在解锁（`ACTION_USER_PRESENT`）、锁屏、Activity 获得焦点/服务连接以及待机/源空闲时的 15 秒看门狗重新发布；新增 `RECLAIM_MEDIA_PANEL` 调试命令。参考 audio-share 的常驻媒体会话做法。
- **看视频叠字/断续**：路由变更跟踪在 A2DP 存在且处于正常媒体模式时过滤 `TYPE_BLUETOOTH_SCO` 端点，避免眼镜 HFP 每 2–3 秒通断被误判成输出路由变化而导致 `OUTPUT_ROUTE_CHANGED` 与 Oboe 会话重启；A2DP 真掉线、内置扬声器、BLE 耳机等其他变化仍正常触发。新增单元测试。

完整说明见 [PROJECT_MEMORY/RELEASE_NOTES_3.7.2.md](PROJECT_MEMORY/RELEASE_NOTES_3.7.2.md)。

## 3.7.1 (2026-12-25)

> 停麦后手机扬声器漏声根治（Rust/Oboe 输出硬闸）+ 停麦恢复加速（A2DP 路由就绪后约 300 ms 提前开闸）；Windows 与 Android 版本统一到 3.7.1，补齐 1.4.8 → 3.7.1 的全部发布记录。

### 停麦防漏声与恢复

- 3.3–3.5 验证了系统层静音/切桶方案在 HyperOS 4 上不可靠：`STREAM_MUSIC` 按设备分桶，旧轨改路由到 `SPEAKER` 会按扬声器桶音量（约 70）出声；`ADJUST_MUTE` 会在设备切换后被系统自动解除并误静音其他 App。
- 3.6 在 `gemacast-core/src/stream/player/stream.rs` 增加进程级 `OUTPUT_FORCED_SILENCED` 输出硬闸：关闭时 Oboe/cpal 渲染回调清空抖动缓冲并只输出 0；手机端通过 IPC `OUTPUT_SILENCE_FOR_MIC` / `OUTPUT_UNMUTE_AFTER_MIC` 控制，停麦清理开始即关闸、A2DP profile 校验通过后开闸，不再改系统媒体音量。
- 3.7/3.7.1 在 A2DP 路由就绪并请求重建后约 300 ms 提前开闸，verify 仍保留作安全确认；A2DP 被系统移除时立即回关。路由轮询 80→40 ms，合并重复 `getDevices`；修复启动瞬间 `isRunning=false` 取消 A2DP 重连导致输出闸门干等 20 秒超时。
- 实测：3.7 探针 2.86 s / 3.61 s（HyperOS A2DP 二次掉线约 1.2 s）/ 2.90 s；3.7.1 真实停麦 3.37 s，其中路由就绪到 Prebuffer 0.53 s（3.6 同段 1.63 s），无外放漏声。

### 1.4.8 → 3.2 摘要

- 1.4.8–2.4：开机自启、后台自动麦前台服务、双提示音、AGC/提示音稳定化与 2.1–2.4 修复。
- 2.5–2.9：提示音改为上扬开始/下滑结束并压低音量、结束音减半、快速重开麦代际保护、停麦重连 A2DP 与眼镜无声修复。
- 3.0：固定清晰度 EQ + 单级慢速电平控制；暂停过夜后媒体键/系统播放卡片夺回；磁贴暂停态恢复。
- 3.1/3.2：停麦恢复压到约 2.4–2.8 秒、磁贴冷启动合并、开始提示音每会话只响一次与让麦指数退避。

完整细节见 [PROJECT_MEMORY/RELEASE_NOTES_3.7.1.md](PROJECT_MEMORY/RELEASE_NOTES_3.7.1.md)。

## 1.4.8 (2026-12-22)

> 麦克风就绪/结束双提示音；取消固定调音，改为按蓝牙眼镜/内置麦分别自动学习增益、EQ 和噪声门；SCO 确认后立即结束预热录音，停麦后播放流重建防抖 350→150 ms。

### 交互与自适应调音

- 新增 `MicrophoneAdaptive.kt`：按路由持久化学习说话电平、环境底噪和 SNR，自动计算前置增益（0..+15 dB）、2.4 kHz 存在感、4 kHz 高架和噪声门；软件 AGC 目标按前置增益反向补偿。手机端保持零参数开关。
- 新增开始/结束提示音：轻巧的上行水滴提示音（430→610 Hz 上滑音 + 1568 Hz 轻叮）表示眼镜麦就绪，短促的下行水滴声（560→390 Hz 下滑音 + 880 Hz 轻音）表示停麦并恢复播放；由 AudioTrack 实时合成并压到很低音量（峰值 0.07/0.05），不再使用系统通知那种单音蜂鸣；就绪音在最终 `AudioRecord.startRecording()` 前播放，不污染发往电脑的 PCM；让给手机本地应用时跳过结束音。
- 眼镜麦路径的开始提示音改为按下后立刻在 A2DP/通知通道播完（媒体尚未静音，AVRCP 音量正常），预热内置麦同时开跑；播完才静音媒体并启动 SCO 握手，约 0.6 s 可开口、约 1.7–1.8 s 切眼镜麦。结束提示音走 SCO 通话通道，只保留 150 ms 尾音并前置 430 ms 静音，播完再释放路由；内置麦提示音仍走通知通道。
- 停麦媒体音量恢复重试延长到 5 秒，覆盖 SCO→A2DP 切回时 MIUI 将 `bt_a2dp` 音量重写为 0 的窗口。

### 响应与验证

- `activateBluetoothRoute` 确认 SCO 后立刻回调停止预热 `AudioRecord`，解除路由切换时 `read()` 的约 0.5 秒阻塞；`run_output_route_restart_loop` 防抖 350→150 ms，停麦后声音恢复约提前 0.4 秒。
- 蓝牙眼镜只暴露经典 A2DP+HFP，无 LE Audio 端点；LE Audio 同时双向需眼镜硬件/固件支持，现阶段仍采用开麦静音媒体、停麦恢复并重建播放流。
- 验证与发布资产见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.8.md`。

## 1.4.7 (2026-12-22)

> 恢复蓝牙眼镜麦克风优先、手机端麦克风全自动精简；开麦固定静音媒体，停麦自动恢复音量并重建播放流；停止超时压到 450 ms，修正预热麦克风偏小 30 dB 的问题。

### 全自动麦克风与播放恢复

- 手机端删除全部麦克风设置项，固定调音方案（0 dB、限幅、降噪、AGC、清晰度增强、自动让出/恢复）；默认 `preferBluetoothMic=true`，摘掉眼镜自动回退内置麦；旧版设置的 `preferBuiltin146` 等值全部忽略，避免 UI 与原生状态不一致。
- 开麦前保存并静音 `STREAM_MUSIC`；停麦先释放通信路由，再把音量写回实际输出设备并在 150/400 ms 复查；眼镜中途断开也会通知 Rust 重建 AAudio 播放流，修复“停麦后无声、必须开关麦克风才恢复”。
- `AUTO_MIC_DEMAND_TIMEOUT_MS` 1500→450 ms；PC 停止信标重复 3 次；预热录音改为 `AudioSource.MIC` + 默认内置麦（旧版 `VOICE_RECOGNITION` + 固定第一个内置麦实测低约 30 dB）。
- 验证：前端 354 pass，PC `cargo test` 87 pass，PC 新版 `in_use=true`→反连约 125 ms、`in_use=false`→断开约 8 ms；Android APK 构建通过（手机 USB 断开，真机 1.4.7 待装待测）。详见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.7.md`。

## 1.4.6 (2026-12-22)

> 自动麦克风默认改用手机内置麦：不占蓝牙通话通道，收音时可继续 A2DP 高清播放，启动不再等约 1.4 秒 SCO 握手；手动切到眼镜麦时开麦静音媒体、停麦恢复并重建播放流；PC 端占用检测提速到 50 ms。

### 自动麦克风与播放

- 自动模式默认 `preferBluetoothMic=false`（手机端旧设置一次性迁移，设置里仍可手动勾选眼镜麦）；内置麦使用 `AudioSource.MIC`，不调用 `setCommunicationDevice`/SCO，电脑→手机保持 A2DP 高清播放。
- 蓝牙麦克风路径 `raiseMediaVolumeOnSco` 改为 `muteMediaVolumeOnSco`：进入 SCO 后保存并静音 `STREAM_MUSIC`（避免 8/16 kHz 收音机音质），停止时恢复原值、释放通信路由，并通过 `OUTPUT_ROUTE_CHANGED` 通知桌面端重建 AAudio 播放流，修复停麦后无声。
- PC 端 `mic_demand_beacon` 轮询 100 ms → 50 ms（空闲重发仍 5 秒）。
- 实测：`in_use=true` 到手机采集约 80 ms，录音 0–1 秒已有有效语音电平；收音期间 `Active communication device=bt_a2dp`、`STREAM_MUSIC Muted:false`。
- 完整说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.6.md`。

## 1.4.5 (2026-12-22)

> 自动麦克风前 1–2 秒先用手机内置麦克风顶上再无缝切眼镜麦克风；修复开麦时播放被 MIUI SCO 音量桶置 0 导致无声；加入按你声音特点调的低切+2.4k/4k 清晰度增强；启动/停止延迟压到约 0.1–0.3 秒。

### 自动麦克风与播放

- PC 端 `CABLE Output` 占用轮询 500 ms → 100 ms，停止时的信标立即发送（修复此前停止后要等空闲周期的问题）；手机自动超时 3.5 秒 → 1.5 秒。
- 蓝牙 SCO 建立期间先用手机内置麦克风预热顶上前 1–2 秒，眼镜麦克风就绪后无缝切换，不再吞字。
- 修复开麦后 `STREAM_MUSIC` 的 `bt_sco_hs` 音量桶为 0 导致手机/眼镜无声：进入 SCO 前保存 A2DP 媒体音量，SCO 建立后同步到 SCO 桶（至少 1），停止时恢复原 SCO 桶值并回到 A2DP。
- 蓝牙 HFP/SCO 同时开麦与播放时媒体会降为 8/16 kHz 窄带“收音机音质”，是蓝牙协议硬件限制（AudioRelay/shair+WO Mic 同样如此），停止麦克风后立即恢复 A2DP。

### 语音清晰度

- 基于 154 秒眼镜麦克风实录（F0 中位约 123 Hz，300–1k 占 71.8%，2–4k 仅 3.2%）加入固定 biquad 链：90 Hz 高通 Q0.707 ＋ 2.4 kHz 峰 +3.5 dB Q0.9 ＋ 4 kHz 高架 +2 dB 斜率 0.7，接原有软件 AGC/限幅。
- 离线评估 2–4 kHz 能量占比 3.2% → 6.5%，1–2 kHz 7.7% → 9.9%，0 削波。微信/输入法云端识别模型不可替换，由端上 EQ 提升清晰度。
- 完整说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.5.md`。

## 1.4.4 (2026-12-22)

> 取消蓝牙固定增益补偿，改由软件语音自动增益统一调节电平；旧版手动 -5 dB 重置为 0 dB，解决语音峰值贴到 0 dBFS、削波影响电脑端语音识别的问题。

### 麦克风电平与识别率

- 实测眼镜 HFP/SCO 麦克风在旧版“手动 -5 dB + 固定 +12 dB（净 +7 dB）”下，语音段 RMS 仍达 `-15.6 dBFS`、峰值 `-0.04 dBFS`，录到 390 个削波样本；能量主要集中在 300–1000 Hz（71.8%），2 kHz 以上仅约 3%。
- 蓝牙固定补偿由 `+12 dB` 改为 `0 dB`；新增/启用软件语音自动增益（门限 -40 dBFS、目标约 -18 dBFS RMS、最大提升 +12 dB、最大衰减 -12 dB），按 20 ms 帧跟踪语音包络，说话结束后保持增益、不放大底噪。
- 软件限幅上限由 `0.98` 降为 `0.89`（约 -1 dBFS）；用 154 秒实录离线回放，活跃语音 RMS 约 `-20.3 dBFS`、峰值 `-1.01 dBFS`，削波 0 个，限幅仅在 0.2% 帧上轻微介入。
- 旧版手动输入的 `-5 dB` 在升级后首次加载设置时自动重置为 `0 dB`（仅一次，之后可自由调整）；手机端麦克风设置说明、README 和版本号同步到 1.4.4。

## 1.4.3 (2026-12-22)

> 修复电脑默认播放设备变化后 AudioGo 仍绑定旧设备、导致手机只收到静音包的问题；修复登录/重启后默认输出落在「远程音频」临时设备后电脑与手机都没声音的问题。完整说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.3.md`。
## 1.4.2 (2026-12-22)

> 麦克风自动/无感模式、妙想桌面首页滑动修复、蓝牙眼镜麦克风 +12 dB 补偿、16 KB ELF 对齐和仓库中文/旧名清理。完整说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.2.md`。

### 手机麦克风自动模式

- 新增「自动开启」开关（默认开启），设置持久化在手机本地；自动与手动模式共用增益、限幅、降噪、AGC/AEC、输入源、本机应用优先等全部设置。
- Windows 端新增 `CABLE Output` 活动会话枚举（排除系统空闲会话和自身进程），通过 UDP `17879` 向局域网手机发送 `micDemand` 信标；手机自动待命前台服务按需启动/停止采集，3.5 秒无心跳自动超时，手动停止后在本次需求期间不再自动拉起。
- 自动待命不打开 `AudioRecord`，避免常开麦克风把电脑→手机播放压到蓝牙 HFP 通话音质。

### 界面与蓝牙麦克风

- 首页改为整页单一滚动容器，修复妙想桌面拖拽/滚轮无法滚动主界面的问题。
- 蓝牙眼镜/耳机麦克风输入自动补偿 +12 dB，限幅器保护；界面显示实际输入设备和自动模式状态。
- 麦克风自动增益（Android AGC）默认开启；前向播放增益与反向麦克风输入增益范围统一为 -20..+20 dB，手机与原生端同步钳制。

### 发布与仓库

- Android arm64 原生库以 16 KB 最大页对齐链接，消除 16 KB 页设备兼容性警告。
- 文档统一 AudioGo 中文优先，清理用户可见的 `Audio-Go` / `Gemacast` 旧称；GitHub `main` 同步全部源码与文档。

## 1.4.1 (2026-12-22)

> 核对并补齐手机麦克风需求：支持蓝牙眼镜/耳机麦克风自动切换；手机本地应用（输入法语音输入、微信/网络语音、来电与响铃、录音应用）真正优先并自动恢复；电脑端虚拟麦克风在手机让出期间保持打开。完整说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.1.md`。

### 手机麦克风：眼镜与手机优先

- **蓝牙眼镜/耳机麦克风**：新增「优先使用蓝牙眼镜/耳机麦克风」开关（默认开启）。Android 12+ 用 `availableCommunicationDevices` + `setCommunicationDevice()` 选择蓝牙通信输入，旧系统走 Bluetooth SCO；使用 `VOICE_COMMUNICATION` 采集源并设置首选设备；通过 `AudioRecord.routedDevice` 核对实际输入；蓝牙连接/断开通过 `AudioDeviceCallback` 自动热切换，停止时恢复原音频路由快照。
- **手机本地应用优先**：除了自身 `isClientSilenced()`，新增检测其他活动录音会话（按 session id 排除自己）与 `MODE_IN_CALL` / `MODE_RINGTONE` / 外部 `MODE_IN_COMMUNICATION`。即使系统没有静音 AudioGo，只要其他应用在录音（例如输入法语音输入、微信语音消息、录音机），AudioGo 也主动释放麦克风。设置 `setPrivacySensitive(false)` 避免占用时挡住本机应用。
- **自动恢复**：约每 350 ms 检查一次，本地应用结束后重新打开 `AudioRecord` 并续传；恢复前不会在本地应用仍占用时抢开录音器。
- **电脑端虚拟麦克风常开**：反向麦克风服务器把 `CABLE Input` 输出流改为整个服务生命周期保持打开；手机让出断开 TCP 时继续输出静音，重新连上后直接续传，Windows 通话软件里的虚拟麦克风不中断、不需要重选设备。
- 界面显示当前实际输入设备；输入源说明与手机应用优先说明同步更新。

## 1.4.0 (2026-12-22)

> 新增手机麦克风→电脑虚拟麦克风：48 kHz 单声道 LAN 反向串流，写入 VB-CABLE 的 `CABLE Input`；支持增益/限幅/NS/AGC/AEC/输入源、电平监测、本地应用优先自动让出与恢复。完整说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.4.0.md`。

### 手机麦克风 → PC

- 手机首页新增 `手机麦克风 → 电脑` 卡片：独立 `开启麦克风` / `停止麦克风`，不要求电脑音频播放处于活跃状态，可与播放并行；`RECORD_AUDIO` 运行时申请，前台服务类型增加 `microphone`。
- Android 端以 `AudioRecord` 采集 48 kHz 单声道 PCM16，20 ms / 960 样本 / 1920 字节帧，经 TCP `17878` 发送；断链自动重连。
- 处理链：增益 `-12..+20 dB`、峰值限幅、降噪(NS)、自动增益(AGC)、回声消除(AEC)、输入源（MIC / VOICE_COMMUNICATION / VOICE_RECOGNITION / CAMCORDER / UNPROCESSED），界面显示 RMS/Peak、近削波提示与实际生效效果，并提示厂商可能强制启用的效果及恢复延迟。
- **本地应用优先**：`手机应用优先` 含自动让出与自动恢复两个独立开关；Android 10+ 检测到被本地录音应用静音或进入通话模式时释放麦克风并提示，自动恢复开启则约 1.2 秒重试，关闭则等待 `立即恢复`。
- Windows 端新增反向麦克风服务，监听 `0.0.0.0:17878`，通过 cpal 把 PCM16 复制为双声道写入 VB-CABLE 的 `CABLE Input`（48 kHz、60 ms 环形队列）；应用侧选 `CABLE Output` 作为麦克风，不改 Windows 默认输出。未安装 VB-CABLE 时记录警告并断开该连接。
- 播放暂停/休眠不强制停麦克风；显式断开或服务销毁时释放采集与虚拟输出。

## 1.3.1 (2026-12-22)

> 稳定性与日常体验修复版：磁贴后台启动、Auto 1 帧精准卡边、出行/重启自动续播、静音保持、眼镜媒体键、音量互相影响。完整用户向说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.3.1.md`。

### 通知栏磁贴

* **空闲点磁贴后台连接不弹 APP**：冷启动用 `makeTaskLaunchBehind` 将 `MainActivity` 放到当前任务后面；热进程通过 `cacheDir/.ipc_port` 发 `TILE_START` 本地 IPC，直接让前端重连。`MainActivity` 改为 `singleTop`。
* **运行中点磁贴真正停止**：发 `USER_DISCONNECT` 并在 1.5 秒后结束后台进程，避免自动重连又拉回；再次点磁贴或打开 APP 会取消延迟退出。
* 修复 Android 15/16 上 creator 侧误用 sender-side `setPendingIntentBackgroundActivityStartMode` 导致点磁贴崩溃，改为 `setPendingIntentCreatorBackgroundActivityStartMode`。

### 延迟与自动档

* **Auto 1 帧精准卡边**：`precise_target` 开启时量子 1 帧、无死区；starvation 恢复按实时 gap 目标 + 2 帧余量立即跳升，覆盖 Wi-Fi 扫描的连续双 gap。
* **TS 自动档瘦身**：只给 5GHz/有线 20ms、2.4GHz/未知 30ms 安全底与 400ms 上限，抖动交给 Rust 逐帧控制；`audio-telemetry.targetMs` 实时回传实际目标。

### 后台与恢复

* PC 安装器恢复无条件写入 `HKCU\...\Run\Audio-Go` 自启项；手机后台按 Presence 跟随同一 PC 新 IP，通知栏播放无活跃会话时用 `last_route` 重建。
* 离开 Wi-Fi 自动进入 dormant 释放耗电锁，回到 Wi-Fi 或再次感知 Presence 后自动续播；显式暂停/断开不自动恢复。
* 取消电脑静音自动挂起（`SOURCE_IDLE_SUSPEND_AFTER=None`），输出流保持常热；对 HyperOS 连续 60s 零数据静音 AudioTrack 加确定性极小抖动（峰值 3e-4）绕过。
* source-idle 的 MediaSession 镜像与恢复逻辑修复；眼镜媒体键按 toggle 处理。

### 音量

* 恢复 PC/手机音量互相影响：以 PC 31.3% 线性电平为锚点归一化手机侧 PC 乘数，上限 3×；`matchPcVolume` 强制开启，校准 v3 重置旧增益。

## 1.3.0 (2026-12-20)

> v1.2.0 发布后的集中修复与体验版：叠字根因、发包积压、自动响度补偿、锁屏恢复、设备发现、日志落盘。完整用户向说明见 `PROJECT_MEMORY/RELEASE_NOTES_1.3.0.md`。

### 延迟与稳定性（重点）

* **修复叠字（比 1.0 更重）的根因**：Windows 默认 15.6 ms 定时粒度让 10 ms 发包节拍每帧迟到 7–15 ms，发送循环只有约 82 帧/秒，超过发送期限的帧被丢弃 → 手机抖动缓冲饥饿 → PLC 重复上一帧。PC 进程启动即请求 1 ms 定时粒度（`timeBeginPeriod(1)`），实测 `expired_frames=0`、手机 `pitch_conceals=0`、`loss=0`。
* **发包 pacer 追回积压**：`PacketPacer::expedite()` 在收到迟到 ≥5 ms 的帧时把 deadline 拉回当前时刻立即补发，不再滚成 25–40 ms 的队列积压；日志新增 `max_queue_depth` / `backlog_expedites` / `max_recv_age_us`。
* **自动响度补偿（始终开启）**：采集端在编码前把节目电平向 −15 dBFS RMS 抬升：只升不降、上限 +24 dB、静音不放大、逐帧峰值守卫 ≤0.98；1 s/3 s 功率包络 + ±1.5 dB 死区 + 3 dB/s 升 / 8 dB/s 降，首个 200 ms 一步收敛，不再震荡"呼吸"。

### 自动档

* **10 ms ↔ 20 ms 防抖**：已在 1 帧时，抖动 ≤4 ms 且丢包 <0.5% 保持在 1 帧（hold band）；超出保持带才按原路径回升。
* **修 UI 20 ms 被后端改回 30 ms**：`is_auto_sentinel` 改为只精确匹配自动档默认配置形状。
* 修复暂停后 `[JitterMgr] Under-delivery` 误报：`trigger_reset()` 重置统计窗口。

### 连接恢复与唤醒

* **锁屏 / 切回前台不再掉成"仅搜索到"**：WebView 被系统重建后先查后端活会话（`get_active_session`），有就直接 `adoptActiveSession()` 接管。
* **暂停→恢复保持 Oboe fast path**：恢复后 burst 明显变大（>2× 健康基线）时自动重建输出流并替换环形缓冲。

### 设备发现与桌面端

* **修 mDNS 守护线程崩溃**：PC 设备标识 67 字节超过 DNS 单标签 63 字节上限，`mdns-sd` 建包 panic；实例名改短标签（完整 ID 放 TXT），广播/浏览两侧加看门狗自动重建。
* **单播 presence 兜底**：无播放器连接时每约 5 秒扫一次所在 /24 网段，避免 Wi-Fi 桥接丢广播/组播导致手机永远"正在搜索"。
* **托盘图标**：改用内嵌 128×128 原始 RGBA（`gemacast-pc/assets/tray-128.rgba`），不再解码 PNG；异常时退化为纯色方块，不拖垮整个程序。
* 安装器：安装前 `taskkill` 旧进程，避免静默覆盖安装时旧 exe 锁文件；安装后刷新 Windows 图标缓存。
* 日志：手机端滚动日志文件 `Android/data/com.apir.gemacast/files/logs/audiogo.log`（8 MiB 轮转）；PC 端 `%APPDATA%\gemacast\audiogo.log`（5 MiB 截断），release 版保留 info 级诊断。
## 1.2.0 (2026-12-19)

> 本文件是 `release/1.2.0` 分支的完整变更草稿；正式 Release 说明由它裁剪而来。

### 命名与安装

* 产品名统一为 **AudioGo**（不再有 `Audio-Go` 写法）；安装包文件名 `AudioGo-Setup.exe`。
* 修复 NSIS 安装程序中文乱码（脚本改 UTF-8 BOM + 安装器语言页）。
* 安装/升级沿用老的安装目录与自启注册表值（`Audio-Go`），升级不丢配置、不产生双份自启。

### 设置项

* **删除**「独占模式」「与电脑音量同步」「保持屏幕敞亮」三个开关（前者无用，后者与系统行为重复）。
* 删除「与电脑音量同步」时**只**去掉"电脑静音→手机跟着静音"的联动；手机与电脑音量叠加调节（手机增益 × 系统媒体音量）保持不变。采集端也不再读 `GetMute`：电脑静音后手机照常按当前音量出声，只有音量推子本身还影响音量。
* 音频增益范围由 `0…+12 dB` 改为 `-5…+24 dB`。
* **新增「音质下限」**：不限 / 48 / 64 / 96 / 128 Kbps。自适应降档不会跌破该值，同时也不会超过用户选的码率上限（对应需求里的"最低音质"）。
* 删除「检查更新」入口与整套 updater（Windows 与 Android 都不再联网查版本）。

### 延迟

* 延迟档位全部改为"自适应窗口"，并在首页显示**自动档实际选中的档位**。
* 自动档不再只看链路类型，改成**按实测选档**：用抖动缓冲实测的抖动（及丢包率）反推这条链路需要的缓冲深度（`抖动×2+4 ms`，2.4G/未知链路至少 30 ms，丢包 ≥2% 至少 60 ms、≥5% 至少 120 ms），再选**能覆盖该深度的最低延迟档**；首页显示"自动 → 快速（抖动 12ms，需要 ≥28ms 缓冲）"这种可核对的一句话。
* 自动档切换带迟滞：往更安全的档升**立即**生效（迟一晚只多卡一次），往更低延迟的档降要**连续 3 次达标且距上次切换 ≥5 分钟**，避免"低延迟→卡→中延迟→又切回"的来回抖。连接成功后立即算一次，之后每 15 秒按最新实测复算（只读指标，不发探测包）。
* 「低延迟」档从 `12–25 ms` 收紧为**固定 20 ms（2 帧）**：`10 ms` 只有一帧，任何一包晚到就 PLC 丢音（听感上的"吞字"），而上下浮动的窗口会让时间伸缩反复加速/扩张（听感上的"叠字"）。
* 「快速」档下限由 18 ms 提到 20 ms，其余档位（均衡/稳定/强韧）不变。
* 延迟模式支持**连接中实时切换**，无需断开重连。

### 稳定性与交互

* Android 增加**常驻媒体会话**：暂停任意时长后，通知栏/锁屏播放控件仍在，小米 AI 眼镜双击可唤醒播放（对齐 audio-share 的行为）。
* 修复 Android 13+ **通知权限缺失**（`targetSdk 36` 却从未声明/申请 `POST_NOTIFICATIONS`）：媒体通知会被系统静默丢弃，连带锁屏控件和眼镜双击一起消失。现已声明并在首次启动时申请一次（不阻塞，拒绝也照常前台播放）。
* 媒体会话**不再按 30 分钟超时释放**：以前暂停超过半小时，`MediaSessionCompat` 被释放后无法恢复，双击唤醒就"突然失灵"。现在只在用户主动断开、电脑端停止推流、或系统回收服务时释放。
* 新增**通知栏快捷磁贴**：点一下开播、再点一下断开。
* Windows 音量轮询 100 ms，修复"电脑调音量手机滞后 / 音量莫名变小"。
* 托盘图标增加自解释菜单项（当前状态、打开日志、退出），保持无主窗口的低开销设计（不引入常驻 WebView）。
* 修复 Android 端暂停/恢复路径上的若干状态机问题。

### 可观测性（新增）

* 「延迟构成」面板新增**丢包率**和**播放不连续（本次连接）**两行：后者把"吞字/叠字"从主观听感变成可数指标——丢帧（迟到被丢弃、追帧跳过、冲刷丢弃、静音快进）与重复帧（时间伸缩插入）分别折算成秒显示，正常应长期为 0。
* Android 输出端（Oboe）缓冲几何打进日志：burst 帧数/毫秒、请求值、`set_buffer_size_in_frames` 是否生效、实际生效值、每回调帧数与估算输出延迟，用来定位"手机侧到底吃掉了多少毫秒"。

### 已知未完成

* 低延迟档固定 20 ms（2 帧）后，真实链路上的"吞字/叠字"是否彻底消失仍需小米 13 Ultra 长跑数据；面板已能给出每次连接的丢帧/重放秒数，可直接对照体感。
* 真机验收（小米 13 Ultra + Windows）与云真机冒烟尚未执行。

## [1.0.0](https://github.com/Dreamboat-Q/AudioGo/compare/v0.6.0...v1.0.0) (2026-12-06)

### Features

* PC-to-Android desktop audio streaming over Wi-Fi/LAN, with Windows and Android as the supported delivery platforms.
* Independent phone Audio Gain and Android media volume, optional Windows master/app-volume matching, and synchronized PC mute behaviour.
* Silent render-session keepalive on Windows, without a pilot tone or captured-audio contamination.
* Live latency path estimate, recent-reading sparkline and expandable latency breakdown. The displayed number is an estimate, not calibrated acoustic ear-to-ear latency.

### Reliability

* Adaptive jitter buffering, packet-loss concealment, reconnect supervision, network-interface refresh and output-route recovery.
* Bounded sample-rate/channel conversion and safer WASAPI format/discontinuity handling.
* Android foreground media playback with lifecycle-managed wake and Wi-Fi locks.

### Scope

* Wi-Fi/LAN wireless only; no USB, ADB, tethered or cable-dependent transport.
* Phone microphone streaming is deferred to a later iteration and is not included in 1.0.0.
* No app-authored mute flashing or playback-state indicator.

### Validation

* Windows and Android CI plus both release-candidate package builds are required to pass on the release source.
* The release workflow runs a Windows MSI install/start/uninstall smoke test and an Android emulator install/launch/uninstall smoke test. These do not replace real-device audio/network acceptance.


> Historical upstream release notes are retained for provenance. They describe past versions and may mention retired connection paths; the current supported scope is Windows + Android over Wi-Fi/LAN only, as documented in [README.md](README.md).


## [0.6.0](https://github.com/apirJS/gemacast/compare/v0.5.3...v0.6.0) (2026-09-25)


### Features

* **core:** split audio packet on uncompressed mode to avoid MTU limit ([#96](https://github.com/apirJS/gemacast/issues/96)) ([e1f1992](https://github.com/apirJS/gemacast/commit/e1f19928228a597072c1284c0389c86010abc39e))

## [0.5.3](https://github.com/apirJS/gemacast/compare/v0.5.2...v0.5.3) (2026-09-24)


### Refactoring

* big rewrite ([#94](https://github.com/apirJS/gemacast/issues/94)) ([d4f1360](https://github.com/apirJS/gemacast/commit/d4f13600d33364eccf46d368a5d85956ca36f04a))

## [0.5.2](https://github.com/apirJS/gemacast/compare/v0.5.1...v0.5.2) (2026-09-21)


### Bug Fixes

* **android:** pause output after sustained source silence ([#92](https://github.com/apirJS/gemacast/issues/92)) ([6aac5cf](https://github.com/apirJS/gemacast/commit/6aac5cfbe09c80b1c58b998a0e3006b081dfe0b7))

## [0.5.1](https://github.com/apirJS/gemacast/compare/v0.5.0...v0.5.1) (2026-09-18)


### Bug Fixes

* **mobile:** Windows pause more 60s, android will alway no sound [#87](https://github.com/apirJS/gemacast/issues/87) ([#88](https://github.com/apirJS/gemacast/issues/88)) ([066fbfa](https://github.com/apirJS/gemacast/commit/066fbfad619cf8a32f5f42a42dff824f6ad5c493))

## [0.5.0](https://github.com/apirJS/gemacast/compare/v0.4.0...v0.5.0) (2026-09-06)


### Features

* **mobile:** a toggle to match volume level with pc ([#82](https://github.com/apirJS/gemacast/issues/82)) ([b91db51](https://github.com/apirJS/gemacast/commit/b91db5120715719293ca1d26976edaa16faf7db1))

## [0.4.0](https://github.com/apirJS/gemacast/compare/v0.3.0...v0.4.0) (2026-08-31)


### Features

* **mobile:** simplify setting drawer and auto reconnect ([#80](https://github.com/apirJS/gemacast/issues/80)) ([390ae29](https://github.com/apirJS/gemacast/commit/390ae29686b6e11be60588178d64d08ab18f3663))

## [0.3.0](https://github.com/apirJS/gemacast/compare/v0.2.0...v0.3.0) (2026-08-30)


### Features

* port range migration and firewall warn dialog ([#78](https://github.com/apirJS/gemacast/issues/78)) ([7a83180](https://github.com/apirJS/gemacast/commit/7a831803b2ce32989ed4e327e3ceb67fc50ae6f4))

## [0.2.0](https://github.com/apirJS/gemacast/compare/v0.1.0...v0.2.0) (2026-08-29)


### Features

* **mobile:** remove unused custom media control & fix installation folder issue ([#74](https://github.com/apirJS/gemacast/issues/74)) ([b2600e4](https://github.com/apirJS/gemacast/commit/b2600e45c326e87a6628fac60b4eb3367544cd29))

## [0.2.0](https://github.com/apirJS/gemacast/compare/v0.1.0...v0.2.0) (2026-08-28)


### Features

* **mobile:** remove unused custom media control & fix installation folder issue ([#74](https://github.com/apirJS/gemacast/issues/74)) ([b2600e4](https://github.com/apirJS/gemacast/commit/b2600e45c326e87a6628fac60b4eb3367544cd29))

## 0.1.0 (2026-08-26)


### Features

* a complete review & tweaks before public release ([#66](https://github.com/apirJS/gemacast/issues/66)) ([c2b8005](https://github.com/apirJS/gemacast/commit/c2b80050c777ea46443356f8259180450556951d))
* app update mechanism for all platforms ([d226b30](https://github.com/apirJS/gemacast/commit/d226b30cc08b15512a488568f99bd7eead8e728c))
* app updater with installers, CI hardening ([250f622](https://github.com/apirJS/gemacast/commit/250f622c73ff519f754cb9e9a8a3abc90552105e))
* **audio:** added PLC ([c10eb24](https://github.com/apirJS/gemacast/commit/c10eb246fe00f9e9d99fd88ff3f21d33fc10033b))
* complete review & tweaks before public release ([#67](https://github.com/apirJS/gemacast/issues/67)) ([acc059f](https://github.com/apirJS/gemacast/commit/acc059f4c2138cd87d58d66445e39888dbad6589))
* complete review & tweaks before public release ([#69](https://github.com/apirJS/gemacast/issues/69)) ([7c6c9e1](https://github.com/apirJS/gemacast/commit/7c6c9e15e383f94876ab79dcd23ae6cb1ad7e30d))
* fix stream disconnection bug & improve jitter algorithm ([#64](https://github.com/apirJS/gemacast/issues/64)) ([82ab9aa](https://github.com/apirJS/gemacast/commit/82ab9aa0c6043666f7dc1fc1d1a66c026a786945))
* foreground service, USB tether, static jitter buffer, volume controls ([ea8847b](https://github.com/apirJS/gemacast/commit/ea8847b8b4c8b4aa417cd838219c95062c046756))
* graceful shutdown, connection reliability, tracing ([ae81b0a](https://github.com/apirJS/gemacast/commit/ae81b0a889ace12578d7d77c5afa0fdb27ded18b))
* launch app on startup ([#32](https://github.com/apirJS/gemacast/issues/32)) ([b3ce683](https://github.com/apirJS/gemacast/commit/b3ce683715752dd91d15c5a98ec9841a662f49b1))
* mDNS discovery, gain slider, play/pause stream ([bb7f76e](https://github.com/apirJS/gemacast/commit/bb7f76e41653253b7fa86cd641d8b95ab3158da0))
* Oboe migration, adaptive jitter buffer, bitrate options, preset system ([af14292](https://github.com/apirJS/gemacast/commit/af14292dd73350a1fee12674534d2961bd2c633e))
* PipeWire process-level capture for Linux ([e6460f6](https://github.com/apirJS/gemacast/commit/e6460f6489efbab129d4bca6bd3030f227ab3ed4))
* Windows process-level capture, resampler, manual IP input, toast notifications ([157cd8c](https://github.com/apirJS/gemacast/commit/157cd8c35027bbf188bb7afd7df3cd0a9a81c543))


### Bug Fixes

* ci-cd ([#60](https://github.com/apirJS/gemacast/issues/60)) ([79a7393](https://github.com/apirJS/gemacast/commit/79a73938123621b0f9515bfbceee42fa7c582077))
* harden updater, move APK install to Kotlin, phased builder pattern ([4b4f473](https://github.com/apirJS/gemacast/commit/4b4f473895f83c8c186a397a89178a1da18b3369))
* link the macOS Swift runtime rpath from gemacast-pc's build script ([e95c65e](https://github.com/apirJS/gemacast/commit/e95c65eb1d096b37e25586179ae660465fc093dd))
* mobile UI polish, compatibility improvements ([ae6d549](https://github.com/apirJS/gemacast/commit/ae6d5495fe3464b098b892b7e175bf535c9d9905))
* PipeWire proxy teardown and thread safety ([4372898](https://github.com/apirJS/gemacast/commit/4372898f149a780ce7ee4978698d1d61e754c84e))
* suppress console windows for every subprocess we spawn ([#72](https://github.com/apirJS/gemacast/issues/72)) ([fcb170d](https://github.com/apirJS/gemacast/commit/fcb170d3b841a4432a49b754b18e3e5537579ca4))
* **updater:** updater fixes ([#30](https://github.com/apirJS/gemacast/issues/30)) ([709bdad](https://github.com/apirJS/gemacast/commit/709bdad67a0af9c100c1f0fd6f1be4e84debc834))


### Performance

* jitter manager [skip ci] ([#62](https://github.com/apirJS/gemacast/issues/62)) ([0094df5](https://github.com/apirJS/gemacast/commit/0094df53010da2159c5aa52d4fbfe1d38e4ff23d))
* migrate WASAPI to newer API with cpal fallback ([24a3b4b](https://github.com/apirJS/gemacast/commit/24a3b4b1be453a646a92347fd827c3d938556297))


### Refactoring

* gemacast core with hexagon pattern ([#8](https://github.com/apirJS/gemacast/issues/8)) ([c645ab1](https://github.com/apirJS/gemacast/commit/c645ab15e6d40dd277698b2bb9e8a8ae59bf217b))
* rewrite PC and Mobile with adapter pattern, Mobile migrated to ReactJS ([98e5176](https://github.com/apirJS/gemacast/commit/98e51765528030fba692bdc0155e3eca02a17d76))
* split core into Discovery/Control/Stream modules ([7d5d3cf](https://github.com/apirJS/gemacast/commit/7d5d3cf0b276f9f0c1db4e2e0045616d61e30876))
* UI&UX [skip ci] ([#63](https://github.com/apirJS/gemacast/issues/63)) ([05feb56](https://github.com/apirJS/gemacast/commit/05feb56aa7fe7864abba26bd7571adfcb107c0cc))
