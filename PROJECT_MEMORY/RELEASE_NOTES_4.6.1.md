# AudioGo 4.6.1 发布说明

发布日期：2026-12-30

> **紧急修复**：4.6 自动麦克风监听启动即退出，导致电脑端应用（如微信语音/输入法）使用虚拟麦克风时，手机没有开始采集、起止提示音也不响，但电脑→手机音频播放正常。

## 问题根因

- 4.6 基础重构把 UDP 自动麦发现监听拆成 `AutoMicDemandListener`，构造参数叫 `port`。
- `ensureRunning()` 里写成 `DatagramSocket(null).apply { bind(InetSocketAddress(..., port)) }`；在 `apply` 作用域内，未限定的 `port` 被接收者 `DatagramSocket.getPort()` 遮蔽。socket 尚未 `bind` 时它返回 `-1`，`InetSocketAddress` 抛出 `IllegalArgumentException: port out of range:-1`，监听线程启动即退出。
- 于是手机收不到 PC 的 `micDemand` 信标：不进入自动麦克风采集，不播放起止提示音，也不建立 17878 反向麦连接；音频播放链路不受影响。
- 原单测只覆盖 `parseBeacon`/`acceptsTarget` 纯函数，没有真正创建 socket 绑定端口收包，所以没在发版前拦住——这是重构测试盲区，已补上真实 socket 回归测试。

## 修复内容

- **`AutoMicDemandListener.ensureRunning()`**：在 `apply` 外捕获 `val listenPort = port`，用 `listenPort` 绑定 `0.0.0.0` UDP 端口并打印监听日志；不再受 `DatagramSocket.port` 遮蔽。
- **回归测试 `listenerActuallyBindsAndDeliversDemandBeacon`**：为本机临时端口创建监听器，通过真实 UDP socket 发送 `micDemand` 信标并断言回调收到 `in_use=true`；修复前此测试因 `-1` 必然失败。
- **JVM 单测环境**：`testOptions { unitTests.isReturnDefaultValues = true }` + `testImplementation("org.json:json:20240303")`，让监听器里的 `Log` 与 `org.json.JSONObject` 能在本地单测真正执行。
- **其余不动**：4.6 的提示音、媒体静音、自动麦状态机重构和 PC 端 4.5/4.6 音频线程修复保持不变；协议与 4.5/4.6 兼容，可混连。
- 版本：内部/PC `4.6.1`，Android `versionCode=4006001`、显示版本按既有规则保持 `4.6`（两位公开版本）。

## 验证

- **Gradle JVM 单测**：**64 tests / 0 failed / 0 skipped**（新增真实 UDP 绑定收包用例）。
- **手机修复前证据**：4.6 日志 `Auto microphone armed ...` 紧接 `Auto microphone listener stopped: IllegalArgumentException: port out of range:-1`，之后无 `listening on UDP 17879`，电脑端 `micDemand` 信标无人接收。
- **手机修复后真机实测（Xiaomi 13 Ultra `b53cde2a`，蓝牙眼镜 Xiaomi AI Glasses 84D0）**：
  - 启动即打印 `Auto microphone listening on UDP 17879` 与 `Auto microphone armed`，无异常。
  - 用 `mic_demand_winmm.ps1 -Seconds 3` 真实占用电脑 CABLE Output 触发需求：`PC microphone demand -> auto capture started (192.168.0.45:17878)`；`Bluetooth SCO active`；`Microphone link authenticated before recorder start`；**`Mic cue ready usage=voice cue=13 bluetoothCall=true ok=true ms=820 peakDb=-37.9`**；结束后 **`Mic cue stopped usage=voice cue=12 bluetoothCall=true ok=true ms=220 peakDb=-40.9`**，A2DP 自动恢复并释放 hold。
  - PC 日志同步出现 `[AutoMic] Virtual microphone demand changed (CABLE Output capture active) in_use=true`、`[ReverseMic] Authenticated microphone client: 192.168.0.26`、`Android microphone output connected to VB-Audio Virtual Cable`；需求结束后正常断开并保持虚拟麦克风静音。
  - 采集前后 `GemaCastService`/媒体播放保持正常，无 `FATAL EXCEPTION`。
- **全量回归**：`run-full-regression.ps1 -StrictClean` **11/11 PASS** —— Prettier、ESLint 0 error/1 既有 warning、tsc、bun 355 tests/777 expects、Vite build、rustfmt、clippy `-D warnings`、cargo test 701 passed/3 ignored、Android aarch64 check、Gradle JVM **64 passed / 0 failed**。
- **Windows 端**：`AudioGo-4.6.1-Setup.exe /S` 静默覆盖安装；`Audio-Go.exe` `4.6.1`、`AboveNormal`、`AudioSend` 200 packets/s、`expired_recv_frames=0`；Android 端以 `adb install -r` 覆盖安装 4.6.1（versionCode 4006001）后连接与反向麦均正常。

## 发布资产

| 文件                              | 大小         | SHA256                                                             |
| --------------------------------- | ------------ | ------------------------------------------------------------------ |
| `AudioGo-4.6.1-Setup.exe`         | 3,576,692 B  | `37EEC960948F22C818CD4EA26E9396B5802D5096DE4370A27F855F7DA2486AEA` |
| `AudioGo-4.6.1-portable.exe`      | 8,933,376 B  | `5F8E06917E26EFB8B80FAD3310DCF386F8BA88087748CB5868227D5E0A662EA5` |
| `AudioGo-4.6.1-android-arm64.apk` | 19,657,188 B | `C615915AF248A661DD32FAC20F3AC20741D39646FB128142D72170F67079B74B` |

GitHub：PR #61 已 squash 合并 main `7858a23434e797eee4547b981ebc5a38cd2fdfb4`；annotated tag `v4.6.1`（tag object `e8753a9d9e920485ac069c8bf238eb179e2827dd`）；公开 Release id `503576236` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6.1`（latest，draft=false，prerelease=false，三资产已上传且 API digest 与本地 SHA256 一致）。