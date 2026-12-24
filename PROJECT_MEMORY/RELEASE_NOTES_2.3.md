# AudioGo 2.3

发布时间：2026-12-23

## 本轮目标

用户要求把代码、应用层、自动化测试和真机回归重新跑一轮“查漏补缺”，避免修一个又冒一个；同时明确要求**保留妙想桌面（小米跨屏协作）继续使用**，不再为了方向锁关闭它。

## 改动

### 修复 2.2 引入的自动麦克风前台服务超时隐患
- `GemaCastService.showMicrophoneOnlyNotification()`：自动待命已启用但尚未采集时不再直接 `return`，而是先用 `MEDIA_PLAYBACK` 类型进入前台并显示“自动待命：电脑开始语音时会自动开启”；真正采集时使用 `MEDIA_PLAYBACK | MICROPHONE`，保证后台从待命升级到采集时服务始终留在前台且不丢掉保活类型。
- 两者都不满足时走 `stopMicrophoneForegroundIfIdle()`；`START_MICROPHONE` 遇到非法 host/port 时补 `stopSelf()`，避免 `startForegroundService` 后没调用 `startForeground` 被系统判 5 秒超时。
- 2.2 的蓝牙同设备判断、后台权限回退逻辑保持不动。

### 版本号恢复合法 semver
- `gemacast-mobile/src-tauri/tauri.conf.json`：`2.2` → `2.3.0`，修复 `tauri-build` 报 `version must be a semver string` 导致 `cargo test --workspace` 和构建失败。
- `gemacast-mobile/package.json`：`2.3`（设置页仍显示两位版本 `v2.3`）。
- `_tools/build-android.ps1`：从 `tauri.conf.json` 取 major/minor 生成 `versionName=2.3`，`versionCode=major*1e6+minor*1000+patch=2003000`。

### 妙想桌面与方向锁
- 本轮没有关闭、停止或禁用 `com.xiaomi.mirror` / `MiScreenShare.exe`，也没有改旋转设置。
- 妙想桌面保持运行时，系统仍会 `user-rotation=lock 0`；这是用户明确选择继续使用妙想桌面的前提下保留的现状。

## 自动化检查

- 前端：`bun test` **354 pass / 0 fail / 773 expect / 37 files**；`bun run typecheck` 通过；`bun run lint` 0 error、1 个历史 warning；`bun run build` 通过。
- Rust：`cargo test --workspace` **700 passed / 0 failed / 3 ignored**（core 509 + 3 ignored，mobile lib 104，pc 87）。
- Rust 静态检查：`cargo clippy --workspace --all-targets` 完成（仅历史 warning，无 error）。
- Android JVM 单测：在 2.3 最终 Kotlin 源码上重跑 `:app:testUniversalDebugUnitTest`，**BUILD SUCCESSFUL；5 个测试类 18 tests / 0 failures / 0 errors / 0 skipped**。
- 已知历史红项未扩大改动：Prettier 19 个文件、rustfmt 31 个文件格式不一致，本轮不做全仓格式化以免产生无关大 diff。

## 真机回归（Xiaomi 13 Ultra / b53cde2a / HyperOS 4）

- 安装后 `versionName=2.3`、`versionCode=2003000`；安装后冷启动 `ARM_AUTO_MIC` 的 `startForegroundService` 被系统允许，服务进入前台并显示通知，无 `ForegroundServiceDidNotStartInTimeException`、无 FATAL。
- 前台 auto mic：`FGS type` 2→130、仅一次开始采集、提示音 `ok=true`、3 秒后仅一次停止、一次结束音、FGS 130→2、媒体音量从 80→0→80 正确恢复。
- 后台 auto mic（先切到微信前台）：同样单次启动/单次提示音/单次停止/单次结束音/音量恢复，无重复“嘟嘟嘟”。
- 停麦后播放持续：手机 `AudioReceive` 每窗约 34 KB、`JitterMgr max_rms=0.22~0.27`、`observed_sequence_loss_percent=0.0`；PC `AudioSend` 每窗约 200 packets / 34 KB、`expired_frames=0`、`send_errors=0`；媒体会话 PLAYING、通知存在。
- 局限：眼镜本轮蓝牙为 `STATE_DISCONNECTED`，自动麦走手机内置麦，2.3 未重测蓝牙眼镜麦路径（2.2 已验证蓝牙循环修复）；为不打扰用户，没有主动连接或折腾蓝牙。
- 局限：启动后 0.3 s 就收到 `SYNC_PLAYING`，因此“自动待命无播放单独撑过 5 秒”未做隔离实测；代码路径已确保待命阶段也调用 `startForeground`。

## 产物

- `Downloads\doubao\AudioGo\2.3\AudioGo-2.3-android-arm64.apk`
- 大小：19,804,600 字节（18.89 MB）
- SHA256：`F40C1F37FA6A5B70FB6B70924C16076974092E30DC4B6BCB0890D17B4C94425D`
- 旧 `Downloads\doubao\AudioGo\2.2\` 目录待用户验收后清理。