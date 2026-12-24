# AudioGo 3.7.1

发布时间：2026-12-25

这是 AudioGo 自 v1.4.7 以来第一次同步到 GitHub 的正式版本，包含 1.4.8 → 3.7.1 的全部改动。Windows 端与 Android 端统一为 3.7.1。

## 本版重点（3.3 → 3.7.1）

### 停麦后不再从手机扬声器漏声

- 3.3/3.4 曾尝试在停麦时保持系统媒体静音或切到扬声器桶音量 0；真机日志证明 HyperOS 4 按输出设备分开保存 `STREAM_MUSIC`，旧播放轨改路由到扬声器时仍会按扬声器自己的音量（约 70）放出约半秒声音；3.5 的 `ADJUST_MUTE` 也会被系统在设备切换后自动解除并误静音其他 App，已废弃。
- 3.6 改为在 Rust/Oboe 播放链路加**输出硬闸**：`stream.rs` 增加进程级 `OUTPUT_FORCED_SILENCED`，闸门关闭时渲染回调清空抖动缓冲并只输出纯 0；手机端通过 IPC 指令 `OUTPUT_SILENCE_FOR_MIC` / `OUTPUT_UNMUTE_AFTER_MIC` 控制，停麦 cleanup 一开始就关闸，等 A2DP 路由校验通过后再开闸，全程不再改系统媒体音量。
- 真机（Xiaomi 13 Ultra）日志确认：停麦清理时旧 `AudioTrack` 被 AudioPolicy 改路由到 `SPEAKER` 的整个窗口内闸门保持关闭，新 Oboe 流在 A2DP 上启动时仍未放行，校验通过后才打开。眼镜未断联也听不到手机外放。

### 缩短停麦到重新出声的等待

- 3.7/3.7.1 在 A2DP 路由就绪并请求重建输出后约 300 ms 提前开闸（不再固定等 1.6 秒 profile verify）；verify 仍保留作安全确认，若 A2DP 中途被系统移除则立即重新关闸。
- 路由轮询间隔 80 → 40 ms；`scheduleOutputDeviceCheck` 合并重复的 `getDevices` 查询。
- 修复启动瞬间 `isRunning=false` 时取消 A2DP 重连、导致输出闸门干等 20 秒安全超时的问题。
- 实测：3.7 探针三次为 2.86 s / 3.61 s（HyperOS 自身把 A2DP 设备移除约 1.2 秒后再重列）/ 2.90 s；3.7.1 真实停麦周期 3.37 s（同样遇到系统 A2DP 二次掉线），其中从 A2DP 路由就绪到 `Prebuffer complete` 仅 0.53 s（3.6 同一段约 1.63 s）。没有系统蓝牙二次掉线时恢复在两秒多，接近历史最好水平；二次掉线期间保持关闸，不会为了快而重新漏声。

## 1.4.8 → 3.2 的主要变化

- **自动麦克风更稳**：修复让麦（本地录音抢占）时开始提示音循环重播、SCO/TCP 反复重建的问题；每个采集会话最多响一次开始音，让麦重试改为 800 → 1600 → 3200 → 4000 ms 指数退避（3.2）。
- **停麦后眼镜无声修复**：停麦时主动重连 A2DP profile 并等待真实 A2DP 路由后再重建 Oboe 输出，修复 SCO→A2DP 后眼镜偶发无声（3.0/3.1）。
- **停麦恢复提速**：结束提示音缩短到 220 ms；提前在提示音开始前启动 A2DP 重连；修复强制重建被设备回调覆盖的竞态；磁贴冷启动并发点击合并（3.1）。
- **媒体键/磁贴恢复**：暂停过夜后眼镜双击无响应——休眠暂停时若眼镜重新接入或锁屏且无其他 App 出声，播放 120 ms 全零静音重新登记为最近播放 App，夺回媒体键；磁贴在暂停态可正常恢复（3.0）。
- **麦克风前端收敛**：去掉持久化学习增益和双级 AGC，改为固定 EQ + 单级慢速 per-utterance 电平控制（目标 -22 dBFS，-3 dBFS 限幅），避免轻声后突响削波；4 kHz 以上不额外衰减（3.0）。
- **提示音与快速重开**：开始 13 上滑 / 结束 12 下滑，提示音音量统一降低；快速重开麦时旧采集的 A2DP 恢复不再抢新采集的路由（2.5–2.9）。
- **自动待命与提示音**：2.1–2.4 补齐开机自启、后台前台服务、Android 14+ 麦克风前台服务类型、自动麦克风待命通知与提示音稳定化；1.4.8 的自适应调音和初版提示音已被后续版本取代。

## 验证

- 3.7.1 最终 APK：`AudioGo-3.7.1-android-arm64.apk`，19,807,188 B，versionName `3.7` / versionCode `3007001`，release 签名 `CN=AudioGo`，SHA256 `559B5F9A46887CF49BD740EF420E57C3FDC2DE80A8487D5F4EC3C6A56703C923`。
- 3.7.1 真机日志：`_tools/audit-glasses/phonespk371-real.log`（停麦 21:18:13.030 → A2DP 路由就绪 15.875 → Output route check 15.949 → Restart 16.106 → Oboe Stream opened 16.140 → early gate OPEN 16.252 → Prebuffer complete 16.403）。
- 3.7 探针日志：`phonespk37-test.log`、`phonespk37b-test.log`、`phonespk37c-test.log`。
- 3.6 对照日志：`phonespk36c-test.log`（停麦 20:53:39.391 → 43.721 Prebuffer complete，共 4.31 s）。
- 前端 typecheck 通过、`bun test` 355 pass / 0 fail；Android JVM 单测 23 tests / 0 failures；Windows 3.7.1 安装包与便携版重新构建。

## 发布资产

- `AudioGo-3.7.1-Setup.exe` — Windows x64 安装程序（含反向外接麦克风 CABLE Input 失效自动重开修复）
- `AudioGo-3.7.1-portable.exe` — Windows x64 便携版
- `AudioGo-3.7.1-android-arm64.apk` — Android 8.0+ ARM64，覆盖安装需与此前 AudioGo 使用同一发布签名

## 已知限制

- 蓝牙经典 A2DP 与 HFP/SCO 不能同时工作，开麦期间媒体必然暂停；停麦后恢复时间主要取决于 HyperOS/蓝牙 A2DP 重新握手，二次掉线时约 3.3–3.6 秒，无法在 App 层安全跳过。
- 眼镜 HFP 麦克风仍是窄带通道，识别率受硬件/协议限制。