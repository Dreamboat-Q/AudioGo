# AudioGo 4.8 发布说明

发布日期：2026-12-31

> **修复**：电脑保持静音但音量滑块开小后，主播不说话时游戏背景音一断一断、像有噪声门；根因是发送端 makeup gain 与编码器、播放端抖动缓冲把“小声但仍在播”的节目音当成静音丢弃。现在低于 −66 dBFS 的安静段落仍乘以当前增益，编码器只对精确数字零发静音标记，抖动缓冲的静音线降到 −86 dBFS。

## 问题根因

- **现场日志证据**：PC 输出端点 `level:0.10078437`、`muted:true`（用户一直保持电脑静音、滑块约 10%），经典 WASAPI 回环采集已按滑块缩到 −20 dB；启动时 `Auto makeup gain 21.6~24.1 dB`。4.7 日志在 16:03:13 UTC 出现 `packets=200 bytes=1800`（200×9 字节全部是 `FORMAT_SILENCE` 纯零标记）；重启前最后 1200 个 1 秒窗口里 705 个 `bytes<=2500`，末尾样本为 `1800/1800/1800/1800/1782/1818`，正是 packets×9 的整秒全静音标记。
- **发送端噪声门**：`AutoMakeupGain::process` 在帧 RMS 低于 `SILENCE_RMS=0.0005`（−66 dBFS）时提前 `return self.gain`，既不更新包络也不把当前增益乘到采样上。安静游戏床因此比人声少掉整个 +21.6~24.1 dB 的补偿，形成“低于某 dB 就不播”的听感。
- **编码器按 dBFS 丢声音**：`AudioFrameEncoder` 在帧 RMS 低于 `0.0001`（−80 dBFS）时把整帧替换成 1 字节 `FORMAT_SILENCE`，手机解出纯零；连续 5 秒还会触发 `SourceIdleDetector` 挂起/恢复，造成断续。
- **抖动缓冲静音线过高**：`jitter::consts::SILENCE_RMS` 原为 `0.005`（−46 dBFS），仍可听的安静背景会被用于静音快进整包丢弃、补零生长和 VAD 相关性旁路，网络抖动时背景出现断点。

## 修复内容

- **增益与包络解耦**（`gemacast-core/src/stream/streamer/makeup_gain.rs`）：`SILENCE_RMS` 改为 `ENVELOPE_HOLD_RMS=0.0005`，只冻结电平测量防泵动，**每一帧（含安静帧）都乘当前增益**；新增 `INIT_FLOOR_RMS=1e-6`（−120 dBFS）仅跳过数字零，安静开场也能用 200 ms 均值直接建立增益；首帧估计逻辑与既有 slew/deadband/峰值保护保持不变。
- **编码器只对数字零发标记**（`gemacast-core/src/stream/streamer/encode.rs`）：`is_silence = rms <= 0.0`，任何非零样本都走 Opus/未压缩正常编码，不再按 dBFS 阈值替换成静音标记，不误触发播放端 source-idle。
- **抖动缓冲静音线降到真静音**（`gemacast-core/src/jitter/consts.rs`）：`SILENCE_RMS` 从 `0.005`（−46 dBFS）降至 `0.00005`（−86 dBFS）；安静节目不再走静音快进丢包/补零，VAD 相关性旁路只对真静音生效；同步更新 `manager.rs`/`timescale.rs`/`decoder.rs` 注释。
- **新增回归测试**：发送端端到端测试 `low_volume_quiet_background_is_transmitted_instead_of_marked_silent` 模拟 10% 滑块后的安静背景（幅度 0.0001），断言收到当前增益且最终编码为 `FORMAT_OPUS`；另有 `quiet_background_receives_the_active_gain_without_moving_the_envelope`、`digital_silence_is_not_amplified_or_measured`、编码器“非零样本不标记静音”、抖动缓冲 `quiet_program_should_keep_the_correlation_gate`。
- 版本升到内部 `4.8.0` / 对外 `4.8`（version.txt、Cargo workspace、manifest、package.json、tauri.conf.json、NSIS DisplayVersion）；协议不变，与 4.7 兼容。

## 验证

- **全量回归**：`run-full-regression.ps1 -StrictClean` **11/11 PASS**（commit `4788483`，working tree clean）——Prettier；ESLint 0 error/1 既有 warning；tsc；bun **364 pass / 808 expects**；Vite build；rustfmt；clippy `-D warnings`；cargo test **707 passed / 0 failed / 3 ignored**（504+111+92，较 4.7 新增 4 项）；Android aarch64 cargo check；Gradle JVM **69 tests / 0 failed**。
- **Windows 4.8 构建与安装**：`AudioGo-4.8-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.8.0`，SHA256 与便携版一致；启动后 PID 17852、`PriorityClass=AboveNormal`，`HKCU Run` 自启保留。
- **Windows 4.8 现场低音量验证**（电脑保持静音、系统滑块 5.6%–10%，比 4.7 采证时更低）：手机连接后 `[Capture] Auto makeup gain 24.1 dB`；重启后 1 秒 `[AudioSend] Window` **0 个全静音标记窗口**（`bytes == packets×9`），最低 `bytes=2400`（200 包×12 B，为 Opus 3 字节静音帧而非 9 字节 `FORMAT_SILENCE` 标记），其余多为 33–34 KB/s；浏览器播放期间在 5.6% 滑块下仍抓到完整 34,000 B/秒窗口，不再出现 4.7 的 `1800/1782/1818` 整秒纯零标记窗。
- **Android 4.8 构建与真机安装**：`AudioGo-4.8-android-arm64.apk` 19,670,904 B，`versionCode=4008000` / `versionName=4.8`；release 签名 `CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`；包内含 `assets/index.html`、hashed JS、`libgemacast_mobile_lib.so`（与 release .so 逐字节一致）与 `libc++_shared.so`。Xiaomi 13 Ultra `b53cde2a` 通过 `adb install -r` 覆盖升级，`dumpsys package` 确认 `versionCode=4008000 / versionName=4.8`；启动后自动重连，MediaSession `PLAYING`，回到桌面后 `GemaCastService` 前台 `types=0x00000082` 保持；4.8 手机日志 `[AudioReceive] Window` 收到完整 34,000 B/秒窗口，`observed_sequence_missing=0`、`observed_sequence_loss_percent=0.0`、`window_queue_drops=0`、最大交付间隔 16.7 ms，期间 PC 现场滑块 5.6% 且系统静音。

## 发布资产

| 文件 | 大小 | SHA256 |
| ---- | ---- | ------ |
| `AudioGo-4.8-Setup.exe` | 3,576,348 B | `88E997449DF45247594BC071AD75E1EAB15821C369C9153F4BD2824A6503B9AF` |
| `AudioGo-4.8-portable.exe` | 8,933,376 B | `E78EE581E70436A95B656CAB7E82FECBE04C8DC5C47F65E8AF91123CAEE46E8D` |
| `AudioGo-4.8-android-arm64.apk` | 19,670,904 B | `5521F24F00E5D04AE8EA1310971F613D643B0D0EE37D452D76654C1061AF5C0C` |

归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.8\`。

GitHub：PR #69 squash 合并 main `1b2f58e82e5180d8ede36beb17be5058ef0ce609`；annotated tag `v4.8`（tag object `0ebf7f13783c0376bdf9d0b89b08b16988a55892`）；公开 Release id `504229574` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.8`。
