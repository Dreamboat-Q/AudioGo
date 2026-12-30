# AudioGo 基础重构计划（4.5 之后）

> 触发：2026-12-30 用户质疑“为什么查漏补缺后还是一改一个版就出问题”。
> 原则：**停止在旧地基上按症状打补丁；先按职责重砌地基，小步重构、每步回归；用户正在使用的 4.5 安装版不动，重构只在本地分支推进，验证成熟前不发版。**
>
> **2026-12-30 发版收口**：本轮重构已作为 **4.6** 发布并更新双端。PR #59 squash 合并 main `c6f756e21d6e428309f6eb8e708522a7be7953bc`；annotated tag `v4.6`（tag object `fc499af475115bdd337943722e9eac8e797e579a`）；Release id `503503217` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6`（latest，3 资产 digest 与本地一致）。全量回归 `-StrictClean` **11/11 PASS**；Windows 4.6.0 已静默覆盖安装（`AboveNormal`、`AudioSend` 200/s、`expired_recv_frames=0`）；Android 4.6（`versionName=4.6/versionCode=4006000`，`CN=AudioGo`）覆盖安装，前台服务/媒体键暂停恢复/`AudioReceive` 200–202/s/`loss=0%` 验证通过，HOME 后台保持连接。本地归档 `Downloads\doubao\AudioGo\4.6\`（Setup 3,576,623 B `B330E0A7…E399A`、portable 8,933,376 B `C9354FFB…1FBA82`、APK 19,657,192 B `883CBB22…4095C`）。

## 为什么重构，而不是继续补

- 3.7.1→4.5 七天内发了 16 个版本；12/15–29 共 109 个提交。“3.11 查漏补缺”当天又连发 4.0/4.1/4.2，次日 4.3/4.4，再下一日 4.5。
- 复杂度集中在少数共享状态的巨型类：`GemaCastService.kt`（原 3,538 行）与 `MicrophoneCapture.kt`（原 2,281 行）；两个 Kotlin 文件占 Android Kotlin 代码约 64%，内含大量 `@Volatile`、`catch`、线程/Handler/Executor。
- CI 与本地回归全绿仍挡不住真实场景 bug：模拟器只做安装/启动/卸载，覆盖不到 HyperOS 通知栏/媒体卡/蓝牙 SCO/眼镜链路，也没有 Windows WASAPI 满载测试。
- 因此后续不再“修一个 bug 发一版”；单点修复先积累成批，架构收口和真实链路验收通过后再发布。

## 目标结构

### Android 麦克风采集（`MicrophoneCapture`）

- `MicrophoneCapture` 只负责一次采集的生命周期编排：选路、AudioRecord、读帧、发送、让路重试。
- 独立职责类：
  - `MicrophoneCuePlayer`：提示音 PCM 合成、AudioTrack 生命周期、ready/stop cue 会话门控。
  - `MicrophoneMediaVolume`：进程级 `STREAM_MUSIC` 静音/恢复所有权、代次（generation）保护、A2DP 恢复 hold 闸门、SCO 强制静音线程。
  - `AutoMicDemandListener`（服务侧）：UDP 发现监听 socket/线程/包过滤与停机所有权。
- 后续：把采集路由快照/恢复、蓝牙 SCO 握手等继续从 `MicrophoneCapture` 拆出；采集主循环只保留控制流。

### Android 服务（`GemaCastService`）

- 目标是把 3,000+ 行服务拆成可独立测试的协调器，而不是继续往同一个类加布尔标志：
  - `AutoMicCoordinator`：自动麦克风完整状态机（enabled/armed/pcDemand/autoStarted/suppressed + 超时重试），状态变更串行化，主线程命令队列。
  - `A2dpRouteRecoveryController`：A2DP 路由探测、恢复、hold 释放。
  - `MediaSessionNotificationController`：通知栏按钮、MediaSession 占卡/让卡、媒体键回收。
  - `AudioFocusController`：音频焦点与输出流重建。
- 共享状态从散落 `@Volatile` 迁移为单一所有权 + 显式状态转换；跨线程入口统一投递到串行队列。

### Windows 端（已完成 4.5 收口，保持不倒退）

- WASAPI loopback 采集线程注册 MMCSS `Audio` + `AVRT_PRIORITY_HIGH`（失败回退 `TIME_CRITICAL`）。
- 文件日志有界 channel + 后台写线程，队列满丢弃日志而不阻塞音频线程；进程 `AboveNormal`。
- 任何改动必须保留满载回归数据。

## 阶段与进度

### Phase 1（2026-12-30 完成，本地分支 `refactor/foundation`，未推送、未发版）

- 新增 `MicrophoneCuePlayer.kt`（312 行）：把 `launchReadyCue` / `buildCuePcm` / `playCue` 从 `MicrophoneCapture` 拆出；`MicrophoneCapture` 只注入 `captureReady`、`superseded`、`builtInSpeakerOutput`、`onBluetoothReadyPlayed` 四个事实。
- 新增 `MicrophoneMediaVolume.kt`（367 行）：把进程级媒体音量静音/恢复、`mediaVolumeGeneration`、`mediaMuteOwner`、A2DP restore hold 全部收口到一个类；删除死代码 `ensureMediaAudibleForCue()`。
- 新增 `AutoMicDemandListener.kt`（133 行）：把 UDP 发现监听 socket/线程、beacon 解析与配对过滤、防旧线程关闭新 socket 的所有权逻辑从 `GemaCastService` 拆出；服务只保留 `onDemand` 回调投递到主 Handler。
- 新增测试：`MicrophoneCuePlayerTest.kt`（3 项，PCM 长度/峰值/尾静音/ack）、`AutoMicDemandListenerTest.kt`（2 项，配对过滤）。
- 验证：`gradle :app:testUniversalDebugUnitTest --no-daemon` **58 tests / 0 failed / 0 skipped**；Android Kotlin 编译通过。
- 行数变化：`MicrophoneCapture.kt` 2,281 → 1,637（-644）；`GemaCastService.kt` 3,538 → 3,471（净值，新增 listener 字段后仍减少 67；Phase 2a 后进一步降到 3,310）。
- 桌面已安装的 4.5 未改动、未重启；未推送远程、未发版。

### Phase 2a（2026-12-30 完成，本地分支 `refactor/foundation`）

- 新增 `AutoMicState.kt`（59 行）：不可变 `AutoMicState(enabled, armed, pcDemand, autoStarted, suppressed)` 快照 + 纯转换 `AutoMicTransitions`（arm/armFromService/disarm/started/onDemand/manualStop/streamingStopped/shutdown），单测 `AutoMicStateTest` 5 项。
- 新增 `AutoMicCoordinator.kt`（原 309 行，含接口与状态机）：成为自动麦唯一状态所有者；把 `GemaCastService` 里散落的 5 个 `@Volatile` 布尔、`lastAutoMicDemandAt`、`autoMicStartRetry*`、`autoMicDemandTimeout`、`handleAutoMicDemand`、`maybeStartAutoMicCapture`、`startAutoMicCaptureWhenReady`、`armAutoMicrophone`/`disarmAutoMicrophone` 全部收口；UDP listener 改为 coordinator 内部持有，demand 包和两个定时器统一投递到主 Handler，状态转换通过 `AutoMicTransitions` 并发布不可变快照。
- `GemaCastService` 只保留薄包装 `armAutoMicrophone()/disarmAutoMicrophone()` 与构造时注入的 `AutoMicHost` 回调；`MainActivity` 读取的 `GemaCastService.microphoneAutoArmed / microphonePcDemand / microphoneAutoStarted / microphoneAutoSuppressed` 改为从 `microphoneAutoState` 快照读取（半状态不会暴露）。
- 验证：`gradle :app:testUniversalDebugUnitTest --no-daemon` **63 tests / 0 failed / 0 skipped**；Android Kotlin 编译通过。
- 行数变化：`GemaCastService.kt` 3,471 → 3,310（本轮 -161；相对原始 3,538 共 -228）；`MicrophoneCapture.kt` 1,637 不变。
- 未改动：用户 4.5 安装版/手机 App、远程 main、Release；构建缓存已清。

### Phase 2b/2c 范围决策（2026-12-30 收口）

- 原计划继续把 A2DP 路由恢复、通知/媒体卡、音频焦点整块从 `GemaCastService` 硬拆出去；本轮评估后**不为了拆而拆**：这三块 4.5 刚做过真机/高负载验证（且用户当前 4.5 正常），没有新的状态串扰/竞态证据；一次搬 1,000+ 行跨生命周期代码会显著增加回归面，违背“不能越改越不稳”。
- 本次基础收口已覆盖反复出问题的核心：自动麦五状态/定时器/监听归 `AutoMicCoordinator`，媒体静音所有权/A2DP hold 归 `MicrophoneMediaVolume`，提示音归 `MicrophoneCuePlayer`，UDP 发现归 `AutoMicDemandListener`，`MainActivity` 只读不可变 `AutoMicState`，每个修复配复现单测。
- 后续若 A2DP 路由/通知媒体/音频焦点再出现真实 bug，按同样方式（先复现测试、再单独拆控制器）增量处理，不再为凑架构图预先大搬代码。

### Phase 3 验证记录（2026-12-30）

- 本地分支 `refactor/foundation`：`gradle :app:testUniversalDebugUnitTest --no-daemon` **63 tests / 0 failed / 0 skipped**。
- 全量回归 `run-full-regression.ps1`：**11/11 PASS**（Prettier、ESLint 0 error/1 既有 warning、tsc、Bun 355 tests/777 expects、Vite build、rustfmt、clippy -D warnings、cargo test 701 passed/3 ignored、Android aarch64 check、Gradle JVM 63/0）。
- 发版（2026-12-30）：用户确认“都弄好了就更”，按 4.6 发布（PR #59、tag `v4.6`、Release id `503503217`），Windows/Android 双端均已覆盖安装并验证；本轮未做 24 小时浸泡（用户明确要求立即更新），其余全量回归、真机安装、媒体键暂停/恢复、前后台收发链路与 PC 负载优先级验证均通过。
- 未来继续改动时仍遵守：每个修复先有复现用例 + 相邻路径回归；不攒出真实 bug 不轻易发版；发版前跑 `run-full-regression.ps1 -StrictClean`、PC 满载 30 秒、手机真机与浸泡。

### 4.6.1 热修复（2026-12-30）

- **4.6 发布后用户反馈**：麦克风没声，起止提示音也没有，但电脑→手机音频播放正常。
- **根因（重构引入）**：Phase 1 新拆的 `AutoMicDemandListener.ensureRunning()` 在 `DatagramSocket(null).apply { bind(InetSocketAddress(..., port)) }` 中，未限定的 `port` 被 `DatagramSocket.getPort()` 遮蔽；socket 未绑定时返回 `-1`，`InetSocketAddress` 抛 `IllegalArgumentException: port out of range:-1`，监听线程启动即退出。手机收不到 PC `micDemand` 信标 → 不启自动麦、不播提示音；播放链路无关所以正常。
- **修复**：`apply` 外先 `val listenPort = port`，绑定与监听日志用 `listenPort`；审计 `AutoMicCoordinator`/`MicrophoneCuePlayer`/`MicrophoneMediaVolume`/`AutoMicState` 其余 `apply`/`also`/`run` 作用域无同类遮蔽。新增真实 UDP 绑定收包回归测试 `listenerActuallyBindsAndDeliversDemandBeacon`，并在 `build.gradle.kts` 用 `isReturnDefaultValues = true` + `org.json:json:20240303` 让 JVM 单测真正执行 listener 的 `Log`/`JSONObject`；Gradle JVM **64 tests / 0 failed**。
- **教训/新门禁**：只测纯函数 `parseBeacon`/`acceptsTarget` 无法发现 socket 绑定与线程启动失败——凡“监听/连接/绑定/线程启动”类重构，必须带真实 socket/端口级复现测试；Kotlin 在嵌套 `apply`/`also`/`run` 里引用与接收者成员同名的局部/字段，一律先在外层捕获或显式 `this@Outer.port`。每个 phase 的验证除单测外要覆盖“组件创建→启动线程→实际收包/回调”的整条路径。
- **发版与验证**：PR #61 squash 合并 main `7858a23434e797eee4547b981ebc5a38cd2fdfb4`；annotated tag `v4.6.1`（`e8753a9d9e920485ac069c8bf238eb179e2827dd`）；Release id `503576236` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6.1`。全量回归 `-StrictClean` **11/11 PASS**；真机（Xiaomi 13 Ultra + 小米 AI 眼镜）实测 `Auto microphone listening on UDP 17879`、真实 CABLE Output 需求 → `Mic cue ready ok=true ms=820 peakDb=-37.9` → PC ReverseMic 鉴权并连接 VB-Audio Virtual Cable → 结束后 `Mic cue stopped ok=true ms=220 peakDb=-40.9`，A2DP 自动恢复；Windows 4.6.1 静默覆盖安装（SHA256 与 portable 一致，`AboveNormal`，`AudioSend` 200 packets/s、`expired_recv_frames=0`）；Android 4.6.1 `versionCode=4006001` 已覆盖安装。归档 `Downloads\doubao\AudioGo\4.6.1\`，旧 `4.6\` 已删。

### 4.6.2 热修复（2026-12-30）

- **用户反馈**：电脑重启后手机 AudioGo 自动暂停；用户明确要求“不要自动暂停，音频全天开着，只有断 Wi-Fi 才关”。
- **根因**：PC 重启导致播放链路断开 → `connectionController.linkLost()` 无条件 `kill_playback()` → Rust 把服务同步为 `Paused` → Android 释放音频焦点/wake/multicast/Wi-Fi 锁并显示“已暂停”；虽有 `auto_resume_pending`，锁屏下锁已释放容易被 CPU 休眠拖住。Presence 心跳超时（30s）也会直接 `killPlayback()` 并报错。
- **修复**：把“电脑掉线”和“Wi-Fi 离开”拆成两个语义——新增 `PlaybackState::Reconnecting` + `enter_pc_reconnect`；PC-only 掉线只拆失效会话，保留唤醒/组播/Wi-Fi 锁与 PLAYING MediaSession，通知显示“正在自动重连…”，不抢音频焦点；电脑回来后 Presence 自动恢复（锁屏也生效）。只有 `NetworkController` 的 `wifiAvailable=false` 分支才走 `kill_playback()` 进入 PAUSED/dormant；Playing/Connected 的 Presence 心跳超时也改走热重连。热重连期间手动暂停由 `stop_audio_playback` 清 `auto_resume_pending` 并同步 PAUSED。
- **验证**：Rust 新增 2 项热重连单测（自动恢复、显式暂停取消恢复）；Kotlin 归约测试覆盖 `SYNC_RECONNECTING`；TS 新增 PC/Wi-Fi link-loss、streamer-timeout、network-controller 回归；全量回归 `-StrictClean` **11/11 PASS**（bun 359 tests/795 expects、cargo test 703 passed/3 ignored、Gradle JVM 64/0、clippy/Android check/前端检查通过）；Windows 4.6.2 静默更新成功；Android 4.6.2 已通过 USB `adb install -r` 覆盖安装（versionCode 4006002）并真机实测：PC 退出时日志 `SYNC_RECONNECTING`、MediaSession PLAYING、前台服务保持、仅放弃音频焦点；锁屏 `Dozing` 后重启 PC 自动 `Auto-resume` → `SYNC_PLAYING`，PC `Session started target=192.168.0.26`、200 packets/s、过期帧 0，全程未点亮屏幕。
- **发布**：PR #63 合并 main `c065902f21c7e83a8aed26d80e639544891ffb92`，tag `v4.6.2`（`ac8c1e48a906b53a931c66b8e86e755ff9f6f42f`），Release id `503681913`；归档 `Downloads\doubao\AudioGo\4.6.2\`。

### Phase 3（已按范围收口）

- 每个 phase 均跑 `gradle :app:testUniversalDebugUnitTest` + Android Kotlin 编译；收口时已跑全量回归 11/11。
- 发版前门禁保留到未来发版时：PC 8 核满载 30 秒冲击（0 过期帧/队列深度 ≤1）+ 手机真机真实链路脚本（后台/通知栏/媒体卡/眼镜/自动麦）+ 至少 24 小时浸泡；全部通过才发版。
- 每个修复必须带“复现用例 + 相邻路径影响检查”；禁止再出现“改一处、立刻发一版”。

## 操作约束

- 历史阶段约束（4.6 发版前）：不动用户电脑上的 4.5 安装版与正在使用的手机 App；只在本地源码分支开发；不改远程 main、不打 tag、不发 Release，直到重构验收完成并由用户确认进入发版。
- 4.6 已由用户确认“都弄好了就更”完成发版；后续重构仍先在本地分支做，全量回归通过后再进入发版。
- 每阶段独立提交，提交信息写清“职责拆分/无行为变化/测试结果”。