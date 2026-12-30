# AudioGo 4.6.2 发布说明

发布日期：2026-12-30

> **修复**：电脑重启或电脑端 AudioGo 退出/重启时，手机 AudioGo 不再自动暂停。只有手机断开 Wi-Fi（或用户手动暂停/断开）才会进入暂停/休眠；电脑暂时不可达时保持热重连，电脑回来后自动恢复声音（锁屏也生效）。

## 问题根因

- 4.6/4.6.1 中，电脑重启或退出时播放链路断开，JS `connectionController.linkLost()` 无条件调用 `kill_playback()`，Rust `AudioService::kill_playback` 把服务同步为 `PlaybackState::Paused`。
- Android `applyPausedState()` 释放音频焦点、唤醒锁、Wi-Fi 锁和组播锁，MediaSession 变成 PAUSED，通知显示“已暂停”。虽然保留了上次路由和 `auto_resume_pending`，但锁已释放，锁屏下 CPU 休眠会延迟或阻止电脑 Presence 触发自动恢复，表现为“电脑一重启手机就自动暂停”。
- 另一条路径是 30 秒 Presence 心跳超时（`streamerTimedOut`）在已连接/播放中直接 `killPlayback()` 并弹错误，同样会把会话打成暂停。

## 修复内容

- **区分掉线原因**：只有 `NetworkController` 检测到 `wifiAvailable=false` 时调用 `linkLost('wifi')` → `kill_playback()` → 暂停/休眠；播放链路断开（默认 `pc` 路径）和 Presence 心跳超时在 Connected/Playing 状态都走 `linkLost('pc')` 热重连，不调用 `kill_playback()`，也不弹超时错误。
- **Rust 新增 `PlaybackState::Reconnecting` 与 `enter_pc_reconnect` 命令**：拆掉失效的音频会话和链路恢复任务，但保留播放意图、上次路由和 `auto_resume_pending`；Android 收到 `SYNC_RECONNECTING`。
- **Android `applyReconnectingState()`**：保持前台服务、唤醒锁、组播锁、Wi-Fi 锁和 MediaSession PLAYING，通知显示“电脑未响应，正在自动重连…”（麦克风开启时为“等待电脑重连 · 麦克风已开启”）；暂不持有音频焦点，避免没有电脑声音时拦住其他应用；电脑回来、Rust 同步 Playing 后 `applyPlayingState()` 重新获取焦点并恢复串流。
- **热重连期间显式暂停**：Rust `stop_audio_playback` 在会话已拆除但 `auto_resume_pending=true` 时允许清除播放意图、同步 PAUSED 并返回成功，不会报 “No active session”，也不会在电脑回来时自动复活。
- **界面/状态**：连接丢失后 UI 保持 `Reconnecting` 展示，`linkRecovered` 无新发现时不会把热重连降回 Listening；新发现后仍可回退到 JS 自动重连，与 Rust 后台自动恢复幂等共存。
- **测试**：新增 Rust 热重连自动恢复/显式暂停取消自动恢复测试；Kotlin `PlaybackStateReducer` 覆盖 `SYNC_RECONNECTING`；TypeScript 覆盖 PC/Wi-Fi 两类 link-loss、心跳超时热重连、网络控制器在 Wi-Fi 在线时保持热重连/断 Wi-Fi 才关闭。
- 版本：内部/PC `4.6.2`，Android `versionCode=4006002`、显示版本按既有规则保持 `4.6`（两位公开版本）。协议与 4.5/4.6/4.6.1 兼容。

## 验证

- **Rust**：`cargo test --workspace` 全过（新增 2 项热重连单测）；`cargo clippy --workspace --all-targets -- -D warnings` 通过；Android aarch64 `cargo check` 通过。
- **Gradle JVM 单测**：**64 tests / 0 failed / 0 skipped**（含 `SYNC_RECONNECTING` 归约断言）。
- **前端**：Prettier、ESLint 0 error/1 既有 warning、tsc、bun **359 pass / 0 fail**（含新增 controller 测试）、Vite build 通过。
- **Windows**：`AudioGo-4.6.2-Setup.exe /S` 静默覆盖安装退出码 0；`C:\Program Files\Audio-Go\Audio-Go.exe` `4.6.2`、SHA256 与便携版一致、进程自动 `AboveNormal`，启动后手机自动重连，`AudioSend` 200 packets/s、`expired_recv_frames=0`。
- **Android**：`AudioGo-4.6.2-android-arm64.apk` 构建成功，`versionCode=4006002/versionName=4.6`、release 签名 `CN=AudioGo`、内含 `assets/index.html` 与两个 `.so`。
- **Android 真机验证（Xiaomi 13 Ultra，`b53cde2a`）**：用户重新插 USB 后 `adb install -r` 成功（versionCode 4006001 → 4006002、versionName 4.6）。实测电脑端退出再启动（Wi-Fi 一直在线）：17:51:52 手机检测到 PC link lost，日志 `PC link lost — hot reconnect (resume_on_return=true, state=Reconnecting)` → `SYNC_RECONNECTING`，MediaSession 保持 `PLAYING`、前台服务保持 `isForeground=true`、AudioGo 放弃音频焦点但不暂停；17:52:01 锁屏（`mWakefulness=Dozing`）后 17:52:03 重启 PC AudioGo，17:52:07 `Auto-resume: rebuilding session...`、17:52:08 `Auto-resumed playback from remembered route`、`SYNC_PLAYING`，PC 端 `[AudioSend] Session started target=192.168.0.26` 且随后 200 packets/s、`expired_recv_frames=0`；恢复全程手机保持锁屏（`Dozing`），无需点播放。

## 发布资产

| 文件                                | 大小         | SHA256                                                             |
| ----------------------------------- | ------------ | ------------------------------------------------------------------ |
| `AudioGo-4.6.2-Setup.exe`           | 3,576,170 B  | `CEADA07BE3A0C8335C01F8CB70E6379F135D117C96683CDBEA3CD1A024FB0B15` |
| `AudioGo-4.6.2-portable.exe`        | 8,933,376 B  | `3E4C245F48DB8E2E2F40DA44B885A7B836A268A5B19AE88A9DAC403469A42976` |
| `AudioGo-4.6.2-android-arm64.apk`   | 19,670,792 B | `65ADA4F18A50A657F3F7A27DB6A6729769A09FC9136334B21F7421EFCFA4F6B3` |

GitHub：PR #63 已 squash 合并 main `c065902f21c7e83a8aed26d80e639544891ffb92`；annotated tag `v4.6.2`（tag object `ac8c1e48a906b53a931c66b8e86e755ff9f6f42f`）；公开 Release id `503681913` `https://github.com/Dreamboat-Q/AudioGo/releases/tag/v4.6.2`（latest，draft=false，prerelease=false，三资产已上传且 API digest 与本地 SHA256 一致）。全量回归 `run-full-regression.ps1 -StrictClean` **11/11 PASS**（bun 359 tests / 795 expects、cargo test 703 passed / 3 ignored、Gradle JVM 64/0）。