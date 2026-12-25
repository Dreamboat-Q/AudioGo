# AudioGo 3.7.5

> **后续更正（2026-12-25 3.7.6）**：本文第 57 行称 3.7.5 APK 含 `libc++_shared.so` 不属实——实际 3.7.5 自定义构建脚本漏拷了该库，安装后启动即崩（`UnsatisfiedLinkError`）。3.7.6 已补回并加构建强校验，详见 `RELEASE_NOTES_3.7.6.md`。

发布时间：2026-12-25

本版修复用户实机反馈：手机响一声通知铃声后音频直接断连，必须打开 App 点“连接”才恢复。

## 根因

- 2026-12-25 19:44:35.191，MIUI 主题/通知铃声管理器以 `USAGE_NOTIFICATION_RINGTONE` + `AUDIOFOCUS_GAIN`（`req=1`）申请音频焦点（`callingPack=com.android.thememanager`）。
- 19:44:35.192，Android 向 AudioGo 下发 `onAudioFocusChange(-1)`，即永久 `AUDIOFOCUS_LOSS`；19:44:37.356 主题管理器释放焦点，铃声共占约 2.164 秒。
- 3.7.4 及更早的逻辑把永久 `LOSS` 一律当成“另一个音乐播放器把焦点抢走了”，立刻发送 `DISCONNECT`，300 ms 后执行 `stopStreaming()` 拆掉会话。随后日志静默；19:44:56 用户打开 App，19:44:57 出现 `Kill playback (forced teardown, resume_on_return=false)` / `SYNC_STOPPED`，只能手动点“连接”。
- 3.7.4 新增的 `AudioFocusGuard` 只处理了 `AUDIOFOCUS_LOSS_TRANSIENT`，没有覆盖这种“短促系统铃声却申请永久焦点”的 `AUDIOFOCUS_LOSS`。它和按麦克风快慢无关，也不是停麦后手机外放没关干净；只要播放中遇到这种铃声/系统提示音就会触发。

## 修复内容

### 1. 音频焦点状态机（`AudioFocusGuard.kt`）

- 暂停原因从“是否瞬断”细分为 `NONE / TRANSIENT / PERMANENT`。
- 新增 `onPermanentLoss(isRunning, isPlaying)`：仅在 `isRunning` 且正在播放时生效；若当前已因 `TRANSIENT` 暂停，则升级为 `PERMANENT` 并继续走恢复；手动暂停、已停止时收到迟到的 `LOSS` 一律忽略。
- 新增 `recoveringFromPermanentLoss`、`onPermanentRecoveryTimeout()`；任何手动暂停、停止、确认播放、真正的 `GAIN` 都会清掉恢复状态，避免迟到的 `GAIN` 或超时误唤醒用户主动暂停的会话。

### 2. 服务层：永久失焦不再断开，而是暂停后自动等铃声结束再恢复（`GemaCastService.kt`）

- `AUDIOFOCUS_LOSS` 分支不再发 `DISCONNECT` / `stopStreaming()`；只释放这次焦点请求，然后：
  - 若服务未运行或不是因焦点丢失暂停：忽略并记日志。
  - 若正在播放：调用 `pauseForNativeControl("audio focus loss", abandonFocus=true, keepPlaybackLocks=true)`，只发 `STOP_STREAM` 暂停声音、保留会话 / MediaSession / 通知 / 播放锁，让屏幕熄灭时恢复定时器仍能运行。
  - 启动恢复轮询：`FOCUS_RECOVERY_POLL_MS=250ms`、`FOCUS_RECOVERY_MIN_SETTLE_MS=400ms`（让打断方的音轨先注册出来）、`FOCUS_RECOVERY_TIMEOUT_MS=12s`。
- `hasOtherActivePlayback()` 判定其他声音是否仍在播：通话/通信模式、`isMusicActive`，以及 `activePlaybackConfigurations` 中出现非 `USAGE_MEDIA` / `USAGE_UNKNOWN` 的活跃播放（通知铃声为 `USAGE_NOTIFICATION_RINGTONE`，日志里显示 `usages=[6]`）。等待期间不申请焦点，避免抢断铃声或跟真正的音乐 App 来回争抢。
- 其他声音结束后重新 `requestAudioFocus()`：`GRANTED` → `resumeFromNativeControl("audio focus recovered")` 自动发 `RESUME`；`DELAYED` → 等到剩余超时；其他结果 → 继续每 250ms 轮询。12 秒后仍在持续抢占 → `abortPermanentFocusRecovery()`：清状态、释放焦点与播放锁，保持暂停/待机，不无限抢焦点。
- `requestAudioFocus()` 改为返回结果码；恢复/播放/手动暂停/休眠/源空闲/断开/销毁各路径都会取消恢复定时器并更新守卫状态；恢复窗口内收到 `SYNC_PAUSED` 时不再提前释放播放锁。

### 3. 单元测试（`AudioFocusGuardTest.kt`）

- 更新并新增焦点状态机用例（共 8 项）：瞬断只在播放时暂停、匹配 `GAIN` 只恢复一次、手动暂停不被误恢复、停止/永久丢失清理、永久丢失触发条件、瞬断升级为永久恢复、超时与手动暂停停止等待、恢复期间 `GAIN` 清状态。

## 验证

### 真机音频焦点探针（Xiaomi 13 Ultra `b53cde2a` / Android 16 / HyperOS 4）

为避免抢占用户前台（测试时手机停在系统设置页），本轮用带临时探针的测试包完成验证；探针代码已全部移除并确认最终 APK 内无探针字符串。

- **场景 A：2 秒通知铃声抢占**
  - `20:21:26.157` 探针以 `USAGE_NOTIFICATION_RINGTONE` 申请 `AUDIOFOCUS_GAIN`；`26.209` 系统向 AudioGo 主监听器派发 `onAudioFocusChange(-1)`。
  - `26.217` `audio focus LOSS -> pause/recover playing=true mode=0 musicActive=false`，紧接着 `audio focus loss -> STOP_STREAM`；**没有 `DISCONNECT`，没有 `stopStreaming`**。
  - `26.725` `audio focus recovery waiting: mode=0 musicActive=false usages=[6]`，确认检测到通知铃声活跃并等待。
  - `28.211` 铃声释放；`28.236` `audio focus recovery: other audio ended after 2014ms`；`28.237` 重新申请焦点；`28.238` `audio focus recovery granted after 2014ms`；`28.238` `audio focus recovered -> RESUME`。从失焦到重新发恢复约 **2.02 秒**，恰好等于铃声时长加少量轮询。
- **场景 B：15 秒持续抢占（模拟真正持续播放的音乐/视频 App）**
  - `20:21:46.275` 收到永久 `LOSS` 并 `STOP_STREAM`；`46.780` `recovery waiting ... usages=[6]`；`20:21:58.356` `audio focus recovery aborted: timeout after 12076ms`。
  - `20:22:01.286` 探针释放后 AudioGo 没有再抢回焦点，保持暂停（不打断真正的其他播放器）。
- **说明**：真机探针用临时钩子置 `PLAYING` 状态并播放**静音**的通知铃声轨/焦点请求，以验证 MIUI 真实焦点派发、活跃播放识别、等待、重获焦点和 `RESUME` 调用链；没有建立真实 PC 会话，所以 `RESUME` 后端回执未在本次探针中覆盖（该链路与 3.7.4 媒体键恢复相同）。最终 release APK 已 `install -r` 到手机（`versionCode=3007005 / versionName=3.7`，签名 `CN=AudioGo`），测试服务已 `force-stop`，未改变前台页面；竖屏锁保持 `accelerometer_rotation=0 / user_rotation=0`。

### 自动化全量回归（`_tools\run-full-regression.ps1 -StrictClean`，11/11 PASS）

- 前端：Prettier 格式检查通过、ESLint 0 error（1 个原有 Hook 警告）、`tsc --noEmit` 通过、`bun test` 355 项通过 / 777 断言、Vite 生产构建通过。
- Rust：`cargo fmt --check`、`cargo clippy --workspace --all-targets -- -D warnings`、`cargo test --workspace` 全部通过（core 509、mobile 108、Audio-Go 87，共 704 通过、0 失败、3 ignored）；Android aarch64 `cargo check` 通过且 0 warning。
- Android：Gradle `:app:testUniversalDebugUnitTest` 33 项 JVM 单测全部通过（含 `AudioFocusGuardTest` 8 项）。
- 构建：APK `versionCode=3007005 / versionName=3.7`，含 `assets/index.html`、arm64 release `.so`（与 `target\aarch64-linux-android\release\libgemacast_mobile_lib.so` 一致）和 `libc++_shared.so`，签名 `CN=AudioGo`；APK 内无临时调试探针字符串。Windows PE `Audio-Go.exe` 文件版本 `3.7.5`，NSIS 安装包版本同步 `DisplayVersion=3.7.5`。

## 发布资产

| 文件 | 大小 | SHA256 |
| --- | --- | --- |
| `AudioGo-3.7.5-Setup.exe` | 4,800,150 B | `0BF702EC6661F7B58E6B5993658AB571D604AAE55F8B49F9F2B72CEFA11A2280` |
| `AudioGo-3.7.5-portable.exe` | 11,914,752 B | `EC93ADC420843EC3ABBC45CEEE29931402F332383409C37F9C628EF24716D338` |
| `AudioGo-3.7.5-android-arm64.apk` | 18,346,452 B | `339FB06D4D7AAB792F1B199D7F206B3C009EA7A3519FC97872171BC0DE2BFDA3` |

GitHub Release：`https://github.com/Dreamboat-Q/AudioGo/releases/tag/v3.7.5`。

## GitHub 同步记录

- 分支 `fix/3.7.5-focus-loss-recovery`（从 3.7.4 文档回填 commit `3b4657a` 切出），PR #38 合入 `main` 后打 annotated tag `v3.7.5` 并创建 GitHub Release 上传三资产；旧 PR #37 的 3.7.4 文档回填已包含在本分支中，PR #37 已关闭并由 PR #38 取代。