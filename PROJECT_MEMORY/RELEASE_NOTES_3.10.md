# AudioGo 3.10 发布说明

发布日期：2026-12-28

> 修复自动麦克风采集蓝牙眼镜时，Android 把正在播放的 AudioGo 声音改路由到通话窄带 SCO，导致整段麦克风使用期间声音断断续续、像被过度降噪掩盖的问题。

## 问题定性

不是错觉，也不是网络丢包。2026-12-28 夜间（02:08–02:15）和中午（12:25）两轮现场日志交叉证实：

- `02:08:26.869` AudioGo 自动麦启动后立即 `AS.AudioService: setMode(mode=3, caller=com.apir.gemacast)`，随后握手 SCO。
- `02:08:27.001` AudioPolicy 把 AudioGo 正在播放的 primary output 从 `BLUETOOTH_A2DP` 改成 `EARPIECE`；`02:08:27.739` 改成 `BLUETOOTH_SCO_HEADSET`；`02:08:27.844` `AudioTrack onAudioDeviceUpdate ... AUDIO_DEVICE_OUT_BLUETOOTH_SCO_HEADSET`。
- 系统没有暂停 AudioGo 的播放轨，而是把它改路由到通话通道。3.9 只在**停麦清理**阶段才关闭原生输出硬闸（`AudioGo output gate CLOSED (command=OUTPUT_SILENCE_FOR_MIC)` 到 `02:09:43.213` 才出现），整个采集期间播放轨仍持续把声音送到 SCO 通话路径，用户听到的就是窄带、强降噪、断断续续的声音。
- 夜间 `02:08:26–02:09:43`、`02:14:14–02:14:21`、`02:14:43–02:15:35` 三轮均如此；中午 `12:25:25–12:25:46` 再次复现（AutoMic 18.5 s 对应一条语音输入），停麦后 `12:25:44.9` 起连续 gate CLOSED、`12:25:45.735 Restart session`、`12:25:46.375` gate OPEN，新 Oboe 流与首包后约 3.5 s 静音，合起来就是“断断续续 + 像被过度降噪把声音掩盖”。
- 网络与本机降噪已排除：手机 `AudioReceive` 全程约 200 datagrams/s、`observed_sequence_loss_percent=0.0`、missing/reordered/queue drops 全 0、最大交付间隔 11–14 ms；PC `AudioSend` `expired_recv_frames=0 / send_errors=0`；`makeup_gain.rs` 是 boost-only 增益不是噪声门；Windows `UserDuckingPreference=3`（通信不自动闪避）。
- 夜间 `02:07:11` 的 `com.miui.voiceassist` 电源键长按与 TTS 仅发生一次，当时音频持续 Opus、无 setMode/SCO 切换；02:08–02:15 的所有通信模式切换均属于 AudioGo AutoMic。

## 修复

- 位置：`gemacast-mobile/src-tauri/gen/android/app/src/main/java/com/apir/gemacast/MicrophoneCapture.kt`、`GemaCastService.kt`。
- `MicrophoneCapture` 新增 `onBluetoothCaptureStarting` / `onBluetoothCaptureAborted` 回调。在 `activateBluetoothRoute()`（随后设置 `MODE_IN_COMMUNICATION`）之前，先调用 `onBluetoothCaptureStarting()`。
- `GemaCastService.silenceOutputForBluetoothMic()` 在采集线程上把 `OUTPUT_SILENCE_FOR_MIC` 交给单线程 FIFO `outputGateExecutor` 并等待命令真正发出（最多 80 ms），保证原生输出硬闸在 `setMode(mode=3)` 之前关闭，消除线程调度竞态。
- 蓝牙握手失败、握手期间停止或回退内置麦时，`captureLoop` 的 outer finally 发现 `bluetoothGateRequested && !hadBluetoothRoute` 且未被新采集取代，就调用 `onBluetoothCaptureAborted`；服务侧在 generation 匹配时调用 `restoreMediaAfterA2dpRebuild("Bluetooth route not active at capture end")` 开闸，避免硬闸永久关闭。
- 蓝牙路由真实激活后的结束仍走原有 cleanup：提前重连 A2DP profile、等待真实 A2DP 路由、重建输出流、verify 通过后开闸；停麦恢复时长保持 2–3.5 秒量级。

## 验证

- **真机（3.10，Xiaomi 13 Ultra `b53cde2a`，13:30 合成 AutoMic，后台无 WebView）**：
  - `13:30:21.888` `PC microphone demand -> auto capture started`
  - `21.890` `AudioGo output gate CLOSED before Bluetooth SCO handshake (sent=true)`；原生 IPC `05:30:21.890368Z AudioGo output gate CLOSED (command=OUTPUT_SILENCE_FOR_MIC)`
  - `21.894` `AS.AudioService: setMode(mode=3, pid=8937, caller=com.apir.gemacast)`（硬闸关闭 4 ms 后才进入通信模式）
  - `22.454` `AudioTrack onAudioDeviceUpdate ... deviceType:AUDIO_DEVICE_OUT_EARPIECE`（改路由发生在硬闸关闭 564 ms 后）
  - `22.835` `AudioTrack onAudioDeviceUpdate ... deviceType:AUDIO_DEVICE_OUT_BLUETOOTH_SCO_HEADSET`（硬闸关闭 945 ms 后）
  - `24.887` `Bluetooth post-capture cleanup starting` → `25.037/25.048` 旧轨仍在 SCO 但硬闸保持关闭 → `26.792` AudioTrack 新轨 `AUDIO_DEVICE_OUT_BLUETOOTH_A2DP` → `27.072` `Restart session` → `27.230` `AudioGo output gate OPEN` → `27.607` `First audio packet received` → `28.524` `A2DP profile verify ok=true ... mediaVol=30 muted=false`
  - 采集及恢复期间 `AudioReceive`：200–202 datagrams/s、`observed_sequence_missing=0`、`observed_sequence_loss_percent=0.0`、`window_queue_drops=0`、`max_delivery_gap_us` 11.98–13.96 ms。
- **12:52 真实音频在场时**（同逻辑构建）：PC `AudioSend` 200 packets/33,900–34,000 bytes（非静音）；`12:52:18.121` 硬闸关闭 → `18.623` AudioTrack 改到 `EARPIECE` → `18.978` 改到 `SCO_HEADSET` → `21.110` 停麦清理 → `23.470` 开闸 → `23.847` 首包。确认改路由不依赖源端是否有声音，硬闸覆盖整个 SCO 使用时段。
- 方向锁复查：`accelerometer_rotation=0 / user_rotation=0 / cmd window user-rotation lock 0`。
- 安装的 APK 校验：`versionName=3.10`、`versionCode=3010000`，release 签名 `CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`，内含 `assets/index.html` + hashed bundle + `lib/arm64-v8a/libgemacast_mobile_lib.so` + `libc++_shared.so`。
- 全量回归 `_tools\run-full-regression.ps1`：**11/11 PASS**（Prettier、ESLint 0 error/1 warning、tsc、bun 355 tests/777 expects、Vite 生产构建、cargo fmt、clippy `-D warnings`、cargo test 705 passed/3 ignored、Android aarch64 check、Gradle JVM 单测 33 passed/0 failed）。
- Windows 端构建：成功，`AudioGo-3.10-portable.exe` 文件版本 `3.10.0`，NSIS `DisplayVersion=3.10`。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-3.10-Setup.exe` | 4,800,325 B | `D5670D99D7C5B5D97EEFC4170F16AF98D9B279A6FB2A250B755A969E9B218B1B` |
| `AudioGo-3.10-portable.exe` | 11,917,824 B | `11FB565E6D06B2F1709C2F1EE5DEB20B8BDA7B3C2EE196286E50FDBB98F19A1F` |
| `AudioGo-3.10-android-arm64.apk` | 19,857,200 B | `F31E7617B6A9376C4C79A1AC76664903493CACB51CDF1E61A7F5F5F9CF4017FE` |

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.10`

## 已知边界

- 若其他应用（例如小爱同学单独调用眼镜麦克风）自行抢占 SCO 而不经过 AudioGo 自动麦，AudioGo 没有加“外部 SCO 卡住自动重建 A2DP”的看门狗；本轮只验证并修复 AudioGo 自己的自动麦路径。