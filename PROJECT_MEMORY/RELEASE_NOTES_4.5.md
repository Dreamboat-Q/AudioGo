# AudioGo 4.5 发布说明

发布日期：2026-12-30

> 修复电脑端在高负载/磁盘读写繁忙时音频发送线程被拖慢导致的“一卡一卡”：采集线程固定到 Windows 音频高优先级、日志改为有界异步落盘、进程启动自动 `AboveNormal`。协议无变化，可与 4.4/4.3/4.2/4.1 混连。

## 根因（2026-12-30 PC 与手机日志对照）

- **现象**：串流约 00:37 起声音一卡一卡；PC `%APPDATA%\gemacast\audiogo.log` 的 `[AudioSend] Window` 出现 `max_recv_age_us=85ms–105ms`、`expired_recv_frames=5`、`max_queue_depth=9–10`，对应手机 `JitterMgr` 的 `effective_target` 从 3 帧涨到 13–14 帧并出现 `skips=1–2`、`conceal_run=5–20`、`pitch_conceals`、`floor_frames=7`。
- **根因**：电脑端 WASAPI loopback 采集线程没有进入 Windows 音频多媒体类（MMCSS），且 tracing 文件日志是同步 `write_all`；系统 CPU 忙或磁盘/日志写入被拖慢时，采集/发送路径被调度延迟，积压的旧帧超过 `MAX_SEND_AGE=40ms` 被丢弃；手机侧抖动缓冲被迫扩深并做丢帧/隐藏，听起来就是一卡一卡。不是蓝牙 A2DP 或手机解码问题，也不是视频卡顿造成的（视频静音只会发 9 字节静音标记，不会产生 `expired_recv_frames` 和队列积压）。

## 修复

- **采集线程提高 OS 音频优先级**（`gemacast-core/src/adapters/capture/wasapi_loopback.rs`）：`run_application_loopback_thread` 入口新增 `CaptureThreadBoost` RAII，注册 MMCSS `AvSetMmThreadCharacteristicsW("Audio")` 并设置 `AVRT_PRIORITY_HIGH`；注册失败时退回 `THREAD_PRIORITY_TIME_CRITICAL`；线程退出通过 `AvRevertMmThreadCharacteristics` 还原。
- **日志异步落盘不阻塞音频线程**（`gemacast-pc/src/logging.rs`）：文件 sink 改为容量 1024 的有界 channel + 独立 `audiogo-log-writer` 线程写盘；调用线程只做 `try_send`，队列满直接丢弃日志，不再在采集/发送路径上做磁盘 I/O；新增单测 `logging::tests::full_log_queue_drops_without_blocking_the_caller`。
- **进程启动自动提高调度优先级**（`gemacast-pc/src/background.rs`）：后台引擎启动时在 Windows 调 `SetPriorityClass(GetCurrentProcess(), ABOVE_NORMAL_PRIORITY_CLASS)`，失败只记 warn；`gemacast-pc/Cargo.toml` 增加 `Win32_System_Threading` feature。
- **版本**：内部 `4.5.0`（`Cargo.toml`/`Cargo.lock`、`version.txt`、`.release-please-manifest.json`、`gemacast-mobile/package.json`、`gemacast-mobile/src-tauri/tauri.conf.json`），对外两位 `4.5`（NSIS `DisplayVersion`、Android `versionName=4.5` / `versionCode=4005000`、README、CHANGELOG、Release tag `v4.5` 与资产名）。

## 验证

- **本地检查**：`cargo check -p gemacast-core -p gemacast-pc` 通过；`cargo test -p gemacast-pc logging` 1 passed；`cargo clippy -p gemacast-core -p gemacast-pc --all-targets -- -D warnings` 通过。
- **全量回归** `_tools\run-full-regression.ps1`：**11/11 PASS** —— Prettier；ESLint 0 error/1 个既有 warning；TypeScript `tsc --noEmit`；bun **355 tests / 777 expects**；Vite 生产构建；cargo fmt；clippy `-D warnings`；cargo test **701 passed / 0 failed / 3 ignored**（500 + 109 + 92）；Android aarch64 cargo check；Gradle JVM **53 passed / 0 failed**。
- **Windows 端**：`AudioGo-4.5-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.5.0`，SHA256 与 `AudioGo-4.5-portable.exe` 一致；注册表卸载项 `DisplayVersion=4.5`；启动后进程自动为 `PriorityClass=AboveNormal`（未手动改）；启动时旧 19.7 MB 日志按 >5 MB 规则删除并重建为约 6 KB 异步日志；手机自动重连 `AudioSend` 200 packets/s。
- **25 秒高负载复测**（8 个 CPU 满载进程 + 2 路 `adb logcat -d` 全量解析；期间 AudioGo 4.5 持续发送）：PC 日志 33 个 `[AudioSend] Window` 全部 `expired_frames=0`、`expired_recv_frames=0`，`max_queue_depth=1`，`max_frame_age_us` 最大 13532，`max_recv_age_us` 低于 1 ms；对应手机 `JitterMgr` 全程 `effective_target=3`、`occupied=4`、`skips=0`、`conceal_run=0`，`AudioReceive` 200–202 datagrams/s、`observed_sequence_missing=0`、loss=0%、`window_queue_drops=0`、`max_delivery_gap_us` 最大约 15.4 ms。对比旧 4.4：修复前同路径出现 95–105 ms 接收延迟、5 个过期帧、队列深度 9–10；修复后为 0 过期、队列深度 1。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：Android 代码未改，仅版本号提升；4.5 arm64 release APK 构建成功，`CN=AudioGo` release 签名与 `versionName=4.5 / versionCode=4005000` 校验通过；本次电脑唤醒后 ADB 无设备，未在手机上重复 `adb install -r`（4.4 真机验证与 4.5 协议一致）。

## 发布资产

| 文件                            | 大小         | SHA256                                                             |
| ------------------------------- | ------------ | ------------------------------------------------------------------ |
| `AudioGo-4.5-Setup.exe`         | 3,576,450 B  | `48EC49E9E8E6A943E2F32E028EEABD4CD56B43C189F20C9A5CAEA1A7059F96C4` |
| `AudioGo-4.5-portable.exe`      | 8,934,912 B  | `4662A4A4E591A03359EF7E18E166306FABADAB34AFCAD21BC93E81BCBF4EC60B` |
| `AudioGo-4.5-android-arm64.apk` | 19,657,188 B | `1C618E1C50C9336D9D05F6BEEBA624DD2F9D4350E3BF0D76AD153866F4898B31` |

`AudioGo-4.5-portable.exe` 与已安装的 `C:\Program Files\Audio-Go\Audio-Go.exe` SHA256 完全一致（`4662A4A4E591A03359EF7E18E166306FABADAB34AFCAD21BC93E81BCBF4EC60B`）。

GitHub：annotated tag `v4.5`；Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.5`（CI 通过后合并发布，发布校验记录见 `LATEST_HANDOFF.md`）。