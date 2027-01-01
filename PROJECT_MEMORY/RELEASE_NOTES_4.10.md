# AudioGo 4.10 发布说明

发布日期：2027-01-01

> **修复**：自动麦克风在手机长时间待机/电脑热重连后静默失效——电脑应用已占用虚拟麦克风，但手机不触发采集，必须手动重启 AudioGo 才恢复；音频播放正常。

## 问题现象与定位

- 用户反馈“麦克风有问题了，音频没问题”：电脑端日志两次出现 `[AutoMic] Virtual microphone demand changed (CABLE Output capture active) in_use=true`（持续约 5–6 秒），但 `[ReverseMic]` 没有任何手机连接记录。
- 手机 4.9 进程（PID 9297）仍在持续接收音频（`[AudioReceive] Window` 200 包/秒、loss 0%），UDP `*:17879` 仍由 AudioGo 绑定，`GemaCast-AutoMi` 线程也存活，但整个需求窗口内没有任何 `GemaCastMic` 日志，说明监听器/状态机处于“存活但不处理”的卡死状态。
- 从电脑手工向 `192.168.0.26:17879` 发送带正确 `PC_467fd...` 身份的 `micDemand` 包、以及测试 PC→手机 UDP 17880 通道均证明网络链路正常；强制停止并重新启动 AudioGo 后，自动麦立即恢复，PC `[ReverseMic] Authenticated microphone client` → `Android microphone connected` 正常。
- 根因类别：自动麦 UDP 监听器和状态机缺少自愈能力。4.9 之前 `armFromServiceIfNeeded()` 在 `armed=true` 时直接返回，播放/热重连不会检查监听线程或 UDP socket 是否还正常；`suppressed` 还可能在没有活跃需求时残留；一旦监听 socket 卡死、线程退出或目标身份过期，后续所有 `micDemand` 都被静默忽略，且没有任何日志，只有重启 App 才能恢复。
- 另：4.9 升级后 CI 的 Rust 依赖审计发现新公告 `RUSTSEC-2026-0752`（`zbus 5.19.2` D-Bus 死锁，修复版本 `5.19.3`）；本版将 `zbus`/`zbus_macros` 升到 `5.19.3`。

## 修复内容

- **UDP 监听健康看门狗**（`AutoMicHealthPolicy.kt`、`AutoMicCoordinator.kt`）：已武装且正在播放电脑音频（`isRunning && isPlayingState && !reconnecting`）时，连续 15 秒没有收到任何有效心跳，判定监听 socket 卡死，自动重新绑定 UDP 17879 并恢复；看门狗每 5 秒检查一次，连续重启至少间隔 15 秒。
- **监听线程补起与存活检查**：`armFromServiceIfNeeded()` 在已武装时也调用 `listener.ensureRunning()`；每 5 秒健康检查发现 `GemaCast-AutoMi` 线程不存活时立即重建；监听线程重建时会重新绑定端口、重置过滤窗口并记录日志。
- **状态机清理**：`AutoMicTransitions.arm` 在没有活跃 PC 需求时清除残留 `suppressed`；服务重建武装时重置 `pcDemand/autoStarted/suppressed`；`handleDemand` 新增需求收到、被抑制、监听未武装等日志。
- **同一已配置电脑 IP 的身份自愈**：监听器在已配对 `pcId` 过期时，如果包源 IP 等于已配置电脑 IP 且携带 `PC_...` 身份则接受并记录；其他 IP 或非 `PC_` 身份仍严格拒绝（麦克风 TCP 会话仍使用控制会话令牌鉴权）。
- **诊断日志**：新增 UDP 监听绑定/重建、心跳 `in_use` 变化（含 epoch/seq/来源）、目标不匹配丢弃（5 秒限频）、需求收到/被抑制等日志；正常空闲心跳不刷屏。
- **依赖安全升级**：`Cargo.lock` 中 `zbus`/`zbus_macros` 5.19.2 → 5.19.3（仅 Linux 桌面目标依赖，修复 `RUSTSEC-2026-0752`）。
- 内部版本 `4.10.0`、对外版本 `4.10`（`version.txt`、Cargo workspace/lock、`.release-please-manifest.json`、`package.json`、`tauri.conf.json`、NSIS `DisplayVersion=4.10`、CHANGELOG）；Android `versionCode=4010000` / `versionName=4.10`；协议与 4.9 兼容。

## 验证

- **全量回归**：`run-full-regression.ps1 -StrictClean` **PASS**（代码提交 `6aaa3bf`，working tree clean）：Prettier；ESLint 0 error / 1 既有 warning；tsc；bun **364 pass / 808 expects**；Vite build；rustfmt；clippy `-D warnings`；cargo test **708 passed / 0 failed / 3 ignored**（505+111+92）；Android aarch64 cargo check；Gradle JVM **78 tests / 0 failed**（较 4.9 新增 8 项：4 项健康策略、2 项监听器、2 项状态转换）。`zbus 5.19.3` 更新后用 `cargo metadata --locked` 验证锁文件；GitHub PR #74 的 `CI` 聚合与 `Rust Dependency Audit` 均 success。
- **Android 4.10 真机（Xiaomi 13 Ultra `b53cde2a`）**：`adb install -r` Success，`versionCode=4010000` / `versionName=4.10`，签名 `CN=AudioGo, OU=Release, O=AudioGo, L=Changsha, ST=Hunan, C=CN`；APK 含 `assets/index.html`、`libgemacast_mobile_lib.so`（与 release `.so` 逐字节一致）、`libc++_shared.so`。启动 PID 10386 自动连接，日志 `Auto microphone listening on UDP 17879`、`Auto microphone armed for 192.168.0.45:17878 pcId=PC_467fd47d4fa37c6fc27d240af3f4a5f63738c154d45cf67e46bfa82a271faf35`；随后收到空闲心跳 `Mic demand beacon in_use=false from 192.168.0.45 epoch=1798780888144 seq=856`；继续播放 16 秒无看门狗误重启。
- **Android 4.10 自动麦实测**：PC 打开 `CABLE Output` 4 秒 → 手机 `Mic demand beacon in_use=true ... seq=861` → `PC microphone demand received from 192.168.0.45 suppressed=false captureRunning=false` → `PC microphone demand -> auto capture started (192.168.0.45:17878)` → `Bluetooth communication device selected: 蓝牙眼镜/耳机（Xiaomi AI Glasses 84D0）` → `Microphone link authenticated before recorder start`；PC 日志 `[AutoMic] in_use=true` → `[ReverseMic] Authenticated microphone client: 192.168.0.26:39438` → `Android microphone connected`；释放后手机 `PC microphone demand ended -> auto capture stopped`，PC `Android microphone disconnected ... early eof; virtual microphone stays open with silence`。升级 Windows 4.10 后双端 4.10 再次实测：手机 `auto capture started` → `Microphone link authenticated`，PC `Authenticated microphone client: 192.168.0.26:43370` → `Android microphone connected`，释放后正常断开。
- **Windows 4.10**：`AudioGo-4.10-Setup.exe /S` 退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` FileVersion/ProductVersion `4.10.0`，SHA256 `12B0FFC2…C0DEA` 与便携版一致；启动 PID 7516 `PriorityClass=AboveNormal`，自动重连 `[AudioSend]` 200 packets/s、`bytes≈34,000/s`、`expired_recv_frames=0`。

## 发布资产

| 文件 | 大小 | SHA256 |
| ---- | ---- | ------ |
| `AudioGo-4.10-Setup.exe` | 3,576,726 B | `49054B85C39CA6CE30D5CAE4364ABABFE2135CA16CD38C4B61095FFC69FA0279` |
| `AudioGo-4.10-portable.exe` | 8,933,376 B | `12B0FFC2F6881F3A9B995FEB8A21E9A51AD9E36A3594C9877BBB4F16033C0DEA` |
| `AudioGo-4.10-android-arm64.apk` | 19,671,000 B | `884C72AABA320696F8C414A47F45A7DC664F47A83A124720445AF820D27ED6A5` |

归档路径：`C:\Users\Administrator\Downloads\doubao\AudioGo\4.10\`。

GitHub：PR #74 squash 合并 main `f6d8f714cf6a144535661cd2571e88bcc117b711`；annotated tag `v4.10`（tag object `6267974d79cede66d5ef139052fea91af0f22e8f`）；公开 Release id `506191943` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.10`，三资产 API digest 与本地 SHA256 一致。
