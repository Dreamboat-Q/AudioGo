# AudioGo 2.0

发布时间：2026-12-23

## 用户要求

1. 手机重启后 AudioGo 要自动恢复媒体会话、通知栏播放器，眼镜双击媒体键继续可用。
2. 如果系统“自启动”没开就打开；不要重启后还要手动点 APP 才恢复。
3. 不改动延迟目标（降低延迟、提高响应速度仍是最高优先级）。

## 改动

### 开机自动恢复
- Manifest 增加 `RECEIVE_BOOT_COMPLETED` 权限与 `.BootReceiver`（监听 `BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`）。
- `BootReceiver`：
  - APP 进程仍在且有 `.ipc_port` 时走热路径：向本地 IPC 端口发送 `TILE_START`。
  - 进程不在时冷启动 `MainActivity`（`TILE_START` + `START_IN_BACKGROUND` + `BOOT_RESTORE`），拉起 WebView/Rust 并重放 `TILE_START` 连接电脑。
  - 3 秒去重，避免重复广播触发两次启动。
- `MainActivity`：后台启动时跳过电池优化/通知权限弹窗；由开机恢复拉起时在 `onResume` 后调用 `moveTaskToBack(true)`，恢复播放后自动退到后台，不抢占前台界面。
- 为 Android 15/16 后台 Activity 启动（BAL）限制，Manifest 声明 `SYSTEM_ALERT_WINDOW`（仅用于系统放行后台启动，不绘制悬浮窗），并已在真机授予 `SYSTEM_ALERT_WINDOW` 与 MIUI 后台弹出界面 `MIUIOP 10021`。
- 版本号 `2.0`（`versionCode=2000000`）。

## 验证

- 真机 `b53cde2a`：显式开机广播路径实测（系统禁止命令行真实重启，因此用测试广播模拟 BOOT_COMPLETED 冷启动）：
  - `BootReceiver` 收到广播 → 启动 `MainActivity` → `moving task to back after boot restore`。
  - 媒体会话 `GemaCastSession` 状态 `PLAYING`，通知栏播放器存在。
  - 电脑端日志出现 `/connect`、`Engine Subscribe`、`AudioSend Session started`，链路自动恢复。
  - 重复广播被 3 秒去重忽略。
- 最终版已移除测试广播 action；`AndroidManifest` 仅保留 `BOOT_COMPLETED` 与 `MY_PACKAGE_REPLACED`。
- 限制说明：由于 HyperOS 在锁屏状态下会以 `KeyguardLocked` 拦截后台 Activity 启动，真实开机时 `BOOT_COMPLETED` 会在用户首次解锁后送达，此时恢复路径可用；无法通过命令行主动重启验证。
- 未改动音频采集/播放热路径，不增加麦克风与播放延迟。

## 产物

- `Downloads\doubao\AudioGo\2.0\AudioGo-2.0-android-arm64.apk`（18.89 MB）。