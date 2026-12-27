# AudioGo 全量回归清单（每个版本必跑）

> 起因：3.7.2 修复过夜播放器时只测了“前台播放/暂停”，没有覆盖“Activity 被回收后无 WebView 的暂停→恢复”，结果 3.7.2 引入媒体键状态卡死回归。
> 规则：以后**每改一次代码、每发一个版本**，先跑完整自动化脚本，再做下方真机清单；任何一项失败都修完重跑全套，不允许只测改动点。

## 1. 自动化门禁（一条命令）

```powershell
pwsh -NoProfile -File C:\Users\Administrator\Downloads\doubao\AudioGo\_tools\run-full-regression.ps1
# 发布前加 -StrictClean，要求工作树干净
```

必须全部 PASS，日志汇总在 `_tools\full_regression_report.log`：

| 类别 | 检查项 |
| --- | --- |
| 前端 | Prettier（容忍本地 CRLF）、ESLint、tsc、`bun test`（当前 355）、Vite 生产构建 |
| Rust | `cargo fmt --check`、`cargo clippy --workspace --all-targets -- -D warnings`、`cargo test --workspace` |
| Android | `cargo check -p gemacast-mobile --lib --target aarch64-linux-android`、Gradle `:app:testUniversalDebugUnitTest`（含 AudioFocusGuard/PlaybackStateReducer/OutputDeviceChangeTracker 等）、构建脚本解包 APK 校验必须同时含 `libgemacast_mobile_lib.so` + `libc++_shared.so` + `assets/index.html`（3.7.5 因漏 `libc++_shared.so` 启动必崩）；必须用 `_tools\build-android.ps1` 或含同等参数的脚本：`--features custom-protocol` + Gradle `-x rustBuildArm64Release` + `RUSTFLAGS` 16 KB 对齐（3.7.6 漏掉后 WebView 去连 `localhost:1420` 白屏） |
| 版本 | 对外版本号只用两位 `x.y`（如 `3.9`），APK `versionName=x.y`、tag `vx.y`、Release 标题与资产文件名都用两位；内部 semver 三处一致（`.release-please-manifest.json` / `Cargo.toml` / `package.json` / `tauri.conf.json` / `version.txt`，如 `3.9.0`）；发布前检查 GitHub main/tag/Release 与本地一致 |

## 2. 真机全量回归（Xiaomi 13 Ultra `b53cde2a`，只读/不抢前台）

> 测试前确认没有其他自动化会话同时操作手机；否则“卡片点不开/被盖掉”无法归因。测试过程不得清掉用户正在听的播放；麦克风测试走后台自动麦真实触发或只读日志确认。

1. **安装与启动**
   - `adb install -r` 新 APK；确认 versionCode 递增、签名 `CN=AudioGo`、无 debug 签名。
   - 解包 APK 确认 `lib/arm64-v8a/libgemacast_mobile_lib.so` 与 `libc++_shared.so` 同时存在（3.7.5 曾因缺 `libc++_shared.so` 启动即 `Rust.<clinit>` 崩溃，表现为无界面/无音频/无麦克风）。
   - 冷启动一次确认 `MainActivity` 与 `GemaCastService` 均能创建，`AndroidRuntime` 无 `UnsatisfiedLinkError` / 无 `FATAL EXCEPTION`；**真机屏幕必须实际显示 AudioGo 界面（截图确认），不能只显示 `Failed to request http://localhost:1420/` 白屏**（3.7.6 就是漏了 `custom-protocol`）；首页状态正常、自动连上 PC（192.168.0.31）；`AudioReceive`/AAudio `state:started`。
   - **启动后必须留在前台**：启动等 5 秒查 `dumpsys window | grep mCurrentFocus` 仍须是 `com.apir.gemacast/.MainActivity`，并核对日志：`MY_PACKAGE_REPLACED` 不得触发恢复；若出现 `BOOT_COMPLETED received`，必须紧跟 `boot restore skipped: app already launched by user`，不得出现 `moving task to back after boot restore`（3.8 前 `BootReceiver` 会在这个时机把刚打开的界面切到后台，表现为点开闪一下/啥也没有）。
   - 磁贴冷启动（进程被杀后点快捷设置磁贴）：通知栏不应闪退/收起，连接后媒体播放器卡片出现；日志出现 `cold start: send behind without collapsing shade` 且 `MainActivity.hasInstance=true`；若出现 `falling back to startActivityAndCollapse` 说明 ROM 拦了后台启动。
2. **无 WebView 媒体键（每次必测两轮）**
   - 用 `adb shell am stack remove` 移除 MainActivity 任务根，确认 `dumpsys activity` 无 AudioGo Activity、进程仍活。
   - `input keyevent 127`（眼镜/耳机播放暂停键）→ PAUSED（日志 `toggle -> STOP_STREAM`、`Rust [IPC] STOP_STREAM executed in backend (no WebView)`、`AAudio paused`、MediaSession PAUSED）。
   - 再按 → PLAYING（`RESUME #...`、`RESUME_RESULT ... OK`、AAudio started、MediaSession PLAYING、`First audio packet received`）。
   - 再重复一轮 STOP → RESUME，确认不是“只能恢复一次”。
   - 无 WebView 断网重连（3.7.4 新增）：`svc wifi disable` 14 秒再 `enable`，等待一次 `Presence returned ... rebuilding session` → `Connect`；日志不得再出现 `Failed to find main webview window` 或每秒重复的 `Background streamer rebind failed`；恢复后 STOP→RESUME 仍正常。
3. **前台/后台/通知按钮**
   - 前台通知栏暂停/继续、锁屏媒体卡片播放/暂停、App 内暂停/继续，各测一次，状态与真实声音一致。
   - 后台切到别的 App（保留 AudioGo 界面在后台、WebView 仍在）时同样测暂停/继续。
4. **音频焦点（3.7.4 新增，3.7.5 扩展重点）**
   - 播放中手动暂停 → 启动其他音乐/视频 App 播放 → 回到 AudioGo：应仍是暂停、面板仍在，未被自动断开；再点播放能恢复且抢回焦点。
   - 播放中被短时打断（来电/提示音/其他 App 抢焦点）→ 打断结束：仅在 AudioGo 是因打断而暂停时才自动恢复；用户自己暂停的不自动恢复。
   - 播放中响一声通知铃声/在系统设置试听铃声（3.7.5 重点）：日志应见 `audio focus LOSS -> pause/recover` + `STOP_STREAM`、`recovery waiting ... usages=[6]`，铃声结束后 `other audio ended` → `recovery granted` → `audio focus recovered -> RESUME`；全程不得出现 `DISCONNECT` / `stopStreaming`，不需要打开 App 点“连接”，响完约 2 秒自动续播。
   - 播放中启动真正持续播放的音乐/视频 App：AudioGo 应暂停并等待，约 12 秒后 `audio focus recovery aborted: timeout`，释放焦点与播放锁保持暂停，不与对方反复抢焦点；切回 AudioGo 点播放可恢复。
5. **命令顺序 / 失败回滚**
   - 连续快速按 3 次播放暂停键（间隔 <300ms），最终状态与最后一次按键一致，不出现“显示暂停但还有声”或反向。
   - 断网/关 PC 后，在无 WebView 状态双击眼镜尝试恢复：后端能启动本地等待流时会返回 `OK`，网络恢复后由后台重连接管；只有后端明确返回 `FAIL` 或 20 秒无最终回执时，Kotlin 才回滚 `PAUSED`，通知/面板不能停在虚假的“正在播放”。若走前台 JS 失败，应触发 `SYNC_PAUSED` 回写。
   - 回执健壮性：若本机 Rust 后端是旧版/未重启而不认带序号 `RESUME`，350 ms 无 `ACCEPTED` 应自动回退普通 `RESUME` 并恢复；新版后端正常路径应依次出现 `ACCEPTED` 与 `OK/FAIL`。
6. **过夜/过时播放器卡片**
   - 暂停后等数分钟、锁屏再解锁，通知栏/锁屏播放器卡片仍在，点击卡片能进入 MainActivity；`dumpsys media_session` 中 `GemaCastSession` 仍 active 且带 `launchIntent`。
   - 查看 `AudioGoMediaKey` 日志 `panel reclaim` 正常，不被其他 App 的 session 永久顶掉。
7. **麦克风**
   - 自动麦（内置麦）：PC 语音输入触发 `PC microphone demand -> auto capture started`，`Mic level` 有真实人声；停采后 A2DP 恢复、输出硬闸 OPEN、`Prebuffer complete`、收包恢复。
   - 蓝牙眼镜麦：确认路由 `VOICE_COMMUNICATION -> 蓝牙眼镜/耳机`、`Mic level` 正常、停采后 A2DP 重建/开闸/预缓冲恢复。
   - 开关麦期间无“手机外放半秒”、无提示音循环、无麦克风静音（检查 `not silenced` / `Microphone FGS type held`）。
   - **输出会话替换时序（3.9 新增）**：路由重启 / 停麦清理 / 自动重连只要替换旧会话，日志必须按 `AAudioStream_close(s#旧) returned 0` → `APM ... stopOutput portId <旧>` → 新 `AudioTrack` 创建/open → `startOutput() output <io>, portId <新>` → `setOutputDevices caller startSource ... changing device to {AUDIO_DEVICE_OUT_BLUETOOTH_A2DP}` → `createAudioPatch returned 0` 顺序出现；新轨不得早于旧轨 `stopOutput`（2026-12-27 01:31 现场旧轨 `stopOutput` 比旧轨关闭晚 ~320 ms，新轨抢先启动使输出从未进入 inactive，A2DP patch 不重建，眼镜端持续无声）。替换旧会话会等待 450 ms 输出释放，首次连接/旧会话已断开后的自动恢复不等待。可用 IPC UDP `OUTPUT_ROUTE_CHANGED` 做确定性触发验证。
8. **播放链路**
   - 播放/暂停多次、切换内置/A2DP/眼镜输出、看视频叠字（SCO 无周期性伪路由重建）。
   - 电脑端/手机端版本号一致，Windows Setup/portable 能正常安装启动。
9. **收尾**
   - 方向锁保持/恢复 `cmd window user-rotation lock 0`（`accelerometer_rotation=0`、`user_rotation=0`）；不得动妙想桌面进程。
   - 清理临时文件只留本版最终产物；回写 `go.md`/`todo.md`/`done.md`；提交、PR、CI、tag、GitHub Release 三资产全部当场完成，并核对大小/SHA256。

## 3. 3.7.4 本轮自检发现的缺陷（已修，回归时重点看）

- 音频焦点：暂停时不释放焦点，其他 App 抢焦点会被 `AUDIOFOCUS_LOSS` 误断开；手动暂停后收到 `AUDIOFOCUS_GAIN` 会被误自动恢复；瞬断暂停不更新本地状态导致恢复后不自动播放。
- 命令乱序：Kotlin 并发协程发 UDP、Rust 每条命令独立 `spawn`，快速暂停/恢复可能后发先至。
- 失败回滚：无 WebView 时后端 `RESUME` 失败仍乐观显示 PLAYING；有 WebView 时前端失败不回写 Kotlin 服务；新增 `RESUME #epoch` / `RESUME_RESULT #epoch OK|FAIL|FORWARDED` UDP 回执和 `sync_native_playback_paused` Tauri 命令。
- 空服务驻留：旧 `SYNC_PAUSED` 在服务未运行时启动空服务不退出；`onDestroy` 未关闭 `outputGateExecutor` 线程。
- 无 WebView 后台重连（本轮真机回归时新发现）：Activity/WebView 被移除后，Rust 调 Android 平台方法仍只走 `main` WebView，断网重连时报 `Failed to find main webview window`；且 `on_peer_presence` 在触发重连时没刷新 `last_peer_presence`，失败后每秒 Presence 都重复触发。已新增 `NativeBridge`/`PlatformBridge` JNI 后台桥（无 WebView 时用应用 Context 读设备密钥、受信电脑指纹、传输类型并同步服务状态），并让 Presence 帧无论重连成败都消费掉时间戳，附回归单测。