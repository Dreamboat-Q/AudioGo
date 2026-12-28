# AudioGo 3.11 发布说明

发布日期：2026-12-28

> 双端统一到 3.10 后做的一轮查漏补缺：修复 Windows 重复音频会话保活、Android 自动麦克风监听竞态与配置被清空、服务销毁后异步回调可能崩溃的问题，并清理无入口的旧 APK 自更新代码与安装权限。

## 修复

- **Windows 混音器重复 AudioGo 会话**：`gemacast-pc/src/main.rs` 已持有进程级 `SessionKeepalive`，但 `background.rs` 的 `EngineReady::spawn_tasks_and_run()` 又启动了一条 `_audio_session_keepalive`。日志中同一毫秒出现两条 `Started inaudible Audio-Go render-session keepalive`，导致 Windows 音量混音器出现重复会话。现删除 `background.rs` 的重复启动，统一由 `main.rs` 持有。
- **自动麦 UDP 监听重绑竞态**：`GemaCastService.ensureAutoMicrophoneListener()` 的旧线程 `finally` 会关闭共享的 `autoMicUdpSocket` 字段，快速 disarm/re-arm 时可能把新线程刚绑定的 socket 关掉。现每条线程只关闭自己持有的 `boundSocket`、仅在字段仍指向自身时清空，并在重绑前清理已死线程的残留引用。
- **自动麦配对校验绕过**：已保存 `pcId` 时，缺少或空白 `device_id` 的 `micDemand` 信标不再跳过校验，必须与配对 PC 精确匹配。
- **空主机名清空自动待命配置**：`MicrophoneAutoStore.saveFromJson()` 在界面挂载但尚未发现 PC（或 PC 关机）时收到 `host=""`，原先会把已保存的 host/port/pcId 写空并 disarm。现 host 为空时保留上次端点，只按 `enabled` 决定是否待命；`MainActivity.configureAutoMicrophone()` 在确实没有可用端点且请求启用时返回 `NO_HOST`。
- **服务销毁后的异步回调**：`GemaCastService.onDestroy()` 现在先设置 `serviceDestroyed` 并取消早开闸任务，麦克风/A2DP 回调与输出硬闸提交均带删除保护和 `RejectedExecutionException` 兜底；销毁时强制开闸并移除主线程 handler 的待执行回调，避免异步清理在 `outputGateExecutor.shutdown()` 后抛异常或重新关闸。

## 清理

- 删除 Android 端没有任何界面入口的旧 APK 自更新链路：`UpdateBanner.tsx`、`update-controller.ts`、`update-store.ts`、Rust `services/updater/` 及 4 个 updater 命令、`tauri-bridge.ts` 对应方法、`MainActivity.installApk()`。
- 移除 `AndroidManifest.xml` 的 `REQUEST_INSTALL_PACKAGES` 权限（`FileProvider` 仍被 Tauri 生成代码使用，保留）。

## 验证

- **全量回归** `_tools\run-full-regression.ps1`：**11/11 PASS**（Prettier、ESLint 0 error/1 warning、tsc、bun 355 tests/777 expects、Vite 生产构建、cargo fmt、clippy `-D warnings`、cargo test 705 passed/3 ignored、Android aarch64 check、Gradle JVM 33 passed/0 failed）。
- **Windows 端**：`AudioGo-3.11-Setup.exe` 静默 `/S` 覆盖安装成功，`C:\Program Files\Audio-Go\Audio-Go.exe` 文件版本 `3.11.0`、SHA256 与 portable 归档一致（`8D1D89BC...89AE8`）；进程 PID 24428。安装后日志 `07:08:24.918437Z` 只有 1 条 `Started inaudible Audio-Go render-session keepalive`（修复前同毫秒两条）；`AudioSend` 持续 200 packets/s、`expired_recv_frames=0`、`send_errors=0`，自动连回手机 `192.168.0.26:23556`。
- **Android 端（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r` 覆盖安装成功，`versionName=3.11 / versionCode=3011000`；`dumpsys package` 确认不再申请 `REQUEST_INSTALL_PACKAGES`；启动后自动连回 PC，HOME 退后台后 `isForeground=true`、`foregroundServiceType=0x82`（mediaPlayback+microphone），`AudioReceive` 200–202 datagrams/s、`observed_sequence_missing=0`、`loss_percent=0.0`、`window_queue_drops=0`、最大交付间隔约 12.5–16.1 ms；无 `FATAL EXCEPTION`。方向锁保持 `accelerometer_rotation=0 / user_rotation=0 / cmd window user-rotation lock 0`。
- **说明**：自动麦空主机名保留旧端点、serviceDestroyed 后拒绝异步提交等竞态路径已通过编译和 JVM 单测，但未在真机单独制造并发场景复现；真机只验证安装、后台前台服务、自动重连与持续串流。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-3.11-Setup.exe` | 4,800,382 B | `325A2695BC6F4ADF49D737C0CF157B5C39621DD4940748ADB2309F68DFE94A3E` |
| `AudioGo-3.11-portable.exe` | 11,915,776 B | `8D1D89BCBF65F944FE794E94A04A60941B49482C93DA0E2C1C842A9FEDF89AE8` |
| `AudioGo-3.11-android-arm64.apk` | 19,658,940 B | `3BA73E02F09C091203EEB201260502613F482F788F65F24828D433A17AFB611F` |

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.11`

## 已知边界

- `reverse_mic_server` 监听局域网 `0.0.0.0:17878`，沿用“局域网可信”模型，没有额外连接鉴权；加 token/握手需要双端协议升级，本轮未改动。
- PC 端历史 updater 事件/托盘字段（已无菜单入口）未做大规模删除，属于低优先级死代码。