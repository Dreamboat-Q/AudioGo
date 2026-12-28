# AudioGo 4.1 发布说明

发布日期：2026-12-28

> 小版本：手机麦克风在打开 `AudioRecord` 之前先完成 TCP 连接与会话令牌握手，PC 崩溃日志改用两位公开版本号；麦克风协议与 4.0 一致，可混连。

## 改动

- **手机麦克风启动路径（`MicrophoneCapture`）**：抽出 `openAuthenticatedSocket(connectTimeoutMs, ackTimeoutMs)`，在 `captureLoop` 调用 `audioRecord.startRecording()` 前做一次 400 ms TCP 预检 + 令牌握手。预检成功则采集启动时链路已就绪；预检失败不阻塞开麦，仍由 `captureFrames()` 按完整 3 s 超时重试并上报断线。`captureFrames()` 的连接逻辑复用同一 helper，协议与 4.0 相同（`AGOMIC1\n<64 位 hex 令牌>\n` / `AGOOK1\n`）。成功/失败各记录一条 `GemaCastMic` 日志，便于现场辨认。
- **公开版本显示统一**：`gemacast-pc/src/crash_log.rs` 的 `Version:` 改用 `crate::tray::display_version(env!("CARGO_PKG_VERSION"))`，写 `4.1` 而非内部 `4.1.0`；托盘源码注释从 `AudioGo 3.x` 更新为 `AudioGo 4.x`。
- **版本与文档**：内部构建版本统一 `4.1.0`（`version.txt`、`.release-please-manifest.json`、`Cargo.toml`、`Cargo.lock` 三 workspace 包、`gemacast-mobile/package.json`、`src-tauri/tauri.conf.json`）；对外版本统一两位 `4.1`（NSIS `DisplayVersion`、Android `versionName`、README 资产名与说明、CHANGELOG、本说明、GitHub tag `v4.1` 与三资产文件名）。
- **兼容性**：未改麦克风 PCM 帧格式、鉴权帧格式或控制协议；4.0 与 4.1 可互连，不要求双端同版。

## 验证

- **全量回归** `_tools\run-full-regression.ps1`：**11/11 PASS** —— Prettier 通过；ESLint 0 error / 1 个既有 `use-pull-to-refresh.ts:181` warning；TypeScript `tsc --noEmit` 通过；bun **355 tests / 778 expects** 通过；Vite 生产构建通过；cargo fmt 通过；clippy `-D warnings` 通过；cargo test **699 passed / 0 failed / 3 ignored**；Android aarch64 cargo check 通过；Gradle JVM **36 passed / 0 failed**。
- **Windows 端**：`AudioGo-4.1-Setup.exe /S` 静默覆盖安装退出码 0；安装后 `C:\Program Files\Audio-Go\Audio-Go.exe` 的 FileVersion/ProductVersion 为 `4.1.0`（内部 semver；托盘/安装器/安卓/发布标签均显示两位 `4.1`），文件大小 8,899,072 B，SHA256 与便携版一致；卸载注册表项 `DisplayVersion=4.1`；进程 PID 30592（19:50:05 启动），`AudioSend` 持续 **200 packets/s**、`send_errors=0`、`expired_recv_frames=0`。
- **开始屏幕固定**：升级前后快捷方式均为 `%APPDATA%\Microsoft\Windows\Start Menu\Programs\AudioGo\AudioGo.lnk`，目标 `C:\Program Files\Audio-Go\Audio-Go.exe`、工作目录 `C:\Program Files\Audio-Go`、图标正确；升级后 Shell verb 仍含“从“开始”屏幕取消固定(&P)”，开始屏幕固定保留。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r` 覆盖安装成功，`versionName=4.1` / `versionCode=4001000`；方向锁保持 `accelerometer_rotation=0 / user_rotation=0 / cmd window user-rotation lock 0`；进程 PID 11444，`GemaCastService` 为前台服务 `types=0x82`（mediaPlayback+microphone）；`AudioReceive` 持续到达（200 datagrams/s 窗口，`window_queue_drops=0`），启动到测试结束无 FATAL / ANR / `Microphone capture stopped`。
- **手机麦克风鉴权与预检真机验证**：最终 APK 触发 CABLE Output 占用后，手机日志在同一毫秒级顺序出现 `GemaCastMic: Microphone link authenticated before recorder start`（20:14:43.327）→ `AudioRecord: start`（20:14:43.328）；PC 日志 `[ReverseMic] Authenticated microphone client`（12:14:43.429）→ `Android microphone connected`；停麦后 PC 记录 `early eof; virtual microphone stays open with silence`。
- **错误令牌拒绝**：向 4.1 PC 的 `17878` 发送 64 位 `a` 错误令牌，PC 记录 `Rejected microphone connection from 192.168.0.45:62394: invalid or expired session token`，连接读取返回 EOF；同时主音频 `AudioSend` 仍为 200 packets/s、`send_errors=0`、`expired_recv_frames=0`，未被影响。
- **未在本机执行项**：Android API 31/36 emulator 验收由 GitHub Actions 的两个 emulator job 完成且均 success（本机未启动 emulator）；未做真人语音内容/听感对比（本轮未改 DSP 与编码链路）。

## 已知边界（未消除项）

- **开麦首帧队列告警仍在**：4.1 真机 4 次开麦会话（含最终 APK 1 次）PC 日志均仍出现一次 `[ReverseMic] Virtual microphone queue full or unavailable; dropping newest frame dropped_frames=1`，发生在鉴权完成后约 0.5–1.8 秒（每次会话仅 1 帧，随后不再增长）。最初猜测的“握手阻塞 `AudioRecord` 导致首帧预缓冲”不成立：预检后握手已在 `startRecording()` 之前完成，另做过 `AudioRecord` 预缓冲排空实验也未消除，因此本轮确认该告警与握手时序无关、不是 4.0 鉴权改动引入。为不增加稳态麦克风延迟，本轮**没有**改动 PC 虚拟麦克风 60 ms 环形队列的“满则丢最新帧”策略，也没有把它算作已修复；如后续有可复现的听感/识别影响再单独定位 Windows CABLE 启动瞬态。
- 手机麦克风通道仍是控制会话令牌鉴权，不是独立密钥或端到端加密；与 4.0 相同，符合当前可信局域网模型。
- 手机与 PC 的 Windows 文件版本资源为工具链要求的内部 semver `4.1.0`；所有面向用户的位置（托盘关于项、安装器 `DisplayVersion`、开始菜单/程序列表、Android `versionName`、崩溃日志、Release 标题与资产名）均为两位 `4.1`。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-4.1-Setup.exe` | 3,561,348 B | `674ADE801B022A531AB07F612C9E1191F0D87FA9589475950A124B98D3C2D5CD` |
| `AudioGo-4.1-portable.exe` | 8,899,072 B | `F09314C1261ED4C5D2A3E49911D0FADECC6B1375C7FE4910A037EBEA326B7F3F` |
| `AudioGo-4.1-android-arm64.apk` | 19,657,184 B | `D1AE450ABC2C27CE31F69745FB35F5FBC783DCFE2B29E9EB6AFA709F9DDB5F95` |

`AudioGo-4.1-portable.exe` 与已安装的 `C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 完全一致。

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.1`（id `500860050`，latest，draft=false，prerelease=false，三资产 API digest 与本地 SHA256 一致）