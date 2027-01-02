# AudioGo 4.14 发布说明

## 2027-01-02（第七十四轮）— 4.14：根治停麦后偶发无声（旧音量静音 + A2DP 恢复 hold 泄漏）

**背景**

4.13 使用中偶发突然无声，点一下麦克风说几句再退出就恢复。电脑端日志显示 20:10:37 最后一次麦克风握手仅 94 ms（明显走了内置麦 fallback），之后到 20:57:01 之间推流一直健康（约 200 包/秒、34 KB/s），但电脑端没有任何新的 `/ws upgrade`：说明不是电脑采集静音，而是 Android 侧把 Rust 进程级输出门控关掉后没有打开，同时把后续输出路由重建也挡在 hold 后面。

**根因**

- 旧实现混用两套静音：蓝牙麦用 Rust 原生门控 `OUTPUT_SILENCE_FOR_MIC`，内置麦 fallback 却改系统 `STREAM_MUSIC=0`；HyperOS 按输出设备分桶存音量，内置麦 fallback 改系统音量有把真实 A2DP 桶留 0 的风险，恢复线程又多阶段、状态全局。
- `MicrophoneMediaVolume` 的 A2DP 恢复 hold 是独立静态全局：新一次内置麦 capture 启动时 `cancelPendingA2dpBounceForNewCapture()` 取消了 20 s 安全释放 runnable，却没有释放 hold；内置麦 fallback 不重新安排释放，hold 永久卡 true。之后任意 A2DP 路由回调走到 `scheduleOutputDeviceCheck` 的 `if (mediaRestoreHeld) muteMediaForA2dpRebuild(...)`，再次关闭原生输出门控且没有任何剩余定时器会打开，直到下一次蓝牙麦开始/结束才恢复。
- 另有几条同源漏洞：A2DP profile verify 连续失败没有兜底（等到 20 s 超时）；hold 被路由回调/中途断麦路径获取时没有统一计时与超时；hold 期间被 defer 的路由重建在 hold 释放后不会补发；门控 CLOSE/OPEN 与 `onDestroy` 无锁竞态；`restoreMediaAfterA2dpRebuild` 提交 OPEN 失败时仍清掉标志。

**改动内容**

- **彻底移除系统 `STREAM_MUSIC` 静音/恢复链路**（删除 `MicrophoneMediaVolume.kt`、`MediaVolumeRestorePolicy.kt` 及旧测试）：所有麦路线（蓝牙/内置 fallback）统一在每次 capture 开始时只关闭 AudioGo 原生输出门控（`OUTPUT_SILENCE_FOR_MIC`），静音 AudioGo 自己的输出样本，不碰其他 App 音量，不再需要多阶段系统音量恢复线程。
- **A2DP 恢复 hold 按 capture generation 隔离**（新增 `A2dpRecoveryHold.kt`）：只有当前 capture 代才能持有/查询/按代释放 hold；新 capture 启动、capture 无蓝牙路线结束、`onDestroy`、新 service `onCreate` 都会显式释放/复位；旧 worker 迟到回调无法污染新 capture。
- **统一 hold 获取入口 `acquireA2dpRecoveryHold()`**：每次获取都关闭门控、记录开始时间、安排 20 s 安全释放；清理开始、路由释放、profile 重连、legacy bounce 所有路径复用，不再存在“只 hold 不安排超时”的入口。
- **验证失败与超时都有兜底**：A2DP profile verify 连续失败立即走 fallback（重建当前路由 + 1.2 s 释放），不再死等 20 s；legacy post-mic verify 连续失败和等待超时同样安排重建与释放。
- **hold 期间 defer 的路由重建在释放后补发**（`outputRouteDeferredByHold` / `flushDeferredOutputRouteCheckAfterHold`），避免门控打开了但推流还留在旧路由/旧轨道。
- **门控可靠性与生命周期**：`outputGateClosedForMic` 加锁/`@Volatile`，`submitOutputGate` 与 `onDestroy` 串行；OPEN 提交失败保留标志等待重试；service 创建时向 Rust 补发一次 `OUTPUT_UNMUTE_AFTER_MIC` 清理同进程旧实例残留状态；主线程新增输出门控看门狗，强制“门控关闭只能属于正在进行的 capture 或 25 s 上限内的当前代 hold”，超时自动释放并开门，避免再次出现永久无声。
- **日志/命名清理**：旧 `Media volume`/蓝牙专用门控文案改为 mic 通用表述。
- **版本**：内部 `4.14.0`，对外 `4.14`；Android `versionName=4.14` / `versionCode=4014000`；协议与 4.13 兼容。

**测试与全量回归**

- 新增 `A2dpRecoveryHoldTest`：3 个 JVM 单测（按代隔离、旧代不能释放新代 hold、匹配/无条件释放）。
- 全量回归 `run-full-regression.ps1 -StrictClean`（HEAD `48e70e0`，工作树 clean）**PASS**：Prettier；ESLint 0 error / 1 既有 warning；TypeScript；Bun 364 tests / 808 expects；Vite build；rustfmt；clippy `-D warnings`；cargo workspace **710 passed / 0 failed / 3 ignored**；Android aarch64 cargo check；Gradle JVM **81 tests / 0 failures**。
- **Android 真机复测状态**：本轮完成时手机未连接电脑（`adb devices` 为空），4.14 APK 已构建并归档，尚未覆盖安装和真机复测；需等 USB 可用后补装 4.14 验证停麦/内置麦 fallback 后无声不再出现。

**Windows 验证（4.14.0）**

- `AudioGo-4.14-Setup.exe /S` exit=0；安装 `C:\Program Files\Audio-Go\Audio-Go.exe` 8,935,424 B，SHA256 `A937E89CE2DC8851305A214662BD4A990DA4173DD2FDC6088E96EF2FEE24B880`，FileVersion/ProductVersion `4.14.0`；静默启动后 5 秒内手机 4.13 自动重连，日志 `[AudioSend] Window` 198–202 packets/s、33.7–34.2 KB/s、`expired_recv_frames=0`、`max_queue_depth=1`。

**产物与校验**

| 文件 | 大小 | SHA256 |
| --- | ---: | --- |
| `AudioGo-4.14-Setup.exe` | 3,577,309 B | `31FED6F4C679CE8974639B32BE781CBAB92AEB8BDF6A729974F3A37881BBEE7C` |
| `AudioGo-4.14-portable.exe` | 8,935,424 B | `A937E89CE2DC8851305A214662BD4A990DA4173DD2FDC6088E96EF2FEE24B880` |
| `AudioGo-4.14-android-arm64.apk` | 19,670,996 B | `664FCDE8D39B310AB6BA3F1EF4D7EEC2E6C633DA9A142E5F1DAD2828C0002BEF` |

APK 签名证书：`CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`（SHA-256 `16c13d02ee02964a56ee0cbdbf14c9d9d3c204f1a342e6fb87fc041030a4863b`）。归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.14\`。

**发布**

- 代码 PR：#83（聚合 `CI` success）squash 合并 main `fe94bf6bcf976bf5762ca9e5563101c9658333df`。
- GitHub Release：id `507671434` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.14`（draft=false，prerelease=false，latest；三资产 API digest 与本地 SHA256 一致）；annotated tag `v4.14`（tag object `4168bc90305042e85f6b38dcb37d448c5b6f65f7`）；docs PR 另提。
- 已知/未覆盖：Android 4.14 APK 尚未真机覆盖安装验证（本轮连接 USB 的手机不在电脑上，`adb devices` 为空）；已通过全量自动回归和 81 个 JVM 单测，待 USB 可用后补装并实测停麦、内置麦 fallback、A2DP 恢复链路。
